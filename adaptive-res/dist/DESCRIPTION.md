# Adaptive Resolution

**Short summary** (for the one-line field on Modrinth/CurseForge):

> Smart dynamic resolution for Minecraft's Vulkan renderer. Lowers 3D resolution only when your GPU is struggling, while the HUD and menus stay sharp.

---

## Full description

**Adaptive Resolution** keeps your frame rate steady by lowering the resolution of the 3D world, but
only when your graphics card is the reason the game is slow. Your hotbar, chat, menus and text are always
drawn at full resolution, so the game stays readable even while the world is scaled down.

It is built for Minecraft's built-in **Vulkan** backend and works on **Fabric** and **NeoForge**.

### ✨ Features

**🎯 Only scales when it helps**
The mod measures how long your GPU actually spends on each frame, using Vulkan timestamp queries.
Lowering resolution only helps when the GPU is the bottleneck. If your CPU is the problem (big farms,
lots of entities, chunk loading), the mod leaves the world at 100% and keeps it sharp for no loss.

**⚡ No stutter when the resolution changes**
The world is drawn into part of a full-size image that is never reallocated, then stretched to fill
the screen. Changing resolution costs nothing: no freezes, no hitches, no black frames.

**👁️ No sharp/blurry flickering**
Resolution moves in fixed steps (100% → 85% → 70% by default, fully configurable). It drops quickly
when you need frames, and only steps back up after a few seconds of steady headroom. So it doesn't
bounce between sharp and blurry every second.

**🖥️ HUD always at native resolution**
Only the 3D world is scaled. The hotbar, health, chat, F3 screen, inventories and menus are always
pixel-perfect.

**⚙️ Easy in-game settings**
Press **Esc** and click the Adaptive Resolution icon next to the other pause-menu buttons. The same
screen opens from **Mod Menu** (Fabric) or the **Mods** list (NeoForge).
- Turn dynamic scaling on or off
- Target FPS
- Resolution steps (e.g. `100, 85, 70` or `100, 80, 60, 50`)
- Drop delay and recovery delay
- GPU bottleneck check on/off
- Recovery headroom
- Optional compact debug overlay: scale %, GPU ms, CPU ms and whether you're GPU- or CPU-bound

Settings save automatically to `config/adaptiveres.json`.

### 📦 Requirements

| | Fabric | NeoForge |
|---|---|---|
| Minecraft | 26.3.x or 26.4.x | 26.3.x or 26.4.x |
| Required | **Fabric API** | none |
| Optional | Mod Menu | none |

- **Graphics backend must be Vulkan.** Pick Vulkan in *Options → Video Settings*, or launch with
  `--graphicsBackend vulkan`. On OpenGL the mod stays inactive and changes nothing.
- Client-side only. Not needed on servers, and works on any server.

### ❓ FAQ

**Will this help my FPS?**
If you're GPU-limited (high render distance on a laptop or integrated graphics, high resolution
displays, heavy post effects), yes. If you're CPU-limited, the mod correctly does nothing. Turn on the
debug overlay to see which one you are.

**Can I turn it off in game?**
Yes: Esc → Adaptive Resolution icon → *Dynamic Scaling: OFF*. The world goes straight back to 100%.

**Does it work with shader packs or other rendering mods?**
Vanilla post effects and menu blur are handled. Other mods with their own full-screen effects may not
know about the scaled image. Please report incompatibilities.

**Is this a RenderScale fork?**
No. It's written from scratch around GPU-time measurement, a fixed-size render target and stepped
scaling.

### 📝 License
MIT
