package eu.kanade.tachiyomi.extension.zh.yeshe

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class YesheParserTest {

    private fun page(name: String) =
        Jsoup.parse(javaClass.getResourceAsStream("/yeshe/$name")!!.bufferedReader().readText())

    private fun absolute(href: String) = "https://yesheai.com$href"

    @Test
    fun `listing yields cards with covers and titles`() {
        val items = YesheParser.parseListing(page("listing.html"), ::absolute)

        items.size shouldBe 66
        val first = items.first()
        first.title shouldBe "武林外传深夜版"
        first.url shouldBe "https://yesheai.com/detail/116135.html"
        first.thumbnailUrl!! shouldContain "cover.webp"
    }

    @Test
    fun `details exposes every episode of the series`() {
        val details = YesheParser.parseDetails(page("detail.html"), ::absolute)

        details.title shouldBe "武林外传深夜版"
        details.description shouldContain "免费在线观看"
        details.episodes.size shouldBe 54
        details.episodes.first().url shouldBe "https://yesheai.com/play/116135/1/1.html"
        details.episodes.first().name shouldBe "第1集"
    }

    @Test
    fun `playback reads the m3u8 out of the player blob`() {
        val url = YesheParser.parseStream(page("play.html"))

        url shouldBe "https://vods3.ejhx7q0rrrnhamudki.com/short/vod/tj3r8j8vt08429/150pi7/play.m3u8"
    }

    @Test
    fun `a page without a player yields nothing`() {
        YesheParser.parseStream(page("listing.html")) shouldBe null
    }
}
