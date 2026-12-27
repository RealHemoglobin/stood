package releases

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
)

func TestCompareVersion(t *testing.T) {
	cases := []struct {
		a, b string
		want int
	}{
		{"1.0.0", "1.0.0", 0},
		{"v1.0.0", "1.0.0", 0},
		{"0.9.0", "1.0.0", -1},
		{"1.0.1", "1.0.0", 1},
		{"1.0.0-beta.1", "1.0.0", -1},
		{"1.0.0", "1.0.0-rc.1", 1},
	}
	for _, tc := range cases {
		got, err := CompareVersion(tc.a, tc.b)
		if err != nil {
			t.Fatalf("CompareVersion(%q, %q) unexpected err: %v", tc.a, tc.b, err)
		}
		if got != tc.want {
			t.Fatalf("CompareVersion(%q, %q) = %d, want %d", tc.a, tc.b, got, tc.want)
		}
	}
	if _, err := ParseVersion("not-a-version"); err == nil {
		t.Fatalf("expected error for invalid version")
	}
}

func TestParseAndVerifySHA256(t *testing.T) {
	tmp := t.TempDir()
	content := []byte("stood-dub-test-payload")
	file := filepath.Join(tmp, "sample.bin")
	if err := os.WriteFile(file, content, 0o644); err != nil {
		t.Fatal(err)
	}
	sum := sha256.Sum256(content)
	goodHex := hex.EncodeToString(sum[:])

	sumsText := goodHex + "  sample.bin\n"
	parsed, err := ParseSHA256Sums(sumsText)
	if err != nil {
		t.Fatalf("ParseSHA256Sums failed: %v", err)
	}
	if parsed["sample.bin"] != goodHex {
		t.Fatalf("unexpected hash: %q", parsed["sample.bin"])
	}

	if err := VerifySHA256(file, goodHex); err != nil {
		t.Fatalf("VerifySHA256 should succeed: %v", err)
	}
	badHex := "0000000000000000000000000000000000000000000000000000000000000000"
	if err := VerifySHA256(file, badHex); err == nil {
		t.Fatalf("VerifySHA256 should fail on mismatch")
	}
}

func TestFetchLatestMock(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/repos/RealHemoglobin/stood/releases/latest" {
			http.NotFound(w, r)
			return
		}
		_ = json.NewEncoder(w).Encode(map[string]any{
			"tag_name": "v1.2.3",
			"assets": []map[string]any{
				{
					"name":                 "stood-dub-server-v1.2.3-linux.tar.gz",
					"browser_download_url": "https://example.invalid/server.tar.gz",
					"size":                 123,
				},
			},
		})
	}))
	defer srv.Close()

	client := NewClient("RealHemoglobin/stood", "1.0.0")
	client.BaseURL = srv.URL

	rel, err := client.FetchLatest(context.Background())
	if err != nil {
		t.Fatalf("FetchLatest failed: %v", err)
	}
	if rel.Version != "1.2.3" {
		t.Fatalf("expected version 1.2.3, got %q", rel.Version)
	}
	if _, err := rel.ServerAsset("linux"); err != nil {
		t.Fatalf("expected linux server asset: %v", err)
	}
}

func TestLoadLocalRelease(t *testing.T) {
	tmp := t.TempDir()
	files := []string{
		"stood-dub-server-v1.0.0-linux.tar.gz",
		"stood-dub-extension-v1.0.0.zip",
		"SHA256SUMS.txt",
	}
	for _, f := range files {
		if err := os.WriteFile(filepath.Join(tmp, f), []byte("data"), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	rel, err := LoadLocalRelease(tmp)
	if err != nil {
		t.Fatalf("LoadLocalRelease failed: %v", err)
	}
	if !rel.IsLocal || rel.Version != "1.0.0" {
		t.Fatalf("unexpected release: %+v", rel)
	}
	if _, err := rel.ExtensionAsset(); err != nil {
		t.Fatalf("expected extension asset: %v", err)
	}
	if _, err := rel.ChecksumsAsset(); err != nil {
		t.Fatalf("expected checksums asset: %v", err)
	}
}
