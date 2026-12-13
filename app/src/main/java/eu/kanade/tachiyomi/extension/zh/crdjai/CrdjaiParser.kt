package eu.kanade.tachiyomi.extension.zh.crdjai

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Parsing for 91成人短剧 (91crdjai.com), a drama catalogue on the same backend as 91动漫.
 *
 * Cards are `a.card`; a details page lists its episodes as `/duanju/<id>-<slug>/<n>/`. The stream
 * comes from `POST /api/videos/<id>/episodes/<n>/playback`, so both numbers are read back out of the
 * chapter URL instead of being stored separately.
 */
internal object CrdjaiParser {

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
        html.contains("class=\"card\"") && html.contains("/duanju/")

    // ============================== Listing ==============================

    fun parseListing(document: Document, absoluteUrl: (String) -> String): List<ListingItem> =
        document.select("a.card[href*=/duanju/]").mapNotNull { card ->
            val href = card.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null

            val title = sequenceOf(
                card.selectFirst("h3")?.text(),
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

    /** `src` is a shared transparent GIF; the signed cover URL sits in `data-src`. */
    private fun cover(card: Element): String? {
        val img = card.selectFirst("img.p-img") ?: card.selectFirst("img") ?: return null
        val raw = img.attr("data-src").ifBlank { img.attr("src") }.trim()
        return raw.takeIf { it.startsWith("http") && !it.contains("base64") }
    }

    /** `/duanju/page/2/`; the site also renders a 下一页 link. */
    fun findNextPageUrl(document: Document, absoluteUrl: (String) -> String): String? {
        val anchor = document.selectFirst("a[rel=next]")
            ?: document.select("a").firstOrNull { it.text().trim() == "下一页" }
            ?: return null
        val href = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
        return href.takeIf { it.isNotEmpty() }?.let(absoluteUrl)
    }

    // ============================== Details ==============================

    fun parseDetails(document: Document, absoluteUrl: (String) -> String): Details {
        val title = document.selectFirst("h1.detail-title")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("h1")?.text()?.trim().orEmpty()

        val description = document.selectFirst("p.vi-text, #viBody")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty()

        val genre = document.select(".detail-tags a, .d-tags a")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() && it.length <= 8 }
            .distinct()
            .take(5)
            .joinToString(", ")
            .takeIf { it.isNotEmpty() }

        val episodes = document.select("a[href*=/duanju/]")
            .mapNotNull { anchor ->
                val href = anchor.attr("href").trim()
                val match = EPISODE_PATH.find(href) ?: return@mapNotNull null
                val number = match.groupValues[2]
                Episode(
                    url = absoluteUrl(href),
                    name = if (number == "1") "第1集" else "第${number}集",
                )
            }
            .distinctBy { it.url }

        return Details(
            title = title,
            description = description,
            genre = genre,
            thumbnailUrl = document.selectFirst("img.p-img")?.let {
                it.attr("data-src").ifBlank { it.attr("src") }
            }?.trim()?.takeIf { it.startsWith("http") }?.let(absoluteUrl),
            episodes = episodes,
        )
    }

    /** Splits `/duanju/12688-slug/3/` into the video id and the episode number. */
    fun parseTarget(chapterUrl: String): PlayTarget? {
        val match = EPISODE_PATH.find(chapterUrl) ?: return null
        return PlayTarget(videoId = match.groupValues[1], episode = match.groupValues[2])
    }

    private val EPISODE_PATH = Regex("""/duanju/(\d+)-[^/]+/(\d+)/?$""")
}
