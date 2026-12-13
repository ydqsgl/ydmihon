package eu.kanade.tachiyomi.extension.zh.huangdou

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class HuangdouParserTest {

    private fun page(name: String) =
        Jsoup.parse(javaClass.getResourceAsStream("/huangdou/$name")!!.bufferedReader().readText())

    private fun absolute(href: String) =
        if (href.startsWith("http")) href else "https://aihuangdou.com$href"

    @Test
    fun `listing skips the in-feed ad slots`() {
        val items = HuangdouParser.parseListing(page("listing.html"), ::absolute)

        items.size shouldBe 22
        items.none { it.url.contains("/drama/") && it.title.isBlank() } shouldBe true
        val first = items.first()
        first.url shouldBe "https://aihuangdou.com/drama/34190/"
        first.thumbnailUrl!! shouldContain "pic.hfdqcn.cn"
    }

    @Test
    fun `details reads the synopsis from the json-ld payload`() {
        val details = HuangdouParser.parseDetails(page("detail.html"), ::absolute)

        details.title shouldBe "为师则淫也"
        details.description shouldContain "高中教师"
        details.genre!! shouldContain "校园"
    }

    @Test
    fun `details exposes every episode of the grid`() {
        val details = HuangdouParser.parseDetails(page("detail.html"), ::absolute)

        details.episodes.size shouldBe 2
        details.episodes.first().url shouldBe "https://aihuangdou.com/video/39440/"
        details.episodes.first().name shouldBe "第1集"
        details.episodes.last().url shouldBe "https://aihuangdou.com/video/39440/2/"
    }

    @Test
    fun `the first episode url has no number and still parses`() {
        val target = HuangdouParser.parseTarget("https://aihuangdou.com/video/39440/")!!

        target.videoId shouldBe "39440"
        target.episode shouldBe "1"
    }

    @Test
    fun `a numbered episode url parses`() {
        val target = HuangdouParser.parseTarget("https://aihuangdou.com/video/39440/7/")!!

        target.videoId shouldBe "39440"
        target.episode shouldBe "7"
    }

    @Test
    fun `a drama url is not an episode`() {
        HuangdouParser.parseTarget("https://aihuangdou.com/drama/39440/") shouldBe null
    }

    @Test
    fun `the cover comes from the poster image`() {
        val details = HuangdouParser.parseDetails(page("detail.html"), ::absolute)

        details.thumbnailUrl!! shouldStartWith "https://pic.hfdqcn.cn/"
    }
}
