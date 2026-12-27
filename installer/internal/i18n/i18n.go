package i18n

import (
	"os"
	"strings"
)

// Lang represents a supported UI language code.
type Lang string

const (
	LangEN Lang = "en"
	LangES Lang = "es"
)

// Strings holds all user-visible localized text in the installer UI.
type Strings struct {
	AppTitle       string
	InstallerVer   string
	StatusChecking string
	StatusReady    string
	StatusUpdate   string
	StatusMissing  string
	StatusError    string

	ServerSectionTitle     string
	ServerNotInstalled     string
	ServerInstalled        string
	ServerUpdateAvailable  string
	ServerLatestUnknown    string
	ServerInstallPathLabel string
	BtnBrowseFolder        string
	ModelLabel             string
	ModelTiny              string
	ModelBase              string
	ModelSmall             string
	BtnInstallServer       string
	BtnUpdateServer        string
	BtnReinstallServer     string
	BtnCancel              string
	ServerReleaseErrorNote string

	ExtensionSectionTitle    string
	ExtensionNotDetected     string
	ExtensionInstalled       string
	NoBrowsersDetected       string
	BtnOpenWebStore          string
	BtnRegister              string
	ExtensionRegisteredOK    string
	ExtensionRegisterError   string
	ExtensionCWSPendingShort string

	LogsAccordionTitle string
	BtnCopyLogs        string
	LogsCopied         string

	StepCheckingStatus    string
	StepFetchingRelease   string
	StepDownloadingServer string
	StepVerifyingChecksum string
	StepExtractingServer  string
	StepRunningInstaller  string
	StepSavingMetadata    string
	StepDone              string
	StepCancelled         string
	StepFailed            string
	StepRegistering       string
}

// Detect returns LangES when the given locale/env hints indicate Spanish, otherwise LangEN.
func Detect(override string, getenv func(string) string) Lang {
	if norm := normalizeLang(override); norm != "" {
		return norm
	}
	if getenv == nil {
		getenv = os.Getenv
	}
	for _, key := range []string{"LC_ALL", "LC_MESSAGES", "LANG", "LANGUAGE"} {
		if norm := normalizeLang(getenv(key)); norm != "" {
			return norm
		}
	}
	return LangEN
}

func normalizeLang(raw string) Lang {
	s := strings.ToLower(strings.TrimSpace(raw))
	if s == "" {
		return ""
	}
	if idx := strings.IndexAny(s, ":;._-@"); idx > 0 {
		s = s[:idx]
	}
	switch s {
	case "es":
		return LangES
	case "en":
		return LangEN
	default:
		return LangEN
	}
}

// Get returns the localized string catalog for the requested language (fallback: EN).
func Get(lang Lang) Strings {
	if lang == LangES {
		return esStrings
	}
	return enStrings
}

