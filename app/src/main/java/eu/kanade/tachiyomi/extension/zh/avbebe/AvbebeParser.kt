package eu.kanade.tachiyomi.extension.zh.avbebe

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jsoup.Jsoup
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

    private val ARCHIVE_ID = Regex("""/archives/(\d+)""")

    /**
     * Builds the playable URL for ordinary posts straight from the `/archives/<id>` slug: their
     * stream is always `52cute.com/acg/watch/<id>/video.m3u8`. AI-drama posts use an iframe instead.
     */
    fun streamUrlFor(chapterUrl: String): String? {
        val id = ARCHIVE_ID.find(chapterUrl)?.groupValues?.get(1) ?: return null
        return "https://52cute.com/acg/watch/$id/video.m3u8"
    }

    private val IFRAME_SRC = Regex("""iframe[^>]*src=["'](https://play\.52cute\.com/e/[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val SOURCE_SRC = Regex("""<source[^>]*src=["']([^"']+\.m3u8[^"']*)["']""", RegexOption.IGNORE_CASE)

    /** Hosts that serve a playable clip when embedded; ad widgets are deliberately excluded. */
    private val PLAYER_HOSTS = listOf("play.52cute.com", "swishsrv.com")

    data class SeriesEpisode(val id: String, val number: Int, val title: String)
    data class SeriesInfo(
        val switchUrl: String,
        val credential: String?,
        val episodes: List<SeriesEpisode>,
    )

    /**
     * All embedded players on a details page. AI-drama posts embed one `play.52cute.com/e/<id>`
     * player whose own page then exposes the full episode list; other posts can carry several
     * mirrors (`swishsrv.com/e/<id>`), each with its own stream.
     */
    fun iframeUrls(document: Document): List<String> {
        val fromDom = document.select("iframe[src]").mapNotNull { element ->
            val src = element.attr("abs:src").ifBlank { element.attr("src") }.trim()
            val host = src.substringAfter("://").substringBefore('/').substringBefore(':')
            src.takeIf { PLAYER_HOSTS.any { host.equals(it, true) || host.endsWith(".$it", true) } }
        }
        if (fromDom.isNotEmpty()) return fromDom.distinct()
        // Escaped copies in an inline script can still be found when the DOM has no iframe.
        return listOfNotNull(IFRAME_SRC.find(document.toString())?.groupValues?.get(1))
    }

    /** Returns the embedded player URL for posts without a Flowplayer `data-item`. */
    fun iframeUrl(document: Document): String? = iframeUrls(document).firstOrNull()

    /**
     * Reads the episode list out of the player's `data-series` JSON. The player switches clips by
     * POSTing `{ credential, video }` to `switch_url`, so repeat that call here to get a fresh
     * signed playlist for any episode, not just the first one baked into the `<source>` tag.
     */
    fun parseSeries(html: String): SeriesInfo? {
        val document = Jsoup.parse(html)
        val raw = document.selectFirst("[data-series]")?.attr("data-series")?.trim()
            ?.takeIf { it.startsWith("{") }
            ?: return null
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val episodes = (root["episodes"] as? JsonArray).orEmpty().mapNotNull { node ->
            val obj = node as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull?.trim() ?: return@mapNotNull null
            val number = (obj["number"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
            val title = (obj["title"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            SeriesEpisode(id, number, title)
        }
        if (episodes.isEmpty()) return null
        val switch = (root["switch_url"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "/switch"
        val switchUrl = when {
            switch.startsWith("http", true) -> switch
            switch.startsWith("/") -> "https://play.52cute.com$switch"
            else -> "https://play.52cute.com/$switch"
        }
        val credential = (root["credential"] as? JsonPrimitive)?.contentOrNull?.trim()
        return SeriesInfo(switchUrl, credential, episodes)
    }

    /** Builds the POST body used by the player to switch to a different episode. */
    fun switchBody(credential: String?, videoId: String): String {
        val cred = credential?.takeIf { it.isNotEmpty() }
        val body = buildList {
            if (cred != null) add("\"credential\":\"${cred.replace("\"", "\\\"")}\"")
            add("\"video\":\"${videoId.replace("\"", "\\\"")}\"")
        }.joinToString(",")
        return "{$body}"
    }

    /** Playlist URL from the `/switch` JSON response. */
    fun playlistFromSwitch(body: String): String? {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        return (root["playlist"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.startsWith("http", true) }
    }

    /** Reads the signed HLS URL out of the iframe player page. */
    fun streamFromIframe(html: String): String? =
        SOURCE_SRC.find(html)?.groupValues?.get(1)

    /**
     * Reads the first source out of FV Flowplayer's `data-item` blob.
     *
     * jsoup decodes the HTML entities in the attribute, so what arrives here is plain JSON. Entries
     * usually carry one `application/x-mpegurl` source; the mp4 fallback is only used when there is
     * no HLS one.
     */
    fun parseStream(document: Document): String? {
        // The site regenerates the `wpfp_<hash>` id on every deployment, so do not depend on the
        // exact prefix: any element carrying `data-item` can hold a Flowplayer playlist. Some posts
        // embed more than one player (main source plus a backup stream), hence the flatMap.
        val playlists = document.select("[data-item]").mapNotNull { element ->
            val raw = normalizeJson(element.attr("data-item"))
            if (raw.isEmpty()) null else parsePlaylist(raw)
        }

        // Prefer an HLS source across all players; a plain mp4 is only a fallback.
        val urls = playlists.flatten()
        return urls.firstOrNull { it.second.contains("mpegurl", ignoreCase = true) }?.first
            ?: urls.firstOrNull()?.first
            ?: parseStreamFromRawHtml(document)
    }

    /**
     * Every embedded player on the page, as one URL each. Ordinary single-clip posts return one
     * entry; posts that embed several clips used to be silently reduced to one chapter.
     */
    fun streamUrls(document: Document): List<String> =
        document.select("[data-item]").mapNotNull { element ->
            val raw = normalizeJson(element.attr("data-item"))
            if (raw.isEmpty()) return@mapNotNull null
            val urls = parsePlaylist(raw)
            urls.firstOrNull { it.second.contains("mpegurl", ignoreCase = true) }?.first
                ?: urls.firstOrNull()?.first
        }.distinct()

    /** jsoup normally decodes entities, but a double-escaped attribute can still arrive raw. */
    private fun normalizeJson(raw: String): String = raw.trim()
        .let { if (it.contains("&quot;")) it.replace("&quot;", "\"") else it }
        .let { if (it.contains("\\/")) it.replace("\\/", "/") else it }
        .let { if (it.startsWith("{") || it.startsWith("[")) it else "" }

    private fun parsePlaylist(raw: String): List<Pair<String, String>> {
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()

        // FV Flowplayer uses `sources`, but the same blob is also seen as `playlist` / `video`
        // depending on the plugin version. Collect all of them instead of assuming one shape.
        val blobs = sequenceOf(root) + descendants(root)
        return blobs.flatMap { element ->
            sequenceOf("sources", "playlist", "videos", "items")
                .asSequence()
                .mapNotNull { element.objOrNull()?.get(it) }
                .flatMap { node -> asSourceList(node).asSequence() + sequenceOf(node) }
                .mapNotNull { source -> sourceToUrl(source) }
        }.distinct().toList()
    }

    private fun descendants(root: JsonElement): Sequence<JsonElement> = sequence {
        when (root) {
            is JsonObject -> root.values.forEach { value ->
                yield(value)
                yieldAll(descendants(value))
            }
            is JsonArray -> root.forEach { value ->
                yield(value)
                yieldAll(descendants(value))
            }
            else -> Unit
        }
    }

    private fun asSourceList(node: JsonElement): List<JsonElement> = when (node) {
        is JsonArray -> node.toList()
        is JsonObject -> when {
            node.containsKey("sources") -> asSourceList(node.getValue("sources"))
            node.containsKey("src") -> listOf(node)
            else -> emptyList()
        }
        else -> emptyList()
    }

    private fun sourceToUrl(source: JsonElement): Pair<String, String>? {
        val obj = source.objOrNull() ?: return null
        val src = (obj["src"] as? JsonPrimitive)?.contentOrNull?.trim()
            ?.takeIf { it.startsWith("http", ignoreCase = true) && it.contains(".") }
            ?: return null
        val type = (obj["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return src to type
    }

    /** Last resort: the m3u8 sometimes sits in an inline script or a data attribute of its own. */
    private fun parseStreamFromRawHtml(document: Document): String? {
        val html = document.toString().replace("\\/", "/").replace("&quot;", "\"")
        val pattern = Regex("""https?://[^\s"'<>]+?\.(?:m3u8|mp4)(?:\?[^\s"'<>]*)?""")
        return pattern.find(html)?.value
            ?.replace("\\u002F", "/", ignoreCase = true)
            ?.takeIf { it.startsWith("http") }
    }

    private fun JsonElement.objOrNull(): JsonObject? = this as? JsonObject

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }
}
