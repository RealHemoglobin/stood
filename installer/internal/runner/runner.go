package runner

import (
	"bufio"
	"context"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
)

// InstallOptions configures the server install script invocation.
type InstallOptions struct {
	ServerDir      string
	Profile        string
	LowVRAM        string
	WhisperModel   string
	AutoStart      bool
	SkipModels     bool
	CWSExtensionID string
	ExtraExtIDs    []string
}

// UninstallOptions configures the server uninstall script invocation.
type UninstallOptions struct {
	ServerDir  string
	RemoveVenv bool
	PurgeCache bool
}

// CommandSpec is a testable description of the command and environment to execute.
type CommandSpec struct {
	Program string
	Args    []string
	Dir     string
	Env     []string
}

// LogFunc receives each stdout/stderr line in real time.
type LogFunc func(line string)

// BuildInstallCommandForOS builds the platform-specific command spec for "linux" or "windows".
func BuildInstallCommandForOS(targetOS string, opts InstallOptions, baseEnv []string) CommandSpec {
	model := strings.TrimSpace(opts.WhisperModel)
	if model == "" {
		model = "small"
	}
	profile := strings.ToLower(strings.TrimSpace(opts.Profile))
	switch profile {
	case "gpu-balanced", "gpu-quality", "cpu-fast":
	default:
		profile = "cpu-fast"
	}
	lowVRAM := strings.ToLower(strings.TrimSpace(opts.LowVRAM))
	switch lowVRAM {
	case "auto", "on", "off":
	default:
		lowVRAM = ""
	}

	env := append([]string{}, baseEnv...)
	if cwsID := strings.TrimSpace(opts.CWSExtensionID); cwsID != "" {
		env = setEnvVar(env, "STOOD_DUB_CWS_EXTENSION_ID", cwsID)
	}

	switch targetOS {
	case "windows":
		script := filepath.Join(opts.ServerDir, "scripts", "install.ps1")
		args := []string{
			"-NoProfile",
			"-ExecutionPolicy", "Bypass",
			"-File", script,
			"-Yes",
			"-Profile", profile,
		}
		if lowVRAM != "" {
			args = append(args, "-LowVram", lowVRAM)
		}
		if profile == "cpu-fast" {
			args = append(args, "-WhisperModel", model)
		}
		if !opts.AutoStart {
			args = append(args, "-NoService")
		}
		if opts.SkipModels {
			args = append(args, "-SkipModels")
		}
		for _, id := range opts.ExtraExtIDs {
			trimmed := strings.TrimSpace(id)
			if trimmed != "" {
				args = append(args, "-ExtensionId", trimmed)
			}
		}
		return CommandSpec{
			Program: "powershell",
			Args:    args,
			Dir:     opts.ServerDir,
			Env:     env,
		}
	default:
		script := filepath.Join(opts.ServerDir, "scripts", "install.sh")
		args := []string{
			script,
			"--yes",
			"--profile", profile,
		}
		if lowVRAM != "" {
			args = append(args, "--low-vram", lowVRAM)
		}
		if profile == "cpu-fast" {
			args = append(args, "--whisper-model", model)
		}
		if !opts.AutoStart {
			args = append(args, "--no-service")
		}
		if opts.SkipModels {
			args = append(args, "--skip-models")
		}
		for _, id := range opts.ExtraExtIDs {
			trimmed := strings.TrimSpace(id)
			if trimmed != "" {
				args = append(args, "--extension-id", trimmed)
			}
		}
		return CommandSpec{
			Program: "bash",
			Args:    args,
			Dir:     opts.ServerDir,
			Env:     env,
		}
	}
}

// BuildInstallCommand returns the CommandSpec for the current runtime OS.
func BuildInstallCommand(opts InstallOptions) CommandSpec {
	return BuildInstallCommandForOS(runtime.GOOS, opts, os.Environ())
}

