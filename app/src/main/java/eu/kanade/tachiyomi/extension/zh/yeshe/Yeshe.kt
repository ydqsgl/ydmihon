package eu.kanade.tachiyomi.extension.zh.yeshe

import eu.kanade.tachiyomi.extension.zh.common.CategoryFilter
import eu.kanade.tachiyomi.extension.zh.common.VideoSource
import eu.kanade.tachiyomi.extension.zh.common.VideoUnavailableException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * 夜社短剧 (yesheai.com) — an AppleCMS catalogue of short dramas, anime and films.
 *
 * `/type/<id>.html` is the section landing page and only renders the first screen, while
 * `/filter/<id>.html?page=N` is the real paged listing; that is the one used here. A details page
 * doubles as episode 1 and already lists every `/play/...` link, so no extra request is needed to
 * build the episode list.
 */
class Yeshe : VideoSource(
    knownDomains = listOf(
        "https://yesheai.com",
    ),
) {

    override val name = "夜社短剧"
    override val lang = "zh"
    override val supportsLatest = true

    override fun isListingHtml(html: String): Boolean = YesheParser.isListing(html)

    override val probePath: String get() = "/filter/6.html"

    override fun listingUrl(page: Int): String = paged(DEFAULT_SECTION, page)

    override fun categoryUrl(category: String?, page: Int): String =
        paged(category?.trim().orEmpty().ifEmpty { DEFAULT_SECTION }, page)

    /** Search is a GET form on `wd`; the results page paginates like any other listing. */
    override fun searchUrlFor(keyword: String, page: Int): String =
        "$baseUrl/vod/search.html?wd=${keyword.encodeURL()}"

    override fun getFilterList(): FilterList = FilterList(CategoryFilter(LABELS, SLUGS))

    private fun paged(section: String, page: Int): String {
        val base = "$baseUrl/filter/$section.html"
        return if (page <= 1) base else "$base?page=$page"
    }

    // ============================== Listing ==============================

    override fun parseListing(document: Document, page: Int): List<ListingItem> =
        YesheParser.parseListing(document, ::absolute).map {
            ListingItem(url = it.url, title = it.title, thumbnailUrl = it.thumbnailUrl)
        }

    override fun findNextPageUrl(document: Document, currentPage: Int): String? =
        YesheParser.findNextPageUrl(document, ::absolute)

    // ============================== Details ==============================

    override fun parseDetails(document: Document, manga: SManga): DetailsResult {
        val details = YesheParser.parseDetails(document, ::absolute)
        return DetailsResult(
            title = details.title.ifBlank { manga.title },
            description = details.description,
            genre = details.genre,
            // The details page's share card is a site-wide logo, so the listing cover is kept.
            thumbnailUrl = null,
            dateUpload = 0L,
            chapterName = "视频",
            chapters = details.episodes.map { ChapterSpec(url = it.url, name = it.name) },
        )
    }

    // ============================== Playback ==============================

    override suspend fun resolveVideoUrl(document: Document, chapterUrl: String): String? =
        YesheParser.parseStream(document) ?: throw VideoUnavailableException("播放地址解析失败")

    private fun String.encodeURL(): String =
        URLEncoder.encode(this, "UTF-8").replace("+", "%20")

    companion object {
        private const val DEFAULT_SECTION = "6"

        private val SLUGS = arrayOf(
            "",
            "6",
            "1",
            "3",
            "4",
            "7",
            "16",
            "21",
            "20",
            "12",
        )

        private val LABELS = arrayOf(
            "全部",
            "短剧",
            "成人短剧",
            "国产短剧",
            "海外短剧",
            "动漫",
            "AI漫剧",
            "电影",
            "网剧",
            "综艺",
        )
    }
}
