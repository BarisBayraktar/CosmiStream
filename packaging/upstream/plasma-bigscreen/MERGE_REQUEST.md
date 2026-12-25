# homescreen: show wide artwork on application cards

Merge request for [plasma/plasma-bigscreen](https://invent.kde.org/plasma/plasma-bigscreen), based on master at
`5f70382`. Patch: `0001-homescreen-show-wide-artwork-on-application-cards.patch`.

## Summary

`IconDelegate` already has an `artwork` property ("TODO: Wide artwork to fill the card with instead of the
icon"), and the card already draws it, but nothing sets it. This MR gives applications a way to provide
that artwork.

**Where the artwork comes from:**

1. The desktop entry key `X-KDE-Bigscreen-Artwork`. It can be an absolute path, or a file name that is looked up
   in `$XDG_DATA_DIRS/plasma-bigscreen/artwork/`.
2. If the key is missing, a file named after the desktop file id:
   `$XDG_DATA_DIRS/plasma-bigscreen/artwork/<desktop file id>.{png,jpg,jpeg,webp}`. Packages can then ship card
   artwork the way they ship icons, without editing their desktop file. A user can also add one under
   `~/.local/share/plasma-bigscreen/artwork/`.

**Recommended format:** 16:10, matching the card (`cardHeight = cardWidth * 0.625`), for example 640×400 or
1280×800. The card crops with `PreserveAspectCrop`, so other aspect ratios still work.

## Changes

- `applicationlistmodel.{h,cpp}`
  - New `applicationArtwork(KService::Ptr)`, which resolves the artwork as described above.
  - New `ApplicationArtworkRole`, added at the end of the role enum, so existing role values don't change.
  - `itemMap()` now includes the artwork.
- `favslistmodel.{h,cpp}`: the same role. Favorites look the artwork up from the installed service each time
  instead of storing it, so it follows the application when the application is updated or removed.
- `AppDelegate.qml`, `FavDelegate.qml`: bind the role to `artwork`.
- `IconDelegate.qml`: the TODO comment now describes the property.

Cards without artwork look exactly as before: the icon on the tinted card. The tint still comes from the
icon's colours.

## Testing

- **Compile check:** both changed C++ files compile against Qt 6 / KF6 headers (`g++ -std=c++20 -fsyntax-only`).
- **Lookup test:** `applicationArtwork()` was built against KF6Service and run on test desktop entries with
  `XDG_DATA_DIRS` pointing at a test artwork folder. All four cases resolved correctly:
  - the desktop file id convention
  - a key with a file name
  - a key with an absolute path
  - no artwork (empty string)
- **Not tested:** a full Plasma Bigscreen build and running session.
- **To try it:** put a 640×400 PNG at `~/.local/share/plasma-bigscreen/artwork/org.kde.dolphin.png` and open the
  launcher. The Dolphin card shows the image. Remove the file and the icon is back after the next sycoca update.

## Known limitation

The artwork is read when an application is added to the model. If artwork is added or removed for an
application that is already installed, the change shows after the next restart of the homescreen, or after
that application's entry changes. Icons behave the same way today.

## Example

`example-artwork.png` is the card that [CosmiStream](https://codefloe.com/BarisBayraktar/CosmiStream), a
GPL-3+ media center, installs for itself under the desktop-file-id convention.

## How to submit

1. Fork plasma/plasma-bigscreen on invent.kde.org (you need a KDE Identity account).
2. In a clone of your fork:
   ```sh
   git checkout -b app-artwork origin/master
   git am /path/to/0001-homescreen-show-wide-artwork-on-application-cards.patch
   git push -u origin app-artwork
   ```
3. Open the merge request against `plasma/plasma-bigscreen:master`, and paste the Summary, Changes and Testing
   sections above as the description.
