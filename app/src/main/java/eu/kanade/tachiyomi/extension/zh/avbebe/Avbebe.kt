package eu.kanade.tachiyomi.extension.zh.avbebe

import eu.kanade.tachiyomi.extension.zh.common.CategoryFilter
import eu.kanade.tachiyomi.extension.zh.common.VideoSource
import eu.kanade.tachiyomi.extension.zh.common.VideoUnavailableException
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * Avbebe (avbebe.com) — H-anime, 3D animation and AI-generated adult video.
 *
 * A WordPress site on the JNews theme: `/archives/<id>` posts, `/archives/category/<slug>` sections
 * and `/page/N/` pagination. Each post is a single clip, so a details page yields one chapter.
 */
class Avbebe : VideoSource(
    knownDomains = listOf(
        "https://avbebe.com",
    ),
) {

    override val name = "Avbebe"
    override val lang = "zh"
    override val supportsLatest = true

    override fun isListingHtml(html: String): Boolean = AvbebeParser.isListing(html)

    override val probePath: String get() = "/"

    override fun listingUrl(page: Int): String =
        if (page <= 1) "$baseUrl/" else "$baseUrl/page/$page/"

    override fun categoryUrl(category: String?, page: Int): String {
        val slug = category?.trim().orEmpty()
        if (slug.isEmpty()) return listingUrl(page)
        val base = "$baseUrl/archives/category/$slug/"
        return if (page <= 1) base else "$baseUrl/archives/category/$slug/page/$page/"
    }

    /** WordPress search: the term rides in `?s=` on the home URL, pages as `/page/N/?s=`. */
    override fun searchUrlFor(keyword: String, page: Int): String {
        val query = "?s=${keyword.encodeURL()}"
        return if (page <= 1) "$baseUrl/$query" else "$baseUrl/page/$page/$query"
    }

    override fun getFilterList(): FilterList = FilterList(CategoryFilter(LABELS, SLUGS))

    // ============================== Listing ==============================

    override fun parseListing(document: Document, page: Int): List<ListingItem> =
        AvbebeParser.parseListing(document, ::absolute).map {
            ListingItem(url = it.url, title = it.title, thumbnailUrl = it.thumbnailUrl)
        }

    override fun findNextPageUrl(document: Document, currentPage: Int): String? =
        AvbebeParser.findNextPageUrl(document, ::absolute)

    // ============================== Details ==============================

    override fun parseDetails(document: Document, manga: SManga): DetailsResult {
        val details = AvbebeParser.parseDetails(document)
        // Some articles embed several players; each one is its own episode instead of being
        // collapsed into a single "视频" chapter.
        val streams = AvbebeParser.streamUrls(document)
        return DetailsResult(
            title = details.title.ifBlank { manga.title },
            description = details.description,
            genre = details.genre,
            thumbnailUrl = details.thumbnailUrl,
            dateUpload = 0L,
            chapterName = "视频",
            chapters = when {
                streams.size > 1 -> streams.mapIndexed { index, _ ->
                    ChapterSpec(url = "${manga.url}#v${index + 1}", name = "第${index + 1}集")
                }
                // Posts with no Flowplayer data often embed two mirrors (e.g. 繁/简) as separate
                // iframes. They are different streams of the same clip, so label them as lines.
                AvbebeParser.iframeUrls(document).size > 1 ->
                    AvbebeParser.iframeUrls(document).mapIndexed { index, _ ->
                        ChapterSpec(url = "${manga.url}#i${index + 1}", name = "线路${index + 1}")
                    }
                else -> emptyList()
            },
        )
    }

    /**
     * AI-drama episodes are not in the article HTML: the first episode's iframe page carries a
     * `data-series` blob with every episode id. Fetch it during the update so the reader gets the
     * full episode list instead of a single "视频" chapter.
     */
    override suspend fun extraChapters(
        document: Document,
        manga: SManga,
        details: DetailsResult,
    ): List<ChapterSpec> {
        if (AvbebeParser.streamUrls(document).isNotEmpty()) return emptyList()
        val iframe = AvbebeParser.iframeUrl(document) ?: return emptyList()
        val html = runCatching {
            client.newCall(GET(iframe, requestHeaders())).await().use { it.body.string() }
        }.getOrNull() ?: return emptyList()
        val series = AvbebeParser.parseSeries(html) ?: return emptyList()
        if (series.episodes.size < 2) return emptyList()
        return series.episodes.map { episode ->
            ChapterSpec(url = "${manga.url}#e${episode.id}", name = "第${episode.number}集")
        }
    }

    // ============================== Playback ==============================

    override suspend fun resolveVideoUrl(document: Document, chapterUrl: String): String? {
        // Multi-player posts carry the episode index in the chapter fragment (#v2, #v3, ...).
        val episode = CHAPTER_INDEX.find(chapterUrl)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val streams = AvbebeParser.streamUrls(document)
        if (streams.size > 1) return streams.getOrNull(episode - 1) ?: streams.first()

        val iframes = AvbebeParser.iframeUrls(document)
        val iframeIndex = IFRAME_INDEX.find(chapterUrl)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val iframe = iframes.getOrNull(iframeIndex - 1) ?: iframes.firstOrNull()

        // AI-drama posts embed a signed player iframe (play.52cute.com/e/<code>) instead of the
        // Flowplayer data-item. The iframe page carries a signed, time-limited m3u8 in a <source>
        // tag, so follow it here; the streamUrlFor shortcut below yields a 404 for these posts.
        if (!iframe.isNullOrBlank()) {
            val html = runCatching {
                client.newCall(GET(iframe, requestHeaders())).await().use { it.body.string() }
            }.getOrNull()
            if (!html.isNullOrBlank()) {
                // Series chapters carry the episode id in #e<id>. Ask the player's own switch
                // endpoint for that episode, exactly like its "next episode" button does.
                val episodeId = EPISODE_ID.find(chapterUrl)?.groupValues?.get(1)
                if (!episodeId.isNullOrBlank()) {
                    val series = AvbebeParser.parseSeries(html)
                    if (series != null && series.episodes.any { it.id == episodeId }) {
                        val request = Request.Builder()
                            .url(series.switchUrl)
                            .post(AvbebeParser.switchBody(series.credential, episodeId).toRequestBody(JSON_TYPE))
                            .headers(
                                requestHeaders().newBuilder()
                                    .set("Content-Type", "application/json")
                                    .set("Accept", "application/json, text/plain, */*")
                                    .set("Origin", "https://play.52cute.com")
                                    .set("Referer", iframe)
                                    .build(),
                            )
                            .build()
                        val playlist = runCatching {
                            client.newCall(request).await().use { response ->
                                response.takeIf { it.isSuccessful }
                                    ?.let { AvbebeParser.playlistFromSwitch(it.body.string()) }
                            }
                        }.getOrNull()
                        if (!playlist.isNullOrBlank()) return playlist
                    }
                }
                AvbebeParser.streamFromIframe(html)?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }

        // Ordinary posts: the stream id equals the post id in the URL.
        return AvbebeParser.streamUrlFor(chapterUrl)
            ?: AvbebeParser.parseStream(document)
            ?: throw VideoUnavailableException("播放地址解析失败")
    }

    private fun String.encodeURL(): String =
        URLEncoder.encode(this, "UTF-8").replace("+", "%20")

    companion object {
        private val CHAPTER_INDEX = Regex("""#v(\d+)$""")
        private val IFRAME_INDEX = Regex("""#i(\d+)$""")
        private val EPISODE_ID = Regex("""#e([\w-]+)$""")
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Category paths are percent-encoded on the site, so they are stored in that form. */
        private val SLUGS = arrayOf(
            "",
            "new",
            "h%e5%8b%95%e7%95%ab%e5%bd%b1%e7%89%87",
            "3d%e5%8b%95%e7%95%ab",
            "%e6%b3%a1%e9%ba%b5%e7%95%aa",
            "%e9%ab%98%e6%b8%85%e4%b8%ad%e5%ad%97",
            "%e9%a6%ac%e8%b3%bd%e5%85%8b%e7%a0%b4%e8%a7%a3",
            "%e9%ab%98%e6%b8%85%e7%b4%a0%e4%ba%ba",
            "%e8%8f%af%e8%aa%9eav",
        )

        private val LABELS = arrayOf(
            "全部",
            "最新",
            "H動畫影片",
            "3D動畫",
            "泡麵番",
            "高清中字",
            "馬賽克破解",
            "高清素人",
            "華語AV",
        )
    }
}
