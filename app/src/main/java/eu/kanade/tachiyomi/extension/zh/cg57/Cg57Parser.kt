package eu.kanade.tachiyomi.extension.zh.cg57

import eu.kanade.tachiyomi.extension.zh.common.VideoSourceSupport
import org.jsoup.nodes.Document

/**
 * Parsing for 57吃瓜 (57cg9.com), kept free of networking so it can be tested on saved pages.
 *
 * The site is a Tailwind build on top of the same 吃瓜 backend the other sources use: an event page
 * is `/events/<id>/`, the listing is a wall of `a[href^=/events/]` cards whose only text is the
 * cover's `alt`, and pagination is a `link[rel=next]`.
 *
 * One page can carry several clips — a 短剧 publishes two or three episodes per event — so the
 * detail page yields one [Clip] per `<video>` element and the caller turns each into a chapter.
 */
internal object Cg57Parser {

    data class ListingItem(
        val url: String,
        val title: String,
        val thumbnailUrl: String?,
    )

    data class Clip(
        val hlsUrl: String?,
        val fallbackUrl: String?,
        val posterUrl: String?,
    )

    data class Details(
        val title: String,
        val description: String,
        val genre: String?,
        val thumbnailUrl: String?,
        val dateUpload: Long,
        val clips: List<Clip>,
    )

    fun isListing(html: String): Boolean = html.contains("/events/")

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> =
        document.select("a[href^=/events/]").mapNotNull { anchor ->
            val href = anchor.attr("href").trim()
            if (!EVENT_PATH.matches(href)) return@mapNotNull null

            val image = anchor.selectFirst("img")
            val title = sequenceOf(
                image?.attr("alt"),
                anchor.attr("title"),
            ).map { it?.trim().orEmpty() }
                .firstOrNull { it.isNotEmpty() }
                ?: return@mapNotNull null

            ListingItem(
                url = absoluteUrl(href),
                title = title,
                thumbnailUrl = image?.attr("src")?.trim()?.takeIf { it.startsWith("http") },
            )
        }.distinctBy { it.url }

    /**
     * The forward link is in the head (`<link rel="next">`), which matters here because the pager
     * uses a different shape per section: `/page/N/` on the home feed, `/<slug>/N/` on a category.
     */
    fun findNextPageUrl(document: Document, absoluteUrl: (String) -> String): String? {
        val anchor = document.selectFirst("link[rel=next][href]")
            ?: document.selectFirst("a[rel=next][href]")
            ?: return null

        val href = anchor.absUrl("href").ifEmpty { anchor.attr("href") }.trim()
        return href.takeIf { it.isNotEmpty() }?.let(absoluteUrl)
    }

    // ============================== Details ==============================

    fun parseDetails(document: Document): Details {
        val title = document.selectFirst("h1")?.text()?.trim().orEmpty()

        val tags = document.select("a[href^=/tags/]")
            .map { it.text().trim().removePrefix("#").trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val description = document.selectFirst("div.space-y-3.mb-8")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty()

        return Details(
            title = title,
            description = description,
            genre = tags.takeIf { it.isNotEmpty() }?.joinToString(", "),
            thumbnailUrl = document.selectFirst("meta[property=og:image]")
                ?.attr("content")
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            dateUpload = parsePublishedDate(document),
            clips = parseClips(document),
        )
    }

    /** One `<video>` per clip; the playlist is on `data-hls-src`, the mp4 on `data-fallback-src`. */
    fun parseClips(document: Document): List<Clip> =
        document.select("video").mapNotNull { video ->
            val hls = video.attr("data-hls-src").trim().takeIf { it.isNotEmpty() }
            val fallback = video.attr("data-fallback-src").trim().takeIf { it.isNotEmpty() }
            if (hls == null && fallback == null) return@mapNotNull null
            Clip(
                hlsUrl = hls,
                fallbackUrl = fallback,
                posterUrl = video.attr("poster").trim().takeIf { it.startsWith("http") },
            )
        }

    /**
     * The page prints `首次曝光 2026年12月11日 22:48`; the shared date parser only understands
     * `yyyy-MM-dd`, so the Chinese form is normalised here.
     */
    private fun parsePublishedDate(document: Document): Long {
        val text = document.selectFirst("p:contains(首次曝光)")?.text()
            ?: document.selectFirst("p:contains(曝光)")?.text()
            ?: return 0L

        val match = CHINESE_DATE.find(text) ?: return 0L
        val (year, month, day) = match.destructured
        val normalized = "%04d-%02d-%02d".format(
            year.toInt(),
            month.toInt(),
            day.toInt(),
        )
        return VideoSourceSupport.parseDate(normalized)
    }

    private val EVENT_PATH = Regex("""^/events/\d+/?$""")
    private val CHINESE_DATE = Regex("""(\d{4})年(\d{1,2})月(\d{1,2})日""")
}
