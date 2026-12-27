package config

import (
	"flag"
	"fmt"
	"os"
	"regexp"
	"strings"
)

// Variables overridable at link time via -ldflags.
var (
	AppVersion            = "1.0.0"
	DefaultRepo           = "RealHemoglobin/stood"
	DefaultCWSExtensionID = "hagifkhmcbjidpbpakoakenodaedcpkb"
	DefaultCWSURL         = ""
)

var extensionIDPattern = regexp.MustCompile(`^[a-p]{32}$`)

// Config holds the resolved runtime configuration for the installer.
type Config struct {
	AppVersion      string
	Repo            string
	CWSExtensionID  string
	CWSURL          string
	LocalReleaseDir string
	InstallDir      string
	Lang            string
	Debug           bool
}

// IsValidExtensionID returns true when id matches the 32-char Chromium extension ID format (a-p).
func IsValidExtensionID(id string) bool {
	return extensionIDPattern.MatchString(strings.TrimSpace(id))
}

// DeriveCWSURL returns the Chrome Web Store URL for a valid extension ID.
func DeriveCWSURL(id string) string {
	trimmed := strings.TrimSpace(id)
	if !IsValidExtensionID(trimmed) {
		return ""
	}
	return fmt.Sprintf("https://chromewebstore.google.com/detail/%s", trimmed)
}

// Load resolves configuration from defaults (-ldflags), environment variables, and CLI flags.
func Load(args []string, getenv func(string) string) (Config, error) {
	if getenv == nil {
		getenv = os.Getenv
	}

	cfg := Config{
		AppVersion:     AppVersion,
		Repo:           strings.TrimSpace(DefaultRepo),
		CWSExtensionID: strings.TrimSpace(DefaultCWSExtensionID),
		CWSURL:         strings.TrimSpace(DefaultCWSURL),
	}

	if v := strings.TrimSpace(getenv("STOOD_DUB_REPO")); v != "" {
		cfg.Repo = v
	}
	if v := strings.TrimSpace(getenv("STOOD_DUB_CWS_EXTENSION_ID")); v != "" {
		cfg.CWSExtensionID = v
	}
	if v := strings.TrimSpace(getenv("STOOD_DUB_CWS_URL")); v != "" {
		cfg.CWSURL = v
	}

	fs := flag.NewFlagSet("stood-dub-installer", flag.ContinueOnError)
	localDir := fs.String("local-release-dir", "", "Use local release artifacts directory instead of GitHub Releases")
	installDir := fs.String("install-dir", "", "Override local server installation directory")
	lang := fs.String("lang", "", "Override UI language (es or en)")
	repoFlag := fs.String("repo", "", "Override GitHub repository (owner/repo)")
	cwsIDFlag := fs.String("cws-extension-id", "", "Override Chrome Web Store extension ID")
	cwsURLFlag := fs.String("cws-url", "", "Override Chrome Web Store listing URL")
	debugFlag := fs.Bool("debug", false, "Show debug logs panel in the installer UI")

	if err := fs.Parse(args); err != nil {
		return Config{}, err
	}

	if v := strings.TrimSpace(*localDir); v != "" {
		cfg.LocalReleaseDir = v
	}
	if v := strings.TrimSpace(*installDir); v != "" {
		cfg.InstallDir = v
	}
	if v := strings.TrimSpace(*lang); v != "" {
		cfg.Lang = v
	}
	if v := strings.TrimSpace(*repoFlag); v != "" {
		cfg.Repo = v
	}
	if v := strings.TrimSpace(*cwsIDFlag); v != "" {
		cfg.CWSExtensionID = v
	}
	if v := strings.TrimSpace(*cwsURLFlag); v != "" {
		cfg.CWSURL = v
	}
	cfg.Debug = *debugFlag

	if cfg.CWSURL == "" && IsValidExtensionID(cfg.CWSExtensionID) {
		cfg.CWSURL = DeriveCWSURL(cfg.CWSExtensionID)
	}

	return cfg, nil
}
