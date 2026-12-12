package eu.kanade.tachiyomi.extension.zh.chengguo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
        val episodes: List<Episode>,
    )

    fun isListing(html: String): Boolean = html.contains("card-drama")

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> =
        document.select("article[data-xpch=card-drama]").mapNotNull { card ->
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

            ListingItem(
                url = absoluteUrl(href),
                title = title,
                // Covers are served through the site's own `/_img/<base64>` proxy, so they are
                // relative paths that still have to be made absolute for the image loader.
                thumbnailUrl = image?.let { it.attr("data-src").ifBlank { it.attr("src") } }
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let(absoluteUrl),
            )
        }.distinctBy { it.url }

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

        return Details(
            title = title,
            description = description,
            genre = document.selectFirst("meta[property=article:section]")
                ?.attr("content")
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            episodes = episodes,
        )
    }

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
