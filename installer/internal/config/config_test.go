package config

import "testing"

func TestIsValidExtensionID(t *testing.T) {
	valid := "abcdefghijklmnopabcdefghijklmnop"
	if !IsValidExtensionID(valid) {
		t.Fatalf("expected %q to be valid", valid)
	}
	for _, invalid := range []string{"", "abc", "abcdefghijklmnopabcdefghijklmnoq", "ABCDEFGHIJKLMNOPABCDEFGHIJKLMNOP"} {
		if IsValidExtensionID(invalid) {
			t.Fatalf("expected %q to be invalid", invalid)
		}
	}
}

func TestLoadPrecedenceAndDeriveURL(t *testing.T) {
	validID := "abcdefghijklmnopabcdefghijklmnop"
	env := map[string]string{
		"STOOD_DUB_REPO":             "org/from-env",
		"STOOD_DUB_CWS_EXTENSION_ID": validID,
	}
	getenv := func(k string) string { return env[k] }

	cfg, err := Load([]string{"--repo", "org/from-flag", "--local-release-dir", "/tmp/rel", "--lang", "es", "--debug"}, getenv)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if !cfg.Debug {
		t.Fatalf("expected Debug to be true when --debug is passed")
	}
	if cfg.Repo != "org/from-flag" {
		t.Fatalf("expected flag repo precedence, got %q", cfg.Repo)
	}
	if cfg.LocalReleaseDir != "/tmp/rel" {
		t.Fatalf("unexpected local dir: %q", cfg.LocalReleaseDir)
	}
	if cfg.Lang != "es" {
		t.Fatalf("unexpected lang: %q", cfg.Lang)
	}
	wantURL := "https://chromewebstore.google.com/detail/" + validID
	if cfg.CWSURL != wantURL {
		t.Fatalf("expected derived CWS URL %q, got %q", wantURL, cfg.CWSURL)
	}
}
