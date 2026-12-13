package eu.kanade.tachiyomi.extension.zh.ignitedrama

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Parsing for Ignite Drama (ignitedrama.com), a Next.js short-drama theatre.
 *
 * Cards are server-rendered, but the episode list and the stream both come from JSON endpoints:
 * `GET /api/episodes?titleId=<uuid>` and `POST /api/playback`. The details page carries the full
 * title UUID inside its CloudFront cover URL, which is how the episodes are looked up.
 */
internal object IgnitedramaParser {

    data class ListingItem(
        val url: String,
        val title: String,
        val thumbnailUrl: String?,
    )

    data class Details(
        val title: String,
        val description: String,
        val genre: String?,
        val thumbnailUrl: String?,
        val titleId: String?,
    )

    data class Episode(
        val id: String,
        val name: String,
    )

    sealed interface Playback {
        data class Success(val url: String) : Playback

        /** The episode needs an account, tokens or is not available in this region. */
        data class Unavailable(val message: String) : Playback
    }

    fun isListing(html: String): Boolean =
        html.contains("/title/") &&
            (html.contains("streaming-card") || html.contains("landing-poster-card"))

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> =
        document.select("article.streaming-card, article.landing-poster-card").mapNotNull { card ->
            val anchor = card.selectFirst("a[href*=/title/]") ?: return@mapNotNull null
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null

            val title = sequenceOf(
                card.selectFirst("h3.streaming-card-title")?.text(),
                card.selectFirst(".landing-poster-title")?.text(),
                card.selectFirst("h2")?.text(),
            ).map { it?.trim().orEmpty() }
                .firstOrNull { it.isNotEmpty() }
                ?: return@mapNotNull null

            ListingItem(
                url = absoluteUrl(href),
                title = title,
                thumbnailUrl = cover(card)?.let(absoluteUrl),
            )
        }.distinctBy { it.url }

    /** Covers come from a `srcset`; the bare `src` is the 640px variant when present. */
    private fun cover(card: Element): String? {
        val img = card.selectFirst("img.streaming-poster-image, img.landing-poster-image")
            ?: card.selectFirst("img")
            ?: return null
        val raw = img.attr("src").ifBlank {
            img.attr("srcset").substringBefore(' ').substringBefore(',')
        }.trim()
        return raw.takeIf { it.startsWith("http") }
    }

    // ============================== Details ==============================

    fun parseDetails(document: Document): Details {
        val title = document.selectFirst("h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() && !it.contains("Watch short dramas") }
            ?: document.selectFirst("meta[property=og:title]")?.attr("content")
                ?.substringBefore(" | ")
                ?.trim()
                .orEmpty()

        val description = document.selectFirst("meta[property=og:description]")?.attr("content")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != title }
            ?: document.selectFirst("p.stream-feature-description")?.text()?.trim().orEmpty()

        val genre = document.select(".streaming-poster-genre-tag")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(5)
            .joinToString(", ")
            .takeIf { it.isNotEmpty() }

        val html = document.outerHtml()
        val titleId = TITLE_ID.find(html)?.groupValues?.get(1)
        val thumbnail = TITLE_ID_URL.find(html)?.value

        return Details(
            title = title,
            description = description,
            genre = genre,
            thumbnailUrl = thumbnail,
            titleId = titleId,
        )
    }

    // ============================== JSON endpoints ==============================

    fun parseEpisodes(body: String): List<Episode> {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val list = (root["episodes"] as? JsonArray).orEmpty()
            list.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val id = (item["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (id.isEmpty()) return@mapNotNull null
                val number = (item["episodeNumber"] as? JsonPrimitive)?.intOrNull
                val name = (item["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                Episode(
                    id = id,
                    name = if (name.isNotEmpty()) name else if (number != null) "第${number}集" else "视频",
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * The playback endpoint prefers a signed mp4; HLS and a generic `playbackUrl` are fallbacks for
     * other builds. `allowed: false` means the episode needs a subscription or a token.
     */
    fun parsePlayback(body: String): Playback {
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            val allowed = (root["allowed"] as? JsonPrimitive)?.booleanOrNull ?: false

            val mp4 = (root["rawMp4Url"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            val hls = (root["hlsMasterManifest"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            val manifest = (root["manifestUrl"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            val generic = (root["playbackUrl"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            val url = listOf(mp4, hls, manifest, generic).firstOrNull { it.isNotEmpty() }.orEmpty()

            if (allowed && url.isNotEmpty()) {
                Playback.Success(url)
            } else {
                val message = (root["message"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
                Playback.Unavailable(message.ifBlank { "该集需要登录或观看权益" })
            }
        } catch (_: Exception) {
            Playback.Unavailable("播放地址解析失败")
        }
    }

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    /** `/series/<uuid>/cover_…` — the short id in the slug is not accepted by the API. */
    private val TITLE_ID = Regex("""/series/([0-9a-f-]{36})/cover_""")
    private val TITLE_ID_URL = Regex("""https://[^"'\\\s]+/series/[0-9a-f-]{36}/cover_[^"'\\\s]+""")
}
