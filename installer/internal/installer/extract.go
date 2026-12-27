package installer

import (
	"archive/tar"
	"archive/zip"
	"compress/gzip"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strings"
)

// sanitizeRelPath rejects absolute paths and any ".." path traversal segments.
func sanitizeRelPath(name string) (string, error) {
	if name == "" {
		return "", fmt.Errorf("empty archive entry name")
	}
	// Reject Windows-style drive letters or UNC paths
	if strings.HasPrefix(name, "/") || strings.HasPrefix(name, `\`) || (len(name) >= 2 && name[1] == ':') {
		return "", fmt.Errorf("unsafe absolute path in archive: %q", name)
	}
	norm := strings.ReplaceAll(name, `\`, "/")
	cleaned := filepath.Clean(filepath.FromSlash(norm))
	if cleaned == "." {
		return ".", nil
	}
	if cleaned == ".." || strings.HasPrefix(cleaned, ".."+string(os.PathSeparator)) || filepath.IsAbs(cleaned) {
		return "", fmt.Errorf("path traversal detected in archive: %q", name)
	}
	return cleaned, nil
}

func safeJoin(destDir, rel string) (string, error) {
	target := filepath.Join(destDir, rel)
	cleanDest := filepath.Clean(destDir)
	cleanTarget := filepath.Clean(target)
	if cleanTarget != cleanDest && !strings.HasPrefix(cleanTarget, cleanDest+string(os.PathSeparator)) {
		return "", fmt.Errorf("archive entry escapes destination: %q", rel)
	}
	return cleanTarget, nil
}

// ExtractTarGz safely extracts a .tar.gz archive into destDir, preserving file permissions.
func ExtractTarGz(archivePath, destDir string) error {
	f, err := os.Open(archivePath)
	if err != nil {
		return err
	}
	defer f.Close()

	gzr, err := gzip.NewReader(f)
	if err != nil {
		return fmt.Errorf("invalid gzip archive: %w", err)
	}
	defer gzr.Close()

	if err := os.MkdirAll(destDir, 0o755); err != nil {
		return err
	}

	tr := tar.NewReader(gzr)
	for {
		hdr, err := tr.Next()
		if err == io.EOF {
			break
		}
		if err != nil {
			return fmt.Errorf("error reading tar entry: %w", err)
		}

		rel, err := sanitizeRelPath(hdr.Name)
		if err != nil {
			return err
		}
		if rel == "." {
			continue
		}
		target, err := safeJoin(destDir, rel)
		if err != nil {
			return err
		}

		switch hdr.Typeflag {
		case tar.TypeDir:
			if err := os.MkdirAll(target, 0o755); err != nil {
				return err
			}
		case tar.TypeReg, tar.TypeRegA:
			if err := os.MkdirAll(filepath.Dir(target), 0o755); err != nil {
				return err
			}
			mode := os.FileMode(hdr.Mode) & 0o777
			if mode == 0 {
				mode = 0o644
			}
			out, err := os.OpenFile(target, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, mode)
			if err != nil {
				return err
			}
			if _, err := io.Copy(out, tr); err != nil {
				_ = out.Close()
				return err
			}
			if err := out.Close(); err != nil {
				return err
			}
		default:
			// Ignore symlinks/devices/FIFOs for safety
			continue
		}
	}
	return nil
}

// ExtractZip safely extracts a .zip archive into destDir.
func ExtractZip(archivePath, destDir string) error {
	zr, err := zip.OpenReader(archivePath)
	if err != nil {
		return fmt.Errorf("invalid zip archive: %w", err)
	}
	defer zr.Close()

	if err := os.MkdirAll(destDir, 0o755); err != nil {
		return err
	}

	for _, f := range zr.File {
		rel, err := sanitizeRelPath(f.Name)
		if err != nil {
			return err
		}
		if rel == "." {
			continue
		}
		target, err := safeJoin(destDir, rel)
		if err != nil {
			return err
		}

		if f.FileInfo().IsDir() {
			if err := os.MkdirAll(target, 0o755); err != nil {
				return err
			}
			continue
		}

		if err := os.MkdirAll(filepath.Dir(target), 0o755); err != nil {
			return err
		}
		src, err := f.Open()
		if err != nil {
			return err
		}
		mode := f.Mode() & 0o777
		if mode == 0 {
			mode = 0o644
		}
		out, err := os.OpenFile(target, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, mode)
		if err != nil {
			_ = src.Close()
			return err
		}
		if _, err := io.Copy(out, src); err != nil {
			_ = out.Close()
			_ = src.Close()
			return err
		}
		_ = src.Close()
		if err := out.Close(); err != nil {
			return err
		}
	}
	return nil
}

// ExtractArchive dispatches extraction based on archive extension (.tar.gz or .zip).
func ExtractArchive(archivePath, destDir string) error {
	lower := strings.ToLower(archivePath)
	switch {
	case strings.HasSuffix(lower, ".tar.gz") || strings.HasSuffix(lower, ".tgz"):
		return ExtractTarGz(archivePath, destDir)
	case strings.HasSuffix(lower, ".zip"):
		return ExtractZip(archivePath, destDir)
	default:
		return fmt.Errorf("unsupported archive format: %s", archivePath)
	}
}

// ResolveExtractedRoot returns the sole top-level directory inside stagingDir if the archive
// wrapped its files in a single folder (like stood-dub-server-v1.0.0/), otherwise stagingDir.
func ResolveExtractedRoot(stagingDir string) (string, error) {
	entries, err := os.ReadDir(stagingDir)
	if err != nil {
		return "", err
	}
	if len(entries) == 1 && entries[0].IsDir() {
		return filepath.Join(stagingDir, entries[0].Name()), nil
	}
	return stagingDir, nil
}

// InstallServerFromArchive extracts archivePath into a sibling staging folder and performs
// an in-place update into installDir, preserving .venv if present and leaving model caches untouched.
func InstallServerFromArchive(archivePath, installDir string) error {
	cleanInstall := filepath.Clean(installDir)
	parent := filepath.Dir(cleanInstall)
	if err := os.MkdirAll(parent, 0o755); err != nil {
		return err
	}

	stagingDir, err := os.MkdirTemp(parent, ".stood-dub-staging-*")
	if err != nil {
		return err
	}
	defer os.RemoveAll(stagingDir)

	if err := ExtractArchive(archivePath, stagingDir); err != nil {
		return err
	}

	srcRoot, err := ResolveExtractedRoot(stagingDir)
	if err != nil {
		return err
	}

	if err := os.MkdirAll(cleanInstall, 0o755); err != nil {
		return err
	}

	// Copy updated files into installDir without deleting .venv or model caches.
	// Replace src/ and scripts/ cleanly to avoid stale removed files.
	for _, sub := range []string{"src", "scripts", "tests"} {
		srcSub := filepath.Join(srcRoot, sub)
		if st, err := os.Stat(srcSub); err == nil && st.IsDir() {
			_ = os.RemoveAll(filepath.Join(cleanInstall, sub))
		}
	}

	if err := copyDirPreserveMode(srcRoot, cleanInstall); err != nil {
		return err
	}

	// Ensure Linux shell scripts retain executable bit.
	scriptsDir := filepath.Join(cleanInstall, "scripts")
	if entries, err := os.ReadDir(scriptsDir); err == nil {
		for _, entry := range entries {
			if !entry.IsDir() && strings.HasSuffix(strings.ToLower(entry.Name()), ".sh") {
				p := filepath.Join(scriptsDir, entry.Name())
				_ = os.Chmod(p, 0o755)
			}
		}
	}

	return nil
}

// ExtractExtensionZip extracts a verified extension zip cleanly into targetDir.
func ExtractExtensionZip(zipPath, targetDir string) error {
	cleanTarget := filepath.Clean(targetDir)
	parent := filepath.Dir(cleanTarget)
	if err := os.MkdirAll(parent, 0o755); err != nil {
		return err
	}

	stagingDir, err := os.MkdirTemp(parent, ".stood-dub-ext-*")
	if err != nil {
		return err
	}
	defer os.RemoveAll(stagingDir)

	if err := ExtractZip(zipPath, stagingDir); err != nil {
		return err
	}

	srcRoot, err := ResolveExtractedRoot(stagingDir)
	if err != nil {
		return err
	}

	// Remove previous extraction of the same version so it's always clean
	if err := os.RemoveAll(cleanTarget); err != nil {
		return err
	}
	return os.Rename(srcRoot, cleanTarget)
}

func copyDirPreserveMode(srcDir, dstDir string) error {
	return filepath.WalkDir(srcDir, func(path string, d os.DirEntry, err error) error {
		if err != nil {
			return err
		}
		rel, err := filepath.Rel(srcDir, path)
		if err != nil {
			return err
		}
		if rel == "." {
			return nil
		}
		target := filepath.Join(dstDir, rel)
		if d.IsDir() {
			return os.MkdirAll(target, 0o755)
		}
		info, err := d.Info()
		if err != nil {
			return err
		}
		mode := info.Mode() & 0o777
		if mode == 0 {
			mode = 0o644
		}
		if err := os.MkdirAll(filepath.Dir(target), 0o755); err != nil {
			return err
		}
		in, err := os.Open(path)
		if err != nil {
			return err
		}
		defer in.Close()

		out, err := os.OpenFile(target, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, mode)
		if err != nil {
			return err
		}
		if _, err := io.Copy(out, in); err != nil {
			_ = out.Close()
			return err
		}
		return out.Close()
	})
}
