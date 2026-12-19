package com.auralis.music.domain.model

import kotlinx.serialization.Serializable

/** Supported user-configured lossless stream providers. */
@Serializable
enum class LosslessSourceKind {
    /** Generic Auralis HTTP `/info` + `/resolve` endpoint (e.g., personal Cloudflare Worker). */
    CUSTOM_HTTP,

    /** OpenSubsonic / Subsonic-compatible music server (Navidrome, Airsonic, Gonic). */
    OPENSUBSONIC,

    /** Direct Muzo Data API key integration (`https://data.kouzu.in`). */
    MUZO_DIRECT
}

/** A single user-configured lossless source entry. */
@Serializable
data class LosslessSourceConfig(
    val id: String,
    val name: String,
    val kind: LosslessSourceKind = LosslessSourceKind.CUSTOM_HTTP,
    val baseUrl: String,
    val apiKey: String = "",
    val username: String = "",
    val enabled: Boolean = true
)

/** Local settings for lossless source playback. Secrets stay on-device and are not cloud-synced. */
@Serializable
data class LosslessSourcesSettings(
    val enabled: Boolean = true,
    val wifiOnly: Boolean = true,
    val sources: List<LosslessSourceConfig> = emptyList()
)

/** Resolved lossless stream metadata returned by [com.auralis.music.data.network.LosslessSourceResolver]. */
data class ResolvedLosslessStream(
    val url: String,
    val sourceId: String,
    val sourceName: String,
    val format: String = "FLAC",
    val bitDepth: Int? = null,
    val sampleRate: Int? = null,
    val bitrateKbps: Int? = null,
    val durationSec: Long? = null,
    val headers: Map<String, String> = emptyMap(),
    val remainingMuzoUrls: List<String> = emptyList(),
    val verifiedMuzoVideoId: String? = null
) {
    /** Human-readable quality pill, e.g. `FLAC • 24-bit / 96 kHz`. */
    fun qualityLabel(): String {
        val codec = format.trim().uppercase().ifBlank { "FLAC" }
        val rate = sampleRate?.takeIf { it > 0 }?.let { hz ->
            val khz = hz / 1000.0
            if (hz % 1000 == 0) "${hz / 1000} kHz" else "${"%.1f".format(khz)} kHz"
        }
        val depth = bitDepth?.takeIf { it > 0 }?.let { "$it-bit" }
        val details = listOfNotNull(depth, rate).joinToString(" / ")
        return if (details.isNotEmpty()) "$codec • $details" else codec
    }
}

sealed class SourceTestResult {
    data class Success(val message: String, val formats: List<String> = emptyList()) : SourceTestResult()
    data class Failure(val reason: String) : SourceTestResult()
}

object LosslessSourceGuide {
    const val CLOUDFLARE_SIGNUP_URL = "https://dash.cloudflare.com/sign-up"
    const val CLOUDFLARE_DASHBOARD_URL = "https://dash.cloudflare.com"
    const val MUZO_PORTAL_URL = "https://data.kouzu.in"

