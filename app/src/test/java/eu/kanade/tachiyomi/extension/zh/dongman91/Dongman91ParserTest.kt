package eu.kanade.tachiyomi.extension.zh.dongman91

import eu.kanade.tachiyomi.extension.zh.common.PlaybackApi
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class Dongman91ParserTest {

    private fun page(name: String) =
        Jsoup.parse(javaClass.getResourceAsStream("/dongman91/$name")!!.bufferedReader().readText())

    private fun absolute(href: String) =
        if (href.startsWith("http")) href else "https://91dongman.net$href"

    @Test
    fun `listing yields cards with signed covers`() {
        val items = Dongman91Parser.parseListing(page("listing.html"), ::absolute)

        items.size shouldBe 24
        val first = items.first()
        first.url shouldStartWith "https://91dongman.net/anime/3d/"
        first.title shouldContain "VAM"
        first.thumbnailUrl!! shouldContain "pic.hfdqcn.cn"
    }

    @Test
    fun `details exposes the episode id the player is mounted with`() {
        val details = Dongman91Parser.parseDetails(page("detail.html"))

        details.title shouldContain "VAM大胸荡妇"
        details.episodeId shouldBe "37420"
        details.genre!! shouldContain "长腿"
    }

    @Test
    fun `playback envelope yields the main stream`() {
        val body = """
            {"data":{"mode":1,"manifest_method":"GET","id":"37420",
            "streams":{"main":"https://cdn.example/a.m3u8?auth_key=1","hevc":""}}}
        """.trimIndent()

        (PlaybackApi.parse(body) as PlaybackApi.Result.Success).url shouldBe
            "https://cdn.example/a.m3u8?auth_key=1"
    }

    @Test
    fun `playback falls back to the hevc stream`() {
        val body = """{"data":{"streams":{"main":"","hevc":"https://cdn.example/b.m3u8"}}}"""

        (PlaybackApi.parse(body) as PlaybackApi.Result.Success).url shouldBe
            "https://cdn.example/b.m3u8"
    }

    @Test
    fun `an empty data array carries the site's own refusal`() {
        val body = """{"data":[],"msg":"播放地址暂不可用，请稍后重试"}"""

        (PlaybackApi.parse(body) as PlaybackApi.Result.Unavailable).message shouldBe
            "播放地址暂不可用，请稍后重试"
    }
}
