package runner

import (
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
	if slices.Contains(spec.Args, "-NoService") {
		t.Fatalf("did not expect -NoService when AutoStart is true: %v", spec.Args)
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
