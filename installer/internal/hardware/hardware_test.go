package hardware

import (
	"context"
	"errors"
	"strings"
	"testing"
)

func TestClassifyProfile(t *testing.T) {
	cases := []struct {
		name string
		gpu  *GPUInfo
		want string
	}{
		{"no gpu", nil, ProfileCPUFast},
		{"4gb gpu", &GPUInfo{Name: "GTX 1650", VRAMMB: 4096}, ProfileCPUFast},
		{"just under 6gb", &GPUInfo{Name: "GTX 1060", VRAMMB: 6143}, ProfileCPUFast},
		{"exact 6gb", &GPUInfo{Name: "RTX 3060 Laptop", VRAMMB: 6144}, ProfileGPUBalanced},
		{"8gb gpu", &GPUInfo{Name: "RTX 4060", VRAMMB: 8192}, ProfileGPUBalanced},
		{"just under 12gb", &GPUInfo{Name: "RTX 3080", VRAMMB: 12287}, ProfileGPUBalanced},
		{"exact 12gb", &GPUInfo{Name: "RTX 3060", VRAMMB: 12288}, ProfileGPUQuality},
		{"24gb gpu", &GPUInfo{Name: "RTX 4090", VRAMMB: 24564}, ProfileGPUQuality},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if got := ClassifyProfile(tc.gpu); got != tc.want {
				t.Fatalf("ClassifyProfile(%+v) = %q, want %q", tc.gpu, got, tc.want)
			}
		})
	}
}

func TestParseNvidiaSMIOutput(t *testing.T) {
	raw := `
NVIDIA GeForce GTX 1650, 4096
NVIDIA GeForce RTX 4090, 24564.0
malformed line without comma
Empty GPU,
Bad Mem, N/A
Zero GPU, 0
`
	gpus := ParseNvidiaSMIOutput(raw)
	if len(gpus) != 2 {
		t.Fatalf("expected 2 valid GPUs, got %d: %+v", len(gpus), gpus)
	}
	if gpus[0].Name != "NVIDIA GeForce GTX 1650" || gpus[0].VRAMMB != 4096 {
		t.Fatalf("unexpected first GPU: %+v", gpus[0])
	}
	if gpus[1].Name != "NVIDIA GeForce RTX 4090" || gpus[1].VRAMMB != 24564 {
		t.Fatalf("unexpected second GPU: %+v", gpus[1])
	}

	primary := SelectPrimaryGPU(gpus)
	if primary == nil || primary.Name != "NVIDIA GeForce RTX 4090" {
		t.Fatalf("expected RTX 4090 as primary GPU, got %+v", primary)
	}
}

func TestParseProcMeminfo(t *testing.T) {
	sample := `MemTotal:       32864000 kB
MemFree:        12345678 kB
MemAvailable:   23456789 kB
`
	got := ParseProcMeminfo(sample)
	if got != 32864000/1024 {
		t.Fatalf("ParseProcMeminfo = %d, want %d", got, 32864000/1024)
	}
	if got := ParseProcMeminfo("no total here\n"); got != 0 {
		t.Fatalf("expected 0 for missing MemTotal, got %d", got)
	}
}

func TestDetectWithProbes(t *testing.T) {
	t.Run("no nvidia-smi", func(t *testing.T) {
		r := DetectWithProbes(context.Background(), Probes{
			CPUCores:  func() int { return 8 },
			RAMMB:     func() int { return 16384 },
			NvidiaSMI: func(context.Context) (string, error) { return "", errors.New("not found") },
		})
		if r.RecommendedProfile != ProfileCPUFast {
			t.Fatalf("expected cpu-fast, got %q", r.RecommendedProfile)
		}
		if r.PrimaryGPU != nil {
			t.Fatalf("expected nil PrimaryGPU, got %+v", r.PrimaryGPU)
		}
		if !r.MeetsRequirements(ProfileCPUFast) {
			t.Fatalf("expected cpu-fast to meet requirements")
		}
		if r.MeetsRequirements(ProfileGPUBalanced) {
			t.Fatalf("expected gpu-balanced NOT to meet requirements without GPU")
		}
		sum := r.SummaryText("No NVIDIA GPU")
		if !strings.Contains(sum, "8 CPU") || !strings.Contains(sum, "16 GB RAM") || !strings.Contains(sum, "No NVIDIA GPU") {
			t.Fatalf("unexpected summary: %q", sum)
		}
	})

	t.Run("multi gpu picks highest vram", func(t *testing.T) {
		r := DetectWithProbes(context.Background(), Probes{
			CPUCores: func() int { return 16 },
			RAMMB:    func() int { return 32768 },
			NvidiaSMI: func(context.Context) (string, error) {
				return "RTX 3060, 12288\nRTX 4090, 24564\n", nil
			},
		})
		if r.RecommendedProfile != ProfileGPUQuality {
			t.Fatalf("expected gpu-quality, got %q", r.RecommendedProfile)
		}
		if r.PrimaryGPU == nil || r.PrimaryGPU.VRAMMB != 24564 {
			t.Fatalf("expected 24564 MiB primary GPU, got %+v", r.PrimaryGPU)
		}
		if !r.MeetsRequirements(ProfileGPUQuality) {
			t.Fatalf("expected gpu-quality to meet requirements")
		}
	})
}

func TestNormalizeProfile(t *testing.T) {
	if got := NormalizeProfile(""); got != ProfileCPUFast {
		t.Fatalf("expected cpu-fast, got %q", got)
	}
	if got := NormalizeProfile("unknown"); got != ProfileCPUFast {
		t.Fatalf("expected cpu-fast, got %q", got)
	}
	if got := NormalizeProfile("GPU-BALANCED"); got != ProfileGPUBalanced {
		t.Fatalf("expected gpu-balanced, got %q", got)
	}
	if got := NormalizeProfile(" gpu-quality "); got != ProfileGPUQuality {
		t.Fatalf("expected gpu-quality, got %q", got)
	}
	if IsKnownProfile("invalid") {
		t.Fatalf("expected invalid not to be known")
	}
	if !IsKnownProfile(ProfileGPUBalanced) {
		t.Fatalf("expected gpu-balanced to be known")
	}
}
