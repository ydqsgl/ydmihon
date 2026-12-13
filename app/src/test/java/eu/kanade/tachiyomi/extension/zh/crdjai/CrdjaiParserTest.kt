package eu.kanade.tachiyomi.extension.zh.crdjai

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class CrdjaiParserTest {

    private fun page(name: String) =
        Jsoup.parse(javaClass.getResourceAsStream("/crdjai/$name")!!.bufferedReader().readText())

    private fun absolute(href: String) =
        if (href.startsWith("http")) href else "https://91crdjai.com$href"

    @Test
    fun `listing yields cards with signed covers`() {
        val items = CrdjaiParser.parseListing(page("listing.html"), ::absolute)

        items.size shouldBe 48
        val first = items.first()
        first.url shouldStartWith "https://91crdjai.com/duanju/"
        first.thumbnailUrl!! shouldContain "pic.hfdqcn.cn"
    }

    @Test
    fun `details exposes the episode list`() {
        val details = CrdjaiParser.parseDetails(page("detail.html"), ::absolute)

        details.title shouldBe "骨肉相连"
        details.description shouldContain "共 6 集"
        details.episodes.size shouldBe 6
        details.episodes.first().url shouldBe
            "https://91crdjai.com/duanju/12688-gurouxiangliandi1ji/1/"
        details.episodes.first().name shouldBe "第1集"
    }

    @Test
    fun `a chapter url splits into the numbers the playback endpoint wants`() {
        val target = CrdjaiParser.parseTarget(
            "https://91crdjai.com/duanju/12688-gurouxiangliandi1ji/3/",
        )!!

        target.videoId shouldBe "12688"
        target.episode shouldBe "3"
    }

    @Test
    fun `a details url without an episode is not playable`() {
        CrdjaiParser.parseTarget("https://91crdjai.com/duanju/12688-gurouxiangliandi1ji/") shouldBe null
    }
}
