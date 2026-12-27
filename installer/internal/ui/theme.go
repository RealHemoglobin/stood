package ui

import (
	"image/color"

	"fyne.io/fyne/v2"
	"fyne.io/fyne/v2/theme"
)

// stoodTheme applies Stood Dub's Teal accent while honoring the OS light/dark preference.
type stoodTheme struct{}

var (
	tealLight = color.NRGBA{R: 0x0F, G: 0x76, B: 0x6E, A: 0xFF} // #0F766E
	tealDark  = color.NRGBA{R: 0x14, G: 0xB8, B: 0xA6, A: 0xFF} // #14B8A6
	hoverTeal = color.NRGBA{R: 0x0D, G: 0x94, B: 0x88, A: 0xFF} // #0D9488
)

func (t *stoodTheme) Color(name fyne.ThemeColorName, variant fyne.ThemeVariant) color.Color {
	switch name {
	case theme.ColorNamePrimary:
		if variant == theme.VariantLight {
			return tealLight
		}
		return tealDark
	case theme.ColorNameFocus:
		return tealDark
	case theme.ColorNameSelection:
		return color.NRGBA{R: 0x14, G: 0xB8, B: 0xA6, A: 0x44}
	case theme.ColorNameHover:
		if variant == theme.VariantLight {
			return color.NRGBA{R: 0x0F, G: 0x76, B: 0x6E, A: 0x1A}
		}
		return color.NRGBA{R: 0x14, G: 0xB8, B: 0xA6, A: 0x22}
	case theme.ColorNameHyperlink:
		return hoverTeal
	}
	return theme.DefaultTheme().Color(name, variant)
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