// BuildRegisterHostCommandForOS builds the command spec to run register-native-host for an extension ID.
func BuildRegisterHostCommandForOS(targetOS, serverDir, extensionID string, baseEnv []string) CommandSpec {
	env := append([]string{}, baseEnv...)
	extID := strings.TrimSpace(extensionID)
	switch targetOS {
	case "windows":
		script := filepath.Join(serverDir, "scripts", "register-native-host.ps1")
		args := []string{
			"-NoProfile",
			"-ExecutionPolicy", "Bypass",
			"-File", script,
		}
		if extID != "" {
			args = append(args, "-ExtensionId", extID)
		}
		return CommandSpec{
			Program: "powershell",
			Args:    args,
			Dir:     serverDir,
			Env:     env,
		}
	default:
		script := filepath.Join(serverDir, "scripts", "register-native-host.sh")
		args := []string{script}
		if extID != "" {
			args = append(args, "--extension-id", extID)
		}
		return CommandSpec{
			Program: "bash",
			Args:    args,
			Dir:     serverDir,
			Env:     env,
		}
	}
}

// RunRegisterHost runs the server's register-native-host script and streams output to onLog.
func RunRegisterHost(ctx context.Context, serverDir, extensionID string, onLog LogFunc) error {
	spec := BuildRegisterHostCommandForOS(runtime.GOOS, serverDir, extensionID, os.Environ())
	return runSpec(ctx, spec, onLog)
}

// RunInstall executes the server install script and streams stdout/stderr lines to onLog.
func RunInstall(ctx context.Context, opts InstallOptions, onLog LogFunc) error {
	return runSpec(ctx, BuildInstallCommand(opts), onLog)
}

// StopScriptPath returns the OS-appropriate stop script path inside serverDir.
func StopScriptPath(targetOS, serverDir string) string {
	if targetOS == "windows" {
		return filepath.Join(serverDir, "scripts", "stop.ps1")
	}
	return filepath.Join(serverDir, "scripts", "stop.sh")
}

// BuildStopCommandForOS builds the platform-specific stop command spec for "linux" or "windows".
func BuildStopCommandForOS(targetOS, serverDir string, baseEnv []string) CommandSpec {
	env := append([]string{}, baseEnv...)
	script := StopScriptPath(targetOS, serverDir)

	switch targetOS {
	case "windows":
		return CommandSpec{
			Program: "powershell",
			Args: []string{
				"-NoProfile",
				"-ExecutionPolicy", "Bypass",
				"-File", script,
			},
			Dir: os.TempDir(),
			Env: env,
		}
	default:
		return CommandSpec{
			Program: "bash",
			Args:    []string{script},
			Dir:     os.TempDir(),
			Env:     env,
		}
	}
}

// RunStop executes the server stop script if present and streams output to onLog.
func RunStop(ctx context.Context, serverDir string, onLog LogFunc) error {
	return runSpec(ctx, BuildStopCommandForOS(runtime.GOOS, serverDir, os.Environ()), onLog)
}

// UninstallScriptPath returns the OS-appropriate uninstall script path inside serverDir.
func UninstallScriptPath(targetOS, serverDir string) string {
	if targetOS == "windows" {
		return filepath.Join(serverDir, "scripts", "uninstall.ps1")
	}
	return filepath.Join(serverDir, "scripts", "uninstall.sh")
}

// BuildUninstallCommandForOS builds the platform-specific uninstall command spec for "linux" or "windows".
func BuildUninstallCommandForOS(targetOS string, opts UninstallOptions, baseEnv []string) CommandSpec {
	env := append([]string{}, baseEnv...)
	script := UninstallScriptPath(targetOS, opts.ServerDir)

	switch targetOS {
	case "windows":
		args := []string{
			"-NoProfile",
			"-ExecutionPolicy", "Bypass",
			"-File", script,
			"-Yes",
		}
		if opts.RemoveVenv {
			args = append(args, "-RemoveVenv")
		}
		if opts.PurgeCache {
			args = append(args, "-PurgeCache")
		}
		return CommandSpec{
			Program: "powershell",
			Args:    args,
			Dir:     os.TempDir(),
			Env:     env,
		}
	default:
		args := []string{
			script,
			"--yes",
		}
		if opts.RemoveVenv {
			args = append(args, "--remove-venv")
		}
		if opts.PurgeCache {
			args = append(args, "--purge-cache")
		}
		return CommandSpec{
			Program: "bash",
			Args:    args,
			Dir:     os.TempDir(),
			Env:     env,
		}
	}
}

