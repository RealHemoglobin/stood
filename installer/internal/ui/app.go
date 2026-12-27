package ui

import (
	"context"
	_ "embed"
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"sync"

	"fyne.io/fyne/v2"
	"fyne.io/fyne/v2/app"
	"fyne.io/fyne/v2/canvas"
	"fyne.io/fyne/v2/container"
	"fyne.io/fyne/v2/dialog"
	"fyne.io/fyne/v2/theme"
	"fyne.io/fyne/v2/widget"

	"github.com/RealHemoglobin/stood/installer/internal/browsers"
	"github.com/RealHemoglobin/stood/installer/internal/config"
	"github.com/RealHemoglobin/stood/installer/internal/hardware"
	"github.com/RealHemoglobin/stood/installer/internal/i18n"
	"github.com/RealHemoglobin/stood/installer/internal/installer"
	"github.com/RealHemoglobin/stood/installer/internal/releases"
	"github.com/RealHemoglobin/stood/installer/internal/runner"
)

//go:embed assets/icon-128.png
var iconPNG []byte

// Run launches the simplified Stood Dub graphical installer window.
func Run(cfg config.Config) {
	lang := i18n.Detect(cfg.Lang, os.Getenv)
	tr := i18n.Get(lang)

	a := app.NewWithID("io.stood.dub.installer")
	savedMode := ThemeMode(a.Preferences().StringWithFallback("theme", string(ThemeSystem)))
	th := newStoodTheme(savedMode)
	a.Settings().SetTheme(th)

	iconRes := fyne.NewStaticResource("stood-icon.png", iconPNG)
	a.SetIcon(iconRes)

	w := a.NewWindow(tr.AppTitle)
	defaultHeight := float32(620)
	if cfg.Debug {
		defaultHeight = 700
	}
	w.Resize(fyne.NewSize(660, defaultHeight+60))
	w.CenterOnScreen()

	ctrl := newController(a, w, cfg, tr, iconRes, th, savedMode)
	w.SetContent(ctrl.buildContent())
	w.Show()

	ctrl.refreshState()
	a.Run()
}

type controller struct {
	app     fyne.App
	window  fyne.Window
	cfg     config.Config
	tr      i18n.Strings
	iconRes fyne.Resource
	theme   *stoodTheme

	client *releases.Client

	mu          sync.Mutex
	themeMode   ThemeMode
	installDir  string
	release     *releases.Release
	meta        *installer.VersionMetadata
	serverState installer.ServerState
	hwReport    hardware.Report
	browserList []browsers.BrowserInfo
	running     bool
	cancelFn    context.CancelFunc
	logsBuf     strings.Builder

	// Header
	statusBadge *widget.Label
	themeBtn    *widget.Button
	refreshBtn  *widget.Button

	// Server card
	serverStatusLbl *widget.Label
	serverErrLbl    *widget.Label
	hwSummaryLbl    *widget.Label
	installDirEntry *widget.Entry
	browseDirBtn    *widget.Button
	profileSelect   *widget.Select
	profileInfoLbl  *widget.Label
	profileWarnLbl  *widget.Label
	whisperBox      *fyne.Container
	modelSelect     *widget.Select
	actionBtn       *widget.Button
	uninstallBtn    *widget.Button
	cancelBtn       *widget.Button

	// Browser extension card
	browsersBox *fyne.Container

	// Progress & optional debug logs
	stepLbl       *widget.Label
	progressBar   *widget.ProgressBar
	progressInf   *widget.ProgressBarInfinite
	logsEntry     *widget.Entry
	logsAccordion *widget.Accordion
}

func newController(a fyne.App, w fyne.Window, cfg config.Config, tr i18n.Strings, iconRes fyne.Resource, th *stoodTheme, mode ThemeMode) *controller {
	return &controller{
		app:        a,
		window:     w,
		cfg:        cfg,
		tr:         tr,
		iconRes:    iconRes,
		theme:      th,
		themeMode:  mode,
		installDir: installer.ResolveInstallDir(cfg.InstallDir),
		client:     releases.NewClient(cfg.Repo, cfg.AppVersion),
	}
}

