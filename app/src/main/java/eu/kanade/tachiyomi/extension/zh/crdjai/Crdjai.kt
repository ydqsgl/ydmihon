package eu.kanade.tachiyomi.extension.zh.crdjai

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
 * 91成人短剧 (91crdjai.com) — AI short dramas, 漫剧 and live-action clips.
 *
 * The catalogue is `/duanju/` (plus `/manju/`, `/zhenrenju/`, `/shipin/`), paginated as
 * `/<section>/page/N/`. Playback goes through `POST /api/videos/<id>/episodes/<n>/playback`, which
 * is the only place the m3u8 exists (see [resolveVideoUrl]).
 *
 * The host resets connections when hit in quick succession, so the reader should not expect to page
 * through it as fast as the other sources.
 */
class Crdjai : VideoSource(
    knownDomains = listOf(
        "https://91crdjai.com",
    ),
) {

    override val name = "91成人短剧"
    override val lang = "zh"
    override val supportsLatest = true

    override fun isListingHtml(html: String): Boolean = CrdjaiParser.isListing(html)

    override val probePath: String get() = "/duanju/"

    override fun listingUrl(page: Int): String = paged(DEFAULT_SECTION, page)

    override fun categoryUrl(category: String?, page: Int): String =
        paged(category?.trim().orEmpty().ifEmpty { DEFAULT_SECTION }, page)

    override fun searchUrlFor(keyword: String, page: Int): String {
        val base = "$baseUrl/search/${keyword.encodeURL()}/"
        return if (page <= 1) base else "$base$page/"
    }

    override fun getFilterList(): FilterList = FilterList(CategoryFilter(LABELS, SLUGS))

    private fun paged(section: String, page: Int): String {
        val base = "$baseUrl/$section/"
        return if (page <= 1) base else "$base$page/"
    }

    // ============================== Listing ==============================

    override fun parseListing(document: Document, page: Int): List<ListingItem> =
        CrdjaiParser.parseListing(document, ::absolute).map {
            ListingItem(url = it.url, title = it.title, thumbnailUrl = it.thumbnailUrl)
        }

    override fun findNextPageUrl(document: Document, currentPage: Int): String? =
        CrdjaiParser.findNextPageUrl(document, ::absolute)

    // ============================== Details ==============================

    override fun parseDetails(document: Document, manga: SManga): DetailsResult {
        val details = CrdjaiParser.parseDetails(document, ::absolute)
        return DetailsResult(
            title = details.title.ifBlank { manga.title },
            description = details.description,
            genre = details.genre,
            thumbnailUrl = details.thumbnailUrl,
            dateUpload = 0L,
            chapterName = "视频",
            chapters = details.episodes.map { ChapterSpec(url = it.url, name = it.name) },
        )
    }

    // ============================== Playback ==============================

    override suspend fun resolveVideoUrl(document: Document, chapterUrl: String): String? {
        val target = CrdjaiParser.parseTarget(chapterUrl) ?: return null

        val request = okhttp3.Request.Builder()
            .url("$baseUrl/api/videos/${target.videoId}/episodes/${target.episode}/playback")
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

        private const val DEFAULT_SECTION = "duanju"

        private val SLUGS = arrayOf(
            "",
            "duanju",
            "manju",
            "zhenrenju",
            "shipin",
            "paihang",
        )

        private val LABELS = arrayOf(
            "全部",
            "短剧",
            "漫剧",
            "真人剧",
            "视频",
            "排行榜",
        )
    }
}
