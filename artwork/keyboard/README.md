# Keyboard icon sources

These SVGs were supplied by the project owner from the shared `CodexWork/svg` folder. Original SVG Repo comments and path data are preserved. The corresponding Android VectorDrawables are `app/src/main/res/drawable/ic_key_{shift,enter,language}.xml`.

The vector conversions retain the original viewport, fill/stroke geometry, and stroke caps/joins. The keyboard sizes and centres each icon in its key and applies the foreground colour. The lowercase Shift uses the supplied outline. `ic_key_shift_filled.xml` derives the uppercase state from that SVG's outer path, without the inner cutout. Caps lock adds a small underline beneath the filled arrow.

`menu.svg` is the owner's supplied `menu-2-svgrepo-com.svg` from the same shared folder. Its four rounded-square paths replace the toolbar's three-dot menu in `ic_toolbar_more.xml`. The conversion retains the 25 × 25 viewport and 1.5-unit rounded strokes; a 0.5-unit translation accounts for the SVG's negative viewBox origin. Stroke colour follows the toolbar foreground.
