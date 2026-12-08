"""Generates the MineField Bedrock add-on (behavior pack + resource pack).

Usage: python3 build_packs.py <java_project_dir> <output_dir>
Textures, the flagged tile's 3D flag and the pack icon are taken from the Java project,
so both editions look the same. The output folder gets both packs and MineField.mcaddon.
"""
import json
import os
import shutil
import sys
import zipfile

JAVA = sys.argv[1]
OUT = sys.argv[2]
HERE = os.path.dirname(os.path.abspath(__file__))
NS = "minefield"
JA = f"{JAVA}/src/main/resources/assets/{NS}"

BP = f"{OUT}/MineField BP"
RP = f"{OUT}/MineField RP"

VERSION = [1, 0, 3]  # bump on every build sent out for testing, or Minecraft may keep the old copy
MIN_ENGINE = [1, 26, 60]
# Keep these UUIDs the same in every release, or worlds lose the packs.
BP_UUID = "65fc82ec-009e-4fcc-bab0-413021b1832d"
BP_DATA_UUID = "6d5b40d2-d88d-4fa8-99c3-9718f5f092ad"
BP_SCRIPT_UUID = "e158f342-0f06-4d7c-9014-47f81bfffc98"
RP_UUID = "c5319b8a-a0f0-4a41-91de-bcc3f475c080"
RP_DATA_UUID = "273ac395-65b6-4ba8-8d26-42fd8523b457"

FORMAT = "1.26.50"
RECIPE_FORMAT = "1.20.10"
SERVER_API = "2.11.0"
SERVER_UI_API = "2.3.0"

# Tile values (see scripts/board.js): 0 covered, 1 flagged, 2..10 open with 0..8 mines around,
# 11 mine, 12 exploded mine, 13 wrong flag.
TOPS = {0: "covered", 1: "covered", 2: "open", **{2 + n: f"open_{n}" for n in range(1, 9)},
        11: "mine", 12: "exploded", 13: "wrong_flag"}


