"""Wood variants of the Stable Sign, Stable Plate and Feeding Trough. Run: python tools/gen_wood_variants.py

Writes, for every wood in local.bodaddon.Wood, the blockstates, models, loot tables and recipes, the mineable tags and the English
names, and copies the textures from art/wood_variants when that folder is there. Spruce keeps the original, unprefixed ids and
files (stable_sign, stable_plate, feeding_trough); its recipes also take the slabs and planks of woods from other mods. The other
woods' models only swap textures on the spruce models, so changing a spruce model changes every wood.
"""
import json
import os
import shutil

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "..", "src", "main", "resources")
ART = os.path.join(HERE, "..", "art", "wood_variants")
ASSETS = os.path.join(ROOT, "assets", "bodaddon")
DATA = os.path.join(ROOT, "data")

# Same order as the Wood enum.
WOODS = ["oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "bamboo", "crimson", "warped"]
SPRUCE = "spruce"
SIGN_MOUNTS = ["ceiling", "flat", "floor", "wall"]
TROUGH_PARTS = ["foot", "head"]
TROUGH_TEXTURES = {"wood": "", "post": "_post", "inner": "_inner", "corner": "_corner", "emblem": "_emblem"}
# Textures each non-spruce wood brings, relative to art/wood_variants and to assets/bodaddon alike.
TEXTURES = ["textures/block/{w}_stable_sign_board.png", "textures/item/{w}_stable_plate.png", "textures/item/{w}_feeding_trough.png"] + [
    "textures/block/{w}_feeding_trough" + suffix + ".png" for suffix in TROUGH_TEXTURES.values()]


def ident(wood, base):
    return base if wood == SPRUCE else f"{wood}_{base}"


def title(wood):
    return " ".join(part.capitalize() for part in wood.split("_"))


def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(json.dumps(data, indent=2, ensure_ascii=False) + "\n")


def read(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def wood_ingredient(wood, kind, tag):
    """This wood's planks or slab. Spruce's takes any of the tag but the other vanilla woods', so other mods' woods make spruce."""
    if wood != SPRUCE:
        return {"item": f"minecraft:{wood}_{kind}"}
    return {"type": "neoforge:difference", "base": {"tag": tag},
            "subtracted": [{"item": f"minecraft:{w}_{kind}"} for w in WOODS if w != SPRUCE]}


def blockstate(base, wood):
    """The spruce blockstate with each model swapped for this wood's."""
    states = read(os.path.join(ASSETS, "blockstates", base + ".json"))
    for variant in states["variants"].values():
        variant["model"] = variant["model"].replace("bodaddon:block/" + base, "bodaddon:block/" + ident(wood, base))
    return states


def assets(wood):
    sign, trough, plate = ident(wood, "stable_sign"), ident(wood, "feeding_trough"), ident(wood, "stable_plate")
    if wood != SPRUCE:
        write(os.path.join(ASSETS, "blockstates", sign + ".json"), blockstate("stable_sign", wood))
        write(os.path.join(ASSETS, "blockstates", trough + ".json"), blockstate("feeding_trough", wood))
        board = f"bodaddon:block/{wood}_stable_sign_board"
        for mount in SIGN_MOUNTS:
            write(os.path.join(ASSETS, "models", "block", f"{sign}_{mount}.json"),
                  {"parent": f"bodaddon:block/stable_sign_{mount}", "textures": {"0": board, "particle": board}})
        textures = {key: f"bodaddon:block/{trough}{suffix}" for key, suffix in TROUGH_TEXTURES.items()}
        textures["particle"] = textures["post"]
        for part in TROUGH_PARTS:
            write(os.path.join(ASSETS, "models", "block", f"{trough}_{part}.json"),
                  {"parent": f"bodaddon:block/feeding_trough_{part}", "textures": textures})
        write(os.path.join(ASSETS, "models", "item", trough + ".json"),
              {"parent": "minecraft:item/generated", "textures": {"layer0": f"bodaddon:item/{trough}"}})
        write(os.path.join(ASSETS, "models", "item", plate + ".json"),
              {"parent": "minecraft:item/generated", "textures": {"layer0": f"bodaddon:item/{plate}"}})
        for texture in TEXTURES:
            source = os.path.join(ART, texture.format(w=wood))
            if os.path.exists(source):
                shutil.copyfile(source, os.path.join(ASSETS, texture.format(w=wood)))
            elif not os.path.exists(os.path.join(ASSETS, texture.format(w=wood))):
                raise SystemExit(f"Missing texture {texture.format(w=wood)}")


def data(wood):
    sign, trough, plate = ident(wood, "stable_sign"), ident(wood, "feeding_trough"), ident(wood, "stable_plate")
    survives = {"condition": "minecraft:survives_explosion"}
    write(os.path.join(DATA, "bodaddon", "loot_table", "blocks", sign + ".json"), {"type": "minecraft:block", "pools": [
        {"rolls": 1, "entries": [{"type": "minecraft:item", "name": "bodaddon:" + plate}], "conditions": [survives]}]})
    # The trough drops from its head half only, so it drops once whichever half is broken.
    write(os.path.join(DATA, "bodaddon", "loot_table", "blocks", trough + ".json"), {"type": "minecraft:block", "pools": [
        {"rolls": 1, "entries": [{"type": "minecraft:item", "name": "bodaddon:" + trough}], "conditions": [
            survives, {"condition": "minecraft:block_state_property", "block": "bodaddon:" + trough, "properties": {"part": "head"}}]}]})
    write(os.path.join(DATA, "bodaddon", "recipe", trough + ".json"), {
        "type": "minecraft:crafting_shaped", "category": "misc", "group": "bodaddon:feeding_trough",
        "pattern": ["S S", "SSS", "L L"],
        "key": {"S": wood_ingredient(wood, "slab", "minecraft:wooden_slabs"), "L": {"item": "minecraft:stick"}},
        "result": {"id": "bodaddon:" + trough}})
    write(os.path.join(DATA, "bodaddon", "recipe", plate + ".json"), {
        "type": "minecraft:crafting_shaped", "category": "misc", "group": "bodaddon:stable_plate",
        "pattern": ["IPI", "ILI"],
        "key": {"I": {"item": "minecraft:iron_ingot"}, "P": wood_ingredient(wood, "planks", "minecraft:planks"),
                "L": {"item": "minecraft:leather"}},
        "result": {"id": "bodaddon:" + plate, "count": 1}})


def tag(path, ids):
    """Adds ids to a block tag, keeping what else is in it."""
    full = os.path.join(DATA, "minecraft", "tags", "block", "mineable", path)
    current = read(full)
    values = [v for v in current["values"] if v not in ids]
    current["values"] = values + ids
    current["replace"] = False
    write(full, current)


def lang():
    """Names each wood's sign, plate and trough, placing them where the spruce names are."""
    path = os.path.join(ASSETS, "lang", "en_us.json")
    entries = read(path)
    names = {}
    for base, kind, english in [("feeding_trough", "block", "Feeding Trough"), ("stable_plate", "item", "Stable Plate"),
                                ("stable_sign", "block", "Stable Sign")]:
        names[f"{kind}.bodaddon.{base}"] = {f"{kind}.bodaddon.{ident(w, base)}": f"{title(w)} {english}" for w in WOODS}
    written = {key for wood_names in names.values() for key in wood_names}
    out = {}
    for key, value in entries.items():
        if key in names:
            out.update(names[key])
        elif key not in written:  # a wood's name from an earlier run is written again with spruce's
            out[key] = value
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(json.dumps(out, indent=2, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    for w in WOODS:
        assets(w)
        data(w)
    tag("axe.json", ["bodaddon:" + ident(w, "feeding_trough") for w in WOODS])
    tag("pickaxe.json", ["bodaddon:" + ident(w, "stable_sign") for w in WOODS])
    lang()