func (c *controller) currentEffectiveVariant() fyne.ThemeVariant {
	return c.theme.EffectiveVariant(c.app.Settings().ThemeVariant())
}

func (c *controller) themeButtonLabel() string {
	// Show sun when dark (click switches to light), moon when light (click switches to dark).
	if c.currentEffectiveVariant() == theme.VariantDark {
		return "☀"
	}
	return "☾"
}

func (c *controller) toggleTheme() {
	var next ThemeMode
	if c.currentEffectiveVariant() == theme.VariantDark {
		next = ThemeLight
	} else {
		next = ThemeDark
	}
	c.mu.Lock()
	c.themeMode = next
	c.mu.Unlock()

	c.theme.SetMode(next)
	c.app.Preferences().SetString("theme", string(next))
	c.app.Settings().SetTheme(c.theme)
	fyne.Do(func() {
		if c.themeBtn != nil {
			c.themeBtn.SetText(c.themeButtonLabel())
		}
		c.window.Content().Refresh()
	})
}

func (c *controller) profileLabel(profileID string, withRecommended bool) string {
	var base string
	switch hardware.NormalizeProfile(profileID) {
	case hardware.ProfileGPUBalanced:
		base = c.tr.ProfileGPUBalanced
	case hardware.ProfileGPUQuality:
		base = c.tr.ProfileGPUQuality
	default:
		base = c.tr.ProfileCPUFast
	}
	if withRecommended && c.hwReport.RecommendedProfile == hardware.NormalizeProfile(profileID) {
		return base + c.tr.ProfileRecommendedSuffix
	}
	return base
}

func (c *controller) profileOptions() []string {
	return []string{
		c.profileLabel(hardware.ProfileCPUFast, true),
		c.profileLabel(hardware.ProfileGPUBalanced, true),
		c.profileLabel(hardware.ProfileGPUQuality, true),
	}
}

func (c *controller) selectedProfile() string {
	if c.profileSelect == nil {
		return hardware.ProfileCPUFast
	}
	sel := c.profileSelect.Selected
	switch {
	case strings.HasPrefix(sel, c.tr.ProfileGPUQuality):
		return hardware.ProfileGPUQuality
	case strings.HasPrefix(sel, c.tr.ProfileGPUBalanced):
		return hardware.ProfileGPUBalanced
	default:
		return hardware.ProfileCPUFast
	}
}

func (c *controller) updateProfileUI() {
	if c.profileSelect == nil {
		return
	}
	profileID := c.selectedProfile()
	info := hardware.Info(profileID)

	if c.whisperBox != nil {
		if profileID == hardware.ProfileCPUFast {
			c.whisperBox.Show()
		} else {
			c.whisperBox.Hide()
		}
	}

	if c.profileInfoLbl != nil {
		note := fmt.Sprintf(c.tr.ProfileDiskSpaceNote, info.DiskSpaceGB)
		if info.AnonymousModels {
			note += " · " + c.tr.ProfileGPUAnonNote
		}
		c.profileInfoLbl.SetText(note)
	}

	if c.profileWarnLbl != nil {
		c.mu.Lock()
		hw := c.hwReport
		c.mu.Unlock()
		if info.RequiresGPU && !hw.MeetsRequirements(profileID) {
			if hw.PrimaryGPU == nil {
				c.profileWarnLbl.SetText(c.tr.ProfileGPUWarnNoGPU)
			} else {
				minGB := info.MinVRAMMB / 1024
				c.profileWarnLbl.SetText(fmt.Sprintf(c.tr.ProfileGPUWarnLowVRAM, minGB))
			}
			c.profileWarnLbl.Show()
		} else {
			c.profileWarnLbl.Hide()
		}
	}

	c.updateActionButtonLabel()
}

func (c *controller) updateActionButtonLabel() {
	if c.actionBtn == nil {
		return
	}
	c.mu.Lock()
	state := c.serverState
	meta := c.meta
	c.mu.Unlock()

	switch state {
	case installer.StateNotInstalled:
		c.actionBtn.SetText(c.tr.BtnInstallServer)
	case installer.StateUpdateAvailable:
		c.actionBtn.SetText(c.tr.BtnUpdateServer)
	default:
		if meta != nil && c.selectedProfile() != meta.EffectiveProfile() {
			c.actionBtn.SetText(c.tr.BtnSwitchProfile)
		} else {
			c.actionBtn.SetText(c.tr.BtnReinstallServer)
		}
	}
}

