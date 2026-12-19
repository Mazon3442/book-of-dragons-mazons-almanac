"""Generate eel and repellent textures from painted and vanilla materials."""
import json
from pathlib import Path

from PIL import Image, ImageColor, ImageDraw
from native_item_art import texture, shade

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/bodaddon'


def color(value):
    return ImageColor.getrgb(value) + (255,)


def raw_eel():
    spec = json.loads((ROOT / 'tools/eel_item.json').read_text())
    assert len(spec['grid']) == 16 and all(len(row) == 16 for row in spec['grid'])
    image = Image.new('RGBA', (16, 16))
    for y, row in enumerate(spec['grid']):
        for x, glyph in enumerate(row):
            if glyph != '.':
                image.putpixel((x, y), color(spec['palette'][glyph]))
    return image


def painted_art(name, size=(16, 16)):
    with Image.open(ROOT / 'tools/art' / f'{name}.png') as source:
        if source.format != 'PNG' or source.size != size or source.mode != 'RGBA':
            raise ValueError(f'{name} artwork must be a {size[0]}x{size[1]} RGBA PNG.')
        return source.copy()


def repellent_face(top=False):
    # A slatted timber crate with narrow openings onto the packed moss and roots.
    moss = texture('block/moss_block')
    wood = texture('block/spruce_planks')
    image = wood.copy()
    draw = ImageDraw.Draw(moss)
    roots = [[(5, 3), (6, 5), (5, 8), (6, 12)], [(10, 3), (9, 7), (10, 10), (9, 12)]]
    for path in roots:
        draw.line(path, fill='#ad814b', width=1)
    for y in range(16):
        for x in range(16):
            inset = 2 <= x <= 13 and 2 <= y <= 13
            if inset and x in (5, 6, 9, 10):
                image.putpixel((x, y), shade(moss.getpixel((x, y)), .68))
            else:
                # Rotate plank grain to follow the vertical boards and corner posts.
                light = 1.12 if x in (2, 7, 11) else .72 if x in (4, 8, 13) else .94
                if not inset:
                    light = 1.35 if y in (0, 14) or x == 0 else .65 if y in (1, 15) or x == 15 else 1.05
                image.putpixel((x, y), shade(wood.getpixel((y, x)), light))
    # Broad diagonal face brace; the lid uses straight end rails instead.
    if not top:
        for y in range(2, 14):
            for x in range(2, 14):
                diagonal = x + y
                if 14 <= diagonal <= 16:
                    light = 1.4 if diagonal == 14 else .69 if diagonal == 16 else 1.18
                    image.putpixel((x, y), shade(wood.getpixel((x, y)), light))
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):
        image.putpixel((x, y), color('#34332d'))
    if not top:
        for x, y in ((3, 12), (12, 3)):
            image.putpixel((x, y), color('#b5b19b'))
    return image


def generate():
    images = {'entity/eel.png': painted_art('eel_skin', (32, 32)), 'item/eel.png': raw_eel(),
              'item/eel_spawn_egg.png': painted_art('eel_spawn_egg'),
              'item/eel_bucket.png': painted_art('eel_bucket'),
              'item/dragon_repellent.png': painted_art('dragon_repellent'),
              'block/dragon_repellent_block.png': repellent_face(),
              'block/dragon_repellent_block_top.png': repellent_face(top=True)}
    for path, image in images.items():
        assert image.mode == 'RGBA' and set(image.getchannel('A').getdata()) <= {0, 255}
        image.save(ASSETS / 'textures' / path)


if __name__ == '__main__':
    generate()
