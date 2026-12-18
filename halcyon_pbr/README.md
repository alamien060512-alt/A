# Halcyon Pixel PBR

A Minecraft: Bedrock Edition resource pack for Vibrant Visuals. It aims for a clean, stylized look with full PBR (MERS). Vanilla pixel art stays as it is; nothing is photorealistic.

## Build

```
pip install pillow
python build_pack.py            # downloads vanilla textures and biomes from Mojang/bedrock-samples
python build_pack.py --vanilla /path/to/bedrock-samples/resource_pack   # offline
```

Open `dist/Halcyon_Pixel_PBR.mcpack` to import it. Then go to Settings > Video > Graphics Mode and pick Vibrant Visuals.

## Notes

- Bedrock texture names: oak leaves are `leaves_oak`, oak planks are `planks_oak`, and the grass block side is `grass_side` (a `.tga` file whose alpha marks the tinted grass fringe).
- `sea_lantern` is a 16x80 flipbook, so its MERS and heightmap are 16x80 too.
- Since 1.21.90, vanilla per-biome settings override a pack's global files. `build_pack.py` therefore writes `biomes/*.client_biome.json` for each overworld biome. Each file is a copy of the vanilla one, with only the atmosphere, color grading, lighting and water identifiers changed. The Nether and the End keep vanilla visuals. Use `--no-biomes` to skip this step.
- Light intensities follow vanilla's own scale (noon sun of about 100), not the 100,000 lux used in the docs sample.
