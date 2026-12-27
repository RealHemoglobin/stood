package ui

import (
	"image/color"
	"sync"

	"fyne.io/fyne/v2"
	"fyne.io/fyne/v2/theme"
)

// ThemeMode represents the user's explicit light/dark preference (or system default).
type ThemeMode string

const (
	ThemeSystem ThemeMode = "system"
	ThemeLight  ThemeMode = "light"
	ThemeDark   ThemeMode = "dark"
)

// stoodTheme applies Stood Dub's Teal accent, readable disabled/log contrast,
// and an optional manual Light/Dark override.
type stoodTheme struct {
	mu      sync.RWMutex
	variant fyne.ThemeVariant
	forced  bool
}

func newStoodTheme(mode ThemeMode) *stoodTheme {
	t := &stoodTheme{}
	t.SetMode(mode)
	return t
}

func (t *stoodTheme) SetMode(mode ThemeMode) {
	t.mu.Lock()
	defer t.mu.Unlock()
	switch mode {
	case ThemeLight:
		t.forced = true
		t.variant = theme.VariantLight
	case ThemeDark:
		t.forced = true
		t.variant = theme.VariantDark
	default:
		t.forced = false
	}
}

func (t *stoodTheme) EffectiveVariant(fallback fyne.ThemeVariant) fyne.ThemeVariant {
	t.mu.RLock()
	defer t.mu.RUnlock()
	if t.forced {
		return t.variant
	}
	return fallback
}

var (
	tealLight = color.NRGBA{R: 0x0F, G: 0x76, B: 0x6E, A: 0xFF} // #0F766E
	tealDark  = color.NRGBA{R: 0x14, G: 0xB8, B: 0xA6, A: 0xFF} // #14B8A6
	hoverTeal = color.NRGBA{R: 0x0D, G: 0x94, B: 0x88, A: 0xFF} // #0D9488

	disabledLight = color.NRGBA{R: 0x47, G: 0x55, B: 0x69, A: 0xFF} // #475569 slate-600
	disabledDark  = color.NRGBA{R: 0xCB, G: 0xD5, B: 0xE1, A: 0xFF} // #CBD5E1 slate-300
)

func (t *stoodTheme) Color(name fyne.ThemeColorName, variant fyne.ThemeVariant) color.Color {
	v := t.EffectiveVariant(variant)
	switch name {
	case theme.ColorNamePrimary:
		if v == theme.VariantLight {
			return tealLight
		}
		return tealDark
	case theme.ColorNameFocus:
		return tealDark
	case theme.ColorNameSelection:
		return color.NRGBA{R: 0x14, G: 0xB8, B: 0xA6, A: 0x44}
	case theme.ColorNameHover:
		if v == theme.VariantLight {
			return color.NRGBA{R: 0x0F, G: 0x76, B: 0x6E, A: 0x1A}
		}
		return color.NRGBA{R: 0x14, G: 0xB8, B: 0xA6, A: 0x22}
	case theme.ColorNameHyperlink:
		return hoverTeal
	case theme.ColorNameDisabled:
		if v == theme.VariantLight {
			return disabledLight
		}
		return disabledDark
	}
	return theme.DefaultTheme().Color(name, v)
}

func (t *stoodTheme) Font(style fyne.TextStyle) fyne.Resource {
	return theme.DefaultTheme().Font(style)
}

func (t *stoodTheme) Icon(name fyne.ThemeIconName) fyne.Resource {
	return theme.DefaultTheme().Icon(name)
}

func (t *stoodTheme) Size(name fyne.ThemeSizeName) float32 {
	switch name {
	case theme.SizeNamePadding:
		return 6
	case theme.SizeNameInnerPadding:
		return 8
	}
	return theme.DefaultTheme().Size(name)
}
