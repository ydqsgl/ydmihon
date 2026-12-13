package eu.kanade.tachiyomi.extension.zh.duanju

import eu.kanade.tachiyomi.extension.zh.common.CategoryFilter
import eu.kanade.tachiyomi.extension.zh.common.VideoSource
import eu.kanade.tachiyomi.extension.zh.common.VideoUnavailableException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * 短剧one (duanju.one) — an AI short-drama theatre.
 *
 * The home feed is the whole catalogue (`?page=N`), plus `/rankings` and `/board`. A series page is
 * also its first episode and lists every episode, so a details fetch is enough to build the list.
 *
 * Note that the host is blocked by some DNS resolvers (it answers `127.0.0.1`); the source itself is
 * fine, so a network that cannot resolve it will simply report a connection error.
 */
class Duanju : VideoSource(
    knownDomains = listOf(
        "https://duanju.one",
    ),
) {

    override val name = "短剧one"
    override val lang = "zh"
    override val supportsLatest = true

    override fun isListingHtml(html: String): Boolean = DuanjuParser.isListing(html)

    override val probePath: String get() = "/"

    override fun listingUrl(page: Int): String =
        if (page <= 1) "$baseUrl/" else "$baseUrl/?page=$page"

    override fun categoryUrl(category: String?, page: Int): String {
        val slug = category?.trim().orEmpty()
        if (slug.isEmpty()) return listingUrl(page)
        return if (page <= 1) "$baseUrl/$slug" else "$baseUrl/$slug?page=$page"
    }

    override fun searchUrlFor(keyword: String, page: Int): String {
        val query = "?q=${keyword.encodeURL()}"
        return if (page <= 1) "$baseUrl/$query" else "$baseUrl/?page=$page&q=${keyword.encodeURL()}"
    }

    override fun getFilterList(): FilterList = FilterList(CategoryFilter(LABELS, SLUGS))

    // ============================== Listing ==============================

    override fun parseListing(document: Document, page: Int): List<ListingItem> =
        DuanjuParser.parseListing(document, ::absolute).map {
            ListingItem(url = it.url, title = it.title, thumbnailUrl = it.thumbnailUrl)
        }

    override fun findNextPageUrl(document: Document, currentPage: Int): String? =
        DuanjuParser.findNextPageUrl(document, ::absolute)

    // ============================== Details ==============================

    override fun parseDetails(document: Document, manga: SManga): DetailsResult {
        val details = DuanjuParser.parseDetails(document, ::absolute)
        return DetailsResult(
            title = details.title.ifBlank { manga.title },
            description = details.description,
            genre = null,
            thumbnailUrl = details.thumbnailUrl,
            dateUpload = 0L,
            chapterName = "视频",
            chapters = details.episodes.map { ChapterSpec(url = it.url, name = it.name) },
        )
    }

    // ============================== Playback ==============================

    override suspend fun resolveVideoUrl(document: Document, chapterUrl: String): String? =
        DuanjuParser.parseStream(document, ::absolute)
            ?: throw VideoUnavailableException("该集需要观看权益")

    private fun String.encodeURL(): String =
        URLEncoder.encode(this, "UTF-8").replace("+", "%20")

    companion object {
        private val SLUGS = arrayOf(
            "",
            "rankings",
            "board",
            "updates",
        )

        private val LABELS = arrayOf(
            "全部",
            "排行榜",
            "片单",
            "最近更新",
        )
    }
}
