package eu.kanade.tachiyomi.extension.zh.avbebe

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Parsing for Avbebe (avbebe.com), a WordPress/JNews site of H-anime and 3D animation.
 *
 * Posts are ordinary WordPress articles. The player is the FV Flowplayer plugin, which serialises
 * its playlist into a `data-item` attribute on a `div#wpfp_<hash>` element — the `<video>` tag itself
 * is only created by JavaScript, so the attribute is the only place the m3u8 exists server-side.
 */
internal object AvbebeParser {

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
    )

    fun isListing(html: String): Boolean =
        html.contains("jeg_post") && html.contains("/archives/")

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> =
        document.select("article.jeg_post").mapNotNull { card ->
            val anchor = card.selectFirst("h3.jeg_post_title a")
                ?: card.selectFirst("a[href*=/archives/]")
                ?: return@mapNotNull null
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null

            val title = sequenceOf(
                anchor.text(),
                card.selectFirst("img")?.attr("alt"),
            ).map { it?.trim().orEmpty() }
                .firstOrNull { it.isNotEmpty() }
                ?: return@mapNotNull null

            ListingItem(
                url = absoluteUrl(href),
                title = title,
                thumbnailUrl = cover(card)?.let(absoluteUrl),
            )
        }.distinctBy { it.url }

    /** JNews lazy-loads every thumbnail: `src` is a shared 1x1 GIF and the real URL is in `data-src`. */
    private fun cover(card: Element): String? {
        val img = card.selectFirst("img") ?: return null
        val raw = img.attr("data-src").ifBlank { img.attr("src") }.trim()
        return raw.takeIf { it.startsWith("http") && !it.contains("base64") }
    }

    fun findNextPageUrl(document: Document, absoluteUrl: (String) -> String): String? {
        val anchor = document.selectFirst("a[rel=next], .page-numbers.next, a.next")
            ?: document.select("a.page-numbers").firstOrNull { it.text().trim() == "下一頁" }
            ?: return null
        val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
        return href.takeIf { it.isNotEmpty() }?.let(absoluteUrl)
    }

    // ============================== Details ==============================

    fun parseDetails(document: Document): Details {
        val title = document.selectFirst("h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()

        val description = document.selectFirst("meta[property=og:description]")?.attr("content")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != title }
            .orEmpty()

        val thumbnail = document.selectFirst("meta[property=og:image]")?.attr("content")
            ?.trim()
            ?.takeIf { it.startsWith("http") }

        val genre = document.select("div.jeg_meta_category a, .jeg_post_tags a")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() && it.length <= 10 }
            .distinct()
            .take(4)
            .joinToString(", ")
            .takeIf { it.isNotEmpty() }

        return Details(
            title = title,
            description = description,
            genre = genre,
            thumbnailUrl = thumbnail,
        )
    }

    // ============================== Playback ==============================

    /**
     * Reads the first source out of FV Flowplayer's `data-item` blob.
     *
     * jsoup decodes the HTML entities in the attribute, so what arrives here is plain JSON. Entries
     * usually carry one `application/x-mpegurl` source; the mp4 fallback is only used when there is
     * no HLS one.
     */
    fun parseStream(document: Document): String? {
        val holder = document.selectFirst("div[id^=wpfp_]") ?: return null
        val raw = holder.attr("data-item").trim()
        if (raw.isEmpty()) return null

        val sources = runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            (root["sources"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        }.getOrElse { return null }

        val urls = sources.mapNotNull { source ->
            val src = (source["src"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val type = (source["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            src.takeIf { it.isNotEmpty() }?.let { it to type }
        }

        return urls.firstOrNull { it.second.contains("mpegurl", ignoreCase = true) }?.first
            ?: urls.firstOrNull()?.first
    }

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }
}
