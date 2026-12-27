#!/usr/bin/env node
/**
 * Audit Manifest V3 compliance of extension/dist/ and package a clean
 * Chrome Web Store production zip in extension/release/.
 *
 * Usage:
 *   node scripts/package-extension.mjs
 *   node scripts/package-extension.mjs --audit-only
 */
import fs from "node:fs";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const EXTENSION_DIR = path.resolve(__dirname, "..");
const DIST_DIR = path.join(EXTENSION_DIR, "dist");
const RELEASE_DIR = path.join(EXTENSION_DIR, "release");

export const ALLOWED_PERMISSIONS = new Set([
  "tabCapture",
  "offscreen",
  "storage",
  "activeTab",
  "scripting",
  "nativeMessaging",
]);

export const FORBIDDEN_PERMISSIONS = new Set([
  "<all_urls>",
  "http://*/*",
  "https://*/*",
  "*://*/*",
  "tabs",
  "webRequest",
  "webRequestBlocking",
  "cookies",
  "history",
  "bookmarks",
  "clipboardRead",
  "management",
]);

export const ALLOWED_HOST_PERMISSIONS = new Set([
  "http://127.0.0.1/*",
  "http://localhost/*",
]);

const SEMVER_RE = /^\d+\.\d+\.\d+(?:\.\d+)?$/;

function walkFiles(dir, baseDir = dir) {
  const results = [];
  if (!fs.existsSync(dir)) return results;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...walkFiles(full, baseDir));
    } else if (entry.isFile()) {
      results.push(path.relative(baseDir, full).replace(/\\/g, "/"));
    }
  }
  return results.sort();
}

function isDisallowedArtifact(relPath) {
  const lower = relPath.toLowerCase();
  const base = path.basename(lower);
  if (lower.endsWith(".map")) return true;
  if (/\.(test|spec)\.[cm]?[jt]sx?$/.test(lower)) return true;
  if (base === ".ds_store" || base === "thumbs.db") return true;
  if (lower.startsWith("node_modules/") || lower.includes("/node_modules/")) return true;
  if (lower.endsWith(".ts") || lower.endsWith(".tsx")) return true;
  return false;
}

export function auditManifestObject(manifest, distFilesSet = null) {
  const errors = [];
  const warnings = [];

  if (!manifest || typeof manifest !== "object") {
    errors.push("manifest.json must be a JSON object.");
    return { errors, warnings };
  }

  if (manifest.manifest_version !== 3) {
    errors.push(`manifest_version must be 3 (got ${manifest.manifest_version}).`);
  }

  if (typeof manifest.name !== "string" || manifest.name.trim().length === 0) {
    errors.push("manifest.name must be a non-empty string.");
  }

  if (typeof manifest.version !== "string" || !SEMVER_RE.test(manifest.version)) {
    errors.push(`manifest.version must be valid semver (got ${manifest.version}).`);
  }

  if (typeof manifest.description !== "string" || manifest.description.trim().length === 0) {
    errors.push("manifest.description must be a non-empty string.");
  } else if (manifest.description.length > 132) {
    errors.push(
      `manifest.description exceeds Chrome Web Store limit of 132 chars (${manifest.description.length}).`,
    );
  }

  if (!manifest.minimum_chrome_version) {
    warnings.push("minimum_chrome_version is not set (recommended: 109 for offscreen API).");
  }

  const permissions = Array.isArray(manifest.permissions) ? manifest.permissions : [];
  for (const perm of permissions) {
    if (FORBIDDEN_PERMISSIONS.has(perm)) {
      errors.push(`Forbidden broad permission found: "${perm}".`);
    } else if (!ALLOWED_PERMISSIONS.has(perm)) {
      warnings.push(`Unexpected permission found: "${perm}". Review justification for CWS.`);
    }
  }

  const hostPermissions = Array.isArray(manifest.host_permissions) ? manifest.host_permissions : [];
  for (const host of hostPermissions) {
    if (FORBIDDEN_PERMISSIONS.has(host)) {
      errors.push(`Forbidden broad host_permission found: "${host}".`);
    } else if (!ALLOWED_HOST_PERMISSIONS.has(host)) {
      errors.push(`Unexpected non-local host_permission found: "${host}".`);
    }
  }

  // Check referenced files when distFilesSet is provided
  if (distFilesSet) {
    const requiredRefs = [];
    if (manifest.background?.service_worker) {
      requiredRefs.push(manifest.background.service_worker);
    } else {
      errors.push("background.service_worker is missing.");
    }

    if (manifest.action?.default_popup) {
      requiredRefs.push(manifest.action.default_popup);
    }

    for (const [size, iconPath] of Object.entries(manifest.icons ?? {})) {
      requiredRefs.push(iconPath);
      if (!["16", "32", "48", "128"].includes(size)) {
        warnings.push(`Non-standard icon size declared: "${size}".`);
      }
    }
    for (const iconPath of Object.values(manifest.action?.default_icon ?? {})) {
      requiredRefs.push(iconPath);
    }

    // Required runtime files for Stood Dub MV3
    for (const runtimeFile of ["offscreen.html", "video-sync.content.js"]) {
      requiredRefs.push(runtimeFile);
    }

    const seen = new Set();
    for (const ref of requiredRefs) {
      const norm = String(ref).replace(/^\/+/, "");
      if (seen.has(norm)) continue;
      seen.add(norm);
      if (!distFilesSet.has(norm)) {
        errors.push(`Referenced file missing from dist/: "${norm}".`);
      }
    }

    for (const file of distFilesSet) {
      if (isDisallowedArtifact(file)) {
        errors.push(`Disallowed development artifact in dist/: "${file}".`);
      }
    }
  }

  return { errors, warnings };
}

