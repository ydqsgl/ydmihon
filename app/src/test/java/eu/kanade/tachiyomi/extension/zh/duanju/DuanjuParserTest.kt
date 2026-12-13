package eu.kanade.tachiyomi.extension.zh.duanju

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class DuanjuParserTest {

    private fun page(name: String) =
        Jsoup.parse(javaClass.getResourceAsStream("/duanju/$name")!!.bufferedReader().readText())

    private fun absolute(href: String) =
        if (href.startsWith("http")) href else "https://duanju.one$href"

    @Test
    fun `listing yields cards with titles and covers`() {
        val items = DuanjuParser.parseListing(page("listing.html"), ::absolute)

        items.size shouldBe 31
        val first = items.first()
        first.url shouldBe "https://duanju.one/drama/xiaoyinihaoxiang-YPE0J4GK"
        first.title shouldBe "小姨你好香"
        first.thumbnailUrl!! shouldStartWith "https://duanju.one/storage/covers/"
    }

    @Test
    fun `details exposes the whole episode grid`() {
        val details = DuanjuParser.parseDetails(page("detail.html"), ::absolute)

        details.title shouldBe "小姨你好香"
        details.description shouldContain "欲拒还迎"
        details.episodes.size shouldBe 11
        details.episodes.first().url shouldBe
            "https://duanju.one/drama/xiaoyinihaoxiang-YPE0J4GK/ep/1"
        details.episodes.first().name shouldBe "第1集"
        details.episodes.last().name shouldBe "第11集"
    }

    @Test
    fun `playback hands back the redirector rather than a short-lived token`() {
        val url = DuanjuParser.parseStream(page("detail.html"), ::absolute)

        url shouldBe "https://duanju.one/player/public-media/1661"
    }

    @Test
    fun `a page with no player yields nothing`() {
        DuanjuParser.parseStream(page("listing.html"), ::absolute) shouldBe null
    }
}
