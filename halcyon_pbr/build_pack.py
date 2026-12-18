#!/usr/bin/env python3
"""Build the Halcyon Pixel PBR .mcpack.

1. Copies the vanilla colour textures the texture sets reference into the pack
   (a texture set is invalid unless its colour texture is in the SAME pack).
2. Derives per-pixel <name>_mers.png (RGBA) and <name>_heightmap.png (1-channel)
   from each colour texture, at the colour texture's size (16x16, or 16x80 for
   the sea_lantern flipbook).
3. Writes biomes/*.client_biome.json so overworld biomes use this pack's
   lighting/atmosphere/colour grading/water. Since 1.21.90 the vanilla
   per-biome settings beat a pack's global files; these copies keep every
   vanilla component and change only those four identifiers.
4. Zips pack/ into dist/Halcyon_Pixel_PBR.mcpack.

Usage:  pip install pillow
        python build_pack.py                       # downloads from Mojang/bedrock-samples
        python build_pack.py --vanilla PATH        # PATH = local bedrock-samples/resource_pack
        python build_pack.py --no-biomes           # global files only
"""
import argparse, io, json, re, urllib.request, zipfile
from pathlib import Path
from PIL import Image

RAW = "https://raw.githubusercontent.com/Mojang/bedrock-samples/main/resource_pack/"
HERE = Path(__file__).resolve().parent
PACK = HERE / "pack"
BLOCKS = PACK / "textures" / "blocks"
NON_OVERWORLD = {"hell", "crimson_forest", "warped_forest", "soulsand_valley", "basalt_deltas", "the_end"}
WATER_COLOR = "#6E99CC"  # (110, 153, 204)
IDS = {
    "minecraft:atmosphere_identifier": ("atmosphere_identifier", "halcyon:default_atmospherics"),
    "minecraft:color_grading_identifier": ("color_grading_identifier", "halcyon:default_color_grading"),
    "minecraft:lighting_identifier": ("lighting_identifier", "halcyon:default_lighting"),
    "minecraft:water_identifier": ("water_identifier", "halcyon:default_water"),
}


def fetch(rel, vanilla):
    """Return bytes of a vanilla resource-pack file, or None if missing."""
    if vanilla:
        p = Path(vanilla) / rel
        return p.read_bytes() if p.exists() else None
    try:
        with urllib.request.urlopen(RAW + rel, timeout=30) as r:
            return r.read()
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return None
        raise


def pixels(im):
    """Pixel tuples; works on old and new Pillow."""
    return list(getattr(im, "get_flattened_data", im.getdata)())


def clamp(v):
    return max(0, min(255, int(round(v))))


def lum(r, g, b):
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def sat(r, g, b):
    return max(r, g, b) - min(r, g, b)


# Each rule maps (r, g, b, a, l, mean_l) -> (metal, emissive, rough, subsurface, height).
# l = pixel luminance, mean_l = average luminance of the opaque pixels.
def natural(rough_lo, rough_hi, depth):
    def f(r, g, b, a, l, m):
        t = l / 255.0  # darker crevices -> rougher and lower
        return 0, 0, rough_hi - (rough_hi - rough_lo) * t, 0, 128 + (l - m) * depth
    return f


def foliage(sss):
    def f(r, g, b, a, l, m):
        return 0, 0, 230 - l * 0.08, sss + (l - m) * 0.25, 128 + (l - m) * 0.08  # near-flat: avoids leaf sparkle
    return f


def grass_side(r, g, b, a, l, m):
    # Alpha > 0 marks the tinted grass fringe; alpha 0 is the dirt below it.
    if a > 0:
        return 0, 0, 228, 96, 136 + (l - m) * 0.2
    return natural(232, 250, 0.35)(r, g, b, a, l, m)


def metal(rough_lo, rough_hi):
    def f(r, g, b, a, l, m):
        t = l / 255.0  # dark bevels/seams are rougher and recessed
        return 255, 0, rough_hi - (rough_hi - rough_lo) * t, 0, 128 + (l - m) * 0.4
    return f


def ore(glow):
    stone = natural(215, 245, 0.35)
    def f(r, g, b, a, l, m):
        if sat(r, g, b) > 30:  # coloured gem pixels; host stone is grey
            return 0, glow * (0.6 + 0.4 * l / 255.0), 95, 0, 160 + (l - m) * 0.2
        return stone(r, g, b, a, l, m)
    return f


def light_block(glow_max, rough):
    def f(r, g, b, a, l, m):
        e = glow_max * max(0.0, (l - 0.6 * m) / (255 - 0.6 * m))
        return 0, e, rough, 0, 128 + (l - m) * 0.35
    return f


# texture name -> (vanilla file name, rule)
BLOCK_RULES = {
    "stone": ("stone.png", natural(215, 245, 0.35)),
    "dirt": ("dirt.png", natural(235, 252, 0.3)),
    "planks_oak": ("planks_oak.png", natural(195, 228, 0.45)),
    "leaves_oak": ("leaves_oak.tga", foliage(110)),
    "grass_side": ("grass_side.tga", grass_side),
    "iron_block": ("iron_block.png", metal(70, 150)),
    "gold_block": ("gold_block.png", metal(45, 120)),
    "diamond_ore": ("diamond_ore.png", ore(60)),
    "emerald_ore": ("emerald_ore.png", ore(55)),
    "redstone_ore": ("redstone_ore.png", ore(70)),
    "glowstone": ("glowstone.png", light_block(200, 200)),
    "sea_lantern": ("sea_lantern.png", light_block(170, 120)),
}


