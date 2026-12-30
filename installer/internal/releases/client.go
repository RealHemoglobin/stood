package releases

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync/atomic"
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

const (
	defaultMaxDownloadAttempts = 5
	defaultDownloadRetryDelay  = 2 * time.Second
	defaultDownloadStallTime   = 45 * time.Second
)

// Client fetches release metadata and assets from GitHub Releases.
type Client struct {
	BaseURL              string
	Repo                 string
	UserAgent            string
	HTTPClient           *http.Client
	MaxDownloadAttempts  int
	DownloadRetryDelay   time.Duration
	DownloadStallTimeout time.Duration
}

// NewClient creates a GitHub Releases API client.
func NewClient(repo, appVersion string) *Client {
	transport := &http.Transport{
		Proxy: http.ProxyFromEnvironment,
		DialContext: (&net.Dialer{
			Timeout:   30 * time.Second,
			KeepAlive: 30 * time.Second,
		}).DialContext,
		ForceAttemptHTTP2:     true,
		MaxIdleConns:          10,
		IdleConnTimeout:       90 * time.Second,
		TLSHandshakeTimeout:   15 * time.Second,
		ResponseHeaderTimeout: 30 * time.Second,
		ExpectContinueTimeout: 1 * time.Second,
	}
	return &Client{
		BaseURL:   "https://api.github.com",
		Repo:      strings.TrimSpace(repo),
		UserAgent: fmt.Sprintf("stood-dub-installer/%s", strings.TrimSpace(appVersion)),
		HTTPClient: &http.Client{
			Timeout:   30 * time.Second,
			Transport: transport,
		},
		MaxDownloadAttempts:  defaultMaxDownloadAttempts,
		DownloadRetryDelay:   defaultDownloadRetryDelay,
		DownloadStallTimeout: defaultDownloadStallTime,
	}
}