def w(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def tex(name):
    return f"{NS}_{name}"


for d in (BP, RP):
    shutil.rmtree(d, ignore_errors=True)

# ---------------------------------------------------------------- the flag, from the Java model
java_flag = json.load(open(f"{JA}/models/block/tile_flagged.json"))
texture_of = {"#top": None, "#side": None, "#bottom": None, "#pole": "pole", "#cloth": "cloth"}
cubes = []
for el in java_flag["elements"]:
    fx, fy, fz = el["from"]
    tx, ty, tz = el["to"]
    faces = {}
    for face, spec in el["faces"].items():
        u1, v1, u2, v2 = spec["uv"]
        f = {"uv": [u1, v1], "uv_size": [u2 - u1, v2 - v1]}
        instance = texture_of[spec["texture"]]
        if instance:  # the tile's own faces use the default instances (up / down / sides)
            f["material_instance"] = instance
        faces[face] = f
    # Java models span 0..16 with the corner at the origin; Bedrock blocks are centred on x and z.
    cubes.append({"origin": [fx - 8, fy, fz - 8], "size": [tx - fx, ty - fy, tz - fz], "uv": faces})
w(f"{RP}/models/blocks/flagged_tile.geo.json", {
    "format_version": "1.21.0",
    "minecraft:geometry": [{
        "description": {"identifier": f"geometry.{NS}.flagged_tile", "texture_width": 16, "texture_height": 16,
                        "visible_bounds_width": 2, "visible_bounds_height": 3, "visible_bounds_offset": [0, 1, 0]},
        "bones": [{"name": "tile", "pivot": [0, 0, 0], "cubes": cubes}],
    }],
})

# ---------------------------------------------------------------- behavior pack: the tile block
def tile_materials(top, side, render="opaque"):
    m = {"*": {"texture": tex(side), "render_method": render},
         "up": {"texture": tex(top), "render_method": render},
         "down": {"texture": tex("bottom"), "render_method": render}}
    return m


permutations = [{
    # Flagged: the 3D flag, and a fence-height collision box so nobody walks onto it by accident.
    "condition": f"q.block_state('{NS}:tile') == 1",
    "components": {
        "minecraft:geometry": f"geometry.{NS}.flagged_tile",
        "minecraft:material_instances": {
            **tile_materials("covered", "covered_side", "alpha_test"),
            "pole": {"texture": tex("flag_pole"), "render_method": "alpha_test"},
            "cloth": {"texture": tex("flag_cloth"), "render_method": "alpha_test"},
        },
        "minecraft:collision_box": {"origin": [-8, 0, -8], "size": [16, 24, 16]},  # 1.5 blocks tall, like a fence
    },
}]
for value in range(2, 14):
    permutations.append({
        "condition": f"q.block_state('{NS}:tile') == {value}",
        "components": {
            "minecraft:geometry": "minecraft:geometry.full_block",
            "minecraft:material_instances": tile_materials(TOPS[value], "open_side"),
        },
    })

w(f"{BP}/blocks/tile.json", {
    "format_version": FORMAT,
    "minecraft:block": {
        "description": {
            "identifier": f"{NS}:tile",
            "menu_category": {"category": "none", "is_hidden_in_commands": True},
            "states": {f"{NS}:tile": {"values": {"min": 0, "max": 13}}},
        },
        "components": {
            f"{NS}:tile_click": {},  # backup for the world event; named apart from the block state
            "minecraft:display_name": "MineField Tile",
            "minecraft:geometry": "minecraft:geometry.full_block",
            "minecraft:material_instances": tile_materials("covered", "covered_side"),
            # Breakable so leftover tiles can be tidied up; the script stops it while a game uses them.
            "minecraft:destructible_by_mining": {"seconds_to_destroy": 1.5},
            "minecraft:destructible_by_explosion": False,
            "minecraft:loot": f"loot_tables/{NS}/empty.json",
            "minecraft:map_color": "#5d9d3b",
        },
        "permutations": permutations,
    },
})
w(f"{BP}/loot_tables/{NS}/empty.json", {"pools": []})

# ---------------------------------------------------------------- behavior pack: items
w(f"{BP}/items/kit.json", {
    "format_version": FORMAT,
    "minecraft:item": {
        "description": {"identifier": f"{NS}:kit", "menu_category": {"category": "equipment"}},
        "components": {
            "minecraft:display_name": {"value": "MineField Kit"},
            "minecraft:icon": tex("kit"),
            "minecraft:max_stack_size": 1,
            "minecraft:interact_button": "Lay Board",
        },
    },
})
w(f"{BP}/items/guide.json", {
    "format_version": FORMAT,
    "minecraft:item": {
        "description": {"identifier": f"{NS}:guide", "menu_category": {"category": "items"}},
        "components": {
            "minecraft:display_name": {"value": "MineField Guide"},
            "minecraft:icon": tex("guide"),
            "minecraft:max_stack_size": 1,
            "minecraft:interact_button": "Read",
        },
    },
})
# TNT + Empty Map, anywhere in the grid (same as Java)
w(f"{BP}/recipes/kit.json", {
    "format_version": RECIPE_FORMAT,
    "minecraft:recipe_shapeless": {
        "description": {"identifier": f"{NS}:kit"},
        "tags": ["crafting_table"],
        "ingredients": [{"item": "minecraft:tnt"}, {"item": "minecraft:empty_map"}],
        "unlock": [{"item": "minecraft:tnt"}, {"item": "minecraft:empty_map"}],
        "result": {"item": f"{NS}:kit"},
    },
})

os.makedirs(f"{BP}/scripts", exist_ok=True)
for name in ("main.js", "board.js"):
    shutil.copy(f"{HERE}/scripts/{name}", f"{BP}/scripts/{name}")
shutil.copy(f"{JA}/icon.png", f"{BP}/pack_icon.png")

w(f"{BP}/manifest.json", {
    "format_version": 2,
    "header": {"name": "MineField", "description": "A mine-sweeping puzzle you play on foot. By ZacMods.",
               "uuid": BP_UUID, "version": VERSION, "min_engine_version": MIN_ENGINE},
    "modules": [
        {"type": "data", "uuid": BP_DATA_UUID, "version": VERSION},
        {"type": "script", "language": "javascript", "uuid": BP_SCRIPT_UUID, "version": VERSION,
         "entry": "scripts/main.js"}],
    "dependencies": [
        {"uuid": RP_UUID, "version": VERSION},
        {"module_name": "@minecraft/server", "version": SERVER_API},
        {"module_name": "@minecraft/server-ui", "version": SERVER_UI_API}],
    "metadata": {"authors": ["ZacMods"], "license": "MIT"}})

# ---------------------------------------------------------------- resource pack
os.makedirs(f"{RP}/textures/blocks", exist_ok=True)
os.makedirs(f"{RP}/textures/items", exist_ok=True)
terrain = {}
for f in sorted(os.listdir(f"{JA}/textures/block")):
    name = f[:-4]
    shutil.copy(f"{JA}/textures/block/{f}", f"{RP}/textures/blocks/{tex(name)}.png")
    terrain[tex(name)] = {"textures": f"textures/blocks/{tex(name)}"}
w(f"{RP}/textures/terrain_texture.json", {
    "resource_pack_name": NS, "texture_name": "atlas.terrain", "padding": 8, "num_mip_levels": 4,
    "texture_data": terrain})
items = {}
for name in ("kit", "guide"):
    shutil.copy(f"{JA}/textures/item/{name}.png", f"{RP}/textures/items/{tex(name)}.png")
    items[tex(name)] = {"textures": f"textures/items/{tex(name)}"}
w(f"{RP}/textures/item_texture.json", {"resource_pack_name": NS, "texture_name": "atlas.items", "texture_data": items})
w(f"{RP}/blocks.json", {"format_version": "1.21.40", f"{NS}:tile": {"sound": "grass"}})
shutil.copy(f"{JA}/icon.png", f"{RP}/pack_icon.png")

w(f"{RP}/manifest.json", {
    "format_version": 2,
    "header": {"name": "MineField (Resources)", "description": "Tiles, flags and items for MineField. By ZacMods.",
               "uuid": RP_UUID, "version": VERSION, "min_engine_version": MIN_ENGINE},
    "modules": [{"type": "resources", "uuid": RP_DATA_UUID, "version": VERSION}],
    "dependencies": [{"uuid": BP_UUID, "version": VERSION}],
    "metadata": {"authors": ["ZacMods"], "license": "MIT"}})

# ---------------------------------------------------------------- .mcaddon
addon = f"{OUT}/MineField.mcaddon"
with zipfile.ZipFile(addon, "w", zipfile.ZIP_DEFLATED) as z:
    for pack in (BP, RP):
        for root, _, names in os.walk(pack):
            for n in sorted(names):
                full = os.path.join(root, n)
                z.write(full, os.path.relpath(full, OUT))
print(f"built {addon}")
