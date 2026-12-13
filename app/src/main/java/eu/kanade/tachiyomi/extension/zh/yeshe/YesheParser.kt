package eu.kanade.tachiyomi.extension.zh.yeshe

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Parsing for 夜社短剧 (yesheai.com), kept free of networking so it can be tested on saved pages.
 *
 * The catalogue is an AppleCMS build: `/detail/<id>.html` is both the details page and the first
 * episode, and its `/play/<id>/<sid>/<n>.html` links enumerate every episode. Playback is the
 * stock AppleCMS `player_aaaa` blob, which carries the m3u8 in plain text (`encrypt` is 0).
 */
internal object YesheParser {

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

    fun isListing(html: String): Boolean =
        html.contains("module-poster-item") && html.contains("/detail/")

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> =
        document.select("a.module-poster-item[href*=/detail/]").mapNotNull { card ->
            val href = card.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null

            val title = sequenceOf(
                card.attr("title"),
                card.selectFirst(".module-poster-item-title")?.text(),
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

    /** Covers are real URLs here, but the markup also carries a lazy-loading class, so both are read. */
    private fun cover(card: Element): String? {
        val img = card.selectFirst("img") ?: return null
        val raw = img.attr("data-original")
            .ifBlank { img.attr("data-src") }
            .ifBlank { img.attr("src") }
            .trim()
        return raw.takeIf { it.startsWith("http") && !it.contains("loading") }
    }

    /** The pager renders 下一页 as a plain link; there is no `rel=next` on these pages. */
    fun findNextPageUrl(document: Document, absoluteUrl: (String) -> String): String? {
        val anchor = document.selectFirst("a[rel=next]")
            ?: document.select("a").firstOrNull { it.text().trim() == "下一页" }
            ?: return null
        val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
        return href.takeIf { it.isNotEmpty() }?.let(absoluteUrl)
    }

    // ============================== Details ==============================

    fun parseDetails(document: Document, absoluteUrl: (String) -> String): Details {
        val title = document.selectFirst("h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()

        val description = document.selectFirst("meta[name=description]")?.attr("content")?.trim()
            ?.takeIf { it.isNotEmpty() && it != title }
            .orEmpty()

        val episodes = document.select("a[href*=/play/]")
            .mapNotNull { anchor ->
                val href = anchor.attr("href").trim()
                if (!PLAY_PATH.matches(href)) return@mapNotNull null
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
            genre = document.select(".module-info-tag-link a, a[href*=/type/]")
                .map { it.text().trim() }
                .filter { it.isNotEmpty() && it.length <= 6 }
                .distinct()
                .take(4)
                .joinToString(", ")
                .takeIf { it.isNotEmpty() },
            episodes = episodes,
        )
    }

    // ============================== Playback ==============================

    /**
     * Reads `player_aaaa`'s `url` field.
     *
     * The blob is a JavaScript object with `\/`-escaped slashes, so the field is matched directly and
     * unescaped instead of being run through a JSON parser. `url_next` is deliberately ignored: it
     * points at the next episode, not at this one.
     */
    fun parseStream(document: Document): String? {
        val html = document.outerHtml()
        val blob = html.substringAfter("player_aaaa=", "")
        if (blob.isEmpty()) return null

        val match = URL_FIELD.find(blob.substringBefore("</script>")) ?: return null
        return match.groupValues[1]
            .replace("\\/", "/")
            .replace("\\u002F", "/", ignoreCase = true)
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private val PLAY_PATH = Regex("""^/play/\d+/\d+/\d+\.html$""")
    private val PLAY_NUMBER = Regex("""^/play/\d+/\d+/(\d+)\.html$""")
    private val URL_FIELD = Regex(""""url"\s*:\s*"([^"]+)"""")
}
