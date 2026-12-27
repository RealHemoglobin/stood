package releases

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"time"
)

// Asset represents a downloadable or local release artifact.
type Asset struct {
	Name        string
	DownloadURL string
	LocalPath   string
	Size        int64
}

// Release represents a Stood Dub release (from GitHub Releases or a local directory).
type Release struct {
	TagName string
	Version string
	Assets  map[string]Asset
	IsLocal bool
}

// ProgressFunc reports download/copy progress (downloaded bytes, total bytes or -1 if unknown).
type ProgressFunc func(downloaded, total int64)

// Client fetches release metadata and assets from GitHub Releases.
type Client struct {
	BaseURL    string
	Repo       string
	UserAgent  string
	HTTPClient *http.Client
}

// NewClient creates a GitHub Releases API client.
func NewClient(repo, appVersion string) *Client {
	return &Client{
		BaseURL:   "https://api.github.com",
		Repo:      strings.TrimSpace(repo),
		UserAgent: fmt.Sprintf("stood-dub-installer/%s", strings.TrimSpace(appVersion)),
		HTTPClient: &http.Client{
			Timeout: 30 * time.Second,
		},
	}
}

type githubReleaseJSON struct {
	TagName string `json:"tag_name"`
	Assets  []struct {
		Name               string `json:"name"`
		BrowserDownloadURL string `json:"browser_download_url"`
		Size               int64  `json:"size"`
	} `json:"assets"`
}

// FetchLatest queries GET /repos/<repo>/releases/latest.
func (c *Client) FetchLatest(ctx context.Context) (*Release, error) {
	if c.Repo == "" {
		return nil, fmt.Errorf("repository is not configured")
	}
	base := strings.TrimRight(c.BaseURL, "/")
	url := fmt.Sprintf("%s/repos/%s/releases/latest", base, c.Repo)

	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Accept", "application/vnd.github+json")
	if c.UserAgent != "" {
		req.Header.Set("User-Agent", c.UserAgent)
	}

	httpClient := c.HTTPClient
	if httpClient == nil {
		httpClient = http.DefaultClient
	}
	resp, err := httpClient.Do(req)
	if err != nil {
		return nil, fmt.Errorf("network error contacting GitHub Releases: %w", err)
	}
	defer resp.Body.Close()

	switch resp.StatusCode {
	case http.StatusOK:
	case http.StatusNotFound:
		return nil, fmt.Errorf("no published release found for %s (HTTP 404)", c.Repo)
	case http.StatusForbidden, http.StatusTooManyRequests:
		return nil, fmt.Errorf("GitHub API rate limit exceeded (HTTP %d)", resp.StatusCode)
	default:
		return nil, fmt.Errorf("GitHub Releases returned HTTP %d", resp.StatusCode)
	}

	var payload githubReleaseJSON
	if err := json.NewDecoder(resp.Body).Decode(&payload); err != nil {
		return nil, fmt.Errorf("invalid GitHub Releases JSON: %w", err)
	}
	ver, err := NormalizeVersion(payload.TagName)
	if err != nil {
		return nil, fmt.Errorf("invalid release tag %q: %w", payload.TagName, err)
	}

	assets := make(map[string]Asset, len(payload.Assets))
	for _, a := range payload.Assets {
		assets[a.Name] = Asset{
			Name:        a.Name,
			DownloadURL: a.BrowserDownloadURL,
			Size:        a.Size,
		}
	}

	return &Release{
		TagName: payload.TagName,
		Version: ver,
		Assets:  assets,
		IsLocal: false,
	}, nil
}

var (
	serverAssetPattern    = regexp.MustCompile(`^stood-dub-server-v([0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z.]+)?)-(linux\.tar\.gz|windows\.zip)$`)
	extensionAssetPattern = regexp.MustCompile(`^stood-dub-extension-v([0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z.]+)?)\.zip$`)
)

// LoadLocalRelease scans a local directory (such as dist-release/) for Stood Dub artifacts.
func LoadLocalRelease(dir string) (*Release, error) {
	entries, err := os.ReadDir(dir)
	if err != nil {
		return nil, fmt.Errorf("cannot read local release dir %q: %w", dir, err)
	}

	assets := make(map[string]Asset)
	var detectedVersion string

	for _, entry := range entries {
		if entry.IsDir() {
			continue
		}
		name := entry.Name()
		fullPath := filepath.Join(dir, name)
		info, err := entry.Info()
		if err != nil {
			continue
		}
		assets[name] = Asset{
			Name:      name,
			LocalPath: fullPath,
			Size:      info.Size(),
		}

		if detectedVersion == "" {
			if m := serverAssetPattern.FindStringSubmatch(name); len(m) > 1 {
				detectedVersion = m[1]
			} else if m := extensionAssetPattern.FindStringSubmatch(name); len(m) > 1 {
				detectedVersion = m[1]
			}
		}
	}

	if detectedVersion == "" {
		return nil, fmt.Errorf("no stood-dub release artifacts found in %q", dir)
	}

	norm, err := NormalizeVersion(detectedVersion)
	if err != nil {
		return nil, err
	}

	return &Release{
		TagName: "v" + norm,
		Version: norm,
		Assets:  assets,
		IsLocal: true,
	}, nil
}

