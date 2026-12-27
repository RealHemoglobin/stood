#!/usr/bin/env python3
"""Generate Chrome Web Store graphic assets for Stood Dub.

Produces 24-bit RGB PNGs (no alpha channel) matching CWS requirements:
- specs/chrome-web-store-assets/icon-128x128.png (128x128)
- specs/chrome-web-store-assets/promo-small-440x280-es.png (440x280)
- specs/chrome-web-store-assets/promo-small-440x280-en.png (440x280)
- specs/chrome-web-store-assets/screenshots/screenshot-1-popup-1280x800.png (1280x800)
- specs/chrome-web-store-assets/screenshots/screenshot-2-sync-1280x800.png (1280x800)
- specs/chrome-web-store-assets/screenshots/screenshot-3-privacy-1280x800.png (1280x800)
"""

from __future__ import annotations

from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
OUT_DIR = ROOT / "specs" / "chrome-web-store-assets"
SHOTS_DIR = OUT_DIR / "screenshots"
ICON_SRC = ROOT / "extension" / "public" / "icons" / "icon-128.png"

# Brand palette matching extension/src/popup/popup.css
BG_DARK = (7, 27, 26)
BG_GRAD_END = (13, 62, 58)
SURFACE = (14, 40, 38)
SURFACE_ALT = (20, 54, 51)
BORDER = (34, 88, 83)
TEAL_BRIGHT = (45, 212, 191)
TEAL_MAIN = (13, 148, 136)
TEAL_DARK = (15, 118, 110)
TEXT = (236, 253, 249)
TEXT_MUTED = (140, 183, 177)
OK_BG = (14, 51, 34)
OK_TEXT = (134, 239, 172)


def load_font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    candidates = [
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
    ]
    for path in candidates:
        if Path(path).is_file():
            return ImageFont.truetype(path, size=size)
    return ImageFont.load_default()


def make_gradient(width: int, height: int, c1: tuple[int, int, int], c2: tuple[int, int, int]) -> Image.Image:
    img = Image.new("RGB", (width, height))
    draw = ImageDraw.Draw(img)
    for y in range(height):
        t = y / max(1, height - 1)
        r = int(c1[0] * (1 - t) + c2[0] * t)
        g = int(c1[1] * (1 - t) + c2[1] * t)
        b = int(c1[2] * (1 - t) + c2[2] * t)
        draw.line([(0, y), (width, y)], fill=(r, g, b))
    return img


def paste_logo(canvas: Image.Image, xy: tuple[int, int], size: int) -> None:
    logo = Image.open(ICON_SRC).convert("RGBA").resize((size, size), Image.Resampling.LANCZOS)
    canvas.paste(logo, xy, logo)


def draw_promo_tile(out_path: Path, tagline: str, badge: str) -> None:
    w, h = 440, 280
    img = make_gradient(w, h, BG_DARK, BG_GRAD_END)
    draw = ImageDraw.Draw(img)

    # Subtle decorative waveform bars
    bar_heights = [18, 34, 52, 28, 66, 44, 78, 36, 56, 24, 42, 30]
    bx = 300
    for i, bh in enumerate(bar_heights):
        x0 = bx + i * 10
        y0 = 140 - bh // 2
        draw.rounded_rectangle([x0, y0, x0 + 5, y0 + bh], radius=3, fill=(20, 120, 110))

    paste_logo(img, (28, 30), 64)

    font_title = load_font(34, bold=True)
    font_sub = load_font(16, bold=False)
    font_badge = load_font(12, bold=True)

    draw.text((106, 40), "Stood Dub", font=font_title, fill=TEXT)
    draw.text((30, 118), tagline, font=font_sub, fill=TEXT_MUTED)

    # Bottom pill badge
    draw.rounded_rectangle([28, 214, 246, 248], radius=17, fill=SURFACE_ALT, outline=TEAL_BRIGHT, width=1)
    draw.ellipse([42, 226, 52, 236], fill=TEAL_BRIGHT)
    draw.text((62, 223), badge, font=font_badge, fill=TEXT)

    img.save(out_path, format="PNG")


