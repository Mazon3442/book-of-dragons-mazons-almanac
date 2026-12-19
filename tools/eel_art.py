"""Generate eel and repellent textures from painted source art."""
import json
from pathlib import Path

from PIL import Image, ImageColor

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


def generate():
    images = {'entity/eel.png': painted_art('eel_skin', (32, 32)), 'item/eel.png': raw_eel(),
              'item/eel_spawn_egg.png': painted_art('eel_spawn_egg'),
              'item/eel_bucket.png': painted_art('eel_bucket'),
              'item/dragon_repellent.png': painted_art('dragon_repellent'),
              'block/dragon_repellent_block.png': painted_art('dragon_repellent_block'),
              'block/dragon_repellent_block_top.png': painted_art('dragon_repellent_block_top')}
    for path, image in images.items():
        assert image.mode == 'RGBA' and set(image.getchannel('A').getdata()) <= {0, 255}
        image.save(ASSETS / 'textures' / path)


if __name__ == '__main__':
    generate()
