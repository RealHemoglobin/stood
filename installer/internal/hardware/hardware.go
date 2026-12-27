package hardware

import (
	"bytes"
	"context"
	"fmt"
	"os/exec"
	"runtime"
	"strconv"
	"strings"
	"time"
)

// Profile IDs shared with server/src/stood_dub/hardware.py.
const (
	ProfileCPUFast     = "cpu-fast"
	ProfileGPUBalanced = "gpu-balanced"
	ProfileGPUQuality  = "gpu-quality"
)

// VRAM thresholds in MiB matching server/src/stood_dub/hardware.py.
const (
	BalancedVRAMMinMB = 6144  // 6 GiB
	QualityVRAMMinMB  = 12288 // 12 GiB
)

const nvidiaSMITimeout = 3 * time.Second

// ProfileInfo holds static metadata about a dubbing profile.
type ProfileInfo struct {
	ID              string
	DiskSpaceGB     float64
	MinVRAMMB       int
	RequiresGPU     bool
	AnonymousModels bool
}

var profileCatalog = map[string]ProfileInfo{
	ProfileCPUFast: {
		ID:              ProfileCPUFast,
		DiskSpaceGB:     0.8,
		MinVRAMMB:       0,
		RequiresGPU:     false,
		AnonymousModels: false,
	},
	ProfileGPUBalanced: {
		ID:              ProfileGPUBalanced,
		DiskSpaceGB:     4.5,
		MinVRAMMB:       BalancedVRAMMinMB,
		RequiresGPU:     true,
		AnonymousModels: true,
	},
	ProfileGPUQuality: {
		ID:              ProfileGPUQuality,
		DiskSpaceGB:     7.5,
		MinVRAMMB:       QualityVRAMMinMB,
		RequiresGPU:     true,
		AnonymousModels: true,
	},
}

// AllProfiles returns all supported profiles ordered from lightest to highest quality.
func AllProfiles() []ProfileInfo {
	return []ProfileInfo{
		profileCatalog[ProfileCPUFast],
		profileCatalog[ProfileGPUBalanced],
		profileCatalog[ProfileGPUQuality],
	}
}

// Info returns metadata for the given profile ID (normalizing unknown values to cpu-fast).
func Info(profileID string) ProfileInfo {
	return profileCatalog[NormalizeProfile(profileID)]
}

// NormalizeProfile maps empty or unknown profile IDs to cpu-fast.
func NormalizeProfile(raw string) string {
	switch strings.ToLower(strings.TrimSpace(raw)) {
	case ProfileGPUBalanced:
		return ProfileGPUBalanced
	case ProfileGPUQuality:
		return ProfileGPUQuality
	case ProfileCPUFast:
		return ProfileCPUFast
	default:
		return ProfileCPUFast
	}
}

// IsKnownProfile reports whether raw matches one of the three supported profile IDs.
func IsKnownProfile(raw string) bool {
	switch strings.ToLower(strings.TrimSpace(raw)) {
	case ProfileCPUFast, ProfileGPUBalanced, ProfileGPUQuality:
		return true
	default:
		return false
	}
}

// GPUInfo describes a detected GPU.
type GPUInfo struct {
	Name   string
	VRAMMB int
	Vendor string
}

// Report captures the detected host hardware and recommended dubbing profile.
type Report struct {
	CPUCores           int
	RAMMB              int
	GPUs               []GPUInfo
	PrimaryGPU         *GPUInfo
	RecommendedProfile string
}

// MeetsRequirements reports whether the detected host meets the minimum VRAM requirement for profileID.
func (r Report) MeetsRequirements(profileID string) bool {
	info := Info(profileID)
	if !info.RequiresGPU {
		return true
	}
	if r.PrimaryGPU == nil {
		return false
	}
	return r.PrimaryGPU.VRAMMB >= info.MinVRAMMB
}

// SummaryText formats a concise single-line summary of the detected hardware.
func (r Report) SummaryText(noGPULabel string) string {
	parts := []string{}
	if r.CPUCores > 0 {
		parts = append(parts, fmt.Sprintf("%d CPU", r.CPUCores))
	}
	if r.RAMMB > 0 {
		parts = append(parts, fmt.Sprintf("%.0f GB RAM", float64(r.RAMMB)/1024.0))
	}
	if r.PrimaryGPU != nil {
		vramGB := float64(r.PrimaryGPU.VRAMMB) / 1024.0
		if vramGB >= 1 {
			parts = append(parts, fmt.Sprintf("%s (%.0f GB VRAM)", r.PrimaryGPU.Name, vramGB))
		} else {
			parts = append(parts, fmt.Sprintf("%s (%d MB VRAM)", r.PrimaryGPU.Name, r.PrimaryGPU.VRAMMB))
		}
	} else if noGPULabel != "" {
		parts = append(parts, noGPULabel)
	}
	return strings.Join(parts, " · ")
}

