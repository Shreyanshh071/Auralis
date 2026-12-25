Android Auto, Frosted Liquid Glass, Master Clarity, improved lossless playback, and smoother player and lyrics animations.

## New

- **Android Auto** — browse your library, liked songs, downloads, playlists, artists, albums, recent tracks and top played songs from your car. Search by voice, start radio, shuffle, view lyrics and control the playback queue from the car display.
- **Driving playlists** — pin up to six collections in Quick Picks, choose a playlist for quick-add, and configure how playlist and search results play in Settings → Android Auto.
- **Frosted Liquid Glass** — a fifth appearance style combining frosted surfaces with the depth and highlights of Liquid Glass. Theme & Colors has a redesigned style picker with live previews.
- **Master Clarity** — a new Sound Studio audio processor for adjusting the clarity of playback.
- **AutoMix in the queue** — toggle AutoMix directly from the player queue.
- **Live audio information** — a pulsing quality indicator during lossless searches, shimmering Lossless and Hi-Res Lossless labels, a static High Quality label for lossy streams at 256 kbps or higher, and detailed codec, bit depth, sample rate, bitrate and channel information in Stats for Nerds, with clearer identification of the active audio source.
- **Lyric cards and stories** — convert shared lyrics between card and story formats with improved layout and rendering.
- **Snowfall switch** — control the seasonal snowfall effect from Appearance.

## Changed

- Lyrics are left-aligned and the Slim player slider is selected by default, including on the first upgrade to v1.1.4.6. You can change both settings afterward.

## Improved

- **Player and lyrics transitions** — the Classic player artwork moves between the full-size cover and compact lyrics header with a consistent 420 ms FastOutSlowIn animation in both directions. Stable artwork and lyrics layout dimensions keep content from jumping, including when switching tabs during an animation.
- **Animated instrumental dots** — three glowing, playback-synchronized dots show progress through instrumental intros and breaks, aligned with your lyrics, with the existing appearance timing and tap-to-skip behavior.
- **Track swipes** — elastic motion and neighboring row movement make list gestures feel more natural. Pages also have rubber-band overscroll.
- **Immersive player cover swipes** — album artwork fades smoothly in either direction, including transitions involving Canvas.
- **Faster Canvas and animated covers** — provider searches run in parallel, upcoming tracks are prefetched, and verified Canvas matches are remembered across app restarts. Static artwork appears immediately, animated covers can appear while Canvas is loading, and Canvas fades in when its first frame is ready.
- **Theme-aware settings popups** — Android Auto and Sound Studio dialogs follow the selected Liquid Glass, Light, Frost, Solid or Frosted Liquid Glass appearance. Driving playlist selection shows pin order and the six-item limit.
- **Search** — improved mixed-result ranking, top results and runner-up selection, dedicated result filters, video separation and locale-aware caching.
- **Muzo lossless playback** — eligible lossless streams are prioritized during high-quality playback, including queue prefetch. Alternate Muzo URLs are checked when the first candidate is unsuitable.
- **Persistent lossless cache** — fully cached tracks play locally across app restarts without requesting the lossless source again, until the cached audio is removed. Partial cache recovery also retains valid source information.

## Fixed

- Muzo FLAC tracks with missing title or artist tags can play when the returned recording ID and duration verify the requested track.
- Expired or unavailable lossless URLs can recover when the audio is not fully cached.
- Sound Studio controls and playback sliders have improved visual consistency.
- Lyrics highlighting and context menus are clamped to their available space.
- Floating glass headers on artist, album and playlist pages stay readable as content scrolls beneath them.
- Fixed pages shifting vertically when the full player hides or restores the status bar.
- Improved internal performance and reduced unnecessary allocations during routine operations.

Download **Auralis-v1.1.4.6-universal.apk** below. Requires **Android 7.0 or newer**.
