package eu.kanade.tachiyomi.extension.zh.cg57

import eu.kanade.tachiyomi.extension.zh.common.CategoryFilter
import eu.kanade.tachiyomi.extension.zh.common.VideoSource
import eu.kanade.tachiyomi.extension.zh.common.VideoUnavailableException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.net.InetAddress
import java.net.URLEncoder

/**
 * 57吃瓜 (57cg9.com) — the 吃瓜/短剧 feed behind the same backend as 51吃瓜 and 每日大赛.
 *
 * Hosts rotate and the "official" entrance is a redirect, so several known mirrors are probed. The
 * catalogue is `/events/<id>/`; a single event often carries two or three clips, which become one
 * chapter each (see [resolveVideoUrl]).
 */
class Cg57 : VideoSource(
    knownDomains = listOf(
        "https://57cg9.com",
        "https://57chigua.com",
        "https://cyuz.101chigua.cc",
    ),
) {

    override val name = "57吃瓜"
    override val lang = "zh"
    override val supportsLatest = true

    /**
     * Some networks resolve these Cloudflare-fronted mirrors to dead IPs (or nothing at all), so
     * pin the A records returned by DNS-over-HTTPS for the known hosts. OkHttp tries them in order,
     * which also gives a second chance when one Cloudflare edge returns 502.
     */
    private val pinnedClient: OkHttpClient by lazy {
        network.client.newBuilder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val ips = MIRROR_IPS[hostname.lowercase()] ?: return Dns.SYSTEM.lookup(hostname)
                    return ips.map { InetAddress.getByName(it) }
                }
            })
            .build()
    }

    override val client: OkHttpClient get() = pinnedClient

    override fun isListingHtml(html: String): Boolean = Cg57Parser.isListing(html)

    override val probePath: String get() = "/"

    override fun listingUrl(page: Int): String =
        if (page <= 1) "$baseUrl/" else "$baseUrl/page/$page/"

    /** Section pages paginate as `/<slug>/N/` — unlike the home feed's `/page/N/`. */
    override fun categoryUrl(category: String?, page: Int): String {
        val slug = category?.trim().orEmpty()
        if (slug.isEmpty()) return listingUrl(page)
        return if (page <= 1) "$baseUrl/$slug/" else "$baseUrl/$slug/$page/"
    }

    override fun searchUrlFor(keyword: String, page: Int): String {
        // The search form posts to `/search/` with a `q` parameter; the old path-style URL
        // (`/search/<query>`) still renders the page but with an empty result list.
        val query = "?q=${keyword.encodeURL()}"
        return if (page <= 1) "$baseUrl/search/$query" else "$baseUrl/search/?$query&page=$page"
    }

    override fun getFilterList(): FilterList = FilterList(CategoryFilter(LABELS, SLUGS))

    // ============================== Listing ==============================

    override fun parseListing(document: Document, page: Int): List<ListingItem> =
        Cg57Parser.parseListing(document, ::absolute).map {
            ListingItem(url = it.url, title = it.title, thumbnailUrl = it.thumbnailUrl)
        }

    override fun findNextPageUrl(document: Document, currentPage: Int): String? =
        Cg57Parser.findNextPageUrl(document, ::absolute)

    // ============================== Details ==============================

    override fun parseDetails(document: Document, manga: SManga): DetailsResult {
        val details = Cg57Parser.parseDetails(document)
        val entryPath = manga.url.trim()
        val clips = details.clips

        return DetailsResult(
            title = details.title.ifBlank { manga.title },
            description = details.description,
            genre = details.genre,
            thumbnailUrl = details.thumbnailUrl ?: clips.firstOrNull()?.posterUrl,
            dateUpload = details.dateUpload,
            chapterName = "视频",
            chapters = clips.mapIndexed { index, _ ->
                // One page can hold several clips, so the index rides along in the fragment: it
                // never reaches the server (the request is still the event page) but it tells
                // resolveVideoUrl which <video> this chapter means.
                ChapterSpec(
                    url = "$entryPath#v${index + 1}",
                    name = if (clips.size == 1) "视频" else "第${index + 1}集",
                )
            },
        )
    }

    // ============================== Playback ==============================

    override suspend fun resolveVideoUrl(document: Document, chapterUrl: String): String? {
        val clips = Cg57Parser.parseClips(document)
        if (clips.isEmpty()) throw VideoUnavailableException("该页面没有可播放的视频")

        val index = CHAPTER_INDEX.find(chapterUrl)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val clip = clips.getOrNull(index - 1) ?: clips.first()

        return clip.hlsUrl ?: clip.fallbackUrl ?: throw VideoUnavailableException("播放地址解析失败")
    }

    private fun String.encodeURL(): String =
        URLEncoder.encode(this, "UTF-8").replace("+", "%20")

    companion object {
        private val CHAPTER_INDEX = Regex("""#v(\d+)$""")

        private val SLUGS = arrayOf(
            "",
            "hot",
            "aichengduanju",
            "jrcg",
            "mrds",
            "wanghong",
            "video",
            "cheating",
            "live",
            "society",
            "star",
        )

        private val LABELS = arrayOf(
            "全部",
            "热门",
            "成人AI短剧",
            "今日吃瓜",
            "每日大赛",
            "网红黑料",
            "网黄合集",
            "出轨劈腿",
            "直播擦边",
            "社会事件",
            "明星八卦",
        )

        /** Real Cloudflare A records from DoH; order puts the observed-healthy edge first. */
        private val MIRROR_IPS = mapOf(
            "57cg9.com" to listOf("172.67.131.36", "104.21.3.197"),
            "57chigua.com" to listOf("104.21.9.4", "172.67.130.202"),
            "cyuz.101chigua.cc" to listOf("104.21.12.64", "172.67.131.242"),
        )
    }
}
