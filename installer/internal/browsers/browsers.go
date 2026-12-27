package browsers

import (
	"os"
	"os/exec"
	"path/filepath"
	"strings"
)

// BrowserInfo describes a supported Chromium-based browser and whether the extension is present.
type BrowserInfo struct {
	ID                 string
	Name               string
	ExecutablePath     string
	UserDataDir        string
	Installed          bool
	ExtensionInstalled bool
	DetectedProfiles   []string
}

// ScanExtensionInUserDataDir performs a strictly read-only scan of Chromium profile directories
// (Default, Profile *) to check whether Extensions/<extensionID>/<version> exists.
func ScanExtensionInUserDataDir(userDataDir, extensionID string) (bool, []string) {
	extID := strings.TrimSpace(extensionID)
	if userDataDir == "" || extID == "" {
		return false, nil
	}

	entries, err := os.ReadDir(userDataDir)
	if err != nil {
		return false, nil
	}

	var profiles []string
	for _, entry := range entries {
		if !entry.IsDir() {
			continue
		}
		name := entry.Name()
		if name != "Default" && !strings.HasPrefix(name, "Profile ") {
			continue
		}
		extDir := filepath.Join(userDataDir, name, "Extensions", extID)
		if hasVersionSubdir(extDir) {
			profiles = append(profiles, name)
		}
	}

	return len(profiles) > 0, profiles
}

func hasVersionSubdir(extDir string) bool {
	entries, err := os.ReadDir(extDir)
	if err != nil {
		return false
	}
	for _, entry := range entries {
		if entry.IsDir() && strings.TrimSpace(entry.Name()) != "" {
			return true
		}
	}
	return false
}

// OpenURL opens url in the specified browser executable, falling back to the OS default handler.
func OpenURL(browser BrowserInfo, url string) error {
	target := strings.TrimSpace(url)
	if target == "" {
		return nil
	}
	if browser.ExecutablePath != "" {
		cmd := exec.Command(browser.ExecutablePath, target)
		if err := cmd.Start(); err == nil {
			go func() { _ = cmd.Wait() }()
			return nil
		}
	}
	return openURLDefault(target)
}

// OpenDirectory opens a local folder in the OS file manager.
func OpenDirectory(dir string) error {
	return openURLDefault(dir)
}

// AnyExtensionInstalled returns the number of installed browsers that already have the extension.
func CountWithExtension(list []BrowserInfo) int {
	n := 0
	for _, b := range list {
		if b.Installed && b.ExtensionInstalled {
			n++
		}
	}
	return n
}

// InstalledOnly filters the list to browsers detected on this machine.
func InstalledOnly(list []BrowserInfo) []BrowserInfo {
	var out []BrowserInfo
	for _, b := range list {
		if b.Installed {
			out = append(out, b)
		}
	}
	return out
}
