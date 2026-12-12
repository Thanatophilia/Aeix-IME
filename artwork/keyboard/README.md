# Keyboard icon sources

These SVGs were supplied by the project owner from the shared `CodexWork/svg` folder. Original SVG Repo comments and path data are preserved. The corresponding Android VectorDrawables include `app/src/main/res/drawable/ic_key_{shift,enter,language,send}.xml` and the toolbar icons described below.

The vector conversions retain the original viewport, fill/stroke geometry, and stroke caps/joins. The keyboard sizes and centres each icon in its key and applies the foreground colour. The lowercase Shift uses the supplied outline. `ic_key_shift_filled.xml` derives the uppercase state from that SVG's outer path, without the inner cutout. Caps lock adds a small underline beneath the filled arrow.

`menu.svg` is the owner's supplied `menu-navigation-grid-1528-svgrepo-com.svg` from the same shared folder. Its heavier four-square design replaces the previous outlined menu in `ic_toolbar_more.xml`. The conversion preserves the original black fill, even-odd fill rule, path data and 21 × 21 viewport. Translation by (-83, -39.5) combines the SVG's nested groups with its negative viewBox origin.

`send.svg` preserves the supplied `send-1-svgrepo-com.svg`. Its paper-plane path becomes `ic_key_send.xml`, displayed on the Enter key when the editor requests Send. The vector retains its 24 × 24 viewport, 2-unit stroke and rounded caps/joins, with the keyboard foreground colour.

`keyboard.svg` preserves the supplied `keyboard-svgrepo-com.svg`. Its paths become `ic_toolbar_input_mode.xml`, shared by the toolbar and secondary-menu input-mode entries. The conversion retains the 24 × 24 viewport and even-odd frame cutout, with the toolbar foreground colour.
