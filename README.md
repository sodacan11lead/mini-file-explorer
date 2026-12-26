# Mini File Explorer

> **Nightly branch:** this branch carries the redesigned AMOLED-first interface
> (version `4.21.0-nightly`) with native thumbnails, ZIP support and grouped
> settings. The `main` branch keeps the classic interface.

![Icon](docs/images/icon.png)

A small, simple, privacy-friendly file explorer for Android, designed with
compatibility in mind. It is a maintained fork of
[Little File Explorer](https://github.com/martinmimigames/little-file-explorer)
by [martinmimigames](https://github.com/martinmimigames), released under the
GNU GPL v3 (see [LICENSE.md](LICENSE.md)).

## Features

- Lightweight release APK (about 95 KB) with no third-party runtime libraries
  and no `INTERNET` permission
- AMOLED-first interface: pure black background, monochrome line icons, quiet
  neutral surfaces and one amber accent
- Native image and video thumbnails generated on demand for rows near the
  viewport, with a bounded memory cache and a 32 MB disk cache in the app cache
  directory (can be toggled off or cleared)
- Icon and file name size presets: Compact, Normal, Large and Extra large
- ZIP support: browse the entries of a `.zip` without extracting, create ZIP
  archives from selected files/folders and extract `.zip` archives into a new
  folder (with zip-slip protection), all with progress and cancel support
- Basic file operations: cut, copy, paste, rename and delete
- Robust copy, move and delete operations: progress bar and Cancel action in a
  foreground notification, free-space check before copying, overwrite conflict
  dialog (Replace / Keep both / Skip / Cancel) and atomic file copies through a
  temporary file
- Creates folders and shows a warning when a name is invalid or already in use
- Multi-file selection, select all / invert selection and multi-file share
- File name filter, hidden-file toggle, and sorting by name, modified time or
  size with independent ascending/descending direction (defaults to modified
  time, descending)
- Grouped Settings dialog: Appearance (theme, icon size, thumbnails), Browsing
  (sort by, direction, hidden files) and Storage (clear thumbnail cache)
- Drive menu to switch between internal and removable storage
- File/folder path copying to the clipboard
- File details with size, last-modified date, MIME type and MD5 checksum
- Opens files with the default app and can act as a `GET_CONTENT` /
  `OPEN_DOCUMENT` picker
- AMOLED (default), dark, light and system themes
- Minimal permissions (storage only, with `MANAGE_EXTERNAL_STORAGE` on
  Android 11+)
- Supports Android 5.0+ (API 21) with targetSdk 34

## Download and build

Every push to `main` or `nightly` and every manual run of the **Android CI**
workflow builds both a debug and a release APK on GitHub Actions (nothing needs
to be installed on your PC):

1. Open the **Actions** tab of this repository.
2. Select the latest **Android CI** run on the branch you want.
3. Download `mini-file-explorer-debug` (installable debug APK) or
   `mini-file-explorer-release` (minified release APK signed with an ephemeral
   CI key).

The CI workflow builds with JDK 17, Android SDK platform 35 and build-tools
35.0.0, using AGP 8.7.3 and Gradle 8.9 (minSdk 21, targetSdk 34).

### Local build (optional)

```sh
# Optional: create keystore.properties in the project root to sign releases
./gradlew assembleDebug
./gradlew assembleRelease
```

`keystore.properties` format:

```properties
storeFile=/absolute/path/to/your.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

If `keystore.properties` is absent, the debug APK is signed with the standard
Android debug key and the release APK is left unsigned.

## Project layout

```
app/src/main/java/com/martinmimigames/simplefileexplorer/
  MainActivity.java            Activity, UI wiring, dialogs and selection
  AppState.java                Shared UI state and theme/sort/mode constants
  ThumbnailLoader.java         Native image/video decoding and caches
  ThumbnailCoordinator.java    Viewport-based thumbnail binding
  SettingsController.java      Grouped settings dialog and preferences
  layout/SettingsDialogContainer.java  Grouped settings panel UI
  ZipController.java           ZIP creation/extraction dialogs and tasks
  ZipOperation.java            ZIP read/write/list helpers (java.util.zip only)
  layout/ZipContentsDialogContainer.java  Read-only ZIP entry browser
  FileTaskService.java         Foreground service with progress + cancel notification
  layout/PasteConflictDialogContainer.java  Overwrite conflict dialog
  ItemSize.java                Icon/name size presets
  FileOperation.java           File copy/move/delete/rename helpers
  FileProvider.java            Content provider for sharing/opening files
  FileOpener.java              External app intents
  PermissionManager.java       Storage permission flow
```

## Changes in this fork

- Bundled the required `mg.utils` helper classes (Clipboard, MainThread and
  ToastHelper) directly in the source tree so builds are self-contained.
- Fixed crashes and bugs found during the code audit:
  - Null action / missing storage / unreadable folder handling
  - Invalid, empty or path-traversal names when creating folders and renaming
  - Renaming to an existing name no longer silently creates a `(copy)` file
  - Moving or copying a folder into itself is now rejected
  - Partial copies are cleaned up on failure, and streams are always closed
  - MD5 output is always 32 hex characters (leading zeros were dropped)
  - File details tasks are cancelled and ignored when stale
  - Selection is captured on the UI thread before paste/delete operations
  - List refresh race conditions and UI-thread violations fixed
  - Hardened `FileProvider` URI parsing, MIME lookup and file-open error handling
  - Shared files now receive proper read URI permission grants
  - Added a pure-black AMOLED theme alongside the existing System/Light/Dark
    themes; fresh installs now start in the AMOLED theme.
- Rebuilt the interface as a restrained, lightweight UI:
  - 4dp spacing rhythm, 52dp file rows, 44dp controls and a two-line header
    with folder title, path and filter field
  - Monochrome line icons from one set, tinted with the current text role,
    replacing the colourful pixel-art file icons in the list
  - One amber accent kept for the selection tab, input focus and small
    details; neutral warm-tinted surfaces for menus, dialogs and action bars
  - Flat ghost actions in bottom selection bars, a quiet mono storage
    readout and sentence-case interface copy without exclamation marks
  - Rounded panels and dialogs with hairline borders and no glow, gradient
    or elevation shadows
- Sort direction is now persisted across restarts.
- Back button cancels an active selection before leaving the folder.
- Replaced the Docker-only build with a standard GitHub Actions build and a
  conditional signing configuration.
- Removed the unused `REQUEST_INSTALL_PACKAGES` permission.
- Nightly additions:
  - Modernized Android build: AGP 8.7.3, Gradle 8.9, compileSdk 35, targetSdk
    34 and minSdk 21; removed the legacy `drawable-nodpi` icons.
  - Native image and video thumbnails using only `BitmapFactory` and
    `MediaMetadataRetriever` (no third-party libraries): bounded LRU memory
    cache, disk cache under `cacheDir/thumbs` capped at 32 MB, viewport-based
    loading with off-screen release, EXIF orientation handling and API guards.
  - Icon and file name size presets, selectable from Settings and persisted in
    `SharedPreferences`.
  - Native ZIP support using `java.util.zip`: browse archive entries without
    extracting (name, size and folder summary, up to 500 rows shown), create
    archives from one or many selected items (written to a temporary file,
    then renamed) and extract `.zip` files from the file actions dialog with
    zip-slip rejection. Creation and extraction run in `FileTaskService` with
    a progress notification and Cancel action.
  - Grouped Settings dialog replacing the scattered menu toggles; the menu now
    contains Settings and New folder, while storage switching lives in a
    drop-down button next to the folder title and path. Added a thumbnails
    on/off switch and a clear-thumbnail-cache action.
  - Default sort is now modified time, descending (preference key bumped to
    `sorter3` so the new default also applies to existing nightly installs).
  - Refactored `MainActivity` into `AppState`, `ThumbnailCoordinator`,
    `SettingsController` and `ZipController`.
  - Adaptive launcher icon (`mipmap-anydpi-v26` and `-v33` with monochrome
    layer for themed icons) using a vector folder glyph on the dark app
    background; the legacy density PNGs remain as fallback for Android 7 and
    below.
  - Robust file operations: `FileOperation` now reports byte progress, supports
    cancellation, writes file copies atomically through a temporary file and
    provides total-size helpers. Copy, move and delete run in a native
    foreground service (`FileTaskService`) with a progress notification and a
    Cancel action (plus the runtime `POST_NOTIFICATIONS` request on Android
    13+). Pasting over existing items asks Replace / Keep both / Skip / Cancel,
    and copy operations check free space before starting.
  - Configuration-change state restore: filter text, list scroll position,
    selection and paste/cut mode survive rotation. A running file task is
    reattached from `FileTaskService.isRunning()` and a pending notification
    permission request is resumed after recreation.
  - Reworked selection bars: single selection shows Open / Rename / Delete /
    More and multi-selection shows Cut / Copy / Delete / More, with a live
    selection label (file name or "N selected"). Delete opens a confirmation
    asking "Do you want to delete \"name\"?" (or lists the selected items)
    with No on the left and Yes on the right. The More dialog offers
    type-aware options (Details, Copy path, Zip, Browse contents, Extract,
    Cut, Copy, Delete, Zip selected, Deselect all). The top quick-selection
    Share is disabled when folders are selected, Cut/Copy confirm with a
    toast, and Paste is disabled with a dimmed state when it does not apply.

## Credits

- UI redesign follows the **unslop** method by Damir Sokolovsky
  ([@heydamir](https://x.com/heydamir)), licensed CC BY 4.0:
  https://github.com/heydamir/unslop

## License

GPL-3.0. See [LICENSE.md](LICENSE.md) for the full text.
Original work Copyright (c) martinmimigames and contributors.
