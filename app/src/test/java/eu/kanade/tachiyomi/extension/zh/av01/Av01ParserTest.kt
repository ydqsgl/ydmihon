package eu.kanade.tachiyomi.extension.zh.av01

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/** Checks parsing of real `/api/v1` payloads saved from www.av01.media/tw. */
class Av01ParserTest {

    private fun payload(name: String): String =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("av01/$name")) {
            "missing fixture av01/$name"
        }.bufferedReader().use { it.readText() }

    private fun coverUrl(id: Int): String = "https://files.iw01.xyz/covers/$id/800.webp"

    @Test
    fun `latest listing reads titles and covers`() {
        val page = Av01Parser.parseListing(payload("latest.json"), ::coverUrl)

        page.items.shouldNotBeEmpty()
        page.items.size shouldBe 3
        page.hasNext shouldBe true
        page.items.forEach { item ->
            item.url shouldContain "/tw/video/"
            item.title.isNotBlank() shouldBe true
            item.thumbnailUrl.shouldNotBeNull()
            item.dateUpload shouldBeGreaterThan 0L
        }
    }

    @Test
    fun `hottest listing reads titles`() {
        val page = Av01Parser.parseListing(payload("hottest.json"), ::coverUrl)
        page.items.size shouldBe 3
        page.items.first().thumbnailUrl shouldContain "/covers/"
    }

    @Test
    fun `search reads the query results`() {
        val page = Av01Parser.parseListing(payload("search.json"), ::coverUrl)
        page.items.shouldNotBeEmpty()
        page.items.any { it.url.contains("229702") } shouldBe true
    }

    @Test
    fun `details expose localized title genre and cover`() {
        val details = Av01Parser.parseDetails(payload("detail.json"), ::coverUrl)
        details.title.isNotBlank() shouldBe true
        details.genre.shouldNotBeNull()
        details.thumbnailUrl shouldContain "/covers/230373/"
        details.dateUpload shouldBeGreaterThan 0L
    }

    @Test
    fun `video id is extracted from stored paths and bare ids`() {
        Av01Parser.videoIdFromPath("/tw/video/230373/fc2-ppv-5028207") shouldBe 230373
        Av01Parser.videoIdFromPath("/api/v1/videos/229702/manifest/master.m3u8") shouldBe 229702
        Av01Parser.videoIdFromPath("230373") shouldBe 230373
        Av01Parser.videoIdFromPath("/tw/video/abc").shouldBeNull()
    }
}
