# Start screen comparison

![The same Start screen with rounded gradient tiles, a flat accent, and an image clipped to the tiles](start-comparison.svg)

The comparison uses the same four-column grid, tile sizes, apps and sample content throughout. A is a current-style control based on the rounded tiles, gradient and top-right labels on the test device; it isn't a screenshot or a claim about StyleRunner's defaults. The calendar event, clock and note are mock data.

## What the comparison shows

- **The layout does the most work.** The wide calendar is a focal point even in A. StyleRunner already supports this hierarchy; an example layout can show it without asking everyone to start with the same pins.
- **Flat accent is the clearest first direction.** In B, square edges and dark seams make the tiles read together. Consistent, low labels and unframed glyphs let the event copy take priority. The default app icon should still have a clear fallback whenever a monochrome icon isn't supplied.
- **Picture-through-tiles is the more expressive alternative.** In C, the image feels continuous because it shares one coordinate space across tiles and stops at the gutters. The calendar keeps a solid fill where readability matters most. This illustration is a favorable case; bright, busy photos are the real test.

[Microsoft's Windows Phone 7/8 comparison](https://blogs.windows.com/windowsexperience/2012/11/02/the-story-behind-the-windows-phone-8-start-screen/) explains the different tile sizes and why the App list kept a visible affordance. [Ars Technica's 8.1 and 10 Mobile screenshots](https://arstechnica.com/gadgets/2015/12/windows-10-mobile-review-windows-on-phones-gets-rebooted-again/) show the distinction between art visible through tiles and full wallpaper behind translucent tiles. The text-only drawer in StyleRunner remains a deliberate choice.

## Proposed order

1. **Prototype an opt-in Classic look using today's settings.** Put together a four-column example with one accent, square corners, tightly spaced tiles, centered glyphs and bottom-left labels. Leave existing layouts and icon selections intact. Check whether the effect holds with a mix of real Android icons and widgets before adding another styling control.
2. **Make one large tile worth the space.** Prototype a next-event tile with title and time, and useful empty and permission-denied states. Keep copy readable at larger Android font sizes. Compare the static and updating versions on a phone using the same pins.
3. **Simplify All Apps navigation.** Compare the current drawer against a text-only view with a visible search affordance and an A–Z jump. Preserve the icon grid and existing gesture access. Check that a first-time user can find the drawer and launch an app without being taught a new gesture.
4. **Try picture-through-tiles separately.** Use a StyleRunner-selected picture for the first pass; Android's system wallpaper can continue to render behind Home as it does today. Check shared image alignment while scrolling, text contrast on both bright and dark photos, and an opaque fallback for informative tiles.

Keep tile press, launch, and return motion as the baseline. Motion tuning can follow the visual and navigation tests, with reduced motion exercised in each prototype.
