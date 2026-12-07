Lossless custom audio sources, cross-platform settings backup, pausable playlist downloads, and smoother player and UI polish.

## New

- **Lossless Audio (FLAC) sources**: connect a Direct Muzo API key, an OpenSubsonic/Subsonic music server (Navidrome, Airsonic, Gonic), or your own HTTP/Cloudflare Worker endpoint in **Settings → Player and audio → Lossless Audio (FLAC)**, with connection testing, a Wi-Fi only switch, and **Stats for Nerds** source/bitrate readout. Cached lossless tracks are reused with zero extra credits, while downloads and queue prefetch stay on standard streams.
- **Settings backup & restore**: export and restore all app settings as a portable JSON file in **Settings → Backup & restore**, with an option to include or exclude API keys and secrets.
- **Pause & resume playlist downloads**: pause or resume active playlist downloads from the notification, folder menu, or playlist hold menu, plus **Pause all / Resume all** in Downloaded. Deleting or clearing while downloading asks whether to keep downloading or stop and delete.
- **More Storage cache controls**: limit and clear the Canvas & animated covers motion cache, clear the online lyrics cache (while keeping imported lyrics safe), and clear temporary files in **Settings → Storage**.
- **Unmatched songs list in Playlist Sync**: synced playlists now list songs kept in Auralis only and show why each didn't match on Spotify or YouTube Music.

## Improved

- **Player sliders match the live backdrop**: timeline and volume sliders in both the Classic and Immersive players blend dynamically with the cover or Canvas behind them.
- **Lyrics selection & share cards**: selecting multiple lyric lines connects adjacent lines into one smooth highlight, and shared lyric cards carry a refreshed Auralis badge.
- **Smoother Library search & About page**: playlist search opens and closes with a unified transition and glass/frost backing, and scrolling through the Contributors section in **About** is smoother.
- **Media notification artwork**: system media controls update as soon as album artwork finishes loading.

## Fixed

- **Playlist fast scroller**: dragging the scroll handle to the bottom now reaches and names the last song instead of stopping a couple of songs short behind the player and dock.
- **Stuck or cancelled playlist downloads**: downloads interrupted by a force-stop can be restarted cleanly, **Clear all downloads** stops running jobs first, cancelling clears the notification, and downloaded folders show the playlist cover and paint behind the status bar.

## Changed

- **Device Sync is opt-in**: Device Sync now starts off on fresh installs until you turn it on.

## Credits

- **[Muzo](https://data.kouzu.in)** — optional lossless (FLAC) streaming support via the Muzo Data API.

Download **Auralis-v1.1.4.3-universal.apk** below. Requires **Android 7.0 or newer**.
