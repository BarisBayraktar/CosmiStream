# homescreen: show wide artwork on application cards

Merge request for [plasma/plasma-bigscreen](https://invent.kde.org/plasma/plasma-bigscreen), based on master at
`5f70382`. Patch: `0001-homescreen-show-wide-artwork-on-application-cards.patch`.

## Description

`IconDelegate` already has an `artwork` property ("TODO: Wide artwork to fill the card with instead of the icon"), and the card already draws it, but nothing sets it. This MR gives applications a way to provide that artwork.

### Where the artwork comes from

1. The desktop entry key `X-KDE-Bigscreen-Artwork`: an absolute path, or a file name looked up in `$XDG_DATA_DIRS/plasma-bigscreen/artwork/`.
2. If the key is missing, a file named after the desktop file id: `$XDG_DATA_DIRS/plasma-bigscreen/artwork/<desktop file id>.{png,jpg,jpeg,webp}`. Packages can then ship card artwork the way they ship icons, without editing their desktop file, and users can add their own under `~/.local/share/plasma-bigscreen/artwork/`.

Recommended format: 16:10, matching the card (`cardHeight = cardWidth * 0.625`), e.g. 640×400 or 1280×800. The card uses `PreserveAspectCrop`, so other aspect ratios still work.

Cards without artwork look exactly as before: the icon on the tinted card.

### Changes

- `applicationlistmodel.{h,cpp}`: new `applicationArtwork(KService::Ptr)`, which resolves the artwork as described above. New `ApplicationArtworkRole`, added at the end of the role enum so existing role values don't change. `itemMap()` now includes the artwork.
- `favslistmodel.{h,cpp}`: the same role. Favorites look the artwork up from the installed service each time instead of storing it, so it follows the application when it is updated or removed.
- `AppDelegate.qml`, `FavDelegate.qml`: bind the role to `artwork`.
- `IconDelegate.qml`: the TODO comment now describes the property.

### Testing

- Full build of this branch, run as a Plasma Bigscreen session in an Arch Linux VM with Plasma 6.8.4. An application with artwork (found by its desktop file id) shows it in both Favorites and Applications; applications without artwork show their icon as before.
- Plasma 6.8.4 doesn't have `org.kde.plasma.private.inhibition` yet, so `PowerManagementItem.qml` was stubbed in the VM to load the homescreen. That change is not part of this MR.
- `applicationArtwork()` was also built against KF6Service and run on test desktop entries with `XDG_DATA_DIRS` pointing at a test artwork folder. All four cases resolved correctly: the desktop file id, a key with a file name, a key with an absolute path, and no artwork (empty string).
- To try it: put a 640×400 PNG at `~/.local/share/plasma-bigscreen/artwork/org.kde.dolphin.png` and restart the homescreen; the Dolphin card shows the image.

### Known limitations

- Artwork is read when an application is added to the model, so adding or removing artwork for an application that is already installed shows after the homescreen restarts (or that application's entry changes).
- The Recent row uses a different model (`Kicker.RecentUsageModel`), so its cards still show icons.

### Example artwork

`example-artwork.png`, the card that [CosmiStream](https://codefloe.com/BarisBayraktar/CosmiStream) uses under the desktop file id convention.

## How to submit

1. Fork plasma/plasma-bigscreen on invent.kde.org (you need a KDE Identity account).
2. In a clone of your fork:
   ```sh
   git checkout -b app-artwork origin/master
   git am /path/to/0001-homescreen-show-wide-artwork-on-application-cards.patch
   git push -u origin app-artwork
   ```
3. Open the merge request against `plasma/plasma-bigscreen:master`, and paste the Description above.
