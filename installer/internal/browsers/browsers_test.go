package browsers

import (
	"os"
	"path/filepath"
	"testing"
)

func TestScanExtensionInUserDataDir(t *testing.T) {
	tmp := t.TempDir()
	extID := "abcdefghijklmnopabcdefghijklmnop"

	// Default does NOT have the extension
	if err := os.MkdirAll(filepath.Join(tmp, "Default", "Extensions", "otherext"), 0o755); err != nil {
		t.Fatal(err)
	}
	// Profile 1 HAS the extension with a version folder
	if err := os.MkdirAll(filepath.Join(tmp, "Profile 1", "Extensions", extID, "1.0.0_0"), 0o755); err != nil {
		t.Fatal(err)
	}
	// Empty extension dir in Profile 2 should NOT count
	if err := os.MkdirAll(filepath.Join(tmp, "Profile 2", "Extensions", extID), 0o755); err != nil {
		t.Fatal(err)
	}

	found, profiles := ScanExtensionInUserDataDir(tmp, extID)
	if !found {
		t.Fatalf("expected extension to be found")
	}
	if len(profiles) != 1 || profiles[0] != "Profile 1" {
		t.Fatalf("expected [Profile 1], got %v", profiles)
	}

	foundNone, _ := ScanExtensionInUserDataDir(tmp, "nonexistentid")
	if foundNone {
		t.Fatalf("expected nonexistent extension not to be found")
	}
}
