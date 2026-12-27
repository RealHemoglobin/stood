//go:build windows

package browsers

import (
	"os"
	"os/exec"
	"path/filepath"
)

type windowsBrowserSpec struct {
	id           string
	name         string
	exePaths     []string
	lookNames    []string
	userDataPath string
}

// Detect detects Chromium-based browsers installed on Windows and checks for extensionID read-only.
func Detect(extensionID string) []BrowserInfo {
	pf := os.Getenv("ProgramFiles")
	pf86 := os.Getenv("ProgramFiles(x86)")
	localApp := os.Getenv("LOCALAPPDATA")

	specs := []windowsBrowserSpec{
		{
			id:   "chrome",
			name: "Google Chrome",
			exePaths: []string{
				filepath.Join(pf, "Google", "Chrome", "Application", "chrome.exe"),
				filepath.Join(pf86, "Google", "Chrome", "Application", "chrome.exe"),
				filepath.Join(localApp, "Google", "Chrome", "Application", "chrome.exe"),
			},
			lookNames:    []string{"chrome.exe"},
			userDataPath: filepath.Join(localApp, "Google", "Chrome", "User Data"),
		},
		{
			id:   "brave",
			name: "Brave",
			exePaths: []string{
				filepath.Join(pf, "BraveSoftware", "Brave-Browser", "Application", "brave.exe"),
				filepath.Join(pf86, "BraveSoftware", "Brave-Browser", "Application", "brave.exe"),
				filepath.Join(localApp, "BraveSoftware", "Brave-Browser", "Application", "brave.exe"),
			},
			lookNames:    []string{"brave.exe"},
			userDataPath: filepath.Join(localApp, "BraveSoftware", "Brave-Browser", "User Data"),
		},
		{
			id:   "edge",
			name: "Microsoft Edge",
			exePaths: []string{
				filepath.Join(pf86, "Microsoft", "Edge", "Application", "msedge.exe"),
				filepath.Join(pf, "Microsoft", "Edge", "Application", "msedge.exe"),
				filepath.Join(localApp, "Microsoft", "Edge", "Application", "msedge.exe"),
			},
			lookNames:    []string{"msedge.exe"},
			userDataPath: filepath.Join(localApp, "Microsoft", "Edge", "User Data"),
		},
	}

	results := make([]BrowserInfo, 0, len(specs))
	for _, spec := range specs {
		info := BrowserInfo{
			ID:   spec.id,
			Name: spec.name,
		}
		for _, p := range spec.exePaths {
			if p == "" {
				continue
			}
			if st, err := os.Stat(p); err == nil && !st.IsDir() {
				info.ExecutablePath = p
				info.Installed = true
				break
			}
		}
		if !info.Installed {
			for _, name := range spec.lookNames {
				if p, err := exec.LookPath(name); err == nil {
					info.ExecutablePath = p
					info.Installed = true
					break
				}
			}
		}
		if spec.userDataPath != "" {
			if st, err := os.Stat(spec.userDataPath); err == nil && st.IsDir() {
				info.UserDataDir = spec.userDataPath
				found, profiles := ScanExtensionInUserDataDir(spec.userDataPath, extensionID)
				if found {
					info.ExtensionInstalled = true
					info.DetectedProfiles = profiles
				}
			}
		}
		results = append(results, info)
	}
	return results
}

func openURLDefault(target string) error {
	cmd := exec.Command("rundll32", "url.dll,FileProtocolHandler", target)
	if err := cmd.Start(); err != nil {
		return err
	}
	go func() { _ = cmd.Wait() }()
	return nil
}
