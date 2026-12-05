"""Generates MineField's textures, models, blockstates, lang and recipe files."""
import json
import os
import random
import sys

from PIL import Image

ROOT = sys.argv[1]
A = os.path.join(ROOT, "src/main/resources/assets/minefield")
D = os.path.join(ROOT, "src/main/resources/data/minefield")
TB = os.path.join(A, "textures/block")
TI = os.path.join(A, "textures/item")
for p in [TB, TI, os.path.join(A, "models/block"), os.path.join(A, "models/item"),
          os.path.join(A, "blockstates"), os.path.join(A, "items"), os.path.join(A, "lang"),
          os.path.join(D, "recipe")]:
    os.makedirs(p, exist_ok=True)


def hexc(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


def jitter(c, amt, rnd):
    d = rnd.randint(-amt, amt)
    return tuple(max(0, min(255, v + d)) for v in c[:3]) + (c[3],)


def noisy(base, amt, seed):
    rnd = random.Random(seed)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            img.putpixel((x, y), jitter(base, amt, rnd))
    return img


# ---------------------------------------------------------------- tile faces
GRASS = hexc("#5fa043")
GRASS_HI = hexc("#8fd46a")
GRASS_LO = hexc("#3b6e29")
OPEN = hexc("#dccb9f")
OPEN_LINE = hexc("#b59f74")


def covered():
    img = noisy(GRASS, 9, 1)
    for i in range(16):
        img.putpixel((i, 0), GRASS_HI)
        img.putpixel((0, i), GRASS_HI)
        img.putpixel((i, 15), GRASS_LO)
        img.putpixel((15, i), GRASS_LO)
    for i in range(1, 15):
        img.putpixel((i, 1), jitter(hexc("#78bd58"), 4, random.Random(i)))
        img.putpixel((1, i), jitter(hexc("#78bd58"), 4, random.Random(i + 50)))
        img.putpixel((i, 14), hexc("#4a8534"))
        img.putpixel((14, i), hexc("#4a8534"))
    return img


def covered_side():
    img = noisy(hexc("#8a6141"), 10, 2)  # dirt
    rnd = random.Random(3)
    for x in range(16):
        h = 3 + rnd.randint(0, 2)
        for y in range(h):
            img.putpixel((x, y), jitter(GRASS, 9, rnd))
    return img


def open_tile():
    img = noisy(OPEN, 5, 4)
    for i in range(16):
        img.putpixel((i, 0), OPEN_LINE)
        img.putpixel((0, i), OPEN_LINE)
    return img


def open_side():
    return noisy(hexc("#c2ab7c"), 8, 5)


def bottom():
    return noisy(hexc("#7a553a"), 8, 6)


DIGITS = {
    1: ["..##..", ".###..", "####..", "..##..", "..##..", "..##..", "..##..", "..##..", "..##..", "######"],
    2: [".####.", "##..##", "....##", "....##", "...##.", "..##..", ".##...", "##....", "##....", "######"],
    3: [".####.", "##..##", "....##", "....##", "..###.", "....##", "....##", "....##", "##..##", ".####."],
    4: ["....##", "...###", "..####", ".##.##", "##..##", "######", "....##", "....##", "....##", "....##"],
    5: ["######", "##....", "##....", "#####.", "....##", "....##", "....##", "....##", "##..##", ".####."],
    6: [".####.", "##..##", "##....", "##....", "#####.", "##..##", "##..##", "##..##", "##..##", ".####."],
    7: ["######", "....##", "....##", "...##.", "...##.", "..##..", "..##..", "..##..", "..##..", "..##.."],
    8: [".####.", "##..##", "##..##", "##..##", ".####.", "##..##", "##..##", "##..##", "##..##", ".####."],
}
DIGIT_COLORS = {1: "#1d4ed8", 2: "#15803d", 3: "#dc2626", 4: "#1e1b6e", 5: "#8b1a1a", 6: "#0e7490", 7: "#1a1a1a", 8: "#6b6b6b"}


def number(n):
    img = open_tile()
    col = hexc(DIGIT_COLORS[n])
    for r, row in enumerate(DIGITS[n]):
        for c, ch in enumerate(row):
            if ch == "#":
                img.putpixel((5 + c, 3 + r), col)
    return img


MINE = [
    "......#......",
    "..#...#...#..",
    "...#.###.#...",
    "....#####....",
    "...#######...",
    "..#########..",
    "#############",
    "..#########..",
    "...#######...",
    "....#####....",
    "...#.###.#...",
    "..#...#...#..",
    "......#......",
]


def draw_mine(img):
    black = hexc("#151515")
    for r, row in enumerate(MINE):
        for c, ch in enumerate(row):
            if ch == "#":
                img.putpixel((1 + c, 1 + r), black)
    for (x, y) in [(5, 5), (6, 5), (5, 6)]:
        img.putpixel((x, y), hexc("#f5f5f5"))
    return img


def mine():
    return draw_mine(open_tile())


def exploded():
    img = noisy(hexc("#e0352b"), 8, 7)
    for i in range(16):
        img.putpixel((i, 0), hexc("#a3211a"))
        img.putpixel((0, i), hexc("#a3211a"))
    return draw_mine(img)


def wrong_flag():
    img = draw_mine(open_tile())
    red = hexc("#e11d1d")
    for i in range(2, 14):
        for w in (0, 1):
            if i + w < 16:
                img.putpixel((i + w, i), red)
                img.putpixel((15 - i - w, i), red)
    return img


def flag_pole():
    img = Image.new("RGBA", (16, 16), hexc("#3a3a3a"))
    for y in range(16):
        img.putpixel((0, y), hexc("#555555"))
    return img


def flag_cloth():
    img = noisy(hexc("#d92525"), 6, 8)
    for x in range(16):
        img.putpixel((x, 15), hexc("#9e1717"))
    return img


faces = {
    "covered": covered(), "covered_side": covered_side(), "open": open_tile(), "open_side": open_side(),
    "bottom": bottom(), "mine": mine(), "exploded": exploded(), "wrong_flag": wrong_flag(),
    "flag_pole": flag_pole(), "flag_cloth": flag_cloth(),
}
for n in range(1, 9):
    faces[f"open_{n}"] = number(n)
for name, img in faces.items():
    img.save(os.path.join(TB, f"{name}.png"))


# ---------------------------------------------------------------- kit item texture
def kit():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    paper = hexc("#e9dcb7")
    edge = hexc("#8a7552")
    for y in range(2, 15):
        for x in range(1, 15):
            img.putpixel((x, y), paper)
    for x in range(1, 15):
        img.putpixel((x, 2), edge)
        img.putpixel((x, 14), edge)
    for y in range(2, 15):
        img.putpixel((1, y), edge)
        img.putpixel((14, y), edge)
    # 3x3 mini grid of green covered squares
    for gy in range(3):
        for gx in range(3):
            for y in range(2):
                for x in range(3):
                    img.putpixel((3 + gx * 4 + x, 5 + gy * 3 + y), GRASS if (gx + gy) % 2 else hexc("#4f8e37"))
    # little red flag top-right
    for y in range(0, 7):
        img.putpixel((11, y), hexc("#3a3a3a"))
    for y in range(0, 3):
        for x in range(12, 15):
            img.putpixel((x, y), hexc("#d92525"))
    return img


kit().save(os.path.join(TI, "kit.png"))


# ---------------------------------------------------------------- mod icon (128x128)
def icon():
    layout = [
        ["open_1", "open", "open_1", "covered"],
        ["open_2", "open_1", "open_2", "covered"],
        ["mine", "open_2", "flag", "covered"],
        ["covered", "covered", "covered", "covered"],
    ]
    out = Image.new("RGBA", (64, 64))
    for r, row in enumerate(layout):
        for c, name in enumerate(row):
            if name == "flag":
                tile = covered()
                for y in range(3, 14):
                    tile.putpixel((5, y), hexc("#3a3a3a"))
                    tile.putpixel((6, y), hexc("#3a3a3a"))
                for y in range(3, 9):
                    for x in range(7, 7 + (9 - y) + 2):
                        if x < 15:
                            tile.putpixel((x, y), hexc("#d92525"))
            else:
                tile = faces[name]
            out.paste(tile, (c * 16, r * 16))
    return out.resize((128, 128), Image.NEAREST)


icon().save(os.path.join(A, "icon.png"))

# ---------------------------------------------------------------- models & blockstate
TILE_MODELS = {0: "tile_covered", 1: "tile_flagged", 11: "tile_mine", 12: "tile_exploded", 13: "tile_wrong_flag"}
for n in range(9):
    TILE_MODELS[2 + n] = f"tile_open_{n}"


def write(path, obj):
    with open(path, "w") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def cube(top, side):
    return {"parent": "minecraft:block/cube_bottom_top",
            "textures": {"top": f"minefield:block/{top}", "side": f"minefield:block/{side}",
                         "bottom": "minefield:block/bottom"}}


MB = os.path.join(A, "models/block")
write(os.path.join(MB, "tile_covered.json"), cube("covered", "covered_side"))
write(os.path.join(MB, "tile_open_0.json"), cube("open", "open_side"))
for n in range(1, 9):
    write(os.path.join(MB, f"tile_open_{n}.json"), cube(f"open_{n}", "open_side"))
write(os.path.join(MB, "tile_mine.json"), cube("mine", "open_side"))
write(os.path.join(MB, "tile_exploded.json"), cube("exploded", "open_side"))
write(os.path.join(MB, "tile_wrong_flag.json"), cube("wrong_flag", "open_side"))


def face(tex, uv, cull=None):
    f = {"uv": uv, "texture": tex}
    if cull:
        f["cullface"] = cull
    return f


flagged = {
    "textures": {
        "particle": "minefield:block/covered_side",
        "top": "minefield:block/covered", "side": "minefield:block/covered_side",
        "bottom": "minefield:block/bottom", "pole": "minefield:block/flag_pole",
        "cloth": "minefield:block/flag_cloth",
    },
    "elements": [
        {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {
            "down": face("#bottom", [0, 0, 16, 16], "down"),
            "up": face("#top", [0, 0, 16, 16]),
            "north": face("#side", [0, 0, 16, 16], "north"),
            "south": face("#side", [0, 0, 16, 16], "south"),
            "west": face("#side", [0, 0, 16, 16], "west"),
            "east": face("#side", [0, 0, 16, 16], "east")}},
        # Pole: 1 pixel thick, rising 12 pixels above the tile.
        {"from": [7.5, 16, 7.5], "to": [8.5, 28, 8.5], "faces": {
            "up": face("#pole", [0, 0, 1, 1]),
            "north": face("#pole", [0, 0, 1, 12]),
            "south": face("#pole", [0, 0, 1, 12]),
            "west": face("#pole", [0, 0, 1, 12]),
            "east": face("#pole", [0, 0, 1, 12])}},
        # Cloth: a small pennant near the top of the pole.
        {"from": [8.5, 22, 7.75], "to": [14, 27.5, 8.25], "faces": {
            "up": face("#cloth", [0, 0, 5.5, 0.5]),
            "down": face("#cloth", [0, 0, 5.5, 0.5]),
            "north": face("#cloth", [0, 0, 5.5, 5.5]),
            "south": face("#cloth", [0, 0, 5.5, 5.5]),
            "east": face("#cloth", [0, 0, 0.5, 5.5])}},
        # A second, crossing pennant so the flag reads well from every side.
        {"from": [7.75, 22, 8.5], "to": [8.25, 27.5, 14], "faces": {
            "up": face("#cloth", [0, 0, 0.5, 5.5]),
            "down": face("#cloth", [0, 0, 0.5, 5.5]),
            "west": face("#cloth", [0, 0, 5.5, 5.5]),
            "east": face("#cloth", [0, 0, 5.5, 5.5]),
            "south": face("#cloth", [0, 0, 0.5, 5.5])}},
    ],
}
write(os.path.join(MB, "tile_flagged.json"), flagged)

write(os.path.join(A, "blockstates/tile.json"),
      {"variants": {f"tile={v}": {"model": f"minefield:block/{m}"} for v, m in sorted(TILE_MODELS.items())}})

write(os.path.join(A, "models/item/kit.json"),
      {"parent": "minecraft:item/generated", "textures": {"layer0": "minefield:item/kit"}})
write(os.path.join(A, "items/kit.json"),
      {"model": {"type": "minecraft:model", "model": "minefield:item/kit"}})

write(os.path.join(A, "lang/en_us.json"), {
    "block.minefield.tile": "MineField Tile",
    "item.minefield.kit": "MineField Kit",
})

write(os.path.join(D, "recipe/kit.json"), {
    "type": "minecraft:crafting_shapeless",
    "category": "misc",
    "ingredients": ["minecraft:tnt", "minecraft:map"],
    "result": {"id": "minefield:kit"},
})
print("assets written")


# ---------------------------------------------------------------- guide (instruction manual) item
def guide():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    outline = hexc("#2b2b2b")
    cover = hexc("#f1e9d2")
    shade = hexc("#cdbf9c")
    band = hexc("#c0392b")
    band_hi = hexc("#e05a48")
    # page edges peeking out on the right and bottom (a thick booklet)
    for y in range(2, 16):
        img.putpixel((14, y), hexc("#e8e2d0"))
    for x in range(3, 15):
        img.putpixel((x, 15), hexc("#d9d2bf"))
    # cover
    for y in range(1, 15):
        for x in range(1, 14):
            img.putpixel((x, y), cover)
    for x in range(1, 14):
        img.putpixel((x, 1), outline)
        img.putpixel((x, 14), outline)
    for y in range(1, 15):
        img.putpixel((1, y), outline)
        img.putpixel((13, y), outline)
    for y in range(2, 14):
        img.putpixel((12, y), shade)
    # red title band with "text"
    for y in range(2, 5):
        for x in range(2, 13):
            img.putpixel((x, y), band)
    for x in range(2, 13):
        img.putpixel((x, 2), band_hi)
    for x in (3, 4, 5, 7, 8, 9, 10):
        img.putpixel((x, 3), cover)
    # mini minefield: 3x3 tiles of 2x2 px with 1 px gaps
    cells = [["g", "o", "g"], ["o", "1", "f"], ["g", "o", "g"]]
    for r in range(3):
        for c in range(3):
            x0, y0 = 4 + c * 3, 6 + r * 3
            kind = cells[r][c]
            col = {"g": GRASS, "o": OPEN, "1": OPEN, "f": GRASS}[kind]
            for dy in range(2):
                for dx in range(2):
                    img.putpixel((x0 + dx, y0 + dy), col)
            if kind == "1":
                img.putpixel((x0 + 1, y0), hexc("#1d4ed8"))
                img.putpixel((x0 + 1, y0 + 1), hexc("#1d4ed8"))
            if kind == "f":
                img.putpixel((x0, y0), hexc("#d92525"))
                img.putpixel((x0 + 1, y0), hexc("#d92525"))
                img.putpixel((x0, y0 + 1), hexc("#3a3a3a"))
    # staples on the spine
    for y in (4, 11):
        img.putpixel((2, y), hexc("#9aa0a6"))
    return img


guide().save(os.path.join(TI, "guide.png"))
write(os.path.join(A, "models/item/guide.json"),
      {"parent": "minecraft:item/generated", "textures": {"layer0": "minefield:item/guide"}})
write(os.path.join(A, "items/guide.json"),
      {"model": {"type": "minecraft:model", "model": "minefield:item/guide"}})
print("guide written")
