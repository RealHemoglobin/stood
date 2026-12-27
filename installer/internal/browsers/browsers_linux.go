//go:build linux

package browsers

import (
	"os"
	"os/exec"
	"path/filepath"
)

type linuxBrowserSpec struct {
	id           string
	name         string
	binaries     []string
	userDataDirs []string
}

// Detect detects Chromium-based browsers installed on Linux and checks for extensionID read-only.
func Detect(extensionID string) []BrowserInfo {
	home, _ := os.UserHomeDir()
	xdgConfig := os.Getenv("XDG_CONFIG_HOME")
	if xdgConfig == "" && home != "" {
		xdgConfig = filepath.Join(home, ".config")
	}

	specs := []linuxBrowserSpec{
		{
			id:       "chrome",
			name:     "Google Chrome",
			binaries: []string{"google-chrome", "google-chrome-stable"},
			userDataDirs: []string{
				filepath.Join(xdgConfig, "google-chrome"),
			},
		},
		{
			id:       "brave",
			name:     "Brave",
			binaries: []string{"brave-browser", "brave"},
			userDataDirs: []string{
				filepath.Join(xdgConfig, "BraveSoftware", "Brave-Browser"),
			},
		},
		{
			id:       "edge",
			name:     "Microsoft Edge",
			binaries: []string{"microsoft-edge", "microsoft-edge-stable"},
			userDataDirs: []string{
				filepath.Join(xdgConfig, "microsoft-edge"),
			},
		},
		{
			id:       "chromium",
			name:     "Chromium",
			binaries: []string{"chromium", "chromium-browser"},
			userDataDirs: []string{
				filepath.Join(xdgConfig, "chromium"),
				filepath.Join(home, "snap", "chromium", "common", "chromium"),
			},
		},
	}

	results := make([]BrowserInfo, 0, len(specs))
	for _, spec := range specs {
		info := BrowserInfo{
			ID:   spec.id,
			Name: spec.name,
		}
		for _, bin := range spec.binaries {
			if p, err := exec.LookPath(bin); err == nil {
				info.ExecutablePath = p
				info.Installed = true
				break
			}
		}
		for _, dir := range spec.userDataDirs {
			if st, err := os.Stat(dir); err == nil && st.IsDir() {
				if info.UserDataDir == "" {
					info.UserDataDir = dir
				}
				found, profiles := ScanExtensionInUserDataDir(dir, extensionID)
				if found {
					info.ExtensionInstalled = true
					info.DetectedProfiles = append(info.DetectedProfiles, profiles...)
					info.UserDataDir = dir
				}
			}
		}
		if info.ExecutablePath == "" && info.UserDataDir != "" {
			// User data exists (e.g. flatpak or non-PATH install), treat as installed for status.
			info.Installed = true
		}
		results = append(results, info)
	}
	return results
}

func openURLDefault(target string) error {
	cmd := exec.Command("xdg-open", target)
	if err := cmd.Start(); err != nil {
		return err
	}
	go func() { _ = cmd.Wait() }()
	return nil
}