def draw_popup_card(draw: ImageDraw.ImageDraw, canvas: Image.Image, x: int, y: int) -> None:
    pw, ph = 360, 560
    draw.rounded_rectangle([x, y, x + pw, y + ph], radius=18, fill=SURFACE, outline=BORDER, width=2)
    paste_logo(canvas, (x + 22, y + 22), 42)
    draw.text((x + 76, y + 22), "Stood Dub", font=load_font(22, bold=True), fill=TEXT)
    draw.text((x + 76, y + 48), "Doblaje local en vivo", font=load_font(13), fill=TEXT_MUTED)

    # Online pill
    draw.rounded_rectangle([x + pw - 118, y + 28, x + pw - 20, y + 56], radius=14, fill=OK_BG)
    draw.ellipse([x + pw - 106, y + 38, x + pw - 98, y + 46], fill=OK_TEXT)
    draw.text((x + pw - 91, y + 34), "Conectado", font=load_font(12, bold=True), fill=OK_TEXT)

    # Language card
    cx, cy, cw, ch = x + 20, y + 88, pw - 40, 210
    draw.rounded_rectangle([cx, cy, cx + cw, cy + ch], radius=14, fill=BG_DARK, outline=BORDER, width=1)
    draw.text((cx + 16, cy + 16), "Idioma origen", font=load_font(12, bold=True), fill=TEXT_MUTED)
    draw.text((cx + 178, cy + 16), "Idioma destino", font=load_font(12, bold=True), fill=TEXT_MUTED)
    draw.rounded_rectangle([cx + 16, cy + 36, cx + 144, cy + 70], radius=8, fill=SURFACE_ALT, outline=BORDER)
    draw.text((cx + 28, cy + 45), "Auto-detectar", font=load_font(13), fill=TEXT)
    draw.rounded_rectangle([cx + 178, cy + 36, cx + 304, cy + 70], radius=8, fill=SURFACE_ALT, outline=BORDER)
    draw.text((cx + 190, cy + 45), "Español", font=load_font(13), fill=TEXT)

    # Volume slider
    draw.text((cx + 16, cy + 92), "Volumen original", font=load_font(12, bold=True), fill=TEXT_MUTED)
    draw.text((cx + 210, cy + 92), "Silenciado (0 %)", font=load_font(12, bold=True), fill=TEAL_BRIGHT)
    draw.rounded_rectangle([cx + 16, cy + 118, cx + cw - 16, cy + 124], radius=3, fill=SURFACE_ALT)
    draw.ellipse([cx + 12, cy + 113, cx + 28, cy + 129], fill=TEAL_BRIGHT)

    # Sync segmented control
    draw.text((cx + 16, cy + 146), "Sincronización de vídeo", font=load_font(12, bold=True), fill=TEXT_MUTED)
    draw.rounded_rectangle([cx + 16, cy + 168, cx + cw - 16, cy + 198], radius=9, fill=SURFACE_ALT, outline=BORDER)
    draw.rounded_rectangle([cx + 20, cy + 172, cx + 112, cy + 194], radius=6, fill=TEAL_DARK)
    draw.text((cx + 50, cy + 176), "Auto", font=load_font(12, bold=True), fill=TEXT)
    draw.text((cx + 128, cy + 176), "Sincronizado", font=load_font(12), fill=TEXT_MUTED)
    draw.text((cx + 236, cy + 176), "Directo", font=load_font(12), fill=TEXT_MUTED)

    # Active session card
    sy = y + 320
    draw.rounded_rectangle([x + 20, sy, x + pw - 20, sy + 96], radius=14, fill=(17, 67, 62), outline=TEAL_BRIGHT, width=1)
    draw.text((x + 36, sy + 16), "Doblando en vivo", font=load_font(13, bold=True), fill=TEAL_BRIGHT)
    draw.text((x + pw - 86, sy + 16), "1.82 s", font=load_font(12), fill=TEXT_MUTED)
    draw.text((x + 36, sy + 42), "Conferencia técnica — YouTube", font=load_font(13, bold=True), fill=TEXT)
    draw.text((x + 36, sy + 64), "“Bienvenidos a la demostración local…”", font=load_font(12), fill=TEXT_MUTED)

    # Primary button
    by = y + 436
    draw.rounded_rectangle([x + 20, by, x + pw - 134, by + 48], radius=12, fill=TEAL_MAIN)
    draw.text((x + 56, by + 14), "Activar doblaje", font=load_font(15, bold=True), fill=TEXT)
    draw.rounded_rectangle([x + pw - 124, by, x + pw - 20, by + 48], radius=12, fill=SURFACE_ALT, outline=BORDER)
    draw.text((x + pw - 108, by + 16), "Re-capturar", font=load_font(13, bold=True), fill=TEXT)

    # Footer
    draw.text((x + 84, y + ph - 36), "100 % local · Sin envío a la nube", font=load_font(12), fill=TEXT_MUTED)