export function auditDistDirectory(distDir = DIST_DIR) {
  const manifestPath = path.join(distDir, "manifest.json");
  if (!fs.existsSync(manifestPath)) {
    return {
      manifest: null,
      files: [],
      errors: [`Missing ${manifestPath}. Run "npm run build" first.`],
      warnings: [],
    };
  }

  let manifest;
  try {
    manifest = JSON.parse(fs.readFileSync(manifestPath, "utf8"));
  } catch (err) {
    return {
      manifest: null,
      files: [],
      errors: [`Invalid JSON in manifest.json: ${err.message}`],
      warnings: [],
    };
  }

  const files = walkFiles(distDir);
  const filesSet = new Set(files);
  const { errors, warnings } = auditManifestObject(manifest, filesSet);
  return { manifest, files, errors, warnings };
}

function findPythonCommand() {
  const candidates =
    process.platform === "win32"
      ? [
          { cmd: "python", prefix: [] },
          { cmd: "py", prefix: ["-3"] },
          { cmd: "python3", prefix: [] },
        ]
      : [
          { cmd: "python3", prefix: [] },
          { cmd: "python", prefix: [] },
        ];

  for (const candidate of candidates) {
    const res = spawnSync(
      candidate.cmd,
      [...candidate.prefix, "-c", "import sys, zipfile; assert sys.version_info >= (3, 8)"],
      { stdio: "ignore" },
    );
    if (res.status === 0) {
      return candidate;
    }
  }
  throw new Error(
    "Python 3.8+ is required to create/verify the extension zip archive (tried python3, python, py -3).",
  );
}

function createZipArchive(sourceDir, outputZip) {
  fs.mkdirSync(path.dirname(outputZip), { recursive: true });
  if (fs.existsSync(outputZip)) {
    fs.unlinkSync(outputZip);
  }

  // Prefer system zip if available; fall back to Python stdlib zipfile for portability.
  const zipCheck = spawnSync("zip", ["-v"], { stdio: "ignore" });
  if (zipCheck.status === 0) {
    const res = spawnSync("zip", ["-r", "-q", "-9", outputZip, "."], {
      cwd: sourceDir,
      stdio: "inherit",
    });
    if (res.status !== 0) {
      throw new Error(`zip command failed with status ${res.status}`);
    }
    return;
  }

  const py = findPythonCommand();
  const pyScript = `
import os, sys, zipfile
src, dst = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(dst, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
    for root, dirs, files in os.walk(src):
        dirs.sort()
        for name in sorted(files):
            full = os.path.join(root, name)
            rel = os.path.relpath(full, src).replace(os.sep, "/")
            zf.write(full, rel)
`;
  const pyRes = spawnSync(py.cmd, [...py.prefix, "-c", pyScript, sourceDir, outputZip], {
    stdio: "inherit",
  });
  if (pyRes.status !== 0) {
    throw new Error(`Failed to create zip archive (status ${pyRes.status}).`);
  }
}

function verifyZipIntegrity(zipPath) {
  const py = findPythonCommand();
  const pyScript = `
import sys, zipfile
path = sys.argv[1]
with zipfile.ZipFile(path, "r") as zf:
    bad = zf.testzip()
    if bad is not None:
        print(f"Corrupt entry in zip: {bad}", file=sys.stderr)
        sys.exit(1)
    names = zf.namelist()
    if "manifest.json" not in names:
        print("manifest.json missing at root of zip!", file=sys.stderr)
        sys.exit(1)
    print(f"Verified {len(names)} entries in {path}")
`;
  const res = spawnSync(py.cmd, [...py.prefix, "-c", pyScript, zipPath], { stdio: "inherit" });
  if (res.status !== 0) {
    throw new Error("Zip verification failed.");
  }
}

function main() {
  const auditOnly = process.argv.includes("--audit-only");
  const { manifest, files, errors, warnings } = auditDistDirectory(DIST_DIR);

  for (const w of warnings) {
    console.warn(`[WARN] ${w}`);
  }
  if (errors.length > 0) {
    for (const e of errors) {
      console.error(`[ERROR] ${e}`);
    }
    process.exit(1);
  }

  console.log(
    `[OK] Manifest V3 audit passed: ${manifest.name} v${manifest.version} (${files.length} files in dist/)`,
  );

  if (auditOnly) {
    return;
  }

  const zipName = `stood-dub-extension-v${manifest.version}.zip`;
  const outputZip = path.join(RELEASE_DIR, zipName);
  createZipArchive(DIST_DIR, outputZip);
  verifyZipIntegrity(outputZip);
  const sizeKb = (fs.statSync(outputZip).size / 1024).toFixed(1);
  console.log(`[OK] Created ${outputZip} (${sizeKb} KB)`);
}

if (process.argv[1] && path.resolve(process.argv[1]) === __filename) {
  main();
}
