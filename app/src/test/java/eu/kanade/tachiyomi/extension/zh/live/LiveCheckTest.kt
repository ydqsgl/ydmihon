package eu.kanade.tachiyomi.extension.zh.live

import eu.kanade.tachiyomi.extension.zh.common.PlaybackApi
import eu.kanade.tachiyomi.extension.zh.avbebe.AvbebeParser
import eu.kanade.tachiyomi.extension.zh.cg57.Cg57Parser
import eu.kanade.tachiyomi.extension.zh.chengguo.ChengguoParser
import eu.kanade.tachiyomi.extension.zh.chigua.ChiguaParser
import eu.kanade.tachiyomi.extension.zh.crdjai.CrdjaiParser
import eu.kanade.tachiyomi.extension.zh.dongman91.Dongman91Parser
import eu.kanade.tachiyomi.extension.zh.duanju.DuanjuParser
import eu.kanade.tachiyomi.extension.zh.huangdou.HuangdouParser
import eu.kanade.tachiyomi.extension.zh.ignitedrama.IgnitedramaParser
import eu.kanade.tachiyomi.extension.zh.mrds.MrdsParser
import eu.kanade.tachiyomi.extension.zh.porn91.Porn91Parser
import eu.kanade.tachiyomi.extension.zh.porna91.Porna91Parser
import eu.kanade.tachiyomi.extension.zh.pornhub.PornhubParser
import eu.kanade.tachiyomi.extension.zh.sexkbj.SexkbjParser
import eu.kanade.tachiyomi.extension.zh.siwa.SiwaParser
import eu.kanade.tachiyomi.extension.zh.yeshe.YesheParser
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Live end-to-end check driven by HTML captured from the phone's network (files under
 * `resources/live/`, named `<source>_<kind>.html`). Every phase only parses what exists, so the
 * phases can be run one at a time as the fetch rounds produce new files. Reports are written to
 * `app/build/live/` as JSON; the test itself never fails so the report is always produced.
 */
class LiveCheckTest {

    private fun liveDir(): File? = sequenceOf(
        File("src/test/resources/live"),
        File("app/src/test/resources/live"),
    ).firstOrNull { it.isDirectory }

    private fun outDir(): File = sequenceOf(
        File("build/live"),
        File("app/build/live"),
    ).map { File(it, "reports").also { f -> f.mkdirs() } }.first()

    private fun doc(file: File) = Jsoup.parse(file.bufferedReader().readText())
    private fun text(file: File) = file.bufferedReader().readText()