def draw_screenshot_1(out_path: Path) -> None:
    w, h = 1280, 800
    img = make_gradient(w, h, BG_DARK, BG_GRAD_END)
    draw = ImageDraw.Draw(img)

    paste_logo(img, (86, 120), 72)
    draw.text((178, 124), "Stood Dub", font=load_font(48, bold=True), fill=TEXT)
    draw.text((86, 224), "Doblaje de vídeo en tiempo real\ncon clonación de voz local", font=load_font(34, bold=True), fill=TEXT)
    draw.text(
        (86, 336),
        "Traduce y dobla cualquier pestaña de vídeo con un clic.\nTodo se procesa en tu CPU (127.0.0.1) sin enviar audio a la nube.",
        font=load_font(20),
        fill=TEXT_MUTED,
    )

    bullets = [
        "Clonación de voz con muestra breve (~5 s)",
        "Sincronización inteligente Auto / Sincronizado / Directo",
        "Control de servidor en 1 clic vía Native Messaging",
        "100 % local · Sin cuentas, sin API keys, sin telemetría",
    ]
    by = 440
    for b in bullets:
        draw.ellipse([88, by + 6, 102, by + 20], fill=TEAL_BRIGHT)
        draw.text((118, by), b, font=load_font(20), fill=TEXT)
        by += 48

    draw_popup_card(draw, img, 820, 120)
    img.save(out_path, format="PNG")


def draw_screenshot_2(out_path: Path) -> None:
    w, h = 1280, 800
    img = make_gradient(w, h, BG_DARK, BG_GRAD_END)
    draw = ImageDraw.Draw(img)

    draw.text((86, 78), "Sincronización de vídeo y buffer inteligente", font=load_font(40, bold=True), fill=TEXT)
    draw.text((86, 138), "Alinea la imagen con el audio doblado o cambia a modo Directo para emisiones en vivo.", font=load_font(20), fill=TEXT_MUTED)

    modes = [
        ("Auto", "Detecta automáticamente directos,\nvídeos VOD, DRM o CORS.", TEAL_BRIGHT),
        ("Sincronizado", "Retiene frames en un buffer circular\npara cuadrar voz y vídeo.", TEAL_MAIN),
        ("Directo", "Sin buffer visual para livestreams\ncon latencia natural.", (94, 234, 212)),
    ]
    mx = 86
    for title, desc, accent in modes:
        draw.rounded_rectangle([mx, 230, mx + 340, 460], radius=18, fill=SURFACE, outline=accent, width=2)
        draw.rounded_rectangle([mx + 24, 256, mx + 160, 294], radius=10, fill=SURFACE_ALT)
        draw.text((mx + 40, 266), title, font=load_font(18, bold=True), fill=accent)
        draw.text((mx + 24, 330), desc, font=load_font(18), fill=TEXT)
        mx += 384

    # Offset bar illustration
    draw.rounded_rectangle([86, 520, 1194, 680], radius=18, fill=SURFACE, outline=BORDER, width=2)
    draw.text((126, 554), "Ajuste fino de offset manual (-2,0 s  a  +2,0 s)", font=load_font(24, bold=True), fill=TEXT)
    draw.rounded_rectangle([126, 616, 1154, 628], radius=6, fill=SURFACE_ALT)
    draw.rounded_rectangle([634, 616, 780, 628], radius=6, fill=TEAL_BRIGHT)
    draw.ellipse([762, 604, 798, 640], fill=TEXT, outline=TEAL_MAIN, width=4)
    draw.text((126, 644), "-2,0 s", font=load_font(14), fill=TEXT_MUTED)
    draw.text((624, 644), "0 ms", font=load_font(14, bold=True), fill=TEAL_BRIGHT)
    draw.text((1110, 644), "+2,0 s", font=load_font(14), fill=TEXT_MUTED)

    img.save(out_path, format="PNG")


