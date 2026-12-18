package com.auralis.music.service

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi

/** One seekable window per entry in Auralis's playback queue. */
@OptIn(UnstableApi::class)
internal class SessionQueueTimeline(
    private val items: List<MediaItem>,
    private val fallbackDurationUs: Long = C.TIME_UNSET
) : Timeline() {
    override fun getWindowCount(): Int = items.size
    override fun getPeriodCount(): Int = items.size

    private fun durationUs(index: Int): Long =
        items[index].mediaMetadata.durationMs?.times(1000)
            ?: fallbackDurationUs.takeIf { it > 0 } ?: C.TIME_UNSET

    override fun getWindow(index: Int, window: Window, defaultPositionProjectionUs: Long): Window =
        window.set(
            index, items[index], null, C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET,
            true, false, null, 0, durationUs(index), index, index, 0
        )

    override fun getPeriod(index: Int, period: Period, setIds: Boolean): Period =
        period.set(
            index.takeIf { setIds }, index.takeIf { setIds }, index, durationUs(index), 0
        )

    override fun getIndexOfPeriod(uid: Any): Int =
        (uid as? Int)?.takeIf { it in items.indices } ?: C.INDEX_UNSET

    override fun getUidOfPeriod(index: Int): Any = index
}