// BuildUninstallCommand returns the uninstall CommandSpec for the current runtime OS.
func BuildUninstallCommand(opts UninstallOptions) CommandSpec {
	return BuildUninstallCommandForOS(runtime.GOOS, opts, os.Environ())
}

// RunUninstall executes the server uninstall script and streams stdout/stderr lines to onLog.
// When an older installed script (e.g. v1.0.0 on Windows) does not support the PurgeCache
// flag, it omits the flag and purges the Stood Dub Hugging Face cache directly in Go.
func RunUninstall(ctx context.Context, opts UninstallOptions, onLog LogFunc) error {
	scriptPath := UninstallScriptPath(runtime.GOOS, opts.ServerDir)
	needsGoPurge := opts.PurgeCache && !ScriptSupportsPurgeCache(runtime.GOOS, scriptPath)

	runOpts := opts
	if needsGoPurge {
		runOpts.PurgeCache = false
		if onLog != nil {
			onLog("[installer] Installed uninstall script does not support cache purge; will purge Stood Dub model cache directly.")
		}
	}

	if err := runSpec(ctx, BuildUninstallCommand(runOpts), onLog); err != nil {
		return err
	}
	if needsGoPurge {
		return PurgeHuggingFaceCache(DefaultHuggingFaceCacheDir(), onLog)
	}
	return nil
}

// ScriptSupportsPurgeCache reports whether the installed uninstall script accepts
// the cache-purge flag (-PurgeCache on Windows, --purge-cache on Linux).
// If the script cannot be read, it defaults to true.
func ScriptSupportsPurgeCache(targetOS, scriptPath string) bool {
	data, err := os.ReadFile(scriptPath)
	if err != nil {
		return true
	}
	content := strings.ToLower(string(data))
	if targetOS == "windows" {
		return strings.Contains(content, "$purgecache")
	}
	return strings.Contains(content, "--purge-cache")
}

// DefaultHuggingFaceCacheDir resolves HF_HOME or falls back to ~/.cache/huggingface.
func DefaultHuggingFaceCacheDir() string {
	if hfHome := strings.TrimSpace(os.Getenv("HF_HOME")); hfHome != "" {
		return hfHome
	}
	home, err := os.UserHomeDir()
	if err != nil || home == "" {
		return ""
	}
	return filepath.Join(home, ".cache", "huggingface")
}

var stoodHFModelPatterns = []string{
	"models--neuphonic--neutts-mini-1",
	"models--Systran--faster-whisper-*",
	"models--mobiuslabsgmbh--faster-whisper-*",
	"models--michaelfeil--ct2fast-opus-mt-*",
	"models--ooeoeo--opus-mt-*",
	"models--craftwise--ct2-opus-mt-*",
	"models--ilsp--opus-mt-*",
	"models--Qwen--Qwen3-4B-GGUF",
	"models--Qwen--Qwen2.5-7B-Instruct-GGUF",
	"models--Qwen--Qwen3-8B-GGUF",
	"models--Qwen--Qwen3-TTS-*",
	"models--ResembleAI--chatterbox",
}

func matchesStoodModelDir(name string) bool {
	for _, pattern := range stoodHFModelPatterns {
		if ok, err := filepath.Match(pattern, name); err == nil && ok {
			return true
		}
	}
	return false
}

