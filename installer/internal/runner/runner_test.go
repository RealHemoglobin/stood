package runner

import (
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
)

func TestBuildInstallCommandLinux(t *testing.T) {
	spec := BuildInstallCommandForOS("linux", InstallOptions{
		ServerDir:      "/home/u/.local/share/stood-dub/server",
		WhisperModel:   "base",
		AutoStart:      false,
		CWSExtensionID: "abcdefghijklmnopabcdefghijklmnop",
		ExtraExtIDs:    []string{"ponmlkjihgfedcbaponmlkjihgfedcba"},
	}, []string{"PATH=/usr/bin"})

	if spec.Program != "bash" {
		t.Fatalf("expected bash, got %q", spec.Program)
	}
	if !slices.Contains(spec.Args, "--yes") || !slices.Contains(spec.Args, "--no-service") {
		t.Fatalf("missing expected flags: %v", spec.Args)
	}
	if !slices.Contains(spec.Args, "base") || !slices.Contains(spec.Args, "--extension-id") {
		t.Fatalf("missing model or extension-id: %v", spec.Args)
	}
	foundEnv := false
	for _, e := range spec.Env {
		if strings.HasPrefix(e, "STOOD_DUB_CWS_EXTENSION_ID=abcdefghijklmnop") {
			foundEnv = true
		}
	}
	if !foundEnv {
		t.Fatalf("expected STOOD_DUB_CWS_EXTENSION_ID in env: %v", spec.Env)
	}
}

func TestBuildInstallCommandWindows(t *testing.T) {
	spec := BuildInstallCommandForOS("windows", InstallOptions{
		ServerDir:    `C:\Users\u\AppData\Local\StoodDub\server`,
		WhisperModel: "tiny",
		AutoStart:    true,
		ExtraExtIDs:  []string{"abcdefghijklmnopabcdefghijklmnop"},
	}, nil)

	if spec.Program != "powershell" {
		t.Fatalf("expected powershell, got %q", spec.Program)
	}
	if !slices.Contains(spec.Args, "-Yes") || !slices.Contains(spec.Args, "-WhisperModel") || !slices.Contains(spec.Args, "tiny") {
		t.Fatalf("missing expected Windows flags: %v", spec.Args)
	}
	if !slices.Contains(spec.Args, "-Profile") || !slices.Contains(spec.Args, "cpu-fast") {
		t.Fatalf("missing default -Profile cpu-fast flag: %v", spec.Args)
	}
	if slices.Contains(spec.Args, "-NoService") {
		t.Fatalf("did not expect -NoService when AutoStart is true: %v", spec.Args)
	}
}

func TestBuildInstallCommandGPUProfiles(t *testing.T) {
	linuxGPU := BuildInstallCommandForOS("linux", InstallOptions{
		ServerDir:    "/opt/stood/server",
		Profile:      "gpu-quality",
		LowVRAM:      "off",
		WhisperModel: "small",
		AutoStart:    true,
	}, nil)
	if !slices.Contains(linuxGPU.Args, "--profile") || !slices.Contains(linuxGPU.Args, "gpu-quality") {
		t.Fatalf("missing --profile gpu-quality: %v", linuxGPU.Args)
	}
	if !slices.Contains(linuxGPU.Args, "--low-vram") || !slices.Contains(linuxGPU.Args, "off") {
		t.Fatalf("missing --low-vram off: %v", linuxGPU.Args)
	}
	if slices.Contains(linuxGPU.Args, "--whisper-model") {
		t.Fatalf("did not expect --whisper-model for GPU profile: %v", linuxGPU.Args)
	}

	winGPU := BuildInstallCommandForOS("windows", InstallOptions{
		ServerDir: `C:\Stood\server`,
		Profile:   "gpu-balanced",
		LowVRAM:   "auto",
		AutoStart: true,
	}, nil)
	if !slices.Contains(winGPU.Args, "-Profile") || !slices.Contains(winGPU.Args, "gpu-balanced") {
		t.Fatalf("missing -Profile gpu-balanced: %v", winGPU.Args)
	}
	if !slices.Contains(winGPU.Args, "-LowVram") || !slices.Contains(winGPU.Args, "auto") {
		t.Fatalf("missing -LowVram auto: %v", winGPU.Args)
	}
	if slices.Contains(winGPU.Args, "-WhisperModel") {
		t.Fatalf("did not expect -WhisperModel for GPU profile: %v", winGPU.Args)
	}
}

