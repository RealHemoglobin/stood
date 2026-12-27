package releases

import (
	"bufio"
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"io"
	"os"
	"strings"
)

// ParseSHA256Sums parses a standard sha256sum file ("<hex>  <filename>") into a map.
func ParseSHA256Sums(content string) (map[string]string, error) {
	sums := make(map[string]string)
	scanner := bufio.NewScanner(strings.NewReader(content))
	for scanner.Scan() {
		line := strings.TrimSpace(scanner.Text())
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		fields := strings.Fields(line)
		if len(fields) < 2 {
			return nil, fmt.Errorf("malformed SHA256SUMS line: %q", line)
		}
		hashHex := strings.ToLower(fields[0])
		if len(hashHex) != 64 {
			return nil, fmt.Errorf("invalid sha256 length in line: %q", line)
		}
		if _, err := hex.DecodeString(hashHex); err != nil {
			return nil, fmt.Errorf("invalid sha256 hex in line %q: %w", line, err)
		}
		name := strings.TrimPrefix(fields[1], "*")
		name = strings.TrimPrefix(name, "./")
		sums[name] = hashHex
	}
	if err := scanner.Err(); err != nil {
		return nil, err
	}
	return sums, nil
}

// VerifySHA256 computes the SHA-256 digest of filePath and compares it to expectedHex.
func VerifySHA256(filePath, expectedHex string) error {
	expected := strings.ToLower(strings.TrimSpace(expectedHex))
	if len(expected) != 64 {
		return fmt.Errorf("invalid expected sha256 hash %q", expectedHex)
	}

	f, err := os.Open(filePath)
	if err != nil {
		return err
	}
	defer f.Close()

	h := sha256.New()
	if _, err := io.Copy(h, f); err != nil {
		return err
	}
	actual := hex.EncodeToString(h.Sum(nil))
	if actual != expected {
		return fmt.Errorf("sha256 mismatch for %s: expected %s, got %s", filePath, expected, actual)
	}
	return nil
}
