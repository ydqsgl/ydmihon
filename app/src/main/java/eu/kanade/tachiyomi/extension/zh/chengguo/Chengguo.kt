package eu.kanade.tachiyomi.extension.zh.chengguo

import eu.kanade.tachiyomi.extension.zh.common.CategoryFilter
import eu.kanade.tachiyomi.extension.zh.common.VideoSource
import eu.kanade.tachiyomi.extension.zh.common.VideoUnavailableException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * 橙果短剧 (chengguodj.com) — short dramas, both live-action and AI-generated.
 *
 * The site is a Nuxt app whose pages are fully server-rendered, so the reader only needs the HTML:
 * the drama page already carries its whole episode grid, and the play page carries the playlist in
 * its state payload.
 *
 * One limitation is deliberate: the site's own infinite scroll is driven by an encrypted JSON API,
 * so a listing is the first page the server renders (~40 titles per section) rather than a full
 * crawl. Sections and search are cheap to reach, and every drama page still exposes all episodes.
 */
class Chengguo : VideoSource(
    knownDomains = listOf(
        "https://chengguodj.com",
    ),
) {

    override val name = "橙果短剧"
    override val lang = "zh"
    override val supportsLatest = true

    override fun isListingHtml(html: String): Boolean = ChengguoParser.isListing(html)

    override val probePath: String get() = "/"

    override fun listingUrl(page: Int): String = "$baseUrl/"

    override fun categoryUrl(category: String?, page: Int): String {
        val slug = category?.trim().orEmpty()
        return if (slug.isEmpty()) "$baseUrl/" else "$baseUrl/$slug"
    }

    /**
     * Search is a path segment (`/search/<keyword>`), not a query string: `?q=` is accepted but
     * ignored, which is why every keyword used to come back as the plain home page.
     */
    override fun searchUrlFor(keyword: String, page: Int): String =
        "$baseUrl/search/${keyword.encodeURL()}"

    override fun getFilterList(): FilterList = FilterList(CategoryFilter(LABELS, SLUGS))

    // ============================== Listing ==============================

    override fun parseListing(document: Document, page: Int): List<ListingItem> =
        ChengguoParser.parseListing(document, ::absolute).map {
            ListingItem(url = it.url, title = it.title, thumbnailUrl = it.thumbnailUrl)
        }

    /** The rendered page is the whole listing; there is no next-page link to follow. */
    override fun findNextPageUrl(document: Document, currentPage: Int): String? = null

    // ============================== Details ==============================

    override fun parseDetails(document: Document, manga: SManga): DetailsResult {
        val details = ChengguoParser.parseDetails(document, ::absolute)

        return DetailsResult(
            title = details.title.ifBlank { manga.title },
            description = details.description,
            genre = details.genre,
            // og:image on a drama page is the site's generic share card, so the listing cover is
            // kept instead of replacing it with a placeholder.
            thumbnailUrl = null,
            dateUpload = 0L,
            chapterName = "视频",
            chapters = details.episodes.map { ChapterSpec(url = it.url, name = it.name) },
        )
    }

    // ============================== Playback ==============================

    override suspend fun resolveVideoUrl(document: Document, chapterUrl: String): String? =
        ChengguoParser.parseStream(document)
            ?: throw VideoUnavailableException("播放地址解析失败")

    private fun String.encodeURL(): String =
        URLEncoder.encode(this, "UTF-8").replace("+", "%20")

    companion object {
        private val SLUGS = arrayOf(
            "",
            "aiduanju",
            "mogai",
            "zhenren",
            "yuanchuang",
            "manju",
        )

        private val LABELS = arrayOf(
            "全部",
            "AI短剧",
            "AI魔改",
            "真人短剧",
            "原创短剧",
            "漫剧",
        )
    }
}