func TestBuildRegisterHostCommand(t *testing.T) {
	linuxSpec := BuildRegisterHostCommandForOS("linux", "/opt/stood/server", "abcdefghijklmnopabcdefghijklmnop", nil)
	if linuxSpec.Program != "bash" || !slices.Contains(linuxSpec.Args, "--extension-id") {
		t.Fatalf("unexpected linux register spec: %+v", linuxSpec)
	}
	winSpec := BuildRegisterHostCommandForOS("windows", `C:\Stood\server`, "abcdefghijklmnopabcdefghijklmnop", nil)
	if winSpec.Program != "powershell" || !slices.Contains(winSpec.Args, "-ExtensionId") {
		t.Fatalf("unexpected windows register spec: %+v", winSpec)
	}
}

func TestBuildUninstallCommandLinux(t *testing.T) {
	spec := BuildUninstallCommandForOS("linux", UninstallOptions{
		ServerDir:  "/home/u/.local/share/stood-dub/server",
		RemoveVenv: true,
		PurgeCache: true,
	}, []string{"PATH=/usr/bin"})

	if spec.Program != "bash" {
		t.Fatalf("expected bash, got %q", spec.Program)
	}
	if !slices.Contains(spec.Args, "--yes") || !slices.Contains(spec.Args, "--remove-venv") || !slices.Contains(spec.Args, "--purge-cache") {
		t.Fatalf("missing expected uninstall flags: %v", spec.Args)
	}

	keepCache := BuildUninstallCommandForOS("linux", UninstallOptions{
		ServerDir:  "/home/u/.local/share/stood-dub/server",
		RemoveVenv: true,
		PurgeCache: false,
	}, nil)
	if slices.Contains(keepCache.Args, "--purge-cache") {
		t.Fatalf("did not expect --purge-cache when PurgeCache is false: %v", keepCache.Args)
	}
}

func TestBuildUninstallCommandWindows(t *testing.T) {
	spec := BuildUninstallCommandForOS("windows", UninstallOptions{
		ServerDir:  `C:\Users\u\AppData\Local\StoodDub\server`,
		RemoveVenv: true,
		PurgeCache: true,
	}, nil)

	if spec.Program != "powershell" {
		t.Fatalf("expected powershell, got %q", spec.Program)
	}
	if strings.HasPrefix(strings.ToLower(spec.Dir), strings.ToLower(`C:\Users\u\AppData\Local\StoodDub`)) {
		t.Fatalf("uninstall working dir must not lock install/state dir: %q", spec.Dir)
	}
	if !slices.Contains(spec.Args, "-Yes") || !slices.Contains(spec.Args, "-RemoveVenv") || !slices.Contains(spec.Args, "-PurgeCache") {
		t.Fatalf("missing expected Windows uninstall flags: %v", spec.Args)
	}

	keepCache := BuildUninstallCommandForOS("windows", UninstallOptions{
		ServerDir:  `C:\Users\u\AppData\Local\StoodDub\server`,
		RemoveVenv: false,
		PurgeCache: false,
	}, nil)
	if slices.Contains(keepCache.Args, "-PurgeCache") || slices.Contains(keepCache.Args, "-RemoveVenv") {
		t.Fatalf("unexpected flags when options are false: %v", keepCache.Args)
	}
}

func TestBuildStopCommand(t *testing.T) {
	linuxSpec := BuildStopCommandForOS("linux", "/opt/stood/server", nil)
	if linuxSpec.Program != "bash" || len(linuxSpec.Args) != 1 || !strings.HasSuffix(linuxSpec.Args[0], "stop.sh") {
		t.Fatalf("unexpected linux stop spec: %+v", linuxSpec)
	}
	winSpec := BuildStopCommandForOS("windows", `C:\Stood\server`, nil)
	if winSpec.Program != "powershell" || !slices.Contains(winSpec.Args, "-File") {
		t.Fatalf("unexpected windows stop spec: %+v", winSpec)
	}
}

