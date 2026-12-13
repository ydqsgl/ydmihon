package eu.kanade.tachiyomi.extension.zh.ignitedrama

import eu.kanade.tachiyomi.extension.zh.common.CategoryFilter
import eu.kanade.tachiyomi.extension.zh.common.VideoSource
import eu.kanade.tachiyomi.extension.zh.common.VideoSourceSupport
import eu.kanade.tachiyomi.extension.zh.common.VideoUnavailableException
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.nodes.Document

/**
 * Ignite Drama (ignitedrama.com) — English/chinese short dramas with server-rendered cards.
 *
 * The catalogue is `/` (and `/browse`, `/reels`, `/originals`). A title page exposes the full series
 * UUID in its CloudFront cover URL; `/api/episodes?titleId=<uuid>` then supplies the episode list,
 * and `POST /api/playback` supplies a signed mp4 or HLS manifest. The stream is deliberately
 * resolved at play time because the signed URL expires within minutes.
 */
class Ignitedrama : VideoSource(
    knownDomains = listOf(
        "https://www.ignitedrama.com",
    ),
) {

    override val name = "Ignite Drama"
    override val lang = "zh"
    override val supportsLatest = true

    override fun isListingHtml(html: String): Boolean = IgnitedramaParser.isListing(html)

    override val probePath: String get() = "/browse"

    /** The home page carries far more cards than `/browse` (which renders twelve). */
    override fun listingUrl(page: Int): String = "$baseUrl/"

    override fun categoryUrl(category: String?, page: Int): String {
        val slug = category?.trim().orEmpty()
        return if (slug.isEmpty()) "$baseUrl/" else "$baseUrl/$slug"
    }

    override fun getFilterList(): FilterList = FilterList(CategoryFilter(LABELS, SLUGS))

    // ============================== Listing ==============================

    override fun parseListing(document: Document, page: Int): List<ListingItem> =
        IgnitedramaParser.parseListing(document, ::absolute).map {
            ListingItem(url = it.url, title = it.title, thumbnailUrl = it.thumbnailUrl)
        }

    // `/browse` paginates client-side and ignores `?page=`, so there is no next URL to follow.
    override fun findNextPageUrl(document: Document, currentPage: Int): String? = null

    // ============================== Details ==============================

    override fun parseDetails(document: Document, manga: SManga): DetailsResult {
        val details = IgnitedramaParser.parseDetails(document)
        return DetailsResult(
            title = details.title.ifBlank { manga.title },
            description = details.description,
            genre = details.genre,
            thumbnailUrl = details.thumbnailUrl,
            dateUpload = 0L,
            chapterName = "视频",
        )
    }

    /**
     * Episodes are only available from the JSON endpoint, so the chapter list is built here instead
     * of in [parseDetails], which is synchronous.
     */
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = fetchDocument(getMangaUrl(manga))
        val details = IgnitedramaParser.parseDetails(document)
        val titleId = details.titleId
        val episodes = if (titleId.isNullOrEmpty()) emptyList() else fetchEpisodes(titleId)

        val entry = SManga.create().apply {
            url = manga.url
            title = details.title.ifBlank { manga.title }
            description = details.description
            genre = details.genre
            thumbnail_url = details.thumbnailUrl ?: manga.thumbnail_url
            status = SManga.ONGOING
            update_strategy = eu.kanade.tachiyomi.source.model.UpdateStrategy.ONLY_FETCH_ONCE
        }

        val specs = episodes.map { ChapterSpec(url = "/watch/${it.id}", name = it.name) }
            .ifEmpty { listOf(ChapterSpec(manga.url, "视频")) }

        return SMangaUpdate(
            manga = entry,
            chapters = specs.mapIndexed { index, spec ->
                VideoSourceSupport.singleChapter(spec.url, spec.name).apply {
                    chapter_number = (index + 1).toFloat()
                }
            },
        )
    }

    private suspend fun fetchEpisodes(titleId: String): List<IgnitedramaParser.Episode> {
        val request = okhttp3.Request.Builder()
            .url("$baseUrl/api/episodes?titleId=$titleId&lang=zh&compact=1")
            .headers(
                requestHeaders().newBuilder()
                    .set("Accept", "application/json")
                    .set("Referer", "$baseUrl/")
                    .build(),
            )
            .build()

        val text = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            response.body.string()
        }
        return IgnitedramaParser.parseEpisodes(text)
    }

    // ============================== Playback ==============================

    override suspend fun resolveVideoUrl(document: Document, chapterUrl: String): String? {
        val episodeId = EPISODE_ID.find(chapterUrl)?.groupValues?.get(1) ?: return null

        val request = okhttp3.Request.Builder()
            .url("$baseUrl/api/playback")
            .post(playbackBody(episodeId).toRequestBody(JSON_MEDIA_TYPE))
            .headers(
                requestHeaders().newBuilder()
                    .set("Content-Type", "application/json")
                    .set("Accept", "application/json")
                    .set("Origin", baseUrl)
                    .set("Referer", "$baseUrl/watch/$episodeId")
                    .build(),
            )
            .build()

        val text = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body.string()
        }

        return when (val result = IgnitedramaParser.parsePlayback(text)) {
            is IgnitedramaParser.Playback.Success -> result.url
            is IgnitedramaParser.Playback.Unavailable -> throw VideoUnavailableException(result.message)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private fun playbackBody(episodeId: String): String =
            """{"watchAccountingVersion":1,"episodeId":"$episodeId","preview":false,"compactSubtitles":true}"""

        private val EPISODE_ID = Regex("""/watch/([0-9a-f-]{36})""")

        private val SLUGS = arrayOf(
            "",
            "browse",
            "reels",
            "originals",
        )

        private val LABELS = arrayOf(
            "全部",
            "Browse",
            "Reels",
            "Originals",
        )
    }
}
