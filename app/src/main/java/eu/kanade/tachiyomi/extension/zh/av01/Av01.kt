package eu.kanade.tachiyomi.extension.zh.av01

import eu.kanade.tachiyomi.extension.zh.common.CategoryFilter
import eu.kanade.tachiyomi.extension.zh.common.VideoSource
import eu.kanade.tachiyomi.extension.zh.common.VideoSourceSupport
import eu.kanade.tachiyomi.extension.zh.common.VideoUnavailableException
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Dns
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.jsoup.nodes.Document
import java.net.InetAddress
import kotlinx.serialization.json.Json

/**
 * AV01 (www.av01.media/tw) — a JSON-API video catalogue.
 *
 * Unlike the HTML sites in this bundle, AV01 serves an SPA backed by `/api/v1`:
 * - `GET /videos/types/latest` and `/videos/types/hottest` for browsing,
 * - `POST /videos/search` for search,
 * - `GET /videos/{id}` for details,
 * - `GET /videos/{id}/manifest/master.m3u8` for playback (sub-playlists and segments are
 *   absolute, so ExoPlayer needs no special handling).
 *
 * Cover images come from `files.iw01.xyz/covers/<id>/<size>.webp` and require a short-lived
 * `token_v2`/`expires`/`ip` trio from `files.iw01.xyz/edge/geo.js?json`. [GeoCoverInterceptor]
 * injects fresh credentials into every cover request, so stored cover URLs never expire.
 */