func TestScriptSupportsPurgeCache(t *testing.T) {
	dir := t.TempDir()

	v100Win := filepath.Join(dir, "uninstall-v100.ps1")
	if err := os.WriteFile(v100Win, []byte("param(\n [switch]$RemoveVenv,\n [switch]$Yes\n)\n"), 0o644); err != nil {
		t.Fatal(err)
	}
	if ScriptSupportsPurgeCache("windows", v100Win) {
		t.Fatalf("expected v1.0.0 uninstall.ps1 to report PurgeCache unsupported")
	}

	v101Win := filepath.Join(dir, "uninstall-v101.ps1")
	if err := os.WriteFile(v101Win, []byte("param(\n [switch]$RemoveVenv,\n [switch]$PurgeCache,\n [switch]$Yes\n)\n"), 0o644); err != nil {
		t.Fatal(err)
	}
	if !ScriptSupportsPurgeCache("windows", v101Win) {
		t.Fatalf("expected v1.0.1 uninstall.ps1 to report PurgeCache supported")
	}

	shWith := filepath.Join(dir, "uninstall.sh")
	if err := os.WriteFile(shWith, []byte("#!/usr/bin/env bash\n# --purge-cache\n"), 0o755); err != nil {
		t.Fatal(err)
	}
	if !ScriptSupportsPurgeCache("linux", shWith) {
		t.Fatalf("expected uninstall.sh with --purge-cache to be supported")
	}
}

func TestPurgeHuggingFaceCache(t *testing.T) {
	hfBase := t.TempDir()
	hubDir := filepath.Join(hfBase, "hub")

	stoodModel := filepath.Join(hubDir, "models--Systran--faster-whisper-small")
	otherModel := filepath.Join(hubDir, "models--someone--other-model")
	if err := os.MkdirAll(stoodModel, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(otherModel, 0o755); err != nil {
		t.Fatal(err)
	}

	blobDir := filepath.Join(hubDir, "blobs", "ab")
	if err := os.MkdirAll(blobDir, 0o755); err != nil {
		t.Fatal(err)
	}
	// Blob owned exclusively by Stood Dub
	exclusiveBlob := filepath.Join(blobDir, "1111")
	if err := os.WriteFile(exclusiveBlob, []byte("weights"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(exclusiveBlob+".refs", []byte("models--Qwen--Qwen3-4B-GGUF/snapshots/abc\n"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(exclusiveBlob+".lock", []byte(""), 0o644); err != nil {
		t.Fatal(err)
	}

	// Blob shared with a non-Stood model (must be preserved)
	sharedBlob := filepath.Join(blobDir, "2222")
	if err := os.WriteFile(sharedBlob, []byte("shared"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(sharedBlob+".refs", []byte("models--Qwen--Qwen3-4B-GGUF/snapshots/abc\nmodels--someone--other-model/snapshots/def\n"), 0o644); err != nil {
		t.Fatal(err)
	}

	if err := PurgeHuggingFaceCache(hfBase, nil); err != nil {
		t.Fatalf("PurgeHuggingFaceCache failed: %v", err)
	}

	if _, err := os.Stat(stoodModel); !os.IsNotExist(err) {
		t.Fatalf("expected Stood model dir to be removed")
	}
	if _, err := os.Stat(otherModel); err != nil {
		t.Fatalf("expected unrelated model dir to be preserved: %v", err)
	}
	if _, err := os.Stat(exclusiveBlob); !os.IsNotExist(err) {
		t.Fatalf("expected exclusive Stood blob to be removed")
	}
	if _, err := os.Stat(exclusiveBlob + ".refs"); !os.IsNotExist(err) {
		t.Fatalf("expected exclusive Stood .refs to be removed")
	}
	if _, err := os.Stat(sharedBlob); err != nil {
		t.Fatalf("expected shared blob to be preserved: %v", err)
	}
}