func (c *controller) modelOptions() []string {
	return []string{
		c.tr.ModelSmall,
		c.tr.ModelBase,
		c.tr.ModelTiny,
	}
}

func (c *controller) selectedModel() string {
	switch c.modelSelect.Selected {
	case c.tr.ModelTiny:
		return "tiny"
	case c.tr.ModelBase:
		return "base"
	default:
		return "small"
	}
}

func (c *controller) currentInstallDir() string {
	if c.installDirEntry != nil {
		if trimmed := strings.TrimSpace(c.installDirEntry.Text); trimmed != "" {
			return filepath.Clean(trimmed)
		}
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.installDir
}

func (c *controller) buildContent() fyne.CanvasObject {
	// Header: compact icon-only refresh button
	logo := canvas.NewImageFromResource(c.iconRes)
	logo.FillMode = canvas.ImageFillContain
	logo.SetMinSize(fyne.NewSize(38, 38))

	title := widget.NewLabelWithStyle(c.tr.AppTitle, fyne.TextAlignLeading, fyne.TextStyle{Bold: true})
	verLbl := widget.NewLabel(fmt.Sprintf(c.tr.InstallerVer, c.cfg.AppVersion))

	c.statusBadge = widget.NewLabel(c.tr.StatusChecking)
	c.themeBtn = widget.NewButton(c.themeButtonLabel(), func() {
		c.toggleTheme()
	})
	c.themeBtn.Importance = widget.LowImportance
	c.refreshBtn = widget.NewButtonWithIcon("", theme.ViewRefreshIcon(), func() {
		c.refreshState()
	})
	c.refreshBtn.Importance = widget.LowImportance

	headerLeft := container.NewHBox(container.NewCenter(logo), container.NewCenter(container.NewVBox(title, verLbl)))
	headerRight := container.NewCenter(container.NewHBox(
		container.NewCenter(c.statusBadge),
		container.NewCenter(c.themeBtn),
		container.NewCenter(c.refreshBtn),
	))
	header := container.NewBorder(nil, nil, headerLeft, headerRight)

	// Server Card: status, editable destination folder, transcription model, install button
	c.serverStatusLbl = widget.NewLabel(c.tr.StatusChecking)
	c.serverStatusLbl.TextStyle = fyne.TextStyle{Bold: true}

	c.serverErrLbl = widget.NewLabel("")
	c.serverErrLbl.Wrapping = fyne.TextWrapWord
	c.serverErrLbl.Hide()

	c.hwSummaryLbl = widget.NewLabel("")
	c.hwSummaryLbl.Wrapping = fyne.TextWrapWord
	c.hwSummaryLbl.TextStyle = fyne.TextStyle{Italic: true}
	c.hwSummaryLbl.Hide()

	c.installDirEntry = widget.NewEntry()
	c.installDirEntry.SetText(c.installDir)
	c.installDirEntry.OnSubmitted = func(_ string) {
		c.refreshState()
	}

	c.browseDirBtn = widget.NewButton(c.tr.BtnBrowseFolder, func() {
		dialog.NewFolderOpen(func(uri fyne.ListableURI, err error) {
			if err != nil || uri == nil {
				return
			}
			chosen := filepath.Clean(uri.Path())
			c.mu.Lock()
			c.installDir = chosen
			c.mu.Unlock()
			c.installDirEntry.SetText(chosen)
			c.refreshState()
		}, c.window).Show()
	})
	pathRow := container.NewBorder(nil, nil, nil, c.browseDirBtn, c.installDirEntry)

	c.profileSelect = widget.NewSelect(c.profileOptions(), func(_ string) {
		c.updateProfileUI()
	})
	c.profileSelect.SetSelected(c.profileLabel(hardware.ProfileCPUFast, false))

	c.profileInfoLbl = widget.NewLabel("")
	c.profileInfoLbl.Wrapping = fyne.TextWrapWord

	c.profileWarnLbl = widget.NewLabel("")
	c.profileWarnLbl.Wrapping = fyne.TextWrapWord
	c.profileWarnLbl.Importance = widget.WarningImportance
	c.profileWarnLbl.Hide()

	c.modelSelect = widget.NewSelect(c.modelOptions(), nil)
	c.modelSelect.SetSelected(c.tr.ModelSmall)
	c.whisperBox = container.NewVBox(
		widget.NewLabel(c.tr.ModelLabel),
		c.modelSelect,
	)

	c.actionBtn = widget.NewButton(c.tr.BtnInstallServer, func() {
		c.startInstall()
	})
	c.actionBtn.Importance = widget.HighImportance
	c.actionBtn.Disable()

	c.uninstallBtn = widget.NewButton(c.tr.BtnUninstallServer, func() {
		c.confirmUninstall()
	})
	c.uninstallBtn.Importance = widget.DangerImportance
	c.uninstallBtn.Disable()
	c.uninstallBtn.Hide()

	c.cancelBtn = widget.NewButton(c.tr.BtnCancel, func() {
		c.cancelRunning()
	})
	c.cancelBtn.Disable()
	c.cancelBtn.Hide()

	serverForm := container.NewVBox(
		c.serverStatusLbl,
		c.serverErrLbl,
		c.hwSummaryLbl,
		widget.NewLabel(c.tr.ServerInstallPathLabel),
		pathRow,
		widget.NewLabel(c.tr.ProfileLabel),
		c.profileSelect,
		c.profileInfoLbl,
		c.profileWarnLbl,
		c.whisperBox,
		container.NewHBox(c.actionBtn, c.uninstallBtn, c.cancelBtn),
	)
	serverCard := widget.NewCard(c.tr.ServerSectionTitle, "", serverForm)

	// Browser Extension Card: detected browsers + status + Web Store link OR Register button
	c.browsersBox = container.NewVBox()
	extCard := widget.NewCard(c.tr.ExtensionSectionTitle, "", c.browsersBox)

	// Progress indicator (minimal)
	c.stepLbl = widget.NewLabel("")
	c.stepLbl.Wrapping = fyne.TextWrapWord

	c.progressBar = widget.NewProgressBar()
	c.progressBar.Min = 0
	c.progressBar.Max = 1
	c.progressBar.Hide()

	c.progressInf = widget.NewProgressBarInfinite()
	c.progressInf.Hide()

	items := []fyne.CanvasObject{
		header,
		widget.NewSeparator(),
		serverCard,
		extCard,
		c.stepLbl,
		c.progressBar,
		c.progressInf,
	}

	// Debug logs ONLY when launched with --debug
	if c.cfg.Debug {
		c.logsEntry = widget.NewMultiLineEntry()
		c.logsEntry.TextStyle = fyne.TextStyle{Monospace: true}
		c.logsEntry.SetMinRowsVisible(7)
		c.logsEntry.Wrapping = fyne.TextWrapBreak
		c.logsEntry.OnChanged = func(s string) {
			c.mu.Lock()
			want := c.logsBuf.String()
			c.mu.Unlock()
			if s != want {
				c.logsEntry.SetText(want)
			}
		}

		copyLogsBtn := widget.NewButtonWithIcon(c.tr.BtnCopyLogs, theme.ContentCopyIcon(), func() {
			c.mu.Lock()
			text := c.logsBuf.String()
			c.mu.Unlock()
			c.window.Clipboard().SetContent(text)
			c.setStep(c.tr.LogsCopied)
		})
		logsBox := container.NewBorder(nil, container.NewHBox(copyLogsBtn), nil, nil, c.logsEntry)
		c.logsAccordion = widget.NewAccordion(widget.NewAccordionItem(c.tr.LogsAccordionTitle, logsBox))
		items = append(items, c.logsAccordion)
	}

	main := container.NewVBox(items...)
	return container.NewPadded(main)
}

func (c *controller) setStep(text string) {
	fyne.Do(func() {
		c.stepLbl.SetText(text)
	})
}

func (c *controller) appendLog(line string) {
	if !c.cfg.Debug {
		return
	}
	c.mu.Lock()
	c.logsBuf.WriteString(line)
	c.logsBuf.WriteByte('\n')
	text := c.logsBuf.String()
	c.mu.Unlock()

	fyne.Do(func() {
		if c.logsEntry != nil {
			c.logsEntry.SetText(text)
			c.logsEntry.CursorRow = strings.Count(text, "\n")
		}
	})
}

func (c *controller) setRunning(active bool, indeterminate bool) {
	c.mu.Lock()
	c.running = active
	c.mu.Unlock()

	fyne.Do(func() {
		if active {
			c.actionBtn.Disable()
			c.uninstallBtn.Disable()
			c.refreshBtn.Disable()
			c.installDirEntry.Disable()
			c.browseDirBtn.Disable()
			if c.profileSelect != nil {
				c.profileSelect.Disable()
			}
			c.modelSelect.Disable()
			c.cancelBtn.Show()
			c.cancelBtn.Enable()
			if indeterminate {
				c.progressBar.Hide()
				c.progressInf.Show()
				c.progressInf.Start()
			} else {
				c.progressInf.Stop()
				c.progressInf.Hide()
				c.progressBar.SetValue(0)
				c.progressBar.Show()
			}
		} else {
			c.progressInf.Stop()
			c.progressInf.Hide()
			c.progressBar.Hide()
			c.cancelBtn.Disable()
			c.cancelBtn.Hide()
			c.refreshBtn.Enable()
			c.installDirEntry.Enable()
			c.browseDirBtn.Enable()
			if c.profileSelect != nil {
				c.profileSelect.Enable()
			}
			c.modelSelect.Enable()
			c.mu.Lock()
			hasRel := c.release != nil
			isInstalled := c.serverState != installer.StateNotInstalled
			c.mu.Unlock()
			if hasRel {
				c.actionBtn.Enable()
			}
			if isInstalled {
				c.uninstallBtn.Show()
				c.uninstallBtn.Enable()
			} else {
				c.uninstallBtn.Disable()
				c.uninstallBtn.Hide()
			}
		}
	})
}

func (c *controller) cancelRunning() {
	c.mu.Lock()
	cancel := c.cancelFn
	c.mu.Unlock()
	if cancel != nil {
		cancel()
	}
}

func (c *controller) refreshState() {
	dir := c.currentInstallDir()
	c.mu.Lock()
	c.installDir = dir
	c.mu.Unlock()

	c.setStep(c.tr.StepCheckingStatus)
	fyne.Do(func() {
		c.statusBadge.SetText(c.tr.StatusChecking)
		c.serverErrLbl.Hide()
	})

	go func() {
		meta, metaErr := installer.ReadMetadata(dir)
		if metaErr != nil {
			c.appendLog(fmt.Sprintf("[warn] metadata: %v", metaErr))
		}

		browserList := browsers.Detect(c.cfg.CWSExtensionID)
		hwReport := hardware.Detect(context.Background())

		var rel *releases.Release
		var relErr error
		if c.cfg.LocalReleaseDir != "" {
			rel, relErr = releases.LoadLocalRelease(c.cfg.LocalReleaseDir)
		} else {
			ctx, cancel := context.WithTimeout(context.Background(), 20_000_000_000)
			rel, relErr = c.client.FetchLatest(ctx)
			cancel()
		}

		latestVer := ""
		if rel != nil {
			latestVer = rel.Version
		}
		state := installer.EvaluateState(meta, latestVer)

		c.mu.Lock()
		c.meta = meta
		c.release = rel
		c.serverState = state
		c.hwReport = hwReport
		c.browserList = browserList
		c.mu.Unlock()

		fyne.Do(func() {
			c.renderState(meta, rel, relErr, state, hwReport, browserList)
		})
	}()
}

func (c *controller) renderState(
	meta *installer.VersionMetadata,
	rel *releases.Release,
	relErr error,
	state installer.ServerState,
	hwReport hardware.Report,
	browserList []browsers.BrowserInfo,
) {
	if c.hwSummaryLbl != nil {
		summary := hwReport.SummaryText(c.tr.HardwareNoGPU)
		recLabel := c.profileLabel(hwReport.RecommendedProfile, false)
		c.hwSummaryLbl.SetText(fmt.Sprintf(c.tr.HardwareDetectedLabel, summary, recLabel))
		c.hwSummaryLbl.Show()
	}

	if c.profileSelect != nil {
		c.profileSelect.Options = c.profileOptions()
		targetProfile := hwReport.RecommendedProfile
		if meta != nil {
			targetProfile = meta.EffectiveProfile()
		}
		c.profileSelect.SetSelected(c.profileLabel(targetProfile, true))
		c.profileSelect.Refresh()
	}

	if meta != nil {
		switch meta.WhisperModel {
		case "tiny":
			c.modelSelect.SetSelected(c.tr.ModelTiny)
		case "base":
			c.modelSelect.SetSelected(c.tr.ModelBase)
		case "small":
			c.modelSelect.SetSelected(c.tr.ModelSmall)
		}
	}

	switch state {
	case installer.StateNotInstalled:
		c.serverStatusLbl.SetText(c.tr.ServerNotInstalled)
		c.statusBadge.SetText(c.tr.StatusMissing)
	case installer.StateUpdateAvailable:
		c.serverStatusLbl.SetText(fmt.Sprintf(c.tr.ServerUpdateAvailable, meta.Version, rel.Version))
		c.statusBadge.SetText(c.tr.StatusUpdate)
	default:
		profLabel := c.profileLabel(meta.EffectiveProfile(), false)
		if rel == nil {
			c.serverStatusLbl.SetText(fmt.Sprintf(c.tr.ServerLatestUnknown, meta.Version, profLabel))
			c.statusBadge.SetText(c.tr.StatusError)
		} else {
			c.serverStatusLbl.SetText(fmt.Sprintf(c.tr.ServerInstalled, meta.Version, profLabel))
			c.statusBadge.SetText(c.tr.StatusReady)
		}
	}
	c.updateProfileUI()

	if relErr != nil {
		c.serverErrLbl.SetText(fmt.Sprintf(c.tr.ServerReleaseErrorNote, relErr.Error()))
		c.serverErrLbl.Show()
		c.actionBtn.Disable()
		if meta == nil {
			c.statusBadge.SetText(c.tr.StatusError)
		}
	} else {
		c.serverErrLbl.Hide()
		c.actionBtn.Enable()
	}

	// Browser Extension card: only browsers, detected/not detected, Web Store link OR Register button
	serverInstalled := state != installer.StateNotInstalled
	if serverInstalled {
		c.uninstallBtn.Show()
		c.uninstallBtn.Enable()
	} else {
		c.uninstallBtn.Disable()
		c.uninstallBtn.Hide()
	}
	installed := browsers.InstalledOnly(browserList)
	c.browsersBox.Objects = nil

	if len(installed) == 0 {
		c.browsersBox.Add(widget.NewLabel(c.tr.NoBrowsersDetected))
	} else {
		for _, b := range installed {
			browser := b
			statusText := c.tr.ExtensionNotDetected
			if browser.ExtensionInstalled {
				statusText = c.tr.ExtensionInstalled
			}
			rowLabel := widget.NewLabel(fmt.Sprintf("%s — %s", browser.Name, statusText))

			var trailing fyne.CanvasObject
			if browser.ExtensionInstalled {
				regBtn := widget.NewButton(c.tr.BtnRegister, func() {
					c.startRegisterBrowser(browser)
				})
				if !serverInstalled || c.cfg.CWSExtensionID == "" {
					regBtn.Disable()
				}
				trailing = regBtn
			} else if c.cfg.CWSURL != "" {
				storeBtn := widget.NewButton(c.tr.BtnOpenWebStore, func() {
					if err := browsers.OpenURL(browser, c.cfg.CWSURL); err != nil {
						c.appendLog(fmt.Sprintf("[warn] open %s: %v", browser.Name, err))
					}
				})
				trailing = storeBtn
			}

			if trailing != nil {
				c.browsersBox.Add(container.NewBorder(nil, nil, nil, trailing, rowLabel))
			} else {
				c.browsersBox.Add(rowLabel)
			}
		}
		if c.cfg.CWSURL == "" {
			hint := widget.NewLabel(c.tr.ExtensionCWSPendingShort)
			hint.TextStyle = fyne.TextStyle{Italic: true}
			c.browsersBox.Add(hint)
		}
	}
	c.browsersBox.Refresh()

	c.setStep("")
}

func (c *controller) startRegisterBrowser(browser browsers.BrowserInfo) {
	c.mu.Lock()
	if c.running {
		c.mu.Unlock()
		return
	}
	installDir := c.installDir
	ctx, cancel := context.WithCancel(context.Background())
	c.cancelFn = cancel
	c.mu.Unlock()

	c.setRunning(true, true)
	c.setStep(fmt.Sprintf(c.tr.StepRegistering, browser.Name))

	go func() {
		defer func() {
			c.mu.Lock()
			c.cancelFn = nil
			c.mu.Unlock()
			c.setRunning(false, false)
		}()

		if err := runner.RunRegisterHost(ctx, installDir, c.cfg.CWSExtensionID, c.appendLog); err != nil {
			c.appendLog(fmt.Sprintf("[error] register %s: %v", browser.Name, err))
			c.setStep(fmt.Sprintf(c.tr.ExtensionRegisterError, browser.Name, err.Error()))
			return
		}
		c.setStep(fmt.Sprintf(c.tr.ExtensionRegisteredOK, browser.Name))
	}()
}

func (c *controller) startInstall() {
	installDir := c.currentInstallDir()

	c.mu.Lock()
	rel := c.release
	if c.running || rel == nil {
		c.mu.Unlock()
		return
	}
	c.installDir = installDir
	ctx, cancel := context.WithCancel(context.Background())
	c.cancelFn = cancel
	c.mu.Unlock()

	model := c.selectedModel()
	profile := c.selectedProfile()

	c.setRunning(true, false)
	if c.cfg.Debug && c.logsAccordion != nil {
		fyne.Do(func() {
			c.logsAccordion.Open(0)
		})
	}

	go func() {
		defer func() {
			c.mu.Lock()
			c.cancelFn = nil
			c.mu.Unlock()
			c.setRunning(false, false)
		}()

		c.setStep(c.tr.StepFetchingRelease)
		sums, err := c.client.FetchChecksums(ctx, rel)
		if err != nil {
			c.fail(err)
			return
		}

		asset, err := rel.ServerAsset(runtime.GOOS)
		if err != nil {
			c.fail(err)
			return
		}
		expectedHash, ok := sums[asset.Name]
		if !ok {
			c.fail(fmt.Errorf("missing SHA-256 entry for %s in SHA256SUMS.txt", asset.Name))
			return
		}

		tmpDir, err := os.MkdirTemp("", "stood-dub-dl-*")
		if err != nil {
			c.fail(err)
			return
		}
		defer os.RemoveAll(tmpDir)

		archivePath := filepath.Join(tmpDir, asset.Name)
		c.setStep(c.tr.StepDownloadingServer)
		c.appendLog(fmt.Sprintf("[installer] Downloading/copying %s…", asset.Name))
		err = c.client.DownloadAsset(ctx, asset, archivePath, func(done, total int64) {
			if total > 0 {
				frac := float64(done) / float64(total)
				fyne.Do(func() {
					c.progressBar.SetValue(frac)
				})
			}
		})
		if err != nil {
			c.fail(err)
			return
		}

		c.setStep(c.tr.StepVerifyingChecksum)
		c.appendLog(fmt.Sprintf("[installer] Verifying SHA-256 for %s…", asset.Name))
		if err := releases.VerifySHA256(archivePath, expectedHash); err != nil {
			c.fail(err)
			return
		}
		c.appendLog("[installer] SHA-256 OK.")

		stopScript := runner.StopScriptPath(runtime.GOOS, installDir)
		if _, err := os.Stat(stopScript); err == nil {
			c.appendLog("[installer] Stopping existing server before update…")
			if err := runner.RunStop(ctx, installDir, c.appendLog); err != nil {
				c.appendLog(fmt.Sprintf("[warn] stop before update: %v", err))
			}
		}

		c.setStep(c.tr.StepExtractingServer)
		c.appendLog(fmt.Sprintf("[installer] Extracting to %s…", installDir))
		if err := installer.InstallServerFromArchive(archivePath, installDir); err != nil {
			c.fail(err)
			return
		}

		c.setStep(c.tr.StepRunningInstaller)
		c.setRunning(true, true)

		opts := runner.InstallOptions{
			ServerDir:      installDir,
			Profile:        profile,
			LowVRAM:        "auto",
			WhisperModel:   model,
			AutoStart:      true,
			CWSExtensionID: c.cfg.CWSExtensionID,
		}
		if err := runner.RunInstall(ctx, opts, c.appendLog); err != nil {
			c.fail(err)
			return
		}

		c.setStep(c.tr.StepSavingMetadata)
		meta := installer.VersionMetadata{
			Version:      rel.Version,
			WhisperModel: model,
			Profile:      profile,
			AutoStart:    true,
			InstallDir:   installDir,
		}
		if err := installer.WriteMetadata(installDir, meta); err != nil {
			c.fail(err)
			return
		}

		c.appendLog("[installer] " + c.tr.StepDone)
		c.setStep(c.tr.StepDone)
		c.refreshState()
	}()
}

func (c *controller) confirmUninstall() {
	installDir := c.currentInstallDir()
	c.mu.Lock()
	running := c.running
	c.mu.Unlock()
	if running {
		return
	}

	msg := widget.NewLabel(fmt.Sprintf(c.tr.UninstallConfirmBody, installDir))
	msg.Wrapping = fyne.TextWrapWord
	purgeCheck := widget.NewCheck(c.tr.UninstallPurgeModelsCheck, nil)

	content := container.NewVBox(msg, purgeCheck)
	dlg := dialog.NewCustomConfirm(
		c.tr.UninstallConfirmTitle,
		c.tr.BtnConfirmUninstall,
		c.tr.BtnCancel,
		content,
		func(confirmed bool) {
			if confirmed {
				c.startUninstall(purgeCheck.Checked)
			}
		},
		c.window,
	)
	dlg.Resize(fyne.NewSize(460, 220))
	dlg.Show()
}

func (c *controller) startUninstall(purgeModels bool) {
	installDir := c.currentInstallDir()

	c.mu.Lock()
	if c.running {
		c.mu.Unlock()
		return
	}
	c.installDir = installDir
	ctx, cancel := context.WithCancel(context.Background())
	c.cancelFn = cancel
	c.mu.Unlock()

	c.setRunning(true, true)
	if c.cfg.Debug && c.logsAccordion != nil {
		fyne.Do(func() {
			c.logsAccordion.Open(0)
		})
	}

	go func() {
		defer func() {
			c.mu.Lock()
			c.cancelFn = nil
			c.mu.Unlock()
			c.setRunning(false, false)
		}()

		c.setStep(c.tr.StepUninstallingServer)
		scriptPath := runner.UninstallScriptPath(runtime.GOOS, installDir)
		if _, err := os.Stat(scriptPath); err == nil {
			c.appendLog(fmt.Sprintf("[installer] Running uninstall script (purgeModels=%v)…", purgeModels))
			opts := runner.UninstallOptions{
				ServerDir:  installDir,
				RemoveVenv: true,
				PurgeCache: purgeModels,
			}
			if err := runner.RunUninstall(ctx, opts, c.appendLog); err != nil {
				c.fail(err)
				return
			}
		} else {
			c.appendLog(fmt.Sprintf("[warn] uninstall script not found at %s; cleaning directory directly", scriptPath))
		}

		c.setStep(c.tr.StepCleaningFiles)
		c.appendLog(fmt.Sprintf("[installer] Removing %s…", installDir))
		if err := installer.RemoveInstallation(installDir); err != nil {
			c.fail(err)
			return
		}

		c.appendLog("[installer] " + c.tr.StepUninstalled)
		c.setStep(c.tr.StepUninstalled)
		c.refreshState()
	}()
}

func (c *controller) fail(err error) {
	if err == context.Canceled {
		c.appendLog("[installer] " + c.tr.StepCancelled)
		c.setStep(c.tr.StepCancelled)
		return
	}
	c.appendLog(fmt.Sprintf("[error] %v", err))
	c.setStep(fmt.Sprintf(c.tr.StepFailed, err.Error()))
}
