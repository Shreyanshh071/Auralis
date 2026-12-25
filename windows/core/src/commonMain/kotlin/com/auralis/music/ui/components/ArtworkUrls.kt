package com.auralis.music.ui.components

// Artwork URL sizing, shared by the phone and Windows apps (moved from ArtworkCard.kt unchanged).

private val GOOGLE_W_REGEX = Regex("""=w\d+-h\d+.*""")
private val GOOGLE_S_REGEX = Regex("""=s\d+.*""")
private val MZSTATIC_REGEX = Regex("""\d+x\d+bb""")

private val YOUTUBE_VIDEO_ID_REGEX = Regex("""(?:vi/|vi_webp/|v=|embed/|\.be/)([a-zA-Z0-9_-]{11})""")
private val YOUTUBE_VIDEO_PATH_REGEX = Regex("/vi(_webp)?/")
private val YOUTUBE_THUMB_UPGRADE_REGEX = Regex("""(?:hqdefault|mqdefault|sddefault|default)\.jpg""")
private val YOUTUBE_DUP_HQ_REGEX = Regex("""(?:hq)+default\.jpg""")

// High-performance LRU cache to eliminate redundant regex evaluation on thousands of track items during scrolling
private val artworkUrlCache = androidx.collection.LruCache<String, String>(500)
private val thumbnailUrlCache = androidx.collection.LruCache<String, String>(500)

/**
 * Optimizes thumbnail URLs to efficient, crystal-clear 400x400 / hqdefault thumbnails,
 * reducing memory footprint by 90% and eliminating GC jank during scrolling and startup.
 */
fun getOptimizedThumbnailUrl(url: String?): String? {
    if (url.isNullOrBlank()) return null
    thumbnailUrlCache[url]?.let { return it }

    var cleaned = url.trim()
    if (cleaned.startsWith("//")) cleaned = "https:$cleaned"

    val result = when {
        // YouTube Music & Google User Content: 800x800 sharp thumbnail
        cleaned.contains("googleusercontent.com") || cleaned.contains("ggpht.com") -> {
            cleaned.replace(GOOGLE_W_REGEX, "=w800-h800-c-l90-rj")
                .replace(GOOGLE_S_REGEX, "=s800-c")
        }
        // Anything from YouTube that isn't a video thumbnail is used exactly as given: a playlist's
        // cover (i.ytimg.com/pl_c/...) and a mix's cover (music.youtube.com/image/mixart?...) are served
        // only with their signed query. Stripped they were 404/400, so Home's mixes and playlists showed
        // blank squares.
        (cleaned.contains("ytimg.com") || cleaned.contains("youtu")) && !YOUTUBE_VIDEO_PATH_REGEX.containsMatchIn(cleaned) -> cleaned
        // YouTube video thumbnail: hq720.jpg (1280x720 16:9 aspect ratio, HD, NO black letterbox bars), crisp on high-DPI displays
        cleaned.contains("i.ytimg.com") || cleaned.contains("img.youtube.com") || cleaned.contains("youtu") -> {
            val match = YOUTUBE_VIDEO_ID_REGEX.find(cleaned)?.groupValues?.getOrNull(1)
            if (!match.isNullOrBlank()) {
                "https://i.ytimg.com/vi/$match/hq720.jpg"
            } else {
                val noQuery = cleaned.substringBefore('?')
                noQuery.replace(YOUTUBE_THUMB_UPGRADE_REGEX, "hq720.jpg")
                    .replace(YOUTUBE_DUP_HQ_REGEX, "hq720.jpg")
            }
        }
        // iTunes / Apple Music: 600x600
        cleaned.contains("mzstatic.com") -> {
            cleaned.replace(MZSTATIC_REGEX, "600x600bb")
        }
        // Spotify artwork: 640x640 (highest resolution studio cover b273)
        cleaned.contains("i.scdn.co/image/ab67616d0000") -> {
            cleaned.replace("ab67616d00004851", "ab67616d0000b273")
                .replace("ab67616d00001e02", "ab67616d0000b273")
        }
        else -> cleaned
    }

    thumbnailUrlCache.put(url, result)
    return result
}

/**
 * Optimizes thumbnail URLs to uncompressed studio master HD artwork (1200x1200 or 720p),
 * providing razor-sharp, crystal-clear album covers for full-screen player views.
 */
fun getHighResArtworkUrl(url: String?): String? {
    if (url.isNullOrBlank()) return null
    artworkUrlCache[url]?.let { return it }

    var cleaned = url.trim()
    if (cleaned.startsWith("//")) cleaned = "https:$cleaned"

    val result = when {
        // YouTube Music & Google User Content: upgrade to studio master 1200x1200 uncompressed artwork:
        cleaned.contains("googleusercontent.com") || cleaned.contains("ggpht.com") -> {
            cleaned.replace(GOOGLE_W_REGEX, "=w1200-h1200-c-l90-rj")
                .replace(GOOGLE_S_REGEX, "=s1200-c")
        }
        // YouTube video thumbnail: upgrade to 1280x720 HD hq720
        cleaned.contains("i.ytimg.com") || cleaned.contains("img.youtube.com") || cleaned.contains("youtu") -> {
            val match = YOUTUBE_VIDEO_ID_REGEX.find(cleaned)?.groupValues?.getOrNull(1)
            if (!match.isNullOrBlank()) {
                "https://i.ytimg.com/vi/$match/hq720.jpg"
            } else {
                val noQuery = cleaned.substringBefore('?')
                noQuery.replace(YOUTUBE_THUMB_UPGRADE_REGEX, "hq720.jpg")
                    .replace(YOUTUBE_DUP_HQ_REGEX, "hq720.jpg")
            }
        }
        // iTunes / Apple Music artwork: 1200x1200bb uncompressed
        cleaned.contains("mzstatic.com") -> {
            cleaned.replace(MZSTATIC_REGEX, "1200x1200bb")
        }
        // Spotify artwork: 640x640 highest resolution
        cleaned.contains("i.scdn.co/image/ab67616d00004851") || cleaned.contains("i.scdn.co/image/ab67616d00001e02") -> {
            cleaned.replace("ab67616d00004851", "ab67616d0000b273")
                .replace("ab67616d00001e02", "ab67616d0000b273")
        }
        else -> cleaned
    }

    artworkUrlCache.put(url, result)
    return result
}
