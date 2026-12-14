package eu.kanade.tachiyomi.extension.zh.avbebe

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class AvbebeParserTest {

    private fun page(name: String) =
        Jsoup.parse(javaClass.getResourceAsStream("/avbebe/$name")!!.bufferedReader().readText())

    private fun absolute(href: String) =
        if (href.startsWith("http")) href else "https://avbebe.com$href"

    @Test
    fun `listing yields posts with lazy-loaded covers`() {
        val items = AvbebeParser.parseListing(page("listing.html"), ::absolute)

        items.size shouldBe 5
        val first = items.first()
        first.url shouldBe "https://avbebe.com/archives/47001"
        first.title shouldContain "美麗女将"
        first.thumbnailUrl!! shouldStartWith "https://avbebe.com/wp-content/uploads/"
    }

    @Test
    fun `details reads the post header`() {
        val details = AvbebeParser.parseDetails(page("detail.html"))

        details.title shouldContain "美麗女将"
        details.thumbnailUrl!! shouldStartWith "https://"
    }

    @Test
    fun `playback reads the flowplayer playlist`() {
        val url = AvbebeParser.parseStream(page("detail.html"))

        url shouldBe "https://52cute.com/acg/watch/47001/video.m3u8"
    }

    @Test
    fun `playback works on the current page fetched with the app user agent`() {
        val url = AvbebeParser.parseStream(page("detail_appua.html"))

        url shouldBe "https://52cute.com/acg/watch/47001/video.m3u8"
    }

    @Test
    fun `playback works on the page served to the phone`() {
        val url = AvbebeParser.parseStream(page("detail_device.html"))

        url shouldBe "https://52cute.com/acg/watch/47001/video.m3u8"
    }

    @Test
    fun `playback reads the first of several embedded players`() {
        val url = AvbebeParser.parseStream(page("detail_multi.html"))

        url shouldBe "https://52cute.com/acg/watch/6839/video.m3u8"
    }

    @Test
    fun `a listing page has no playlist`() {
        AvbebeParser.parseStream(page("listing.html")) shouldBe null
    }

    @Test
    fun `stream url is built from the post id in the chapter url`() {
        AvbebeParser.streamUrlFor("/archives/47001") shouldBe
            "https://52cute.com/acg/watch/47001/video.m3u8"
        AvbebeParser.streamUrlFor("https://avbebe.com/archives/6839") shouldBe
            "https://52cute.com/acg/watch/6839/video.m3u8"
        AvbebeParser.streamUrlFor("https://avbebe.com/archives/47193?x=1") shouldBe
            "https://52cute.com/acg/watch/47193/video.m3u8"
    }

    @Test
    fun `a non post chapter has no constructed stream url`() {
        AvbebeParser.streamUrlFor("https://avbebe.com/") shouldBe null
    }

    @Test
    fun `an AI drama post points at an embedded player iframe`() {
        val iframe = AvbebeParser.iframeUrl(page("detail_iframe.html"))

        iframe shouldBe "https://play.52cute.com/e/XGUPUsjMCP"
        // Ordinary posts have no such iframe.
        AvbebeParser.iframeUrl(page("detail.html")) shouldBe null
    }

    @Test
    fun `the signed m3u8 is read from the iframe player page`() {
        val html = javaClass.getResourceAsStream("/avbebe/iframe_player.html")!!
            .bufferedReader().readText()
        val url = AvbebeParser.streamFromIframe(html)

        url!! shouldStartWith "https://pb.52cute.com/v/XGUPUsjMCP/"
        url shouldContain "index.m3u8"
    }

    private fun live(name: String) = javaClass.getResourceAsStream("/live/$name")!!
        .bufferedReader().readText()

    @Test
    fun `live AI drama exposes every episode through the player series payload`() {
        val detail = org.jsoup.Jsoup.parse(live("avbebe_ai_detail.html"), "https://avbebe.com/")
        val iframe = AvbebeParser.iframeUrl(detail)

        iframe shouldBe "https://play.52cute.com/e/FlcKratRAn"
        val series = AvbebeParser.parseSeries(live("avbebe_ai_iframe.html"))
        series!!.episodes.size shouldBe 12
        series.episodes.first().id shouldBe "FlcKratRAn"
        series.episodes.last().number shouldBe 12
        series.switchUrl shouldBe "https://play.52cute.com/switch"
        AvbebeParser.switchBody(series.credential, series.episodes[1].id) shouldContain "bF9stVASwE"
    }

    @Test
    fun `switch response yields a signed playlist`() {
        val body = """{"playlist":"https://pb.52cute.com/v/abc/index.m3u8","poster":"https://pb.52cute.com/v/abc/poster.jpg"}"""
        AvbebeParser.playlistFromSwitch(body) shouldBe "https://pb.52cute.com/v/abc/index.m3u8"
    }

    @Test
    fun `live mirror post exposes both embedded players`() {
        val detail = org.jsoup.Jsoup.parse(live("avbebe_detail.html"), "https://avbebe.com/")
        val urls = AvbebeParser.iframeUrls(detail)

        urls.size shouldBe 2
        urls.first() shouldBe "https://swishsrv.com/e/o8zpgoze0u32"
        urls.last() shouldBe "https://swishsrv.com/e/7om5ffdt04nl"
    }
}
