# AE2 Mouse Tweaks Bridge

Client-side Forge 1.20.1 mod. Makes the Mouse Tweaks mouse wheel work in AE2 terminals, which normally swallow the wheel for list scrolling.

## Behaviour

- **Wheel over an ME grid item:** wheel up moves one item from your inventory into the network, wheel down moves one from the network into your inventory.
- **Wheel over an inventory slot:** wheel up pulls one more of that item from the network into the stack, wheel down pushes one into the network.
- **Wheel over crafting-grid slots:** normal Mouse Tweaks behaviour.
- **Shift or Ctrl held:** normal AE2 behaviour (Ctrl+wheel scrolls the list).

Respects the Mouse Tweaks wheel settings (enabled, item scaling, direction). It does not modify the AE2 or Mouse Tweaks jars.

## Install

Drop `ae2mtbridge-forge-1.20.1-1.3.0.jar` into your `mods` folder. Needs Forge 1.20.1, Mouse Tweaks and AE2. Client side only.

Tested with Monifactory (AE2 15.4.10-cosmolite.36, Mouse Tweaks 2.25.1, Forge 47.4.28).

## Known limits

Items only, not fluids or chemicals. Tested in singleplayer and multiplayer.

## Source

`src/` holds the Java sources, `resources/` the mod metadata. The mod patches AE2's `MEStorageScreen` with a Mixin and uses SRG names for Minecraft members (built against compile-only stubs, no Gradle project yet).

## License

MIT, see `LICENSE`.

Vibe-coded by Claude. But it works. Take it or leave it.