// PurgeHuggingFaceCache removes Stood Dub model directories and unreferenced shared blobs
// (huggingface_hub >= 1.x) under <hfBase>/hub.
func PurgeHuggingFaceCache(hfBase string, onLog LogFunc) error {
	if strings.TrimSpace(hfBase) == "" {
		return nil
	}
	hfHubDir := filepath.Join(hfBase, "hub")
	entries, err := os.ReadDir(hfHubDir)
	if err != nil {
		if os.IsNotExist(err) {
			return nil
		}
		return err
	}

	for _, entry := range entries {
		if entry.IsDir() && matchesStoodModelDir(entry.Name()) {
			_ = os.RemoveAll(filepath.Join(hfHubDir, entry.Name()))
		}
	}

	// Clean huggingface_hub >= 1.x shared content-addressed blobs owned exclusively by Stood Dub models.
	hfBlobsDir := filepath.Join(hfHubDir, "blobs")
	if info, err := os.Stat(hfBlobsDir); err == nil && info.IsDir() {
		_ = filepath.WalkDir(hfBlobsDir, func(path string, d os.DirEntry, walkErr error) error {
			if walkErr != nil || d.IsDir() || !strings.HasSuffix(d.Name(), ".refs") {
				return nil
			}
			raw, readErr := os.ReadFile(path)
			if readErr != nil {
				return nil
			}
			allStood := false
			for _, rawLine := range strings.Split(string(raw), "\n") {
				line := strings.TrimSpace(rawLine)
				if line == "" {
					continue
				}
				modelDir := line
				if idx := strings.IndexAny(line, `/\`); idx >= 0 {
					modelDir = line[:idx]
				}
				if !matchesStoodModelDir(modelDir) {
					allStood = false
					break
				}
				allStood = true
			}
			if allStood {
				blobBase := strings.TrimSuffix(path, ".refs")
				_ = os.Remove(blobBase)
				_ = os.Remove(path)
				_ = os.Remove(blobBase + ".lock")
			}
			return nil
		})

		if subEntries, err := os.ReadDir(hfBlobsDir); err == nil {
			for _, sub := range subEntries {
				if !sub.IsDir() {
					continue
				}
				subPath := filepath.Join(hfBlobsDir, sub.Name())
				if children, err := os.ReadDir(subPath); err == nil && len(children) == 0 {
					_ = os.Remove(subPath)
				}
			}
		}
	}

	if onLog != nil {
		onLog(fmt.Sprintf("[Stood Dub] Cache de modelos eliminada en %s.", hfHubDir))
	}
	return nil
}

func runSpec(ctx context.Context, spec CommandSpec, onLog LogFunc) error {
	cmd := exec.CommandContext(ctx, spec.Program, spec.Args...)
	cmd.Dir = spec.Dir
	cmd.Env = spec.Env

	stdout, err := cmd.StdoutPipe()
	if err != nil {
		return err
	}
	stderr, err := cmd.StderrPipe()
	if err != nil {
		return err
	}

	if onLog != nil {
		onLog(fmt.Sprintf("$ %s %s", spec.Program, strings.Join(spec.Args, " ")))
	}

	if err := cmd.Start(); err != nil {
		return fmt.Errorf("failed to start %s: %w", spec.Program, err)
	}

	var mu sync.Mutex
	emit := func(line string) {
		if onLog == nil {
			return
		}
		mu.Lock()
		defer mu.Unlock()
		onLog(line)
	}

	var wg sync.WaitGroup
	wg.Add(2)
	go streamLines(stdout, "", emit, &wg)
	go streamLines(stderr, "[stderr] ", emit, &wg)

	waitErr := cmd.Wait()
	wg.Wait()

	if ctx.Err() != nil {
		return ctx.Err()
	}
	return waitErr
}

func streamLines(r io.Reader, prefix string, emit func(string), wg *sync.WaitGroup) {
	defer wg.Done()
	scanner := bufio.NewScanner(r)
	buf := make([]byte, 0, 64*1024)
	scanner.Buffer(buf, 512*1024)
	for scanner.Scan() {
		emit(prefix + scanner.Text())
	}
}

func setEnvVar(env []string, key, value string) []string {
	prefix := key + "="
	out := make([]string, 0, len(env)+1)
	found := false
	for _, entry := range env {
		if strings.HasPrefix(entry, prefix) {
			out = append(out, prefix+value)
			found = true
		} else {
			out = append(out, entry)
		}
	}
	if !found {
		out = append(out, prefix+value)
	}
	return out
}