class Av01 : VideoSource(
    knownDomains = listOf("https://www.av01.media"),
) {

    override val name = "AV01"
    override val lang = "zh"
    override val supportsLatest = true

    private val geoCoverInterceptor = GeoCoverInterceptor()

    /**
     * Some networks resolve AV01's Cloudflare and R2 hosts to bogus IPs (e.g. Facebook ranges),
     * so both the API and the cover CDN fail before TLS. Pin the DNS-over-HTTPS A records for
     * this zone only; all other hosts keep using the system resolver.
     */
    override val client: OkHttpClient by lazy {
        network.client.newBuilder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val ips = PINNED_IPS[hostname.lowercase()] ?: return Dns.SYSTEM.lookup(hostname)
                    return ips.map { InetAddress.getByName(it) }
                }
            })
            .addInterceptor(geoCoverInterceptor)
            .build()
    }

    override fun headersBuilder(): Headers.Builder = Headers.Builder()
        .add("User-Agent", VideoSourceSupport.USER_AGENT)
        .add("Accept", "application/json, text/plain, */*")
        .add("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        .add("Referer", "$baseUrl/")

    override fun isListingHtml(html: String): Boolean = html.contains("\"videos\"")

    override val probePath: String get() = "/api/v1/videos/types/latest?page=1&limit=1"

    override fun listingUrl(page: Int): String = apiUrl("videos/types/latest?page=$page&limit=20")

    override fun getFilterList(): FilterList = FilterList(
        CategoryFilter(
            labels = arrayOf("全部", "最新", "热门"),
            slugs = arrayOf("", "latest", "hottest"),
        ),
    )

    // ============================== Listing ==============================

    override suspend fun getPopularManga(page: Int): MangasPage =
        apiListing("videos/types/hottest?page=$page&limit=20")

    override suspend fun getLatestUpdates(page: Int): MangasPage =
        apiListing("videos/types/latest?page=$page&limit=20")

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            val category = filters.filterIsInstance<CategoryFilter>().firstOrNull()?.slug
            val feed = if (category == "hottest") "hottest" else "latest"
            return apiListing("videos/types/$feed?page=$page&limit=20")
        }
        val body = """{"query":${Json.Default.encodeToString(keyword)},"pagination":{"page":$page,"limit":20}}"""
        val request = Request.Builder()
            .url(apiUrl("videos/search?lang=tw"))
            .headers(
                requestHeaders().newBuilder()
                    .set("Content-Type", "application/json")
                    .set("Origin", baseUrl)
                    .build(),
            )
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val payload = client.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw eu.kanade.tachiyomi.network.HttpException(response.code)
            response.body.string()
        }
        val parsed = Av01Parser.parseListing(payload, ::coverUrl)
        return MangasPage(parsed.items.toSManga(), parsed.hasNext)
    }

    private suspend fun apiListing(path: String): MangasPage {
        val payload = fetch(apiUrl(path)).use { it.body.string() }
        val parsed = Av01Parser.parseListing(payload, ::coverUrl)
        return MangasPage(parsed.items.toSManga(), parsed.hasNext)
    }

    private fun apiUrl(path: String): String = "$baseUrl/api/v1/$path"

    private fun coverUrl(id: Int): String = "https://files.iw01.xyz/covers/$id/800.webp"

    private fun List<Av01Parser.ListingItem>.toSManga(): List<SManga> = map { item ->
        SManga.create().apply {
            setUrlWithoutDomain(item.url)
            title = item.title
            thumbnail_url = item.thumbnailUrl
            initialized = true
        }
    }

    // ============================== Details / chapters ==============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = Av01Parser.videoIdFromPath(manga.url)
            ?: throw VideoUnavailableException("无效的 AV01 视频地址")
        val payload = fetch(apiUrl("videos/$id")).use { it.body.string() }
        val details = Av01Parser.parseDetails(payload, ::coverUrl)
        val entry = SManga.create().apply {
            url = manga.url
            title = details.title.ifBlank { manga.title }
            description = details.description
            genre = details.genre
            thumbnail_url = details.thumbnailUrl ?: manga.thumbnail_url
            status = SManga.COMPLETED
            update_strategy = UpdateStrategy.ONLY_FETCH_ONCE
        }
        val chapter = VideoSourceSupport.singleChapter(manga.url, "视频", details.dateUpload)
        return SMangaUpdate(manga = entry, chapters = listOf(chapter))
    }

    // ============================== Pages ==============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val id = Av01Parser.videoIdFromPath(getChapterUrl(chapter))
            ?: throw VideoUnavailableException("无效的 AV01 视频地址")
        val master = apiUrl("videos/$id/manifest/master.m3u8")
        // Verify the manifest is actually available before handing it to the player.
        fetch(master).close()
        return listOf(Page(0, imageUrl = master).apply { videoUrl = master })
    }

    // ============================== Unused HTML hooks ==============================

    override fun parseListing(document: Document, page: Int): List<ListingItem> = emptyList()

    override fun parseDetails(document: Document, manga: SManga): DetailsResult =
        DetailsResult(title = manga.title)

    /**
     * The cover CDN requires a short-lived edge token. Fetch it once every ~9 minutes (its TTL is
     * 600s) and append it to every `/covers/` request so cached cover URLs keep working.
     */
    private class GeoCoverInterceptor : Interceptor {
        @Volatile
        private var credentials: Credentials? = null

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val url = request.url
            if (url.host != GEO_HOST || !url.pathSegments.contains("covers")) {
                return chain.proceed(request)
            }
            val creds = credentials?.takeIf { System.currentTimeMillis() < it.expiresAt }
                ?: loadCredentials(chain)?.also { credentials = it }
                ?: return chain.proceed(request)
            val signed = url.newBuilder()
                .setQueryParameter("token_v2", creds.tokenV2)
                .setQueryParameter("expires", creds.expires)
                .setQueryParameter("ip", creds.ip)
                .build()
            return chain.proceed(request.newBuilder().url(signed).build())
        }

        private fun loadCredentials(chain: Interceptor.Chain): Credentials? = runCatching {
            val geoRequest = Request.Builder().url(GEO_URL).get().build()
            chain.proceed(geoRequest).use { response ->
                if (!response.isSuccessful) return null
                val obj = Av01Parser.json.parseToJsonElement(response.body.string()).jsonObject
                // JsonPrimitive.toString() quotes strings; contentOrNull gives the raw value.
                fun raw(key: String): String? = (obj[key] as? JsonPrimitive)?.contentOrNull
                val ttl = raw("ttl")?.toLongOrNull() ?: 540L
                Credentials(
                    tokenV2 = raw("token_v2").orEmpty(),
                    expires = raw("expires").orEmpty(),
                    ip = raw("ip").orEmpty(),
                    expiresAt = System.currentTimeMillis() + (ttl - 60L).coerceAtLeast(60L) * 1000L,
                )
            }
        }.getOrNull()

        private data class Credentials(
            val tokenV2: String,
            val expires: String,
            val ip: String,
            val expiresAt: Long,
        )

        companion object {
            private const val GEO_HOST = "files.iw01.xyz"
            private const val GEO_URL = "https://files.iw01.xyz/edge/geo.js?json"
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Real Cloudflare A records (DoH) for AV01's API, cover and streaming hosts. */
        private val PINNED_IPS = mapOf(
            "www.av01.media" to listOf("104.26.0.108", "172.67.74.133", "104.26.1.108"),
            "streaming.av01.media" to listOf("104.26.1.108", "172.67.74.133", "104.26.0.108"),
            "files.iw01.xyz" to listOf("104.26.14.102", "104.26.15.102", "172.67.75.50"),
            "static.iw01.xyz" to listOf("104.26.14.102", "104.26.15.102", "172.67.75.50"),
        )
    }
}
