package i18n

import "testing"

func TestDetect(t *testing.T) {
	cases := []struct {
		name     string
		override string
		env      map[string]string
		want     Lang
	}{
		{"override es", "es", map[string]string{"LANG": "en_US.UTF-8"}, LangES},
		{"es_ES.UTF-8", "", map[string]string{"LANG": "es_ES.UTF-8"}, LangES},
		{"en_US.UTF-8", "", map[string]string{"LANG": "en_US.UTF-8"}, LangEN},
		{"de_DE fallback", "", map[string]string{"LANG": "de_DE.UTF-8"}, LangEN},
		{"empty fallback", "", map[string]string{}, LangEN},
		{"LC_ALL precedence", "", map[string]string{"LC_ALL": "es_MX.UTF-8", "LANG": "en_US.UTF-8"}, LangES},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			got := Detect(tc.override, func(k string) string { return tc.env[k] })
			if got != tc.want {
				t.Fatalf("got %q, want %q", got, tc.want)
			}
		})
	}
}

func TestGetReturnsPopulatedCatalogs(t *testing.T) {
	for _, lang := range []Lang{LangEN, LangES} {
		s := Get(lang)
		if s.AppTitle == "" || s.BtnInstallServer == "" || s.BtnUninstallServer == "" ||
			s.BtnSwitchProfile == "" || s.HardwareDetectedLabel == "" ||
			s.ProfileCPUFast == "" || s.ProfileGPUBalanced == "" || s.ProfileGPUQuality == "" ||
			s.ProfileDiskSpaceNote == "" || s.ProfileGPUAnonNote == "" ||
			s.ProfileGPUWarnNoGPU == "" || s.ProfileGPUWarnLowVRAM == "" ||
			s.UninstallConfirmTitle == "" || s.UninstallPurgeModelsCheck == "" ||
			s.StepUninstallingServer == "" || s.BtnRegister == "" || s.ModelLabel == "" {
			t.Fatalf("catalog for %q has empty required strings", lang)
		}
	}
}
