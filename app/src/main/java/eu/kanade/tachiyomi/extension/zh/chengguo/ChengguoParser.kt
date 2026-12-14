package eu.kanade.tachiyomi.extension.zh.chengguo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.nodes.Document

/**
 * Parsing for 橙果短剧 (chengguodj.com), kept free of networking so it can be tested on saved pages.
 *
 * The front end is Nuxt: everything the reader needs is already server-rendered, so no API call is
 * required. The listing is `article[data-xpch=card-drama]`, a drama page carries its whole episode
 * grid (`共N集` plus one `/play/<slug>/<n>` link per episode), and the play page ships the stream in
 * its `__NUXT_DATA__` payload — the `<video>` tag itself is filled in by the client.
 */
internal object ChengguoParser {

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

    fun isListing(html: String): Boolean = html.contains("card-drama")

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> {
        // Search results render `<img src="data:image/gif;base64,...">` as a lazy-load placeholder:
        // the real poster only exists in the Nuxt state. Home/category pages do carry a usable src.
        val covers = dramaCovers(document)
        return document.select("article[data-xpch=card-drama]").mapNotNull { card ->
            val anchor = card.selectFirst("a[href^=/drama/]") ?: return@mapNotNull null
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null

            val image = card.selectFirst("img")
            val title = sequenceOf(
                card.selectFirst("h3")?.text(),
                image?.attr("alt"),
                anchor.attr("aria-label"),
            ).map { it?.trim().orEmpty() }
                .firstOrNull { it.isNotEmpty() }
                ?: return@mapNotNull null

            val slug = href.removePrefix("/drama/").substringBefore('/').substringBefore('?')
            val renderedCover = image?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.startsWith("data:", ignoreCase = true) }
            // Home/category cards use the site's `/_img/<base64>` proxy (a relative path), while
            // the Nuxt payload holds the origin CDN URL; both must be made absolute.
            val cover = renderedCover ?: covers[slug]

            ListingItem(
                url = absoluteUrl(href),
                title = title,
                thumbnailUrl = cover?.let(absoluteUrl),
            )
        }.distinctBy { it.url }
    }

    // ============================== Details ==============================

    fun parseDetails(document: Document, absoluteUrl: (String) -> String): Details {
        val title = document.selectFirst("h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()

        val description = document.selectFirst("meta[name=description]")?.attr("content")?.trim()
            ?.takeIf { it.isNotEmpty() && it != title }
            .orEmpty()

        val episodes = document.select("div[data-xpch=episode-grid] a[href*=/play/]")
            .mapNotNull { anchor ->
                val href = anchor.attr("href").trim()
                if (!PLAY_PATH.matches(href)) return@mapNotNull null
                // The button's label can carry a badge ("3 APP" marks an app-only episode), so the
                // episode number is taken from the link, which is always just the number.
                val number = PLAY_NUMBER.find(href)?.groupValues?.get(1)
                Episode(
                    url = absoluteUrl(href),
                    name = if (number != null) "第${number}集" else "视频",
                )
            }
            .distinctBy { it.url }

        val slug = document.location().substringAfter("/drama/")
            .substringBefore('/').substringBefore('?')

        return Details(
            title = title,
            description = description,
            genre = document.selectFirst("meta[property=article:section]")
                ?.attr("content")
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            // og:image on a drama page is the generic social card; the real poster is in
            // __NUXT_DATA__ under the drama object's `cover` field.
            thumbnailUrl = dramaCovers(document)[slug],
            episodes = episodes,
        )
    }

    /**
     * Reads `slug -> cover` pairs out of Nuxt's devalue payload. The payload is a flat array where
     * object values are integer references into that array, so [resolve] follows those references.
     */
    private fun dramaCovers(document: Document): Map<String, String> {
        val payload = document.selectFirst("script#__NUXT_DATA__")?.data() ?: return emptyMap()
        val root = runCatching { Json.parseToJsonElement(payload) as? JsonArray }.getOrNull()
            ?: return emptyMap()
        return root.mapNotNull { node ->
            val obj = node as? JsonObject ?: return@mapNotNull null
            val slugNode = obj["slug"] ?: return@mapNotNull null
            val coverNode = obj["cover"] ?: return@mapNotNull null
            val slug = resolve(root, slugNode)?.stringOrNull() ?: return@mapNotNull null
            // The Nuxt payload changed `cover` from a plain URL string to an object with
            // `url` / `fallback_url` fields. Accept both shapes so old cached pages still work.
            val resolved = resolve(root, coverNode) ?: return@mapNotNull null
            val cover = resolved.stringOrNull()
                ?: (resolved as? JsonObject)?.let { coverObj ->
                    sequenceOf("url", "fallback_url")
                        .mapNotNull { key -> coverObj[key]?.let { resolve(root, it)?.stringOrNull() } }
                        .firstOrNull { it.isNotBlank() }
                }
                ?: return@mapNotNull null
            slug to cover
        }.toMap()
    }

    private fun resolve(root: JsonArray, value: JsonElement, depth: Int = 0): JsonElement? {
        if (depth > 6) return null
        val ref = (value as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            ?: return value.takeIf { it is JsonPrimitive }
        val target = root.getOrNull(ref) ?: return null
        return if (depth < 6 && target is JsonPrimitive && target.contentOrNull?.toIntOrNull() != null) {
            resolve(root, target, depth + 1)
        } else {
            target
        }
    }

    private fun JsonElement.stringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

    // ============================== Playback ==============================

    /**
     * Pulls the playlist out of the play page's `__NUXT_DATA__` payload.
     *
     * The URL sits in the serialised state as `https:\u002F\u002Fhls…m3u8?auth_key=…`; parsing the
     * payload as JSON decodes those escapes, and the regex is only the fallback for a payload that
     * does not parse (the site ships a few different builds).
     */
    fun parseStream(document: Document): String? {
        val payload = document.selectFirst("script#__NUXT_DATA__")?.data()
        if (payload != null) {
            val fromPayload = runCatching {
                (Json.parseToJsonElement(payload) as JsonArray)
                    .filterIsInstance<JsonPrimitive>()
                    .mapNotNull { it.contentOrNull }
                    .firstOrNull { it.contains(".m3u8") }
            }.getOrNull()
            if (fromPayload != null) return fromPayload
        }

        val html = document.outerHtml().replace("\\u002F", "/")
        return M3U8.find(html)?.value
    }

    private val PLAY_PATH = Regex("""^/play/[A-Za-z0-9_-]+/\d+/?$""")
    private val PLAY_NUMBER = Regex("""/play/[^/]+/(\d+)/?$""")
    private val M3U8 = Regex("""https?://[^"'\\\s<>]+?\.m3u8[^"'\\\s<>]*""")
}
