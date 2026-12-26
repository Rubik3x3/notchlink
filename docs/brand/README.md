# NotchLink brand

The mark is the MacBook notch: a black shape hanging from the top edge, with a green dot that means "connected". The rest of the brand stays out of its way: flat colors, no gradients, one typeface.

<p>
  <img src="png/icon.png" width="96" alt="App icon">
  <img src="png/icon-dark.png" width="96" alt="App icon, dark">
</p>

## Colors

| Name | Hex | Use |
|---|---|---|
| Ink | `#0B0B0F` | The notch, text on light backgrounds, dark backgrounds |
| Paper | `#F4F4F6` | The icon tile, light backgrounds |
| Signal | `#30D158` | The dot. Only for "connected" or "live", never for large areas |
| Graphite | `#1C1C1E` | Icon tile in dark mode |

## Type

The wordmark is set in [Inter Display](https://rsms.me/inter/) Bold with −2% tracking and converted to outlines, so it doesn't need the font installed. Inter is under the SIL Open Font License. The banner text is Inter Medium and Regular, also converted to outlines and sized so the tagline ends where the wordmark does. Use Inter for any other brand text; inside the apps, use the system font.

## Files

| File | Use |
|---|---|
| `icon.svg`, `icon-dark.svg` | App icon (avatars, docs) |
| `icon-macos.svg` | Full-bleed version for `AppIcon.icns`: macOS 26+ applies its own mask, and icons that draw their own shape get a grey plate |
| `icon-play.svg` | Google Play listing: a full square, because Play rounds the corners itself. The curves of the notch follow that rounding |
| `mark.svg`, `mark-white.svg` | The mark on its own, on light or dark backgrounds |
| `mark-mono-black.svg`, `mark-mono-white.svg` | One color, for print, engraving or watermarks |
| `wordmark.svg`, `wordmark-white.svg` | The name on its own |
| `lockup.svg`, `lockup-white.svg` | Icon and name together, the default for headers and slides |
| `banner.svg`, `banner-dark.svg` | README header and GitHub social preview (1280×640) |
| `png/` | PNG exports of all of the above |

After editing an SVG, run `./export.sh` to regenerate the PNGs and `Resources/AppIcon.icns`.

## Usage

- Leave free space around the mark at least as wide as the notch is tall.
- Don't recolor the notch, add gradients or effects, or rotate the mark.
- On photos, use the white mark over a dark area of the image.
- The green dot stays green in color versions. In one-color versions it becomes a hole.
