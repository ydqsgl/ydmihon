package eu.kanade.tachiyomi.extension.zh.cdn

import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** Checks the XOR ciphertext cover scheme used by 天天热瓜网 across both CDN hostnames. */
class XorImageCdnTest {

    private fun sample(name: String): ByteArray =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("cdn/$name")) {
            "missing fixture $name"
        }.use { it.readBytes() }

    @Test
    fun `decrypts a live ttrgw cover into a jpeg`() {
        val encrypted = sample("cover_ttrgw.enc")

        // Ciphertext never starts with an image magic.
        (encrypted[0].toInt() and 0xFF) shouldBe 0xCD

        val decrypted = XorImageCdn.decrypt(encrypted).shouldNotBeNull()
        (decrypted[0].toInt() and 0xFF) shouldBe 0xFF
        (decrypted[1].toInt() and 0xFF) shouldBe 0xD8
        decrypted.size shouldBeGreaterThan 1000
    }

    @Test
    fun `recognises both the legacy and current ciphertext hosts`() {
        XorImageCdn.isEncryptedUrl("https://webimg.rlkfus.cn/v3/image/a/b.jpg").shouldBeTrue()
        XorImageCdn.isEncryptedUrl("https://webimg.ycmqdd.cn/v3/image/cr/al/1018/cover.jpg").shouldBeTrue()
        XorImageCdn.isEncryptedUrl("https://ttrgw.com/static/images/logo.png") shouldBe false
        XorImageCdn.isEncryptedUrl("not a url") shouldBe false
    }
}
