package eu.kanade.tachiyomi.extension.zh.ignitedrama

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class IgnitedramaParserTest {

    private fun page(name: String) =
        Jsoup.parse(javaClass.getResourceAsStream("/ignitedrama/$name")!!.bufferedReader().readText())

    private fun json(name: String) =
        javaClass.getResourceAsStream("/ignitedrama/$name")!!.bufferedReader().readText()

    private fun absolute(href: String) =
        if (href.startsWith("http")) href else "https://www.ignitedrama.com$href"

    @Test
    fun `browse yields cards with titles and covers`() {
        val items = IgnitedramaParser.parseListing(page("listing.html"), ::absolute)

        items.size shouldBe 12
        val first = items.first()
        first.url shouldStartWith "https://www.ignitedrama.com/title/"
        first.title shouldContain "七零"
        first.thumbnailUrl!! shouldContain "cloudfront.net/series/"
    }

    @Test
    fun `details exposes the full title id used by the episodes api`() {
        val details = IgnitedramaParser.parseDetails(page("detail.html"))

        details.title shouldContain "Villain in Hand"
        details.titleId shouldBe "c0e60194-dbf2-4f55-bfbc-510ba24b1a7c"
        details.thumbnailUrl!! shouldContain "cover_"
        details.genre!! shouldContain "Modern"
    }

    @Test
    fun `episodes endpoint yields playable ids and numbers`() {
        val episodes = IgnitedramaParser.parseEpisodes(json("episodes.json"))

        episodes.size shouldBe 300
        episodes.first().id shouldBe "1bcb4612-0bc4-4d56-9806-dc159e320914"
        episodes.first().name shouldBe "Episode 1"
    }

    @Test
    fun `playback endpoint yields the signed mp4`() {
        val result = IgnitedramaParser.parsePlayback(json("playback.json"))

        val url = (result as IgnitedramaParser.Playback.Success).url
        url shouldStartWith "https://d2njqsqiotdc3c.cloudfront.net/series/"
        url shouldContain "direct.mp4"
    }

    @Test
    fun `a refused playback carries the site message`() {
        val body = """{"allowed":false,"message":"需要订阅"}"""
        val result = IgnitedramaParser.parsePlayback(body) as IgnitedramaParser.Playback.Unavailable

        result.message shouldBe "需要订阅"
    }
}