def draw_screenshot_3(out_path: Path) -> None:
    w, h = 1280, 800
    img = make_gradient(w, h, BG_DARK, BG_GRAD_END)
    draw = ImageDraw.Draw(img)

    draw.text((86, 78), "Arquitectura 100 % local y privada", font=load_font(40, bold=True), fill=TEXT)
    draw.text((86, 138), "Todo ocurre dentro de tu equipo. Tu voz y tus vídeos nunca salen de localhost.", font=load_font(20), fill=TEXT_MUTED)

    steps = [
        ("1", "Pestaña Chromium", "Captura de audio\ncon tabCapture"),
        ("2", "WebSocket local", "127.0.0.1:8765\n(sin nube)"),
        ("3", "Pipeline IA CPU", "Whisper + CTranslate2\n+ NeuTTS Mini"),
        ("4", "Reproducción", "Voz doblada y\nclonada en vivo"),
    ]
    sx = 86
    for idx, (num, title, desc) in enumerate(steps):
        draw.rounded_rectangle([sx, 250, sx + 240, 470], radius=18, fill=SURFACE, outline=BORDER, width=2)
        draw.ellipse([sx + 24, 274, sx + 68, 318], fill=TEAL_MAIN)
        draw.text((sx + 39, 282), num, font=load_font(22, bold=True), fill=TEXT)
        draw.text((sx + 24, 342), title, font=load_font(20, bold=True), fill=TEXT)
        draw.text((sx + 24, 382), desc, font=load_font(16), fill=TEXT_MUTED)
        if idx < 3:
            draw.text((sx + 250, 340), "→", font=load_font(34, bold=True), fill=TEAL_BRIGHT)
        sx += 290

    draw.rounded_rectangle([86, 540, 1194, 680], radius=18, fill=SURFACE_ALT, outline=TEAL_BRIGHT, width=2)
    paste_logo(img, (124, 574), 72)
    draw.text((220, 576), "Instalación del servidor local en 1 clic", font=load_font(26, bold=True), fill=TEXT)
    draw.text((220, 616), "Windows: scripts\\install.bat  ·  Linux: ./scripts/install.sh  ·  github.com/RealHemoglobin/stood", font=load_font(18), fill=TEAL_BRIGHT)

    img.save(out_path, format="PNG")


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    SHOTS_DIR.mkdir(parents=True, exist_ok=True)

    # Copy verified 128x128 icon as 24-bit/RGBA PNG
    icon = Image.open(ICON_SRC).convert("RGBA")
    if icon.size != (128, 128):
        icon = icon.resize((128, 128), Image.Resampling.LANCZOS)
    icon.save(OUT_DIR / "icon-128x128.png", format="PNG")

    draw_promo_tile(
        OUT_DIR / "promo-small-440x280-es.png",
        "Doblaje local en tiempo real\ncon clonación de voz en tu CPU.",
        "100 % LOCAL · SIN NUBE",
    )
    draw_promo_tile(
        OUT_DIR / "promo-small-440x280-en.png",
        "Real-time local video dubbing\nwith voice cloning on your CPU.",
        "100% LOCAL · NO CLOUD",
    )

    draw_screenshot_1(SHOTS_DIR / "screenshot-1-popup-1280x800.png")
    draw_screenshot_2(SHOTS_DIR / "screenshot-2-sync-1280x800.png")
    draw_screenshot_3(SHOTS_DIR / "screenshot-3-privacy-1280x800.png")
    print(f"[OK] Generated Chrome Web Store assets in {OUT_DIR}")


if __name__ == "__main__":
    main()