def exclusive(m, s):
    """Metalness and subsurface may not share a pixel: higher wins, subsurface wins ties."""
    if m == 0 or s == 0:
        return m, s
    return (0, s) if s >= m else (m, 0)


def build_textures(vanilla):
    BLOCKS.mkdir(parents=True, exist_ok=True)
    for name, (src, rule) in BLOCK_RULES.items():
        data = fetch("textures/blocks/" + src, vanilla)
        if data is None:
            raise SystemExit(f"Missing vanilla texture {src}")
        (BLOCKS / src).write_bytes(data)
        img = Image.open(io.BytesIO(data)).convert("RGBA")
        px = pixels(img)
        opaque = [lum(*p[:3]) for p in px if p[3] > 0] or [128.0]
        mean = sum(opaque) / len(opaque)
        mers, height = [], []
        for r, g, b, a in px:
            # For leaves, alpha 0 is a hole: give it neutral values.
            if a == 0 and name == "leaves_oak":
                mers.append((0, 0, 255, 0)); height.append(128); continue
            mt, em, ro, ss, h = rule(r, g, b, a, lum(r, g, b), mean)
            mt, ss = exclusive(clamp(mt), clamp(ss))
            mers.append((mt, clamp(em), clamp(ro), ss)); height.append(clamp(h))
        out = Image.new("RGBA", img.size); out.putdata(mers)
        out.save(BLOCKS / f"{name}_mers.png")
        hm = Image.new("L", img.size); hm.putdata(height)
        hm.save(BLOCKS / f"{name}_heightmap.png")
        print(f"  {name}: {img.size[0]}x{img.size[1]} colour + _mers + _heightmap")


def build_biomes(vanilla):
    raw = fetch("biomes_client.json", vanilla)
    names = [k.split(":")[-1] for k in json.loads(re.sub(rb"/\*.*?\*/", b"", raw, flags=re.S))["biomes"] if k != "default"]
    out_dir = PACK / "biomes"; out_dir.mkdir(exist_ok=True)
    count = 0
    for n in names:
        if n in NON_OVERWORLD:
            continue
        data = fetch(f"biomes/{n}.client_biome.json", vanilla)
        if data is None:
            continue  # listed in biomes_client.json but has no client_biome file
        doc = json.loads(data)
        comps = doc["minecraft:client_biome"]["components"]
        for comp, (field, ident) in IDS.items():
            comps[comp] = {field: ident}
        # Complementary-style water colour, blended in via biome_water_color_contribution.
        comps.setdefault("minecraft:water_appearance", {})["surface_color"] = WATER_COLOR
        (out_dir / f"{n}.client_biome.json").write_text(json.dumps(doc, indent=2) + "\n")
        count += 1
    print(f"  {count} overworld client_biome files point at halcyon:* settings")


def build_icon():
    src = Image.open(BLOCKS / "grass_side.tga").convert("RGBA")
    tint = Image.new("RGBA", src.size, (121, 192, 90, 255))
    grass = Image.composite(Image.blend(src, tint, 0.55), src, src.getchannel("A").point(lambda v: 255 if v else 0))
    grass.putalpha(255)
    grass.resize((128, 128), Image.NEAREST).save(PACK / "pack_icon.png")


def zip_pack():
    dist = HERE / "dist"; dist.mkdir(exist_ok=True)
    target = dist / "Halcyon_Pixel_PBR.mcpack"
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as z:
        for f in sorted(PACK.rglob("*")):
            if f.is_file():
                z.write(f, f.relative_to(PACK).as_posix())
    print(f"Wrote {target}")


def validate():
    for f in sorted(PACK.rglob("*.json")):
        json.loads(f.read_text())  # every JSON must parse
    for ts in BLOCKS.glob("*.texture_set.json"):
        s = json.loads(ts.read_text())["minecraft:texture_set"]
        assert not ("normal" in s and "heightmap" in s), ts
        assert not ("metalness_emissive_roughness" in s and "metalness_emissive_roughness_subsurface" in s), ts
        for layer, mode in (("color", None), ("metalness_emissive_roughness_subsurface", "RGBA"), ("heightmap", "L")):
            files = [p for p in BLOCKS.glob(s[layer] + ".*") if p.suffix in (".png", ".tga")]
            assert files, f"{ts.name}: missing {s[layer]}"
            if mode:
                im = Image.open(files[0]); assert im.mode == mode, f"{files[0].name} is {im.mode}"
                if mode == "RGBA":
                    assert all(r == 0 or a == 0 for r, g, b, a in pixels(im)), f"{files[0].name}: metal+SSS overlap"
    print("  validation passed")


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--vanilla", help="local path to bedrock-samples/resource_pack (skips downloading)")
    ap.add_argument("--no-biomes", action="store_true", help="do not write client_biome overrides")
    a = ap.parse_args()
    print("Textures:"); build_textures(a.vanilla)
    if not a.no_biomes:
        print("Biomes:"); build_biomes(a.vanilla)
    build_icon(); validate(); zip_pack()
