# Mini File Explorer

![Icon](docs/images/icon.png)

A small, simple, privacy-friendly file explorer for Android, designed with
compatibility in mind. It is a maintained fork of
[Little File Explorer](https://github.com/martinmimigames/little-file-explorer)
by [martinmimigames](https://github.com/martinmimigames), released under the
GNU GPL v3 (see [LICENSE.md](LICENSE.md)).

## Features

- Lightweight APK (under 100 KB) with no third-party runtime libraries
- Basic file operations: cut, copy, paste, rename and delete
- Native ZIP support using `java.util.zip`: browse the contents of a `.zip`
  without extracting, create ZIP archives from the selected items and extract
  archives safely (zip-slip protection), with a progress notification and a
  Cancel action
- Creates folders and shows a warning when a name is invalid or already in use
- Multi-file selection, select all / invert selection and multi-file share
- File name filter, hidden-file toggle, and sorting by name, modified time or
  size with separate direction control
- Grouped **Settings** dialog (Appearance and Browsing) replacing the old
  scattered menu toggles
- Down-arrow button next to the folder title/path opens the storage switcher
  for internal and removable storage
- File/folder path copying to the clipboard
- File details with size, last-modified date, MIME type and MD5 checksum
- Opens files with the default app and can act as a `GET_CONTENT` / `OPEN_DOCUMENT` picker
- System / light / dark / AMOLED (pure black) theme toggle
- Minimal permissions (storage, plus foreground-service and notification
  permissions used only for ZIP progress)
- Supports Android 1.0+ (best experience on Android 6.0+)

## Download and build

Every push to `main` and every manual run of the **Android CI** workflow builds
both a debug and a release APK on GitHub Actions (nothing needs to be installed
on your PC):

1. Open the **Actions** tab of this repository.
2. Select the latest **Android CI** run.
3. Download `mini-file-explorer-debug` (installable debug APK) or
   `mini-file-explorer-release` (minified release APK signed with an ephemeral
   CI key).

The CI workflow builds with JDK 17, Android SDK platform 33 and build-tools
30.0.3, using AGP 7.2.0 and Gradle 7.4.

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

## Changes in this fork

- Added the adaptive launcher icon (amber folder glyph on the dark app
  background, `mipmap-anydpi-v26` / `-v33` with monochrome layer for themed
  icons) with density mipmaps as fallback for Android 7 and below.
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
  - Added a pure-black AMOLED theme alongside the existing System/Light/Dark themes.
- Sort direction is now persisted across restarts
  - Back button cancels an active selection before leaving the folder
- Replaced the Docker-only build with a standard GitHub Actions build and a
  conditional signing configuration.
- Removed the unused `REQUEST_INSTALL_PACKAGES` permission.
- Main-branch additions (version 4.21.0):
  - Native ZIP creation, extraction and read-only contents browser
    (`ZipOperation`, `ZipController`, `ZipContentsDialogContainer`). Creation
    and extraction run in `ZipTaskService` with a progress notification and a
    Cancel action on Android 3.0+ (older devices run them directly). Zip-slip
    entries are rejected and partial output is cleaned up on failure or cancel.
  - `MainActivity` refactored: shared state extracted to `AppState`, ZIP
    handling to `ZipController`, and grouped preferences to
    `SettingsController` / `SettingsDialogContainer`.
  - Settings dialog widened to 92% of the screen (max 560dp) with a thin
    light-gray border around each option.
  - Storage switcher moved from the menu to a down-arrow button beside the
    folder title and path; the menu now contains Settings and New folder.
  - Selection bars reworked: single selection shows Open / Rename / Delete /
    More, multi-selection shows Cut / Copy / Delete / More, both with a
    selection label (file name or "N selected") and a rounded outlined panel. The More dialog exposes type-aware actions (Details, Copy path,
    Zip, Browse contents, Extract, Cut, Copy, Delete, Deselect all).
    Cut/Copy show a confirmation toast and Paste is disabled when it does not
    apply (for example moving an item into its own folder).

## License

GPL-3.0. See [LICENSE.md](LICENSE.md) for the full text.
Original work Copyright (c) martinmimigames and contributors.