// ServerAsset returns the expected server archive asset for targetOS ("linux" or "windows").
func (r *Release) ServerAsset(targetOS string) (Asset, error) {
	var name string
	switch targetOS {
	case "linux":
		name = fmt.Sprintf("stood-dub-server-v%s-linux.tar.gz", r.Version)
	case "windows":
		name = fmt.Sprintf("stood-dub-server-v%s-windows.zip", r.Version)
	default:
		return Asset{}, fmt.Errorf("unsupported OS %q", targetOS)
	}
	a, ok := r.Assets[name]
	if !ok {
		return Asset{}, fmt.Errorf("release %s does not contain asset %q", r.TagName, name)
	}
	return a, nil
}

// ExtensionAsset returns the extension zip asset.
func (r *Release) ExtensionAsset() (Asset, error) {
	name := fmt.Sprintf("stood-dub-extension-v%s.zip", r.Version)
	a, ok := r.Assets[name]
	if !ok {
		return Asset{}, fmt.Errorf("release %s does not contain asset %q", r.TagName, name)
	}
	return a, nil
}

// ChecksumsAsset returns the SHA256SUMS.txt asset.
func (r *Release) ChecksumsAsset() (Asset, error) {
	a, ok := r.Assets["SHA256SUMS.txt"]
	if !ok {
		return Asset{}, fmt.Errorf("release %s does not contain SHA256SUMS.txt", r.TagName)
	}
	return a, nil
}

// FetchChecksums downloads or reads SHA256SUMS.txt and parses it.
func (c *Client) FetchChecksums(ctx context.Context, rel *Release) (map[string]string, error) {
	asset, err := rel.ChecksumsAsset()
	if err != nil {
		return nil, err
	}
	var data []byte
	if asset.LocalPath != "" {
		data, err = os.ReadFile(asset.LocalPath)
		if err != nil {
			return nil, err
		}
	} else {
		req, err := http.NewRequestWithContext(ctx, http.MethodGet, asset.DownloadURL, nil)
		if err != nil {
			return nil, err
		}
		if c.UserAgent != "" {
			req.Header.Set("User-Agent", c.UserAgent)
		}
		httpClient := c.HTTPClient
		if httpClient == nil {
			httpClient = http.DefaultClient
		}
		resp, err := httpClient.Do(req)
		if err != nil {
			return nil, err
		}
		defer resp.Body.Close()
		if resp.StatusCode != http.StatusOK {
			return nil, fmt.Errorf("failed to download SHA256SUMS.txt (HTTP %d)", resp.StatusCode)
		}
		data, err = io.ReadAll(resp.Body)
		if err != nil {
			return nil, err
		}
	}
	return ParseSHA256Sums(string(data))
}

// DownloadAsset downloads (or copies if local) an asset to destPath, reporting progress.
func (c *Client) DownloadAsset(ctx context.Context, asset Asset, destPath string, progress ProgressFunc) error {
	if err := os.MkdirAll(filepath.Dir(destPath), 0o755); err != nil {
		return err
	}

	var reader io.ReadCloser
	total := asset.Size

	if asset.LocalPath != "" {
		f, err := os.Open(asset.LocalPath)
		if err != nil {
			return err
		}
		reader = f
		if st, err := f.Stat(); err == nil {
			total = st.Size()
		}
	} else {
		req, err := http.NewRequestWithContext(ctx, http.MethodGet, asset.DownloadURL, nil)
		if err != nil {
			return err
		}
		if c.UserAgent != "" {
			req.Header.Set("User-Agent", c.UserAgent)
		}
		httpClient := c.HTTPClient
		if httpClient == nil {
			httpClient = http.DefaultClient
		}
		resp, err := httpClient.Do(req)
		if err != nil {
			return err
		}
		if resp.StatusCode != http.StatusOK {
			_ = resp.Body.Close()
			return fmt.Errorf("failed to download %s (HTTP %d)", asset.Name, resp.StatusCode)
		}
		reader = resp.Body
		if resp.ContentLength > 0 {
			total = resp.ContentLength
		}
	}
	defer reader.Close()

	out, err := os.Create(destPath)
	if err != nil {
		return err
	}
	defer func() {
		if out != nil {
			_ = out.Close()
		}
	}()

	pr := &progressReader{
		r:        reader,
		total:    total,
		ctx:      ctx,
		callback: progress,
	}
	if _, err := io.Copy(out, pr); err != nil {
		_ = out.Close()
		out = nil
		_ = os.Remove(destPath)
		return err
	}
	if err := out.Close(); err != nil {
		out = nil
		_ = os.Remove(destPath)
		return err
	}
	out = nil
	return nil
}

type progressReader struct {
	r        io.Reader
	done     int64
	total    int64
	ctx      context.Context
	callback ProgressFunc
}

func (p *progressReader) Read(buf []byte) (int, error) {
	if err := p.ctx.Err(); err != nil {
		return 0, err
	}
	n, err := p.r.Read(buf)
	if n > 0 {
		p.done += int64(n)
		if p.callback != nil {
			p.callback(p.done, p.total)
		}
	}
	return n, err
}
