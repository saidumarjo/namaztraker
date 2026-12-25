Makes `app/src/main/assets/quran/mushaf.json` (already made and committed; the build does not run this).

`just_old.ts`, `qt_old.ts` and `tj_old.ts` are taken from DigitalKhatt/digitalkhatt-js (MIT), with small changes.
Not kept here: `quran_text_old_madinah.ts`, `oldmadina.otf` (OFL 1.1) and `hb.wasm` from the same repository
(`apps/site-angular/src/...`). `paths_old.json` holds the outline of every glyph of the font as SVG path text.

Order: `bun build_old.ts`, then `python3 check.py` (compares every ayah with `quran/text.json`), then `python3 pack.py`.
