package eu.kanade.tachiyomi.extension.zh.huangdou

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Parsing for 黄桃短剧 (aihuangdou.com), an AI short-drama site on the same backend as 91动漫.
 *
 * The listing is `article.drama-card`, but the same class is reused for in-feed ad slots
 * (`data-ssp-shell`), so those are skipped. A details page carries the whole episode grid in
 * `#nineEpisodeGrid` (`data-total` plus one `/video/<id>/<n>/` link each), and its synopsis is only
 * in the JSON-LD `VideoObject` — there is no visible description block.
 */
internal object HuangdouParser {

    data class ListingItem(
        val url: String,
        val title: String,
        val thumbnailUrl: String?,
    )

    data class Episode(
        val url: String,
        val name: String,
    )

    data class Details(
        val title: String,
        val description: String,
        val genre: String?,
        val thumbnailUrl: String?,
        val episodes: List<Episode>,
    )

    /** Numbers the playback endpoint needs. */
    data class PlayTarget(
        val videoId: String,
        val episode: String,
    )

    fun isListing(html: String): Boolean =
        html.contains("drama-card") && html.contains("/drama/")

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> =
        document.select("article.drama-card").mapNotNull { card ->
            // Ad slots reuse the card markup; they carry a shell attribute and no real link.
            if (card.hasAttr("data-ssp-shell") || card.hasAttr("data-ssp-replaces-video")) {
                return@mapNotNull null
            }

            val anchor = card.selectFirst("a.poster-link[href*=/drama/]")
                ?: card.selectFirst("a[href*=/drama/]")
                ?: return@mapNotNull null
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null

            val title = sequenceOf(
                card.selectFirst(".card-info h3")?.text(),
                anchor.attr("data-track-item-name"),
                card.selectFirst("img")?.attr("alt")?.trim()?.removePrefix("《")?.removeSuffix("》封面"),
            ).map { it?.trim().orEmpty() }
                .firstOrNull { it.isNotEmpty() }
                ?: return@mapNotNull null

            ListingItem(
                url = absoluteUrl(href),
                title = title,
                thumbnailUrl = cover(card)?.let(absoluteUrl),
            )
        }.distinctBy { it.url }

    private fun cover(card: Element): String? {
        val img = card.selectFirst("img.poster-img") ?: card.selectFirst("img") ?: return null
        val raw = img.attr("data-src").ifBlank { img.attr("src") }.trim()
        return raw.takeIf { it.startsWith("http") && !it.contains("drama-loading") }
    }

    /** Listings paginate by path (`/ai-duanju/2/`) and advertise it with `a[rel=next]`. */
    fun findNextPageUrl(document: Document, absoluteUrl: (String) -> String): String? {
        val anchor = document.selectFirst("a[rel=next]")
            ?: document.select("a.page-link").firstOrNull { it.text().trim() == "下一页" }
            ?: return null
        val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
        return href.takeIf { it.isNotEmpty() }?.let(absoluteUrl)
    }

    // ============================== Details ==============================

    fun parseDetails(document: Document, absoluteUrl: (String) -> String): Details {
        val videoObject = videoObject(document)

        val title = document.selectFirst("h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: (videoObject?.get("name") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

        val description = (videoObject?.get("description") as? JsonPrimitive)
            ?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty()

        val genre = (videoObject?.get("genre") as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            ?.filter { it.isNotEmpty() }
            ?.take(5)
            ?.joinToString(", ")
            ?.takeIf { it.isNotEmpty() }
            ?: document.select(".detail-tags a").map { it.text().trim() }
                .filter { it.isNotEmpty() && it.length <= 8 }
                .distinct()
                .take(5)
                .joinToString(", ")
                .takeIf { it.isNotEmpty() }

        val episodes = document.select("#nineEpisodeGrid a[href*=/video/]")
            .mapNotNull { anchor ->
                val href = anchor.attr("href").trim()
                if (href.isEmpty()) return@mapNotNull null
                val number = anchor.selectFirst("b")?.text()?.trim()
                    ?: EPISODE_PATH.find(href)?.groupValues?.get(2)
                Episode(
                    url = absoluteUrl(href),
                    name = if (number.isNullOrEmpty()) "视频" else "第${number}集",
                )
            }
            .distinctBy { it.url }

        return Details(
            title = title,
            description = description,
            genre = genre,
            thumbnailUrl = cover(document.body())?.let(absoluteUrl),
            episodes = episodes,
        )
    }

    /** Splits `/video/39440/` (episode 1) and `/video/39440/7/` into the video id and episode. */
    fun parseTarget(chapterUrl: String): PlayTarget? {
        val match = EPISODE_PATH.find(chapterUrl) ?: return null
        return PlayTarget(
            videoId = match.groupValues[1],
            episode = match.groupValues[2].ifEmpty { "1" },
        )
    }

    private fun videoObject(document: Document): JsonObject? {
        val payload = document.select("script[type=application/ld+json]").joinToString("\n") { it.data() }
        if (payload.isBlank()) return null

        return runCatching {
            val root = json.parseToJsonElement(payload).jsonObject
            val graph = (root["@graph"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            graph.firstOrNull {
                (it["@type"] as? JsonPrimitive)?.contentOrNull == "VideoObject"
            }
        }.getOrNull()
    }

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    private val EPISODE_PATH = Regex("""/video/(\d+)(?:/(\d+))?/?$""")
}
