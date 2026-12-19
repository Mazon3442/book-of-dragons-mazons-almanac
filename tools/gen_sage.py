"""Generate sage tree resources from the project's Minecraft 1.21.1 schemas."""
import json
import argparse
from pathlib import Path
import zipfile
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "src/main/resources"
VANILLA = zipfile.ZipFile(ROOT / "build/moddev/artifacts/neoforge-21.1.265-minecraft-resources-aka-client-extra.jar")
parser = argparse.ArgumentParser(description=__doc__)
selection = parser.add_mutually_exclusive_group()
selection.add_argument("--leaves-only", dest="only", action="store_const", const=("sage_leaves", "sage_leaves_fruit"))
selection.add_argument("--fruit-only", dest="only", action="store_const", const=("sagefruit",))
selection.add_argument("--sapling-only", dest="only", action="store_const", const=("sage_sapling",))
ONLY = parser.parse_args().only


def write(path, value):
    if ONLY:
        return
    target = RES / path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")


def vanilla(path):
    return json.loads(VANILLA.read(path))


# The tree itself is the hand-built structure data/bodaddon/structure/sage_tree.nbt, placed by SageTreeFeature.
write("data/bodaddon/worldgen/configured_feature/sage_tree.json", {"type": "bodaddon:sage_tree", "config": {}})
write("data/bodaddon/worldgen/placed_feature/sage_tree.json", {
    "feature": "bodaddon:sage_tree",
    "placement": [
        {"type": "minecraft:rarity_filter", "chance": 40},
        {"type": "minecraft:in_square"},
        {"type": "minecraft:surface_water_depth_filter", "max_water_depth": 0},
        {"type": "minecraft:heightmap", "heightmap": "OCEAN_FLOOR"},
        {"type": "minecraft:block_predicate_filter", "predicate": {
            "type": "minecraft:would_survive", "state": {"Name": "bodaddon:sage_sapling"}}},
        {"type": "minecraft:biome"},
    ],
})
write("data/bodaddon/tags/worldgen/biome/has_sage_tree.json", {"replace": False, "values": [
    "minecraft:forest", "minecraft:flower_forest", "minecraft:birch_forest",
    "minecraft:old_growth_birch_forest", "minecraft:dark_forest",
]})
write("data/bodaddon/neoforge/biome_modifier/add_sage_trees.json", {
    "type": "neoforge:add_features", "biomes": "#bodaddon:has_sage_tree",
    "features": "bodaddon:sage_tree", "step": "vegetal_decoration",
})

loot = vanilla("data/minecraft/loot_table/blocks/oak_leaves.json")
loot = json.loads(json.dumps(loot).replace("minecraft:oak_leaves", "bodaddon:sage_leaves")
                  .replace("minecraft:oak_sapling", "bodaddon:sage_sapling")
                  .replace("minecraft:apple", "bodaddon:sagefruit")
                  .replace("minecraft:blocks/oak_leaves", "bodaddon:blocks/sage_leaves"))
loot["pools"][2]["entries"][0]["conditions"] = [
    {"condition": "minecraft:survives_explosion"},
    {"condition": "minecraft:block_state_property", "block": "bodaddon:sage_leaves", "properties": {"fruiting": "true"}},
]
write("data/bodaddon/loot_table/blocks/sage_leaves.json", loot)
sapling_loot = vanilla("data/minecraft/loot_table/blocks/oak_sapling.json")
sapling_loot = json.loads(json.dumps(sapling_loot).replace("minecraft:oak_sapling", "bodaddon:sage_sapling")
                          .replace("minecraft:blocks/oak_sapling", "bodaddon:blocks/sage_sapling"))
write("data/bodaddon/loot_table/blocks/sage_sapling.json", sapling_loot)
for tag, block in [("leaves", "sage_leaves"), ("saplings", "sage_sapling"), ("mineable/hoe", "sage_leaves")]:
    write(f"data/minecraft/tags/block/{tag}.json", {"replace": False, "values": [f"bodaddon:{block}"]})
for tag, item in [("leaves", "sage_leaves"), ("saplings", "sage_sapling")]:
    write(f"data/minecraft/tags/item/{tag}.json", {"replace": False, "values": [f"bodaddon:{item}"]})