// ClassifyProfile picks the recommended profile from the primary NVIDIA GPU VRAM.
func ClassifyProfile(primary *GPUInfo) string {
	if primary == nil || primary.VRAMMB < BalancedVRAMMinMB {
		return ProfileCPUFast
	}
	if primary.VRAMMB < QualityVRAMMinMB {
		return ProfileGPUBalanced
	}
	return ProfileGPUQuality
}

// ParseNvidiaSMIOutput parses the CSV output of:
// nvidia-smi --query-gpu=name,memory.total --format=csv,noheader,nounits
func ParseNvidiaSMIOutput(output string) []GPUInfo {
	var gpus []GPUInfo
	for _, rawLine := range strings.Split(output, "\n") {
		line := strings.TrimSpace(rawLine)
		if line == "" {
			continue
		}
		comma := strings.LastIndex(line, ",")
		if comma < 0 {
			continue
		}
		name := strings.TrimSpace(line[:comma])
		memRaw := strings.TrimSpace(line[comma+1:])
		if name == "" || memRaw == "" {
			continue
		}
		vramMB, err := parseMiB(memRaw)
		if err != nil || vramMB <= 0 {
			continue
		}
		gpus = append(gpus, GPUInfo{
			Name:   name,
			VRAMMB: vramMB,
			Vendor: "nvidia",
		})
	}
	return gpus
}

func parseMiB(raw string) (int, error) {
	cleaned := strings.TrimSpace(strings.TrimSuffix(raw, "MiB"))
	cleaned = strings.TrimSpace(cleaned)
	if cleaned == "" {
		return 0, fmt.Errorf("empty memory value")
	}
	if f, err := strconv.ParseFloat(cleaned, 64); err == nil {
		return int(f), nil
	}
	return strconv.Atoi(cleaned)
}

// SelectPrimaryGPU returns a copy of the GPU with the largest VRAM, or nil if empty.
func SelectPrimaryGPU(gpus []GPUInfo) *GPUInfo {
	if len(gpus) == 0 {
		return nil
	}
	best := gpus[0]
	for _, g := range gpus[1:] {
		if g.VRAMMB > best.VRAMMB {
			best = g
		}
	}
	return &best
}

// ParseProcMeminfo extracts MemTotal in MiB from Linux /proc/meminfo contents.
func ParseProcMeminfo(content string) int {
	for _, line := range strings.Split(content, "\n") {
		if !strings.HasPrefix(line, "MemTotal:") {
			continue
		}
		fields := strings.Fields(line)
		if len(fields) < 2 {
			return 0
		}
		kb, err := strconv.ParseInt(fields[1], 10, 64)
		if err != nil || kb <= 0 {
			return 0
		}
		return int(kb / 1024)
	}
	return 0
}

// Probes allows injecting OS/command queries for deterministic unit testing.
type Probes struct {
	CPUCores   func() int
	RAMMB      func() int
	NvidiaSMI  func(ctx context.Context) (string, error)
}

// Detect inspects host CPU, RAM, and NVIDIA GPUs using default OS probes.
func Detect(ctx context.Context) Report {
	return DetectWithProbes(ctx, Probes{})
}

// DetectWithProbes inspects host hardware using caller-provided probes (falling back to defaults).
func DetectWithProbes(ctx context.Context, probes Probes) Report {
	cpuFn := probes.CPUCores
	if cpuFn == nil {
		cpuFn = runtime.NumCPU
	}
	ramFn := probes.RAMMB
	if ramFn == nil {
		ramFn = detectRAMMB
	}
	smiFn := probes.NvidiaSMI
	if smiFn == nil {
		smiFn = runNvidiaSMI
	}

	var gpus []GPUInfo
	smiCtx, cancel := context.WithTimeout(ctx, nvidiaSMITimeout)
	defer cancel()
	if out, err := smiFn(smiCtx); err == nil {
		gpus = ParseNvidiaSMIOutput(out)
	}

	primary := SelectPrimaryGPU(gpus)
	return Report{
		CPUCores:           cpuFn(),
		RAMMB:              ramFn(),
		GPUs:               gpus,
		PrimaryGPU:         primary,
		RecommendedProfile: ClassifyProfile(primary),
	}
}

func runNvidiaSMI(ctx context.Context) (string, error) {
	bin, err := exec.LookPath("nvidia-smi")
	if err != nil {
		return "", err
	}
	cmd := exec.CommandContext(ctx, bin, "--query-gpu=name,memory.total", "--format=csv,noheader,nounits")
	var stdout bytes.Buffer
	cmd.Stdout = &stdout
	if err := cmd.Run(); err != nil {
		return "", err
	}
	return stdout.String(), nil
}
