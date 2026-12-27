import { describe, expect, it } from "vitest";
import { auditManifestObject } from "../scripts/package-extension.mjs";

const VALID_MANIFEST = {
  manifest_version: 3,
  name: "Stood Dub",
  version: "1.0.0",
  minimum_chrome_version: "109",
  homepage_url: "https://github.com/RealHemoglobin/stood",
  description: "Local real-time video dubbing with voice cloning via Stood Dub Server.",
  permissions: ["tabCapture", "offscreen", "storage", "activeTab", "scripting", "nativeMessaging"],
  host_permissions: ["http://127.0.0.1/*", "http://localhost/*"],
  background: { service_worker: "background.js", type: "module" },
  action: {
    default_popup: "popup.html",
    default_icon: {
      "16": "icons/icon-16.png",
      "32": "icons/icon-32.png",
      "48": "icons/icon-48.png",
      "128": "icons/icon-128.png",
    },
  },
  icons: {
    "16": "icons/icon-16.png",
    "32": "icons/icon-32.png",
    "48": "icons/icon-48.png",
    "128": "icons/icon-128.png",
  },
};

describe("manifest MV3 audit", () => {
  it("passes for the Stood Dub v1.0.0 manifest structure", () => {
    const { errors, warnings } = auditManifestObject(VALID_MANIFEST);
    expect(errors).toEqual([]);
    expect(warnings).toEqual([]);
  });

  it("flags forbidden permissions, broad hosts, and oversized descriptions", () => {
    const { errors } = auditManifestObject({
      manifest_version: 3,
      name: "Stood Dub",
      version: "1.0.0",
      description: "x".repeat(140),
      permissions: ["tabs", "<all_urls>"],
      host_permissions: ["https://*/*"],
    });
    expect(errors.some((e: string) => e.includes("132"))).toBe(true);
    expect(errors.some((e: string) => e.includes("tabs"))).toBe(true);
    expect(errors.some((e: string) => e.includes("<all_urls>"))).toBe(true);
    expect(errors.some((e: string) => e.includes("https://*/*"))).toBe(true);
  });

  it("flags missing referenced files and dev artifacts in dist/", () => {
    const filesSet = new Set(["manifest.json", "background.js", "popup.js.map"]);
    const { errors } = auditManifestObject(VALID_MANIFEST, filesSet);
    expect(errors.some((e: string) => e.includes("offscreen.html"))).toBe(true);
    expect(errors.some((e: string) => e.includes("popup.js.map"))).toBe(true);
  });
});
