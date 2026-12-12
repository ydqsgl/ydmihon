package eu.kanade.tachiyomi.extension.zh.cg57

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeGreaterThan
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
 * The detail fixture is an AI 短剧 event holding two clips, which is the case that makes a single
 * entry produce several chapters.
 */
class Cg57ParserTest {

    private fun load(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("cg57/$name")) {
            "missing fixture $name"
        }
        return stream.bufferedReader().use { it.readText() }
    }

    private fun document(name: String, baseUrl: String = "https://57cg9.com/"): Document =
        Jsoup.parse(load(name), baseUrl)

    private fun absolute(url: String): String = when {
        url.startsWith("http") -> url
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> "https://57cg9.com$url"
        else -> "https://57cg9.com/$url"
    }

    @Test
    fun `listing reads every event card`() {
        val items = Cg57Parser.parseListing(document("listing.html"), ::absolute)

        items.size shouldBeGreaterThan 20
        items.map { it.url }.distinct().size shouldBe items.size
        items.forEach { it.url shouldContain "/events/" }

        val first = items.first()
        first.title.length shouldBeGreaterThan 6
        first.thumbnailUrl.shouldNotBeNull()
        first.thumbnailUrl!! shouldStartWith "http"
    }

    @Test
    fun `listing follows the head next link`() {
        val next = Cg57Parser.findNextPageUrl(document("listing.html"), ::absolute)

        next.shouldNotBeNull()
        next!! shouldContain "/page/2/"
    }

    @Test
    fun `details carry title, tags, date and both clips`() {
        val details = Cg57Parser.parseDetails(document("detail.html"))

        details.title shouldContain "AI成人短剧"
        details.genre.shouldNotBeNull()
        details.description.length shouldBeGreaterThan 40
        details.dateUpload.shouldBeGreaterThan(0L)

        details.clips.size shouldBe 2
        details.clips.forEach { it.hlsUrl.shouldNotBeNull() }
        details.clips.first().hlsUrl!! shouldContain ".m3u8"
    }

    @Test
    fun `clip urls differ so chapters stay distinct`() {
        val clips = Cg57Parser.parseClips(document("detail.html"))

        clips.map { it.hlsUrl }.distinct().size shouldBe clips.size
    }
}