for name, parent, texture_key in [("sage_leaves", "cube_all", "all"), ("sage_sapling", "cross", "cross")]:
    write(f"assets/bodaddon/blockstates/{name}.json", {"variants": {"": {"model": f"bodaddon:block/{name}"}}})
    write(f"assets/bodaddon/models/block/{name}.json", {
        "parent": f"minecraft:block/{parent}", "render_type": "minecraft:cutout",
        "textures": {texture_key: f"bodaddon:block/{name}"},
    })
    model = {"parent": "bodaddon:block/sage_leaves"} if name == "sage_leaves" else {
        "parent": "minecraft:item/generated", "textures": {"layer0": "bodaddon:block/sage_sapling"}}
    write(f"assets/bodaddon/models/item/{name}.json", model)
write("assets/bodaddon/blockstates/sage_leaves.json", {"variants": {
    "fruiting=false": {"model": "bodaddon:block/sage_leaves"},
    "fruiting=true": {"model": "bodaddon:block/sage_leaves_fruit"},
}})
write("assets/bodaddon/models/block/sage_leaves_fruit.json", {
    "parent": "minecraft:block/cube_all", "render_type": "minecraft:cutout",
    "textures": {"all": "bodaddon:block/sage_leaves_fruit"},
})
write("assets/bodaddon/models/item/sagefruit.json", {
    "parent": "minecraft:item/generated", "textures": {"layer0": "bodaddon:item/sagefruit"},
})

LANG = {
    "item.bodaddon.sagefruit": "Sagefruit",
    "item.bodaddon.sagefruit.desc1": "Feed to a dragon to befriend",
    "item.bodaddon.sagefruit.desc2": "every dragon within 32 blocks.",
    "block.bodaddon.sage_leaves": "Sage Leaves",
    "block.bodaddon.sage_sapling": "Sage Sapling",
    "bodaddon.sagefruit.owner_only": "Use sagefruit on a wild dragon or your own dragon.",
    "bodaddon.sagefruit.no_new_friends": "No new dragon friends nearby. Save this sagefruit for later.",
    "bodaddon.sagefruit.befriended": "This dragon formed %s lasting dragon friendships.",
}
lang = json.loads((RES / "assets/bodaddon/lang/en_us.json").read_text(encoding="utf-8"))
lang.update(LANG)
write("assets/bodaddon/lang/en_us.json", lang)

def painted_art(name):
    with Image.open(ROOT / "tools/art" / f"{name}.png") as source:
        if source.format != "PNG" or source.size != (16, 16) or source.mode != "RGBA":
            raise ValueError(f"{name} artwork must be a 16x16 RGBA PNG.")
        return source.copy()


leaves = painted_art("sage_leaves")
leaves_fruit = painted_art("sage_leaves_fruit")

# The sapling has its own editable silhouette, rather than inheriting a vanilla tree's shape.
sapling_art = json.loads((ROOT / "tools/sage_sapling.json").read_text(encoding="utf-8"))
sapling_grid = sapling_art["grid"]
if len(sapling_grid) != 16 or any(len(row) != 16 for row in sapling_grid):
    raise ValueError("Sage sapling artwork must be a 16x16 pixel grid.")
sapling_palette = {key: tuple(bytes.fromhex(value.lstrip("#"))) + (255,)
                   for key, value in sapling_art["palette"].items()}
sapling = Image.new("RGBA", (16, 16))
for y, row in enumerate(sapling_grid):
    for x, symbol in enumerate(row):
        if symbol != ".":
            sapling.putpixel((x, y), sapling_palette[symbol])

fruit = painted_art("sagefruit")

for name, im, folder in [("sage_leaves", leaves, "block"), ("sage_leaves_fruit", leaves_fruit, "block"), ("sage_sapling", sapling, "block"), ("sagefruit", fruit, "item")]:
    if ONLY and name not in ONLY:
        continue
    dest = RES / f"assets/bodaddon/textures/{folder}/{name}.png"
    dest.parent.mkdir(parents=True, exist_ok=True)
    im.save(dest)
preview = Image.new("RGBA", (64, 16), "#26252a")
for n, im in enumerate([fruit, sapling, leaves, leaves_fruit]):
    preview.alpha_composite(im, (16 * n, 0))
preview.resize((512, 128), Image.Resampling.NEAREST).save(ROOT / ".scratch/sage_preview.png")
print(f"Generated {', '.join(ONLY)} textures." if ONLY else "Generated sagefruit, sage tree assets, loot and world generation.")
