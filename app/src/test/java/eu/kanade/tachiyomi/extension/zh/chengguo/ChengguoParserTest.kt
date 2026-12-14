package eu.kanade.tachiyomi.extension.zh.chengguo

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.jupiter.api.Test

/**
 * Parsing checks against pages saved from the live site.
 *
 * The play fixture is the real player page: its `<video>` has no `src`, the playlist only exists in
 * the `__NUXT_DATA__` payload, which is what [ChengguoParser.parseStream] has to reach into.
 */
class ChengguoParserTest {

    private fun load(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("chengguo/$name")) {
            "missing fixture $name"
        }
        return stream.bufferedReader().use { it.readText() }
    }

    private fun document(name: String, baseUrl: String = "https://chengguodj.com/"): Document =
        Jsoup.parse(load(name), baseUrl)

    private fun absolute(url: String): String = when {
        url.startsWith("http") -> url
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> "https://chengguodj.com$url"
        else -> "https://chengguodj.com/$url"
    }

    @Test
    fun `listing reads every drama card`() {
        val items = ChengguoParser.parseListing(document("listing.html"), ::absolute)

        items.size shouldBeGreaterThan 30
        items.map { it.url }.distinct().size shouldBe items.size
        items.forEach { it.url shouldContain "/drama/" }

        val first = items.first()
        first.title.length shouldBeGreaterThan 2
        first.thumbnailUrl.shouldNotBeNull()
        first.thumbnailUrl!! shouldStartWith "https://chengguodj.com/_img/"
    }

    @Test
    fun `details expose the whole episode grid`() {
        val details = ChengguoParser.parseDetails(document("drama.html"), ::absolute)

        details.title shouldBe "骚侄女沈佳佳"
        details.description shouldContain "剧情简介"
        details.episodes.size shouldBe 4
        details.episodes.first().url shouldContain "/play/web-1415137495/1"
        details.episodes.map { it.name } shouldBe listOf("第1集", "第2集", "第3集", "第4集")
    }

    @Test
    fun `search results are real drama cards`() {
        // `/search/<keyword>` is the site's working route; `?q=` is silently ignored and returns
        // the home page, which is the bug this fixture guards against.
        val items = ChengguoParser.parseListing(document("search.html"), ::absolute)

        items.size shouldBeGreaterThan 0
        items.forEach { it.url shouldContain "/drama/" }
        items.first().title.length shouldBeGreaterThan 2
    }

    @Test
    fun `live detail page reads the object-shaped cover`() {
        // The 2026-12 payload wraps `cover` in { url, fallback_url, ... }; a plain string read
        // silently dropped every poster, which is why covers disappeared in the app.
        val html = requireNotNull(javaClass.classLoader?.getResourceAsStream("live/chengguo_detail.html")) {
            "missing live detail sample"
        }.bufferedReader().use { it.readText() }
        val details = ChengguoParser.parseDetails(Jsoup.parse(html, "https://chengguodj.com/drama/web-1415137495"), ::absolute)

        details.thumbnailUrl shouldBe "https://pic.tukqxb.cn/upload_01/upload/20261204/2026120401094133909.jpeg"
    }

    @Test
    fun `play page yields the playlist from the nuxt payload`() {
        val stream = ChengguoParser.parseStream(document("play.html"))

        stream.shouldNotBeNull()
        stream!! shouldContain ".m3u8"
        stream shouldStartWith "http"
    }
}
