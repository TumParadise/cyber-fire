# Cyber File

Personal Android file manager (Kotlin + Jetpack Compose + Hilt, MVVM). Android 11+ (minSdk 30, target 35).
Not distributed on Google Play — sideloaded for personal use.

## What works
- **Home** — real internal-storage usage; search entry; quick-access folder shortcuts (Pictures, Movies, Music, Documents, Download); category shortcuts (images, videos, audio, documents, APK, archives) that list those files from the whole device; Recent files; Storage analyzer.
- **Files** — multi-tab browser. Open and share files, copy/move (also across tabs), multi-select (long press),
  sort by name/date/size/type, create folder, rename, details, permanent delete (with confirmation).
  Pasting never overwrites: duplicates are skipped or kept under a numbered name.
  Long operations only run while the app is alive (no background service yet).
- **Search** (Files tab magnifier or Home) — by name, extension, category, size, modified date; in the current folder or the whole device; cancellable; results show where the file lives and can jump to that folder.
- **Recent files** — newest 1000 files on the device.
- **Storage analyzer** — read-only: size per file type, 30 biggest files, optional duplicate finder (files >= 128 KB: same size, then same content). Nothing is deleted automatically.
- **Extract ZIP** — ⋮ menu of a .zip file: extracts into a new folder next to it (never merges or overwrites), cancellable, rejects Zip-Slip archives, keeps 100 MB of free space, Thai file names supported. RAR/7z/tar and password-protected ZIPs are not supported yet.
- **Settings** — shortcut to the "all files access" system screen, app version.
- Light and dark theme (follows the system).
- Permission gate: the app asks for "all files access" before showing anything.

## Layers
- `permission/` — all-files-access check and request
- `domain/` — `FileItem`, `StorageInfo`, `TabModel`, `StorageRepository`
- `data/` — `StorageRepositoryImpl` (java.io.File)
- `ui/` — `home/`, `files/`, `settings/`, `permission/`, `navigation/`, `theme/`, `components/`

## Not included yet (cut until the backend for them exists)
- Favorites and Recycle Bin screens (delete is permanent for now)
- Create ZIP, extract RAR/7z/tar, APK install
- Image grid view, swipe between tabs, drag & drop between tabs
- Android/data and Android/obb access (SAF / root / Shizuku), media and install-package permissions
- Backup / restore, theme switch, profile
- Launcher icon (default system icon is used)

## CI
Pushing a changed `project.zip` to `main` triggers `.github/workflows/android-build.yml`, which builds a debug
APK via GitHub Actions and uploads it as an artifact.
