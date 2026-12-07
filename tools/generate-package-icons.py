"""Rebuild original Composer icons (development-only: Inkscape and Pillow)."""
from io import BytesIO
from pathlib import Path
import subprocess
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ICONS = ROOT / "packaging/icons"
WINDOW = ROOT / "studio-resources/icons"
SIZES = (16, 32, 48, 64, 128, 256)

def render(name, size):
    with BytesIO(subprocess.check_output(["inkscape", str(ICONS / f"{name}.svg"),
                             "--export-type=png", "--export-filename=-",
                             f"--export-width={size}", f"--export-height={size}"])) as stream:
        return Image.open(stream).convert("RGBA")

def main():
    WINDOW.mkdir(parents=True, exist_ok=True)
    for size in SIZES:
        render("composer", size).save(WINDOW / f"composer-{size}.png", optimize=True)
    for name in ("composer", "project"):
        render(name, 256).save(ICONS / f"{name}.png", optimize=True)
        render(name, 256).save(ICONS / f"{name}.ico", sizes=[(s,s) for s in SIZES])
        render(name, 1024).save(ICONS / f"{name}.icns")
        
if __name__ == "__main__":
    main()
