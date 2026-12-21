<p align="center"><img src="logo.png" width="160" alt="Adaptive Resolution logo"></p>

# Adaptive Resolution

Client-side dynamic resolution for Minecraft **26.3 / 26.4** on the built-in **Vulkan** backend,
for **Fabric** and **NeoForge** (one shared `common` codebase, thin loader entry points).

The 3D world is rendered at a lower resolution only when the GPU is the bottleneck; the HUD, chat,
menus and screens are always drawn at native resolution. No OpenGL calls are used anywhere.

## Installing

Pick the jar matching your Minecraft version and loader and put it in `mods/`:

| Minecraft | Fabric (needs Fabric API; Mod Menu optional) | NeoForge |
|---|---|---|
| 26.4.x | `adaptiveres-fabric-1.0.2+mc26.4.jar` | `adaptiveres-neoforge-1.0.2+mc26.4.jar` |
| 26.3.x | `adaptiveres-fabric-1.0.2+mc26.3.jar` | `adaptiveres-neoforge-1.0.2+mc26.3.jar` |

**Fabric users must also install [Fabric API](https://modrinth.com/mod/fabric-api)** for the same Minecraft
version; without it Fabric refuses to start and names the missing mod.

Then pick the Vulkan graphics backend in Minecraft's video settings, or launch with
`--graphicsBackend vulkan`. Open the settings from the icon button in the pause menu, from Mod Menu,
or from the NeoForge mod list.

## How it works

### 1. CPU vs GPU bottleneck check (`VkGpuTimer`, `FrameClock`, `ScaleController`)
* A `VK_QUERY_TYPE_TIMESTAMP` query pool (6 frames in flight x 2 queries) is created on the game's `VkDevice`.
* `vkCmdWriteTimestamp(TOP_OF_PIPE)` is recorded at the start of `GameRenderer.render` and
  `BOTTOM_OF_PIPE` at its end, into the frame's own command buffer (after a `vkCmdResetQueryPool`).
* Results are read non-blocking with `vkGetQueryPoolResults(..., 64_BIT | WITH_AVAILABILITY)`, masked
  by the queue family's `timestampValidBits`, and converted with
  `VkPhysicalDeviceLimits.timestampPeriod` -> GPU ms.
* CPU ms = wall-clock frame time minus the time spent blocked in swapchain acquire, submit, present and
  the frame limiter.
* The limiter is classified GPU / CPU / balanced. **Resolution only drops while GPU-bound**; when the
  CPU is the limit, the scale climbs back to 100 %.

### 2. No resize stalls (`DynamicResolution`, `VulkanCommandEncoderMixin`, `VulkanRenderPassMixin`)
* The main render target stays full size and is **never recreated** when the scale changes.
* While the world is drawn, every render pass on a window-sized target gets a scaled `renderArea`,
  and its dynamic viewport (`vkCmdSetViewport`) and scissor (`vkCmdSetScissor`) are put in the top-left corner.
* After the post-effect chain (before the HUD) the corner is upscaled with
  `vkCmdBlitImage(..., VK_FILTER_LINEAR)`.
* A blit cannot read and write overlapping regions of the same image, so the corner is blitted into a
  persistent full-size scratch `VkImage`. That image is copied back with `vkCmdCopyImage`, and then the
  HUD is drawn at native resolution on top. The scratch image is only recreated when the *window* size changes.
* Full-screen passes (post effects, blur) sample with `[0,1]` UVs. Their vertex shaders are replaced by
  copies that multiply UVs by a push constant (`UvScale`), which is set per draw to the current scale
  only when a bound texture is a scaled window-sized target.

### 3. No flicker (`ScaleController`)
* Fixed steps only (default `100, 85, 70`; up to 8 steps, 25-100 %).
* **Fast drop**: once GPU time stays over budget for `dropDelayMs` (default 300 ms), it jumps straight to
  the first step predicted to fit (GPU time ~ pixel count).
* **Slow recovery**: a step up happens only when the predicted GPU time at the next step stays under
  `budget x recoveryHeadroom` for `recoveryDelayMs` (default 3 s).
* A short settle window after each change ignores the transitional frames.

### 4. UI
* A small icon button in the pause menu's icon row (next to the vanilla icons) opens the config screen.
* The same screen is registered for **Mod Menu** (Fabric) and the **NeoForge mod list**.
* Options: enable, target FPS, resolution steps, drop delay, recovery delay, recovery headroom,
  GPU bottleneck check, debug overlay.
* The optional debug overlay is one line: `70% 598x336 | GPU 30.5 ms | CPU 7.4 ms | GPU-bound`.
* Settings live in `config/adaptiveres.json`. They load on start and save when the screen closes;
  invalid values are clamped and a corrupt file falls back to defaults.

## Building

Requires JDK 25. The Minecraft version is chosen with `-Pmc` (properties in `versions/`):

```sh
./gradlew build            # 26.4 (default) -> fabric/build/libs, neoforge/build/libs
./gradlew -Pmc=26.3 build  # 26.3
```

Version-specific code lives in `common/src/mc26_3` and `common/src/mc26_4`. Those folders hold the
differing `RenderPipeline` package, `Hud.extractRenderState` signature, the 26.4-only
`RenderPass.setViewport`, and the 26.3 `screenquad` vs 26.4 `screentriangle` full-screen shader.

## Testing done
* Unit tests for the controller (drop / recovery / CPU-bound / hysteresis) and the config (`./gradlew test`).
* In-game on Mesa lavapipe (software Vulkan) with the Khronos validation layer on, all four builds:

  | Build | How it was run |
  |---|---|
  | Fabric 26.4 | Gradle dev client, and the released jar + Fabric API 0.169.4 as a normal install |
  | NeoForge 26.4 | Gradle dev client |
  | Fabric 26.3 | released jar + Fabric API 0.170.0, launched as a normal install (loader 0.20.1) |
  | NeoForge 26.3 | released jar, launched as a normal install (NeoForge 26.3.0.119) |

  Each build checked:
  * Scales down while GPU-bound (70 %, or 60 % with custom steps), with the HUD sharp.
  * Pause-menu button, config screen, live step changes, Reset to Defaults, and JSON save.
  * NeoForge mod list *Config* button.
  * Window resize while scaled, and menu blur over the scaled world.
  * Zero validation errors.
* Not tested on real GPU hardware: on lavapipe GPU time barely changes with resolution, so the
  real-world savings still need measuring.

## Limitations
* Only active on the Vulkan backend. On OpenGL the mod does nothing (the overlay shows `inactive`).
* Mods that draw their own full-screen world passes with custom pipelines that sample window-sized
  targets by UV may need the same push-constant treatment. Shaders that use `texelFetch(gl_FragCoord)`
  work as-is.
* The automatic world-list icon screenshot is skipped while the world is scaled; it is taken on the next
  frame rendered at 100 %. F2 screenshots capture the upscaled image.
