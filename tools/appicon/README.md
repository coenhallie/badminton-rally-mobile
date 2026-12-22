# App icon

`generate.py` renders the launcher icon for both platforms from the Volleya
wordmark and writes it straight into `androidApp/` and `iosApp/`. The PNGs in
those trees are generated - change this script and re-run it, don't hand-edit
them.

```sh
python3 tools/appicon/generate.py     # needs Pillow
```

The mark is `V.`, the wordmark's first letter plus its trailing period, set in
Archivo Bold. The full `Volleya.` is hard to read at launcher sizes. Android's
adaptive mask guarantees only the inner 66dp circle of a 108dp canvas.
`generate.py` checks that the mark fits inside that circle.

White on `#0B0C0D`, the same near-black as the wordmark's ink and as
`VolleyaPalette.textHeading` in light / `bg` in dark.

What it writes:

| Path | |
|---|---|
| `mipmap-*/ic_launcher_foreground.png` | adaptive foreground, mark on alpha |
| `mipmap-*/ic_launcher_monochrome.png` | themed icons (Android 13+), same silhouette |
| `mipmap-*/ic_launcher{,_round}.png` | legacy, unused at minSdk 26 but kept in step |
| `AppIcon.appiconset/AppIcon.png` | iOS 1024, opaque - App Store rejects alpha |
| `tools/appicon/play-store-512.png` | Play Console listing icon |

The Play Console icon is **not** read from the APK - it is a separate upload in
the console's store listing, so changing the launcher icon alone leaves the old
mark on the store page. Re-upload `play-store-512.png` after any change here.
App Store Connect does take the 1024 from the asset catalog, so iOS needs
nothing extra.

The tile colour lives in `drawable/ic_launcher_background.xml`, not here.