func (c *Client) downloadHTTPClient() *http.Client {
	base := c.HTTPClient
	if base == nil {
		base = http.DefaultClient
	}
	// Clone the client with Timeout=0 so large release archives (100+ MB) are never
	// killed by the short metadata HTTPClient.Timeout. Connection/header timeouts come
	// from Transport and per-read inactivity is guarded by DownloadStallTimeout.
	cloned := *base
	cloned.Timeout = 0
	return &cloned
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
// For remote assets it avoids any total wall-clock timeout, detects stalled streams,
// and retries automatically with HTTP Range resume when supported by the server.
func (c *Client) DownloadAsset(ctx context.Context, asset Asset, destPath string, progress ProgressFunc) error {
	if err := os.MkdirAll(filepath.Dir(destPath), 0o755); err != nil {
		return err
	}

	if asset.LocalPath != "" {
		return copyLocalAsset(ctx, asset, destPath, progress)
	}

	maxAttempts := c.MaxDownloadAttempts
	if maxAttempts <= 0 {
		maxAttempts = defaultMaxDownloadAttempts
	}
	retryDelay := c.DownloadRetryDelay
	if retryDelay <= 0 {
		retryDelay = defaultDownloadRetryDelay
	}
	stallTimeout := c.DownloadStallTimeout
	if stallTimeout <= 0 {
		stallTimeout = defaultDownloadStallTime
	}

	partPath := destPath + ".part"
	_ = os.Remove(partPath)
	defer func() {
		// Clean up partial file if it still exists on error/cancellation.
		_ = os.Remove(partPath)
	}()

	httpClient := c.downloadHTTPClient()
	var lastErr error

	for attempt := 1; attempt <= maxAttempts; attempt++ {
		if err := ctx.Err(); err != nil {
			return err
		}

		retryable, err := c.downloadAttempt(ctx, httpClient, asset, partPath, stallTimeout, progress)
		if err == nil {
			_ = os.Remove(destPath)
			if renameErr := os.Rename(partPath, destPath); renameErr != nil {
				return renameErr
			}
			return nil
		}
		lastErr = err

		if !retryable || ctx.Err() != nil || attempt == maxAttempts {
			break
		}

		backoff := time.Duration(attempt) * retryDelay
		timer := time.NewTimer(backoff)
		select {
		case <-ctx.Done():
			timer.Stop()
			return ctx.Err()
		case <-timer.C:
		}
	}

	return lastErr
}

func copyLocalAsset(ctx context.Context, asset Asset, destPath string, progress ProgressFunc) error {
	f, err := os.Open(asset.LocalPath)
	if err != nil {
		return err
	}
	defer f.Close()

	total := asset.Size
	if st, err := f.Stat(); err == nil {
		total = st.Size()
	}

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
		r:        f,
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

func (c *Client) downloadAttempt(
	ctx context.Context,
	httpClient *http.Client,
	asset Asset,
	partPath string,
	stallTimeout time.Duration,
	progress ProgressFunc,
) (retryable bool, err error) {
	var offset int64
	if st, statErr := os.Stat(partPath); statErr == nil && st.Size() > 0 {
		offset = st.Size()
	}

	attemptCtx, cancelAttempt := context.WithCancel(ctx)
	defer cancelAttempt()

	req, err := http.NewRequestWithContext(attemptCtx, http.MethodGet, asset.DownloadURL, nil)
	if err != nil {
		return false, err
	}
	if c.UserAgent != "" {
		req.Header.Set("User-Agent", c.UserAgent)
	}
	if offset > 0 {
		req.Header.Set("Range", fmt.Sprintf("bytes=%d-", offset))
	}

	resp, err := httpClient.Do(req)
	if err != nil {
		return ctx.Err() == nil, err
	}
	defer resp.Body.Close()

	var out *os.File
	total := asset.Size

	switch resp.StatusCode {
	case http.StatusPartialContent:
		if offset == 0 {
			// Unexpected 206 without Range; fall back to recreating the file.
			out, err = os.Create(partPath)
		} else {
			out, err = os.OpenFile(partPath, os.O_WRONLY|os.O_APPEND, 0o644)
		}
		if err != nil {
			return false, err
		}
		if resp.ContentLength > 0 {
			total = offset + resp.ContentLength
		}
	case http.StatusOK:
		offset = 0
		out, err = os.Create(partPath)
		if err != nil {
			return false, err
		}
		if resp.ContentLength > 0 {
			total = resp.ContentLength
		}
	case http.StatusRequestedRangeNotSatisfiable:
		// Existing .part is out of range (e.g. already complete or corrupt); reset and retry.
		_ = os.Remove(partPath)
		return true, fmt.Errorf("download range rejected for %s (HTTP 416)", asset.Name)
	case http.StatusTooManyRequests, http.StatusInternalServerError, http.StatusBadGateway, http.StatusServiceUnavailable, http.StatusGatewayTimeout:
		return true, fmt.Errorf("transient error downloading %s (HTTP %d)", asset.Name, resp.StatusCode)
	default:
		return false, fmt.Errorf("failed to download %s (HTTP %d)", asset.Name, resp.StatusCode)
	}

	defer func() {
		if out != nil {
			_ = out.Close()
		}
	}()

	// Watchdog timer that cancels only this attempt if no bytes arrive for stallTimeout.
	var stalled atomic.Bool
	stallTimer := time.AfterFunc(stallTimeout, func() {
		stalled.Store(true)
		cancelAttempt()
	})
	defer stallTimer.Stop()

	pr := &progressReader{
		r:        resp.Body,
		done:     offset,
		total:    total,
		ctx:      attemptCtx,
		callback: progress,
		onProgress: func() {
			stallTimer.Reset(stallTimeout)
		},
	}

	if _, err := io.Copy(out, pr); err != nil {
		_ = out.Close()
		out = nil
		if ctx.Err() != nil {
			return false, ctx.Err()
		}
		if stalled.Load() {
			return true, fmt.Errorf("download stalled for %s after %s: %w", asset.Name, stallTimeout, err)
		}
		return true, err
	}

	if err := out.Close(); err != nil {
		out = nil
		return false, err
	}
	out = nil

	// Guard against silent truncation when the server declared an exact ContentLength.
	if total > 0 && pr.done < total {
		return true, fmt.Errorf("incomplete download for %s (%d/%d bytes): %w", asset.Name, pr.done, total, io.ErrUnexpectedEOF)
	}
	if errors.Is(ctx.Err(), context.Canceled) {
		return false, ctx.Err()
	}
	return false, nil
}

type progressReader struct {
	r          io.Reader
	done       int64
	total      int64
	ctx        context.Context
	callback   ProgressFunc
	onProgress func()
}

func (p *progressReader) Read(buf []byte) (int, error) {
	if err := p.ctx.Err(); err != nil {
		return 0, err
	}
	n, err := p.r.Read(buf)
	if n > 0 {
		p.done += int64(n)
		if p.onProgress != nil {
			p.onProgress()
		}
		if p.callback != nil {
			p.callback(p.done, p.total)
		}
	}
	return n, err
}