var enStrings = Strings{
	AppTitle:       "Stood Dub Installer",
	InstallerVer:   "v%s",
	StatusChecking: "Checking…",
	StatusReady:    "Ready",
	StatusUpdate:   "Update available",
	StatusMissing:  "Not installed",
	StatusError:    "Warning",

	ServerSectionTitle:     "Local Server",
	ServerNotInstalled:     "Status: Not installed",
	ServerInstalled:        "Status: Installed (v%s)",
	ServerUpdateAvailable:  "Status: Update available (v%s → v%s)",
	ServerLatestUnknown:    "Status: Installed (v%s)",
	ServerInstallPathLabel: "Install folder",
	BtnBrowseFolder:        "Change…",
	ModelLabel:             "Transcription model",
	ModelTiny:              "Fast — lightest (~75 MB)",
	ModelBase:              "Balanced — speed & accuracy (~145 MB)",
	ModelSmall:             "High quality — recommended (~460 MB)",
	BtnInstallServer:       "Install",
	BtnUpdateServer:        "Update",
	BtnReinstallServer:     "Reinstall",
	BtnCancel:              "Cancel",
	ServerReleaseErrorNote: "Could not check releases: %s",

	ExtensionSectionTitle:    "Browser Extension",
	ExtensionNotDetected:     "Not detected",
	ExtensionInstalled:       "Installed",
	NoBrowsersDetected:       "No supported browsers detected (Chrome, Brave, Edge, Chromium).",
	BtnOpenWebStore:          "Web Store",
	BtnRegister:              "Register",
	ExtensionRegisteredOK:    "Registered %s successfully.",
	ExtensionRegisterError:   "Could not register %s: %s",
	ExtensionCWSPendingShort: "Chrome Web Store link not configured yet.",

	LogsAccordionTitle: "Debug logs",
	BtnCopyLogs:        "Copy logs",
	LogsCopied:         "Logs copied to clipboard.",

	StepCheckingStatus:    "Checking…",
	StepFetchingRelease:   "Fetching release info…",
	StepDownloadingServer: "Downloading server…",
	StepVerifyingChecksum: "Verifying package integrity…",
	StepExtractingServer:  "Extracting server files…",
	StepRunningInstaller:  "Installing server…",
	StepSavingMetadata:    "Saving configuration…",
	StepDone:              "Done.",
	StepCancelled:         "Cancelled.",
	StepFailed:            "Error: %s",
	StepRegistering:       "Registering %s…",
}

var esStrings = Strings{
	AppTitle:       "Instalador de Stood Dub",
	InstallerVer:   "v%s",
	StatusChecking: "Comprobando…",
	StatusReady:    "Listo",
	StatusUpdate:   "Actualización disponible",
	StatusMissing:  "No instalado",
	StatusError:    "Aviso",

	ServerSectionTitle:     "Servidor local",
	ServerNotInstalled:     "Estado: No instalado",
	ServerInstalled:        "Estado: Instalado (v%s)",
	ServerUpdateAvailable:  "Estado: Actualización disponible (v%s → v%s)",
	ServerLatestUnknown:    "Estado: Instalado (v%s)",
	ServerInstallPathLabel: "Ruta de instalación",
	BtnBrowseFolder:        "Cambiar…",
	ModelLabel:             "Modelo de transcripción",
	ModelTiny:              "Rápido — ligero (~75 MB)",
	ModelBase:              "Equilibrado — velocidad y precisión (~145 MB)",
	ModelSmall:             "Alta calidad — recomendado (~460 MB)",
	BtnInstallServer:       "Instalar",
	BtnUpdateServer:        "Actualizar",
	BtnReinstallServer:     "Reinstalar",
	BtnCancel:              "Cancelar",
	ServerReleaseErrorNote: "No se pudo consultar la versión: %s",

	ExtensionSectionTitle:    "Extensión de navegador",
	ExtensionNotDetected:     "No detectada",
	ExtensionInstalled:       "Instalada",
	NoBrowsersDetected:       "No se detectaron navegadores compatibles (Chrome, Brave, Edge, Chromium).",
	BtnOpenWebStore:          "Web Store",
	BtnRegister:              "Registrar",
	ExtensionRegisteredOK:    "%s registrado correctamente.",
	ExtensionRegisterError:   "No se pudo registrar %s: %s",
	ExtensionCWSPendingShort: "Enlace de Chrome Web Store aún no configurado.",

	LogsAccordionTitle: "Logs de depuración",
	BtnCopyLogs:        "Copiar logs",
	LogsCopied:         "Logs copiados al portapapeles.",

	StepCheckingStatus:    "Comprobando…",
	StepFetchingRelease:   "Consultando versión…",
	StepDownloadingServer: "Descargando servidor…",
	StepVerifyingChecksum: "Verificando integridad del paquete…",
	StepExtractingServer:  "Extrayendo ficheros…",
	StepRunningInstaller:  "Instalando servidor…",
	StepSavingMetadata:    "Guardando configuración…",
	StepDone:              "Completado.",
	StepCancelled:         "Cancelado.",
	StepFailed:            "Error: %s",
	StepRegistering:       "Registrando %s…",
}
