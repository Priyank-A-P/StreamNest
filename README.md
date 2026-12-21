# StreamNest (Android, Java)

Free, ad-free DLNA/UPnP media server. Direct Play only (raw bytes, HTTP 206 range requests), no transcoding.

## What's new in v2
- Media tab is a folder browser that mirrors your phone's storage. Nothing is shared until you switch a folder on.
- Folder on = all its files and subfolders on; every file and subfolder has its own switch.
- Settings > Separate files by type (off by default) splits Media into Videos / Music / Photos.
- Soft-UI (neumorphic) design: shadows are drawn once into a tiny bitmap and 9-sliced, so it stays light on low-end phones.
- New name and logo, Poppins font (bundled, ~470 KB), rewritten manual and onboarding.

## Build
Open in Android Studio, sync, run. Same package id as before (`com.localdlna.server`), so it installs over v1.
Note: shared-folder switches are new, so you start with everything off.
