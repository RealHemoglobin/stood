package installer

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"time"

	"github.com/RealHemoglobin/stood/installer/internal/releases"
)

// ServerState describes the current state of the local server relative to a release.
type ServerState string

const (
	StateNotInstalled    ServerState = "not_installed"
	StateInstalled       ServerState = "installed"
	StateUpdateAvailable ServerState = "update_available"
)

// VersionMetadata is persisted at version.json next to the server directory.
type VersionMetadata struct {
	Version      string `json:"version"`
	InstalledAt  string `json:"installed_at"`
	WhisperModel string `json:"whisper_model"`
	AutoStart    bool   `json:"auto_start"`
	InstallDir   string `json:"install_dir"`
}

// DefaultBaseDir returns the OS-standard base directory for Stood Dub user data.
func DefaultBaseDir() string {
	if runtime.GOOS == "windows" {
		if local := os.Getenv("LOCALAPPDATA"); local != "" {
			return filepath.Join(local, "StoodDub")
		}
		home, _ := os.UserHomeDir()
		return filepath.Join(home, "AppData", "Local", "StoodDub")
	}
	if xdg := os.Getenv("XDG_DATA_HOME"); xdg != "" {
		return filepath.Join(xdg, "stood-dub")
	}
	home, _ := os.UserHomeDir()
	return filepath.Join(home, ".local", "share", "stood-dub")
}

// ResolveInstallDir returns override if set, otherwise <baseDir>/server.
func ResolveInstallDir(override string) string {
	if strings.TrimSpace(override) != "" {
		return filepath.Clean(strings.TrimSpace(override))
	}
	return filepath.Join(DefaultBaseDir(), "server")
}

// MetadataPath returns the path to version.json for a given server install directory.
func MetadataPath(installDir string) string {
	return filepath.Join(filepath.Dir(filepath.Clean(installDir)), "version.json")
}

// ReadMetadata loads version.json if it exists. Returns (nil, nil) if not found.
func ReadMetadata(installDir string) (*VersionMetadata, error) {
	p := MetadataPath(installDir)
	data, err := os.ReadFile(p)
	if err != nil {
		if os.IsNotExist(err) {
			return nil, nil
		}
		return nil, err
	}
	var meta VersionMetadata
	if err := json.Unmarshal(data, &meta); err != nil {
		return nil, fmt.Errorf("invalid version metadata in %s: %w", p, err)
	}
	return &meta, nil
}

// WriteMetadata persists version.json atomically.
func WriteMetadata(installDir string, meta VersionMetadata) error {
	p := MetadataPath(installDir)
	if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
		return err
	}
	if meta.InstalledAt == "" {
		meta.InstalledAt = time.Now().UTC().Format(time.RFC3339)
	}
	if meta.InstallDir == "" {
		meta.InstallDir = filepath.Clean(installDir)
	}
	data, err := json.MarshalIndent(meta, "", "  ")
	if err != nil {
		return err
	}
	tmp := p + ".tmp"
	if err := os.WriteFile(tmp, append(data, '\n'), 0o644); err != nil {
		return err
	}
	return os.Rename(tmp, p)
}

// EvaluateState determines whether the local server is missing, up to date, or outdated.
func EvaluateState(meta *VersionMetadata, latestVersion string) ServerState {
	if meta == nil || strings.TrimSpace(meta.Version) == "" {
		return StateNotInstalled
	}
	if strings.TrimSpace(latestVersion) == "" {
		return StateInstalled
	}
	newer, err := releases.IsNewer(meta.Version, latestVersion)
	if err != nil || !newer {
		return StateInstalled
	}
	return StateUpdateAvailable
}

// ExtensionExtractDir returns the clean target folder for a beta extension zip.
func ExtensionExtractDir(installDir, version string) string {
	cleanVer := strings.TrimPrefix(strings.TrimSpace(version), "v")
	if cleanVer == "" {
		cleanVer = "latest"
	}
	return filepath.Join(filepath.Dir(filepath.Clean(installDir)), "extension-v"+cleanVer)
}
