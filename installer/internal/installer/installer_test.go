package installer

import (
	"archive/tar"
	"archive/zip"
	"compress/gzip"
	"os"
	"path/filepath"
	"runtime"
	"testing"
)

func TestEvaluateStateAndMetadata(t *testing.T) {
	tmp := t.TempDir()
	installDir := filepath.Join(tmp, "server")

	if got := EvaluateState(nil, "1.0.0"); got != StateNotInstalled {
		t.Fatalf("expected NotInstalled, got %q", got)
	}

	meta := VersionMetadata{
		Version:      "0.9.0",
		WhisperModel: "small",
		AutoStart:    true,
		InstallDir:   installDir,
	}
	if err := WriteMetadata(installDir, meta); err != nil {
		t.Fatalf("WriteMetadata failed: %v", err)
	}

	loaded, err := ReadMetadata(installDir)
	if err != nil || loaded == nil {
		t.Fatalf("ReadMetadata failed: %v (%v)", loaded, err)
	}
	if got := EvaluateState(loaded, "1.0.0"); got != StateUpdateAvailable {
		t.Fatalf("expected UpdateAvailable, got %q", got)
	}
	if got := EvaluateState(loaded, "0.9.0"); got != StateInstalled {
		t.Fatalf("expected Installed, got %q", got)
	}
	if got := loaded.EffectiveProfile(); got != "cpu-fast" {
		t.Fatalf("expected legacy EffectiveProfile to default to cpu-fast, got %q", got)
	}

	metaGPU := VersionMetadata{
		Version: "1.0.0",
		Profile: "gpu-quality",
	}
	if err := WriteMetadata(installDir, metaGPU); err != nil {
		t.Fatalf("WriteMetadata GPU failed: %v", err)
	}
	loadedGPU, err := ReadMetadata(installDir)
	if err != nil || loadedGPU == nil {
		t.Fatalf("ReadMetadata GPU failed: %v (%v)", loadedGPU, err)
	}
	if got := loadedGPU.EffectiveProfile(); got != "gpu-quality" {
		t.Fatalf("expected persisted profile gpu-quality, got %q", got)
	}
}

func TestExtractZipRejectsZipSlip(t *testing.T) {
	tmp := t.TempDir()
	zipPath := filepath.Join(tmp, "evil.zip")
	f, err := os.Create(zipPath)
	if err != nil {
		t.Fatal(err)
	}
	zw := zip.NewWriter(f)
	w, err := zw.Create("../escape.txt")
	if err != nil {
		t.Fatal(err)
	}
	_, _ = w.Write([]byte("boom"))
	_ = zw.Close()
	_ = f.Close()

	if err := ExtractZip(zipPath, filepath.Join(tmp, "out")); err == nil {
		t.Fatalf("expected zip slip error")
	}
}

func TestExtractTarGzRejectsTarSlip(t *testing.T) {
	tmp := t.TempDir()
	tarPath := filepath.Join(tmp, "evil.tar.gz")
	f, err := os.Create(tarPath)
	if err != nil {
		t.Fatal(err)
	}
	gw := gzip.NewWriter(f)
	tw := tar.NewWriter(gw)
	_ = tw.WriteHeader(&tar.Header{
		Name: "../../escape.sh",
		Mode: 0o644,
		Size: 4,
	})
	_, _ = tw.Write([]byte("boom"))
	_ = tw.Close()
	_ = gw.Close()
	_ = f.Close()

	if err := ExtractTarGz(tarPath, filepath.Join(tmp, "out")); err == nil {
		t.Fatalf("expected tar slip error")
	}
}

func TestInstallServerFromArchivePreservesVenv(t *testing.T) {
	tmp := t.TempDir()
	archive := filepath.Join(tmp, "server.tar.gz")
	f, err := os.Create(archive)
	if err != nil {
		t.Fatal(err)
	}
	gw := gzip.NewWriter(f)
	tw := tar.NewWriter(gw)
	body := []byte("#!/usr/bin/env bash\necho ok\n")
	_ = tw.WriteHeader(&tar.Header{
		Name: "stood-dub-server-v1.0.0/scripts/install.sh",
		Mode: 0o644,
		Size: int64(len(body)),
	})
	_, _ = tw.Write(body)
	_ = tw.Close()
	_ = gw.Close()
	_ = f.Close()

	installDir := filepath.Join(tmp, "installed", "server")
	venvMarker := filepath.Join(installDir, ".venv", "keep.txt")
	if err := os.MkdirAll(filepath.Dir(venvMarker), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(venvMarker, []byte("keep"), 0o644); err != nil {
		t.Fatal(err)
	}

	if err := InstallServerFromArchive(archive, installDir); err != nil {
		t.Fatalf("InstallServerFromArchive failed: %v", err)
	}

	if _, err := os.Stat(venvMarker); err != nil {
		t.Fatalf("expected .venv to be preserved: %v", err)
	}
	info, err := os.Stat(filepath.Join(installDir, "scripts", "install.sh"))
	if err != nil {
		t.Fatalf("expected install.sh to exist: %v", err)
	}
	if runtime.GOOS != "windows" && info.Mode()&0o100 == 0 {
		t.Fatalf("expected install.sh to be executable, mode=%v", info.Mode())
	}
}

func TestRemoveInstallation(t *testing.T) {
	tmp := t.TempDir()
	installDir := filepath.Join(tmp, "stood-dub", "server")
	if err := os.MkdirAll(filepath.Join(installDir, "scripts"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(installDir, "scripts", "uninstall.sh"), []byte("#!/bin/sh\n"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := WriteMetadata(installDir, VersionMetadata{Version: "1.0.0", WhisperModel: "small"}); err != nil {
		t.Fatal(err)
	}

	if err := RemoveInstallation(installDir); err != nil {
		t.Fatalf("RemoveInstallation failed: %v", err)
	}
	if _, err := os.Stat(installDir); !os.IsNotExist(err) {
		t.Fatalf("expected installDir to be removed, got err=%v", err)
	}
	if _, err := os.Stat(MetadataPath(installDir)); !os.IsNotExist(err) {
		t.Fatalf("expected version.json to be removed, got err=%v", err)
	}

	// Safety guards
	for _, unsafe := range []string{"", "   ", ".", string(filepath.Separator)} {
		if err := RemoveInstallation(unsafe); err == nil {
			t.Fatalf("expected error for unsafe path %q", unsafe)
		}
	}
}
