# MetroLoop preview page

A static page with two working phone demos. No build step, no framework, nothing loaded from another site.
Every cover, artist, song and show on it is made up.

## Open it

Serve the folder and open the address (opening `index.html` straight from disk also works in most browsers):

    python -m http.server 8000

Then go to http://localhost:8000/

## Files

- `index.html`, `site.css`, `site.js`: the page.
- `phone-a.html`, `phone-b.html`: the two demos (style A and style B). The page shows them in frames and sets
  theme, bar material and shape through `phone.js`.
- `covers/`: the 13 drawn covers. `python tools/make_covers.py` redraws them.
- `share.jpg`: the 1200 by 630 picture for link previews. `python tools/make_share.py` redraws it from `tools/share.html`.
- `fonts/`: Inter, with its licence (`OFL.txt`).

All links are relative, so the folder works under a sub-path such as `/MetroLoop/`.
The page address in the share tags is `https://looprook.github.io/MetroLoop/`.
