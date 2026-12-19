"""Install the painted poultice and generate vanilla-based jerky-strip treats."""
import io
from pathlib import Path
import zipfile
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "src/main/resources/assets/bodaddon/textures/item"


with zipfile.ZipFile(ROOT / "build/moddev/artifacts/neoforge-21.1.265-minecraft-resources-aka-client-extra.jar") as vanilla:
    def load(path):
        return Image.open(io.BytesIO(vanilla.read("assets/minecraft/textures/" + path + ".png"))).convert("RGBA")

    source = ROOT / "tools/art/dragon_poultice.png"
    with Image.open(source) as poultice:
        if poultice.size != (16, 16) or poultice.mode != "RGBA":
            raise ValueError("Dragon poultice artwork must be a 16x16 RGBA PNG.")
    (RES / "dragon_poultice.png").write_bytes(source.read_bytes())

    meat = load("item/cooked_beef")
    treat = Image.new("RGBA", (16, 16))
    strips = [
        [(1, 11), (6, 3), (8, 2), (9, 4), (4, 13), (2, 14)],
        [(6, 13), (11, 5), (13, 4), (14, 6), (10, 13), (8, 15)],
    ]
    for points in strips:
        mask = Image.new("L", (16, 16))
        ImageDraw.Draw(mask).polygon(points, fill=255)
        for y in range(16):
            for x in range(16):
                if not mask.getpixel((x, y)):
                    continue
                r, g, b, _ = meat.getpixel((5 + x % 5, 5 + y % 5))
                edge = any(not (0 <= x + dx < 16 and 0 <= y + dy < 16)
                           or not mask.getpixel((x + dx, y + dy)) for dx, dy in [(-1, 0), (1, 0)])
                light = 0.72 if edge else 1.20
                treat.putpixel((x, y), (min(255, round(r * 1.12 * light)), round(g * 0.72 * light),
                                       round(b * 0.65 * light), 255))
        draw = ImageDraw.Draw(treat)
        if points == strips[0]:
            draw.line([(3, 10), (5, 7), (7, 4)], fill="#c77d4b")
        else:
            draw.line([(9, 11), (11, 8), (12, 6)], fill="#b76b40")
    treat.save(RES / "dragon_treat.png")

print("Installed the dragon poultice and generated the dragon treat texture.")
