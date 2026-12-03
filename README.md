# NavBar — Phase 1 (0.9.3 alpha)

Experimental LSPosed module. Android 15+, modern Xposed API 102. Only SystemUI scope. App opening and closing animations remain stock. The iOS proportions are approximate. Test portrait, landscape, lock screen, keyboard, immersive mode and quick switching before release.

Styles: iOS Adaptive (including forced dark/light), Fade, Live Blur and Liquid Glass. Settings apply through the appearance-only provider after initial activation/restart. Removed Wave, Spectrum, Breathing and Static. Glass uses a small cropped in-memory backdrop, excludes the navigation surface, does not request secure or protected layers, and stops requesting on keyguard or screen-off. The shader is a new capsule-specific implementation. Capture availability is firmware-dependent; normal indicator fallback is expected if unavailable. Default backdrop cap 30 FPS, adjustable up to 60; not a measured performance guarantee. No image is saved to disk or transmitted.

Architecture reference: GlassLayer 1.4.0 by drdisagree (provided source archive, GPL-3.0), especially ScreenCaptureBridge, BackdropCapture, BackdropBlur and LiquidGlassShader. Its source credits Kyant's AndroidLiquidGlass (Apache 2.0). NavBar's Java capture adapter and capsule AGSL renderer are independently written, not a bundled copy of GlassLayer. GlassLayer itself was tested by its author on PixelOS Android 17, not Samsung.

Build: GitHub Actions, debug-signed APK artifact. Do not replace SystemUI or launcher APKs. Disable the module and reboot if SystemUI is unstable.

## 0.9.3 renderer compatibility
Independent canvas and image-setter hook installation, optional native dark-intensity field with paint-based fallback, multiple navigation-view discovery paths, no writes to native canvas paint/radius, and display-vsync invalidation for the canvas Fade theme. Existing short-edge-based geometry and landscape overlay are retained. Samsung firmware behavior and visual parity require on-device verification.