    /**
     * Auralis Source Worker template for Cloudflare Workers.
     * Supports MUZO_API_KEY (or UPSTREAM_URL + UPSTREAM_API_KEY) in Worker Settings -> Variables & Secrets.
     */
    const val WORKER_TEMPLATE = """// Auralis Custom Source Worker (Cloudflare Workers)
// Set MUZO_API_KEY (recommended) OR UPSTREAM_URL + UPSTREAM_API_KEY in Worker Settings -> Variables & Secrets.

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    // Optional bearer token check if you set WORKER_TOKEN in Variables
    if (env.WORKER_TOKEN) {
      const auth = request.headers.get("Authorization") || "";
      if (auth !== `Bearer ${'$'}{env.WORKER_TOKEN}`) {
        return json({ error: "Unauthorized" }, 401);
      }
    }

    if (url.pathname === "/info") {
      return json({
        name: env.MUZO_API_KEY ? "Muzo Worker FLAC" : "My Auralis Source",
        version: "1.1",
        formats: ["flac"]
      });
    }

    if (url.pathname === "/resolve") {
      const id = url.searchParams.get("id") || "";
      const title = url.searchParams.get("title") || "";
      const artist = url.searchParams.get("artist") || "";
      const album = url.searchParams.get("album") || "";
      const duration = Number(url.searchParams.get("duration") || "0");

      if (env.MUZO_API_KEY) {
        let videoId = (id && /^[A-Za-z0-9_-]{11}${'$'}/.test(id) && !id.startsWith("sp_")) ? id : null;
        if (!videoId && title) {
          try {
            const q = encodeURIComponent(`${'$'}{title} ${'$'}{artist}`.trim());
            const res = await fetch(`https://www.youtube.com/results?search_query=${'$'}{q}`, {
              headers: { "User-Agent": "Mozilla/5.0", "Accept-Language": "en-US,en;q=0.9" }
            });
            const html = await res.text();
            const match = html.match(/"videoId":"([A-Za-z0-9_-]{11})"/);
            if (match && match[1]) videoId = match[1];
          } catch (_) {}
        }
        if (!videoId) return json({ error: "Missing videoId" }, 404);

        const muzoRes = await fetch(`https://data.kouzu.in/api/v1/stream/lossless?id=${'$'}{encodeURIComponent(videoId)}`, {
          headers: { "X-API-Key": env.MUZO_API_KEY, "Accept": "application/json" }
        });
        if (!muzoRes.ok) return json({ error: "Muzo miss or quota reached" }, muzoRes.status);

        const data = await muzoRes.json();
        const cdnUrl = data.url || (Array.isArray(data.urls) ? data.urls[0] : null);
        if (!cdnUrl) return json({ error: "No FLAC stream" }, 404);

        return json({
          url: `${'$'}{url.origin}/stream/${'$'}{encodeURIComponent(videoId)}?cdn=${'$'}{encodeURIComponent(cdnUrl)}`,
          format: "FLAC",
          durationSec: duration > 0 ? duration : null
        });
      }

      if (!title) return json({ error: "Missing title" }, 400);
      if (!env.UPSTREAM_URL) {
        return json({ error: "Set MUZO_API_KEY or UPSTREAM_URL in Worker Settings -> Variables & Secrets" }, 501);
      }

      const upstream = new URL(env.UPSTREAM_URL);
      if (id) upstream.searchParams.set("id", id);
      upstream.searchParams.set("title", title);
      if (artist) upstream.searchParams.set("artist", artist);
      if (album) upstream.searchParams.set("album", album);
      if (duration > 0) upstream.searchParams.set("duration", String(duration));

      const res = await fetch(upstream.toString(), {
        headers: env.UPSTREAM_API_KEY ? { "Authorization": `Bearer ${'$'}{env.UPSTREAM_API_KEY}` } : {}
      });
      if (!res.ok) return json({ error: "Upstream miss" }, res.status);

      const data = await res.json();
      if (!data?.url) return json({ error: "No stream URL" }, 404);

      return json({
        url: data.url,
        format: data.format || "flac",
        bitDepth: data.bitDepth || null,
        sampleRate: data.sampleRate || null,
        durationSec: data.durationSec || duration || null
      });
    }

    if (url.pathname.startsWith("/stream/") && env.MUZO_API_KEY) {
      const id = url.pathname.replace("/stream/", "");
      const targetUrl = url.searchParams.get("cdn") || `https://data.kouzu.in/muzo/cdn/flac/lossless/${'$'}{id}`;
      const reqHeaders = new Headers(request.headers);
      reqHeaders.set("Authorization", `Bearer ${'$'}{env.MUZO_API_KEY}`);
      reqHeaders.delete("Host");

      const audioRes = await fetch(targetUrl, { headers: reqHeaders, method: request.method });
      const respHeaders = new Headers(audioRes.headers);
      respHeaders.set("Access-Control-Allow-Origin", "*");
      respHeaders.set("Content-Type", "audio/flac");
      return new Response(audioRes.body, { status: audioRes.status, statusText: audioRes.statusText, headers: respHeaders });
    }

    return json({ ok: true, endpoints: ["/info", "/resolve"] });
  }
};

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Access-Control-Allow-Origin": "*" }
  });
}"""
}
