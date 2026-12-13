package eu.kanade.tachiyomi.extension.zh.duanju

import org.jsoup.nodes.Document

/**
 * Parsing for 短剧one (duanju.one), a Laravel-rendered AI short-drama theatre.
 *
 * `/drama/<slug>` is both the series page and its first episode: it renders the player plus a full
 * `#episodes` grid of `/drama/<slug>/ep/<n>` links. The stream is not an m3u8 — each episode page
 * carries a `data-public-media-url` pointing at a token-checked redirector that 302s to an mp4 on
 * the site's CDN.
 */
internal object DuanjuParser {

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
        val thumbnailUrl: String?,
        val episodes: List<Episode>,
    )

    fun isListing(html: String): Boolean =
        html.contains("drama-card") && html.contains("/drama/")

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> =
        document.select("a.drama-card[href*=/drama/]").mapNotNull { card ->
            val href = card.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null

            val title = sequenceOf(
                card.selectFirst("h2")?.text(),
                card.selectFirst("img")?.attr("alt")?.removeSuffix("封面"),
            ).map { it?.trim().orEmpty() }
                .firstOrNull { it.isNotEmpty() }
                ?: return@mapNotNull null

            ListingItem(
                url = absoluteUrl(href),
                title = title,
                thumbnailUrl = card.selectFirst("img")?.attr("src")?.trim()
                    ?.takeIf { it.startsWith("http") }
                    ?.let(absoluteUrl),
            )
        }.distinctBy { it.url }

    fun findNextPageUrl(document: Document, absoluteUrl: (String) -> String): String? {
        val anchor = document.selectFirst("a[rel=next]")
            ?: document.select("a.pagination__link, a.page-link").firstOrNull {
                it.text().trim() == "下一页" || it.attr("rel").contains("next")
            }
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
            ?: document.selectFirst("p.series-intro, .drama-intro p")?.text()?.trim().orEmpty()

        val episodes = document.select("section#episodes a[href*=/ep/]")
            .mapNotNull { anchor ->
                val href = anchor.attr("href").trim()
                if (href.isEmpty()) return@mapNotNull null
                val number = anchor.selectFirst("b")?.text()?.trim()
                    ?: EP_NUMBER.find(href)?.groupValues?.get(1)
                Episode(
                    url = absoluteUrl(href),
                    name = if (number.isNullOrEmpty()) "视频" else "第${number}集",
                )
            }
            .distinctBy { it.url }

        return Details(
            title = title,
            description = description,
            thumbnailUrl = document.selectFirst("meta[property=og:image]")?.attr("content")
                ?.trim()
                ?.takeIf { it.startsWith("http") },
            episodes = episodes,
        )
    }

    // ============================== Playback ==============================

    /**
     * Reads the redirector URL off the player element.
     *
     * The player is `<video data-public-media-url="…/player/public-media/<id>">`; that endpoint
     * answers `302` with a short-lived signed mp4 link, and the player is expected to follow it, so
     * the redirector itself is handed over rather than a token that would expire before playback.
     */
    fun parseStream(document: Document, absoluteUrl: (String) -> String): String? {
        val media = document.selectFirst("video[data-public-media-url]")
            ?.attr("data-public-media-url")
            ?.trim()
        if (!media.isNullOrEmpty()) return absoluteUrl(media)

        val direct = document.selectFirst("video[src]")?.attr("src")?.trim()
        if (!direct.isNullOrEmpty() && !direct.startsWith("blob:")) return absoluteUrl(direct)

        return document.selectFirst("video[data-src]")?.attr("data-src")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(absoluteUrl)
    }

    /** The site labels locked episodes in the grid, which is worth saying out loud. */
    private val EP_NUMBER = Regex("""/ep/(\d+)/?$""")
}
