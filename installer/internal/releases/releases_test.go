package releases

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync/atomic"
	"testing"
	"time"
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

func TestDownloadAssetNotKilledByMetadataTimeout(t *testing.T) {
	payload := bytes.Repeat([]byte("stood-dub-slow-stream-"), 512)
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Length", strconv.Itoa(len(payload)))
		flusher, _ := w.(http.Flusher)
		chunk := len(payload) / 4
		for i := 0; i < len(payload); i += chunk {
			end := i + chunk
			if end > len(payload) {
				end = len(payload)
			}
			_, _ = w.Write(payload[i:end])
			if flusher != nil {
				flusher.Flush()
			}
			time.Sleep(35 * time.Millisecond)
		}
	}))
	defer srv.Close()

	client := NewClient("RealHemoglobin/stood", "1.0.1")
	// Deliberately tiny metadata timeout (50ms) while stream takes ~140ms.
	client.HTTPClient.Timeout = 50 * time.Millisecond
	client.DownloadRetryDelay = 10 * time.Millisecond

	dest := filepath.Join(t.TempDir(), "server.zip")
	err := client.DownloadAsset(context.Background(), Asset{
		Name:        "server.zip",
		DownloadURL: srv.URL + "/server.zip",
		Size:        int64(len(payload)),
	}, dest, nil)
	if err != nil {
		t.Fatalf("DownloadAsset should not be aborted by metadata HTTPClient.Timeout: %v", err)
	}

	got, err := os.ReadFile(dest)
	if err != nil {
		t.Fatal(err)
	}
	if !bytes.Equal(got, payload) {
		t.Fatalf("downloaded payload mismatch: got %d bytes, want %d bytes", len(got), len(payload))
	}
}

func TestDownloadAssetRetriesAndResumesWithRange(t *testing.T) {
	payload := bytes.Repeat([]byte("0123456789abcdef"), 1024) // 16 KiB
	var attempts atomic.Int32
	var sawRange atomic.Bool

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		n := attempts.Add(1)
		if n == 1 {
			// Simulate transient 503 on first attempt.
			http.Error(w, "service unavailable", http.StatusServiceUnavailable)
			return
		}
		if n == 2 {
			// Simulate mid-stream truncation after 4096 bytes.
			w.Header().Set("Content-Length", strconv.Itoa(len(payload)))
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(payload[:4096])
			if f, ok := w.(http.Flusher); ok {
				f.Flush()
			}
			// Hijack and abruptly close connection to trigger unexpected EOF.
			if hj, ok := w.(http.Hijacker); ok {
				if conn, _, err := hj.Hijack(); err == nil {
					_ = conn.Close()
				}
			}
			return
		}
		// Third attempt: must resume with Range header.
		rng := r.Header.Get("Range")
		if strings.HasPrefix(rng, "bytes=") {
			sawRange.Store(true)
			startStr := strings.TrimSuffix(strings.TrimPrefix(rng, "bytes="), "-")
			start, err := strconv.Atoi(startStr)
			if err != nil || start < 0 || start >= len(payload) {
				http.Error(w, "bad range", http.StatusRequestedRangeNotSatisfiable)
				return
			}
			rest := payload[start:]
			w.Header().Set("Content-Range", fmt.Sprintf("bytes %d-%d/%d", start, len(payload)-1, len(payload)))
			w.Header().Set("Content-Length", strconv.Itoa(len(rest)))
			w.WriteHeader(http.StatusPartialContent)
			_, _ = w.Write(rest)
			return
		}
		w.Header().Set("Content-Length", strconv.Itoa(len(payload)))
		_, _ = w.Write(payload)
	}))
	defer srv.Close()

	client := NewClient("RealHemoglobin/stood", "1.0.1")
	client.DownloadRetryDelay = 10 * time.Millisecond
	client.MaxDownloadAttempts = 5

	dest := filepath.Join(t.TempDir(), "server.zip")
	err := client.DownloadAsset(context.Background(), Asset{
		Name:        "server.zip",
		DownloadURL: srv.URL + "/server.zip",
		Size:        int64(len(payload)),
	}, dest, nil)
	if err != nil {
		t.Fatalf("DownloadAsset failed despite retries: %v", err)
	}
	if !sawRange.Load() {
		t.Fatalf("expected resume request with Range header after mid-stream drop")
	}
	got, err := os.ReadFile(dest)
	if err != nil {
		t.Fatal(err)
	}
	if !bytes.Equal(got, payload) {
		t.Fatalf("resumed payload mismatch: got %d bytes, want %d bytes", len(got), len(payload))
	}
}
