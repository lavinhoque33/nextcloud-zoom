# Nextcloud Zoom

A personal build of the [Nextcloud Android app](https://github.com/nextcloud/android) whose full-screen
image viewer keeps full resolution and can zoom far enough to read very tall images (comic strips,
long screenshots). It installs next to the official app as **Nextcloud Zoom**
(`com.nextcloud.client.zoom`) with its own account type and provider authorities, so the store app is
untouched and keeps updating.

## What changes

Upstream's viewer loses detail in three places; for a 540×21242 strip the result is unreadable at any zoom.

| Where | Upstream | Nextcloud Zoom |
|---|---|---|
| Image not downloaded | requests a preview at half the screen size | requests a preview twice the screen's short side; strips come back at full width |
| Image downloaded | decodes to fit the screen (540×21242 → 67×2655) | decodes at full resolution up to 16 MP |
| Zoom levels | fixed 1× / 1.75× / 3× | double tap fills the screen along the short side; maximum is 3× past that and past 1:1 pixels |

While zoomed in, swipe to pan the current image. Zoom back out until the whole image fits to swipe to another file.

Gallery thumbnails and the preview cache are unchanged.

The `zoom` flavor is otherwise the F-Droid (`generic`) build, so it also has no Google Play
restriction on opening `.apk` files.

Files: `app/src/zoom/`, the `zoom` flavor in `app/build.gradle.kts`, `DetailZoomPhotoView.kt`,
`BitmapUtils.decodeFileForViewer`/`decodeBytesForViewer`, `ResizedImageGenerator.getFullDetail`,
`getFullDetailPreviewEndpoint`, and the viewer changes in `PreviewMediaFragment` and
`ResizedImageGenerationJob`.

## Reading PDFs

Tap a PDF to open it in Nextcloud Zoom. A PDF that isn't on the phone is downloaded into the app's cache, with a
progress bar, so it doesn't fill the app's storage folder and the file stays "not downloaded". The cache keeps the
latest version of each PDF you read, so reopening one, even offline, needs no new download; a newer version on the
server is downloaded once the file list shows it. The cache holds up to 1 GB and deletes the PDFs read longest ago
first. Android's **Clear cache** empties it. Downloaded PDFs open from the phone. Encrypted (end-to-end) PDFs are
still downloaded normally before opening.
Scroll to read. Tapping a page leaves you in the document at the same position. Each page fits the reader width
independently, even when a document mixes page sizes. To use another reader, choose **Open with** in the file's menu;
that keeps a downloaded copy.
Tap once or scroll to hide the filename and Android's system bars. Double-tap the page to bring them back.
You can also swipe from the screen edge for system navigation. Back restores the file list's toolbar and bottom tabs.

Scrolling shows a page slider on the right edge with the current page and the page count. It hides again
after a moment of no scrolling; drag the handle while it is visible to jump through the document.
Pinch to zoom a page up to 4×. Once the pinch ends, the visible pages are rendered again at a higher resolution
(up to 8 megapixels per page), so small print stays readable. While zoomed in, drag in any direction to pan, and
pinch back out to return to fit-width.

PDF thumbnails in the file list show the top of the first page. Downloaded PDFs get their thumbnail on the phone;
other PDFs use the server's preview, which needs `OC\Preview\PDF` in the server's `enabledPreviewProviders`
(plus Imagick and Ghostscript). In grid view a PDF's page fills its cell.

## Names in grid view

Grid view shows file names on two lines across the whole cell, cut off at the end when they are longer.
Names wrap at spaces and after `-`, `_` and `.`, so `MikaylaTG-Some Low Level Dungeon` breaks after the dash.
The ⋮ button sits on the top-right corner of the thumbnail instead of next to the name, and PDF names leave
out `.pdf` because the thumbnail already shows the page. The list view and file details show full names.

## Unlocking files

A lock on the server stays until its holder releases it, or until the `files_lock` app's timeout, which is off by
default. Text versions before 9.0.3 (Nextcloud 35.0.4) keep their lock when an editor disappears without ending its
session, for example when Android kills the app or a browser tab crashes; newer ones clear such locks with a background
job. Leaving the app's text editor with Back ends the session. For a file you own,
**Force unlock** in its menu (file list, file details and previews) removes any lock after a warning. Your own manual
lock keeps the plain **Unlock file**. Files owned by someone else and locked by someone else can't be unlocked: the
server refuses it.

Code: `FileLockingHelper.kt` (who may unlock), `FileLockToggle.kt` (confirmation, request and refresh),
`FileActionsBottomSheet.kt` (upstream hides every action of a locked file; the fork doesn't) and
`TextEditorWebView.closeEditor` (Back).

## Refreshing thumbnails

A file changed on the server's disk (by a cloud sync, SFTP or SMB) keeps the thumbnail of its old version:
Nextcloud only deletes thumbnails when a file is written through Nextcloud. **Refresh thumbnails** in a folder's
⋮ menu, or in the menu of the folder you are in, asks the server to rescan that folder and its subfolders and to
delete all their thumbnails. The phone then drops its own copies, so every thumbnail is made again from the
current file. It isn't offered for the top folder or for end-to-end encrypted folders.

The action needs the **Preview Refresh** server app from `server/previewrefresh/` (Nextcloud 35). Install it as
the web server user and enable it:

```sh
cp -r server/previewrefresh <nextcloud>/apps/   # or custom_apps/
occ app:enable previewrefresh
```

The app also adds `occ previewrefresh:refresh`, which rescans all users' files and deletes only thumbnails made
from an older version of their file; run it nightly. Pass a path (`alice/files/Photos`) to limit it to one folder,
`--force` to delete all thumbnails there, and `--skip-scan` to skip the rescan. The app declares
`max-version="35"` because it uses Nextcloud's internal scanner and preview classes; after a major server upgrade
Nextcloud disables it until those are checked and the limit is raised.

## Naming DeviantArt shares

Chrome shares an image as a temporary file named after the current time (`17954983418615250855942575203020.jpeg`)
and passes the page it came from as text. When that page is a DeviantArt deviation, the upload name field is
filled with `{author}-{title}.{ext}` (for example `dyrk-wyst-Sunrise River.jpg`). Author and title come from
DeviantArt's public oEmbed endpoint. If that request fails, they come from the page URL (`/<author>/art/<Title-Slug>-<id>`).
The name can still be edited before tapping Upload, and a name you already edited is never replaced.

Code: `DeviantArtShareName.kt` and `ReceiveExternalFilesActivity.lookUpDeviantArtFileName`.

## Build and sign

```sh
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew :app:assembleZoomRelease
cd app/build/outputs/apk/zoom/release
zipalign -f -p 4 app-zoom-release-unsigned.apk aligned.apk
apksigner sign --ks ~/.android/nextcloud-zoom-release.jks \
  --ks-pass file:$HOME/.android/nextcloud-zoom-release.pass --ks-key-alias nczoom \
  --out Nextcloud-Zoom.apk aligned.apk
```

Always sign with the same key (`~/.android/nextcloud-zoom-release.jks`, not in this repository):
Android only installs an update over an app signed with the same key. A different key means
uninstalling Nextcloud Zoom first and logging in again.

## Update to a new upstream release

```sh
git fetch upstream --tags
git rebase --onto <new-tag> <old-tag> zoom
```

Then build, sign and install as above. The change is small and confined to the image viewer, so
conflicts are rare; when they happen they are in `PreviewMediaFragment.kt` or `ResizedImageGenerator.kt`.
