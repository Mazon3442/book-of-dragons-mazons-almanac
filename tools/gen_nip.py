"""Install the supplied diagonal grass-bundle artwork and its matching status icon."""
import json
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "src/main/resources"


def main():
    source = ROOT / "tools/art/dragon_nip.png"
    im = Image.open(source).convert("RGBA")
    if im.size != (16, 16):
        raise ValueError("Dragon nip source artwork must be 16x16.")
    for path in ["assets/bodaddon/textures/item/dragon_nip.png", "assets/bodaddon/textures/mob_effect/calmed.png"]:
        dest = RES / path
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_bytes(source.read_bytes())
    model = RES / "assets/bodaddon/models/item/dragon_nip.json"
    model.write_text(json.dumps({"parent": "minecraft:item/generated", "textures": {"layer0": "bodaddon:item/dragon_nip"}}, indent=2) + "\n")
    preview = ROOT / ".scratch/dragon_nip_preview.png"
    preview.parent.mkdir(parents=True, exist_ok=True)
    im.resize((128, 128), Image.Resampling.NEAREST).save(preview)
    print(preview)


if __name__ == "__main__":
    main()
