package eu.kanade.tachiyomi.extension.zh.dongman91

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Parsing for 91动漫 (91dongman.net), an anime/manga catalogue on the same backend as 91成人短剧.
 *
 * Cards are `article.dm-card`; the cover and the title are two separate links to the same item, so
 * either can be used for the URL. A watch page carries exactly one `data-episode-id`, which is the
 * key the playback endpoint wants — the `<video>` tag is built by JavaScript and holds no source.
 */
internal object Dongman91Parser {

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
        val episodeId: String?,
    )

    fun isListing(html: String): Boolean =
        html.contains("dm-card__title") && html.contains("/anime/")

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> =
        document.select("article.dm-card").mapNotNull { card ->
            val anchor = card.selectFirst("a.dm-card__title")
                ?: card.selectFirst("a.dm-card__media")
                ?: return@mapNotNull null
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null

            val title = sequenceOf(
                card.selectFirst("a.dm-card__title h3")?.text(),
                card.selectFirst("img.dm-cover__image")?.attr("alt"),
            ).map { it?.trim().orEmpty() }
                .firstOrNull { it.isNotEmpty() }
                ?: return@mapNotNull null

            ListingItem(
                url = absoluteUrl(href),
                title = title,
                thumbnailUrl = cover(card)?.let(absoluteUrl),
            )
        }.distinctBy { it.url }

    /** Covers lazy-load: `src` is a shared placeholder and the signed URL sits in `data-src`. */
    private fun cover(card: Element): String? {
        val img = card.selectFirst("img.dm-cover__image") ?: card.selectFirst("img") ?: return null
        val raw = img.attr("data-src").ifBlank { img.attr("src") }.trim()
        return raw.takeIf { it.startsWith("http") && !it.contains("cover-placeholder") }
    }

    /** Category pages paginate as `/anime/3d/page/2/` and advertise it through `link[rel=next]`. */
    fun findNextPageUrl(document: Document, absoluteUrl: (String) -> String): String? {
        val anchor = document.selectFirst("a[rel=next]")
            ?: document.selectFirst("link[rel=next]")
            ?: document.select("a.dm-page-btn").firstOrNull { it.text().trim() == "下一页" }
            ?: return null
        val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
        return href.takeIf { it.isNotEmpty() }?.let(absoluteUrl)
    }

    // ============================== Details ==============================

    fun parseDetails(document: Document): Details {
        val title = document.selectFirst("h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("meta[property=og:title]")?.attr("content")
                ?.substringBefore(" - ")
                ?.trim()
                .orEmpty()

        val description = document.selectFirst("meta[name=description]")?.attr("content")?.trim()
            ?.takeIf { it.isNotEmpty() && it != title }
            ?: document.selectFirst("div[data-intro-card], .dm-video-intro p")?.text()?.trim().orEmpty()

        val genre = document.select("a.dm-card__tag, a[href*=/anime/tag/]")
            .map { it.text().trim().removePrefix("#") }
            .filter { it.isNotEmpty() && it.length <= 8 }
            .distinct()
            .take(5)
            .joinToString(", ")
            .takeIf { it.isNotEmpty() }

        return Details(
            title = title,
            description = description,
            genre = genre,
            thumbnailUrl = document.selectFirst("meta[property=og:image]")?.attr("content")
                ?.trim()
                ?.takeIf { it.startsWith("http") },
            episodeId = document.selectFirst("[data-episode-id]")?.attr("data-episode-id")
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
        )
    }
}