    private fun jsonEscape(s: String) =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "")

    // ============================== Listing / Search (phase A) ==============================

    private data class Items(val count: Int, val firstUrl: String, val firstTitle: String, val cover: String?)

    private fun listingOf(src: String, file: File): Items {
        val base = when (src) {
            "mrds" -> "https://mrds66.com"
            "pornhub" -> "https://www.pornhub.com"
            "porn91" -> "https://www.91porn.com"
            "porna91" -> "https://91porna.com"
            "siwa" -> "https://siwa.cam"
            "sexkbj" -> "https://sexkbj.com"
            "cg57" -> "https://57cg9.com"
            "chengguo" -> "https://chengguodj.com"
            "avbebe" -> "https://avbebe.com"
            "crdjai" -> "https://91crdjai.com"
            "dongman91" -> "https://91dongman.net"
            "duanju" -> "https://duanju.one"
            "huangdou" -> "https://aihuangdou.com"
            "yeshe" -> "https://yesheai.com"
            "ignitedrama" -> "https://www.ignitedrama.com"
            else -> ""
        }
        val absolute = { href: String -> if (href.startsWith("http")) href else base + href }
        val d = doc(file)

        return when (src) {
            "kanliao" -> {
                val items = d.select("article").mapNotNull { article ->
                    val link = article.selectFirst("a[href*=/archives/]") ?: return@mapNotNull null
                    val title = article.selectFirst(".post-card-title")?.text()?.trim().orEmpty()
                    if (title.isEmpty()) return@mapNotNull null
                    Triple(link.attr("href"), title, article.selectFirst("img")?.attr("src"))
                }
                Items(items.size, items.firstOrNull()?.first.orEmpty(), items.firstOrNull()?.second.orEmpty(), items.firstOrNull()?.third)
            }
            "chigua" -> ChiguaParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "mrds" -> MrdsParser.parseListing(doc(file).also { }, absolute).let {
                // Mrds may wrap the page in JS document.write; decode first.
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "pornhub" -> PornhubParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "porn91" -> Porn91Parser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "porna91" -> Porna91Parser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "siwa" -> SiwaParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "sexkbj" -> SexkbjParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "cg57" -> Cg57Parser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "chengguo" -> ChengguoParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "avbebe" -> AvbebeParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "crdjai" -> CrdjaiParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "dongman91" -> Dongman91Parser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "duanju" -> DuanjuParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "huangdou" -> HuangdouParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "yeshe" -> YesheParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            "ignitedrama" -> IgnitedramaParser.parseListing(d, absolute).let {
                Items(it.size, it.firstOrNull()?.url.orEmpty(), it.firstOrNull()?.title.orEmpty(), it.firstOrNull()?.thumbnailUrl)
            }
            else -> Items(0, "", "", null)
        }
    }

    private val SOURCES = listOf(
        "kanliao", "chigua", "mrds", "pornhub", "porn91", "porna91", "siwa", "sexkbj",
        "cg57", "chengguo", "avbebe", "crdjai", "dongman91", "duanju", "huangdou", "yeshe",
        "ignitedrama",
    )

    @Test
    fun `phase A - listings and search`() {
        val dir = liveDir() ?: run { println("no live dir; skipped"); return }
        val rows = mutableListOf<String>()
        val fetch = mutableListOf<String>()
        for (src in SOURCES) {
            val home = File(dir, "${src}_home.html")
            val search = File(dir, "${src}_search.html")
            val homeItems = if (home.exists() && home.length() > 100) runCatching { listingOf(src, home) }.getOrElse {
                Items(-1, "", "PARSE ERROR: ${it.message}", null)
            } else null
            val searchItems = if (search.exists() && search.length() > 100) runCatching { listingOf(src, search) }.getOrElse {
                Items(-1, "", "PARSE ERROR: ${it.message}", null)
            } else null

            fun fmt(items: Items?) = when {
                items == null -> "no-file"
                items.count < 0 -> items.firstTitle
                items.count == 0 -> "EMPTY"
                else -> "${items.count} items"
            }
            rows.add(
                """{"src":"$src","home":${homeItems?.count ?: -2},"search":${searchItems?.count ?: -2},""" +
                    """"first":"${jsonEscape(homeItems?.firstUrl.orEmpty())}","note":"${jsonEscape(searchItems?.firstTitle.orEmpty())}"}""",
            )
            if (homeItems != null && homeItems.count > 0) {
                fetch.add(jsonEscape(homeItems.firstUrl))
            }
            println(
                "%-12s home=%-10s search=%-10s first=%s".format(
                    src,
                    fmt(homeItems),
                    fmt(searchItems),
                    homeItems?.firstUrl?.take(60).orEmpty(),
                ),
            )
        }
        outDir().resolve("phaseA.json").writeText("[\n" + rows.joinToString(",\n") + "\n]\n")
        outDir().resolve("detail_urls.txt").writeText(fetch.joinToString("\n"))
        println("PHASE_A_REPORT -> ${outDir().resolve("phaseA.json")}")
    }

    // ============================== Details / episodes (phase B) ==============================

    @Test
    fun `phase B - details, episodes and next fetches`() {
        val dir = liveDir() ?: run { println("no live dir; skipped"); return }
        val rows = mutableListOf<String>()
        val next = mutableListOf<String>()
        for (src in SOURCES) {
            val file = File(dir, "${src}_detail.html")
            if (!file.exists() || file.length() < 100) continue
            val d = doc(file)
            val base = when (src) {
                "mrds" -> "https://mrds66.com"
                "pornhub" -> "https://www.pornhub.com"
                "porn91" -> "https://www.91porn.com"
                "porna91" -> "https://91porna.com"
                "siwa" -> "https://siwa.cam"
                "sexkbj" -> "https://sexkbj.com"
                "cg57" -> "https://57cg9.com"
                "chengguo" -> "https://chengguodj.com"
                "avbebe" -> "https://avbebe.com"
                "crdjai" -> "https://91crdjai.com"
                "dongman91" -> "https://91dongman.net"
                "duanju" -> "https://duanju.one"
                "huangdou" -> "https://aihuangdou.com"
                "yeshe" -> "https://yesheai.com"
                "ignitedrama" -> "https://www.ignitedrama.com"
                else -> ""
            }
            val absolute = { href: String -> if (href.startsWith("http")) href else base + href }

            var title = ""
            var episodes = -1
            var firstEpisode = ""
            var cover: String? = null
            var note = ""
            var playback: String? = null

            runCatching {
                when (src) {
                    "cg57" -> {
                        val details = Cg57Parser.parseDetails(d)
                        val clips = Cg57Parser.parseClips(d)
                        title = details.title
                        episodes = clips.size
                        playback = clips.firstOrNull()?.hlsUrl ?: clips.firstOrNull()?.fallbackUrl
                        note = "clips=${clips.size}"
                    }
                    "chengguo" -> {
                        val details = ChengguoParser.parseDetails(d, absolute)
                        title = details.title
                        episodes = details.episodes.size
                        cover = details.thumbnailUrl
                        firstEpisode = details.episodes.firstOrNull()?.url.orEmpty()
                    }
                    "avbebe" -> {
                        val details = AvbebeParser.parseDetails(d)
                        title = details.title
                        val streams = AvbebeParser.streamUrls(d)
                        episodes = if (streams.size > 1) streams.size else 1
                        playback = streams.firstOrNull() ?: AvbebeParser.iframeUrl(d)
                        note = if (streams.isEmpty() && playback != null) "iframe" else if (streams.size > 1) "multi" else ""
                    }
                    "crdjai" -> {
                        val details = CrdjaiParser.parseDetails(d, absolute)
                        title = details.title
                        episodes = details.episodes.size
                        firstEpisode = details.episodes.firstOrNull()?.url.orEmpty()
                        val target = CrdjaiParser.parseTarget(firstEpisode)
                        playback = target?.let { "$base/api/videos/${it.videoId}/episodes/${it.episode}/playback" }
                    }
                    "dongman91" -> {
                        val details = Dongman91Parser.parseDetails(d)
                        title = details.title
                        episodes = if (details.episodeId != null) 1 else 0
                        playback = details.episodeId?.let { "$base/api/dm/anime/episodes/$it/playback" }
                    }
                    "duanju" -> {
                        val details = DuanjuParser.parseDetails(d, absolute)
                        title = details.title
                        episodes = details.episodes.size
                        firstEpisode = details.episodes.firstOrNull()?.url.orEmpty()
                        playback = DuanjuParser.parseStream(d, absolute)
                    }
                    "huangdou" -> {
                        val details = HuangdouParser.parseDetails(d, absolute)
                        title = details.title
                        episodes = details.episodes.size
                        firstEpisode = details.episodes.firstOrNull()?.url.orEmpty()
                        val target = HuangdouParser.parseTarget(firstEpisode)
                        playback = target?.let { "$base/api/videos/${it.videoId}/episodes/${it.episode}/playback" }
                    }
                    "yeshe" -> {
                        val details = YesheParser.parseDetails(d, absolute)
                        title = details.title
                        episodes = details.episodes.size
                        firstEpisode = details.episodes.firstOrNull()?.url.orEmpty()
                    }
                    "ignitedrama" -> {
                        val details = IgnitedramaParser.parseDetails(d)
                        title = details.title
                        playback = details.titleId?.let { "$base/api/episodes?titleId=$it&lang=zh&compact=1" }
                        note = "episodes-from-api"
                    }
                    "porn91" -> {
                        val details = Porn91Parser.parseDetails(d)
                        title = details.title
                        playback = Porn91Parser.parseVideoUrl(text(file))
                        note = if (playback == null) "no-video-url" else ""
                    }
                    "porna91" -> {
                        val details = Porna91Parser.parseDetails(d)
                        title = details.title
                        val id = Porna91Parser.parseVideoId(d, firstEpisode)
                        playback = id?.let { "$base/api/videos/$id/playback" }
                    }
                    "pornhub" -> {
                        val details = PornhubParser.parseDetails(d, absolute)
                        title = details.title
                        playback = details.m3u8Url
                    }
                    "siwa" -> {
                        val details = SiwaParser.parseDetails(d)
                        title = details.title
                        val player = SiwaParser.parsePlayer(d)
                        playback = player?.url
                        note = player?.kind.orEmpty()
                    }
                    "sexkbj" -> {
                        val details = SexkbjParser.parseDetails(d)
                        title = details.title
                        playback = SexkbjParser.parseEmbedUrl(d, absolute)
                        note = if (playback == null) "no-embed" else "embed"
                    }
                    "kanliao", "chigua", "mrds" -> {
                        // Gallery sources: count content images on the detail page.
                        val images = d.select("article img[src], article img[data-src], .entry-content img, .content img")
                        title = d.selectFirst("h1")?.text()?.trim().orEmpty()
                        episodes = images.size
                        note = "gallery-images"
                    }
                }
            }.onFailure { note = "PARSE ERROR: ${it.message}" }

            rows.add(
                """{"src":"$src","title":"${jsonEscape(title)}","episodes":$episodes,""" +
                    """"cover":"${jsonEscape(cover.orEmpty())}","playback":"${jsonEscape(playback.orEmpty())}",""" +
                    """"firstEpisode":"${jsonEscape(firstEpisode)}","note":"${jsonEscape(note)}"}""",
            )
            if (firstEpisode.isNotEmpty() && !firstEpisode.startsWith("http")) firstEpisode.let { next.add(base + it) }
            if (firstEpisode.startsWith("http")) next.add(firstEpisode)
            println(
                "%-12s title=%-20.20s eps=%-4d playback=%-70.70s %s".format(
                    src, title, episodes, playback?.take(70).orEmpty(), note,
                ),
            )
        }
        outDir().resolve("phaseB.json").writeText("[\n" + rows.joinToString(",\n") + "\n]\n")
        outDir().resolve("next_fetches.txt").writeText(next.joinToString("\n"))
        println("PHASE_B_REPORT -> ${outDir().resolve("phaseB.json")}")
    }

    // ============================== Playback resolution (phase C) ==============================

    @Test
    fun `phase C - resolve final playback urls`() {
        val dir = liveDir() ?: run { println("no live dir; skipped"); return }
        val rows = mutableListOf<String>()
        val post = mutableListOf<String>()

        fun row(src: String, url: String?, note: String) {
            rows.add("""{"src":"$src","url":"${jsonEscape(url.orEmpty())}","note":"${jsonEscape(note)}"}""")
            println("%-12s playback=%-90.90s %s".format(src, url?.take(90).orEmpty(), note))
        }

        // Play-page sources
        File(dir, "chengguo_play.html").takeIf { it.exists() && it.length() > 1000 }?.let {
            row("chengguo", runCatching { ChengguoParser.parseStream(doc(it)) }.getOrElse { "ERROR: ${it.message}" }, "play-page")
        }
        File(dir, "yeshe_play.html").takeIf { it.exists() && it.length() > 1000 }?.let {
            row("yeshe", runCatching { YesheParser.parseStream(doc(it)) }.getOrElse { "ERROR: ${it.message}" }, "play-page")
        }

        // Embed-page sources
        File(dir, "sexkbj_embed.html").takeIf { it.exists() && it.length() > 1000 }?.let {
            row("sexkbj", runCatching { SexkbjParser.parseStream(text(it)) }.getOrElse { "ERROR: ${it.message}" }, "embed-page")
        }
        File(dir, "siwa_embed.html").takeIf { it.exists() && it.length() > 1000 }?.let {
            val links = runCatching { SiwaParser.parseEmbedLinks(text(it)) }.getOrNull()
            if (links != null) {
                row("siwa", links, "embed-links")
            } else {
                val api = File(dir, "siwa_api.txt")
                if (api.exists()) {
                    val decrypted = runCatching { SiwaParser.decryptPlayback(text(api)) }.getOrElse { "ERROR: ${it.message}" }
                    when (decrypted) {
                        is SiwaParser.Stream.Success -> row("siwa", decrypted.url, "api")
                        is SiwaParser.Stream.Failure -> row("siwa", null, "api-fail: ${decrypted.message}")
                        else -> row("siwa", null, "api-unknown")
                    }
                } else {
                    row("siwa", null, "no-api-file")
                }
            }
        }

        // Detail-page sources
        File(dir, "porn91_detail.html").takeIf { it.exists() && it.length() > 10000 }?.let {
            row("porn91", runCatching { Porn91Parser.parseVideoUrl(text(it)) }.getOrElse { "ERROR: ${it.message}" }, "detail-page")
        }

        // API-response sources
        fun apiJson(src: String, parse: (String) -> Pair<String?, String>) {
            val f = File(dir, "${src}_api.json")
            if (!f.exists() || f.length() < 10) {
                row(src, null, "no-api-file")
                return
            }
            val (url, note) = runCatching { parse(text(f)) }.getOrElse { null to "ERROR: ${it.message}" }
            row(src, url, note)
        }
        apiJson("porna91") { body ->
            when (val p = Porna91Parser.parsePlayback(body)) {
                is Porna91Parser.Playback.Success -> p.url to "api"
                is Porna91Parser.Playback.Unavailable -> null to "unavailable: ${p.message}"
            }
        }
        apiJson("crdjai") { body ->
            when (val p = PlaybackApi.parse(body)) {
                is PlaybackApi.Result.Success -> p.url to "api"
                is PlaybackApi.Result.Unavailable -> null to "unavailable: ${p.message}"
            }
        }
        apiJson("dongman91") { body ->
            when (val p = PlaybackApi.parse(body)) {
                is PlaybackApi.Result.Success -> p.url to "api"
                is PlaybackApi.Result.Unavailable -> null to "unavailable: ${p.message}"
            }
        }
        apiJson("huangdou") { body ->
            when (val p = PlaybackApi.parse(body)) {
                is PlaybackApi.Result.Success -> p.url to "api"
                is PlaybackApi.Result.Unavailable -> null to "unavailable: ${p.message}"
            }
        }

        // Ignitedrama: episodes endpoint first, playback POST emitted for the next round.
        File(dir, "ignitedrama_eps.json").takeIf { it.exists() && it.length() > 100 }?.let { f ->
            val eps = runCatching { IgnitedramaParser.parseEpisodes(text(f)) }.getOrElse { emptyList() }
            if (eps.isNotEmpty()) {
                val firstId = eps.first().id
                post.add("POST https://www.ignitedrama.com/api/playback {\"watchAccountingVersion\":1,\"episodeId\":\"$firstId\",\"preview\":false,\"compactSubtitles\":true}")
                row("ignitedrama", null, "episodes=${eps.size}, firstId=$firstId")
            } else {
                row("ignitedrama", null, "episodes-empty")
            }
        }

        outDir().resolve("phaseC.json").writeText("[\n" + rows.joinToString(",\n") + "\n]\n")
        outDir().resolve("playback_posts.txt").writeText(post.joinToString("\n"))
        println("PHASE_C_REPORT -> ${outDir().resolve("phaseC.json")}")
    }
}
