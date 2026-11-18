# Offhand Swap

A Minecraft Bedrock addon that lets you instantly swap your held item with
your off-hand item using a tap-friendly button item — works on touch
screens, keyboard/mouse, and controller.

## How it works

Bedrock has no built-in control to swap main-hand and off-hand items (unlike
Java's `F` key), and the engine doesn't expose a way to add a persistent
custom HUD button that runs script. The closest reliable, touch-friendly
equivalent is a dedicated item: put it in your hotbar and tap it like any
other item.

- You automatically receive one **Offhand Swap Button** the first time you
  spawn in a world with the addon installed.
- You can craft more with **1 Stick + 1 Redstone** at a crafting table.
- Put it in a hotbar slot. Just tapping/selecting that slot (one tap on
  touch, or its number key) instantly swaps whatever you were just holding
  with whatever is in your off-hand, then snaps you right back to that
  slot — the button itself is never actually equipped.

## Installing

Tap `build/OffhandSwap.mcaddon` on your phone/tablet (or double-click it on
desktop) with Minecraft installed — it imports both packs automatically.
Then, in a world, enable both the **Offhand Swap** behavior pack and the
**Offhand Swap Resources** resource pack under Settings.

## Project layout

- `BP/` — behavior pack (script logic, item definition, crafting recipe)
- `RP/` — resource pack (item texture, display name)
- `build/` — packaged `.mcpack`/`.mcaddon` files, rebuild with:
  ```
  cd BP && zip -r -q -X ../build/OffhandSwap_BP.mcpack .
  cd RP && zip -r -q -X ../build/OffhandSwap_RP.mcpack .
  cd build && zip -q -X OffhandSwap.mcaddon OffhandSwap_BP.mcpack OffhandSwap_RP.mcpack
  ```
