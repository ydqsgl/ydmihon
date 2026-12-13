package eu.kanade.tachiyomi.extension.zh.dongman91

import eu.kanade.tachiyomi.extension.zh.common.CategoryFilter
import eu.kanade.tachiyomi.extension.zh.common.PlaybackApi
import eu.kanade.tachiyomi.extension.zh.common.VideoSource
import eu.kanade.tachiyomi.extension.zh.common.VideoUnavailableException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * 91动漫 (91dongman.net) — H-anime, 3D animation, doujin manga and AI short drama.
 *
 * Only the anime catalogue is exposed here: the manga and novel sections are galleries and text,
 * which this reader cannot play. Sections paginate as `/anime/<slug>/page/N/`.
 *
 * Playback is not in the markup. The watch page names an episode id, and
 * `POST /api/dm/anime/episodes/<id>/playback` answers with the HLS URL (see [resolveVideoUrl]).
 */
class Dongman91 : VideoSource(
    knownDomains = listOf(
        "https://91dongman.net",
    ),
) {

    override val name = "91动漫"
    override val lang = "zh"
    override val supportsLatest = true

    override fun isListingHtml(html: String): Boolean = Dongman91Parser.isListing(html)

    override val probePath: String get() = "/anime/lifan/"

    override fun listingUrl(page: Int): String = paged(DEFAULT_SECTION, page)

    override fun categoryUrl(category: String?, page: Int): String =
        paged(category?.trim().orEmpty().ifEmpty { DEFAULT_SECTION }, page)

    /** Search is `/search-result/<keyword>/`; a keyword that matches a tag is redirected to it. */
    override fun searchUrlFor(keyword: String, page: Int): String {
        val base = "$baseUrl/search-result/${keyword.encodeURL()}/"
        return if (page <= 1) base else "$baseUrl/search-result/${keyword.encodeURL()}/page/$page/"
    }

    override fun getFilterList(): FilterList = FilterList(CategoryFilter(LABELS, SLUGS))

    private fun paged(section: String, page: Int): String {
        val base = "$baseUrl/anime/$section/"
        return if (page <= 1) base else "$base$page/"
    }

    // ============================== Listing ==============================

    override fun parseListing(document: Document, page: Int): List<ListingItem> =
        Dongman91Parser.parseListing(document, ::absolute).map {
            ListingItem(url = it.url, title = it.title, thumbnailUrl = it.thumbnailUrl)
        }

    override fun findNextPageUrl(document: Document, currentPage: Int): String? =
        Dongman91Parser.findNextPageUrl(document, ::absolute)

    // ============================== Details ==============================

    override fun parseDetails(document: Document, manga: SManga): DetailsResult {
        val details = Dongman91Parser.parseDetails(document)
        return DetailsResult(
            title = details.title.ifBlank { manga.title },
            description = details.description,
            genre = details.genre,
            thumbnailUrl = details.thumbnailUrl,
            dateUpload = 0L,
            chapterName = "视频",
        )
    }

    // ============================== Playback ==============================

    override suspend fun resolveVideoUrl(document: Document, chapterUrl: String): String? {
        val episodeId = Dongman91Parser.parseDetails(document).episodeId ?: return null

        val request = okhttp3.Request.Builder()
            .url("$baseUrl/api/dm/anime/episodes/$episodeId/playback")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .headers(
                requestHeaders().newBuilder()
                    .set("Content-Type", "application/json")
                    .set("Accept", "application/json, text/plain, */*")
                    .set("Origin", baseUrl)
                    .set("X-Requested-With", "XMLHttpRequest")
                    .set("Referer", chapterUrl)
                    .build(),
            )
            .build()

        val text = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body.string()
        }

        return when (val result = PlaybackApi.parse(text)) {
            is PlaybackApi.Result.Success -> result.url
            is PlaybackApi.Result.Unavailable -> throw VideoUnavailableException(result.message)
        }
    }

    private fun String.encodeURL(): String =
        URLEncoder.encode(this, "UTF-8").replace("+", "%20")

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private const val DEFAULT_SECTION = "lifan"

        private val SLUGS = arrayOf(
            "",
            "lifan",
            "hdm",
            "3d",
            "tongrenzhi",
            "br",
            "jqx",
        )

        private val LABELS = arrayOf(
            "全部",
            "里番动漫",
            "H动漫",
            "3D动漫",
            "同人志",
            "爆乳",
            "巨乳",
        )
    }
}
