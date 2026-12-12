package com.auralis.music.data.network

import com.auralis.music.domain.model.LyricsProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Temporary live probe (network): AURALIS_LIVE_PROBE="title|artist|durationSec". */
class LiveLyricsRaceProbe {
    @Test fun probe() = runBlocking {
        val spec = System.getenv("AURALIS_LIVE_PROBE")
        assumeTrue(spec != null)
        val (title, artist, dur) = spec!!.split("|")
        val client = LyricsClient()
        val got = listOf(LyricsProvider.BETTER_LYRICS, LyricsProvider.YOULYPLUS, LyricsProvider.LRCLIB, LyricsProvider.NETEASE).mapNotNull { p ->
            client.searchProvider(p, title, artist, dur.toLong(), durationMs = dur.toLong() * 1000)?.let { p to it }
        }.toMap()
        for ((p, d) in got) println("PROBE $p tier=${LyricsClient.tierOf(d)} lines=${d.lines.size} maxGap=${LyricsClient.maxInternalGapMs(d.lines)} first=${d.lines.firstOrNull()?.time}")
        val bl = got[LyricsProvider.BETTER_LYRICS]!!
        val all = got.values.toList()
        for (a in all) for (b in all) if (a !== b) println("PROBE compare ${a.provider} vs ${b.provider} = ${LyricsTimingConsensus.compare(a, b)}")
        println("PROBE select(BL, all) -> ${LyricsTimingConsensus.select(bl, all).provider}")
        println("PROBE select(BL, all-but-YouLy) -> ${LyricsTimingConsensus.select(bl, all.filter { it.provider != LyricsProvider.YOULYPLUS }).provider}")
        val ne = got[LyricsProvider.NETEASE]
        if (ne != null) println("PROBE outranks(NE over BL, scores 141/189) = ${LyricsClient.outranks(1, 141.0, 2, 189.8, provider = LyricsProvider.NETEASE, bestProvider = LyricsProvider.BETTER_LYRICS, maxGapMs = LyricsClient.maxInternalGapMs(ne.lines), bestMaxGapMs = LyricsClient.maxInternalGapMs(bl.lines))}")
    }
}
