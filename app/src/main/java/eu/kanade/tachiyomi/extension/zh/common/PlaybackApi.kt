package eu.kanade.tachiyomi.extension.zh.common

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Response shape shared by the 91-family playback endpoints.
 *
 * `POST …/playback` with an empty JSON body answers
 * `{"data":{"streams":{"main":"https://…m3u8","hevc":""}}}`; a refusal answers
 * `{"data":[],"msg":"…"}`. Three sites in this bundle (91动漫, 91成人短剧, 黄桃短剧) run the same
 * backend and differ only in the path, so the parsing lives here instead of three times over.
 */
internal object PlaybackApi {

    sealed interface Result {
        data class Success(val url: String) : Result

        /** The endpoint answered but has nothing to hand out for this episode. */
        data class Unavailable(val message: String) : Result
    }

    fun parse(body: String): Result {
        return try {
            val root = json.parseToJsonElement(body).jsonObject

            // The older build wraps everything in a status envelope; the newer one does not.
            val status = (root["status"] as? JsonPrimitive)?.intOrNull
            if (status != null && status != 1) {
                val message = (root["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                return Result.Unavailable(message.ifBlank { "播放地址暂不可用" })
            }

            val data = root["data"]
            if (data is JsonArray) {
                val message = (root["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                return Result.Unavailable(message.ifBlank { "播放地址暂不可用" })
            }

            val streams = (data as? JsonObject)?.get("streams") as? JsonObject
            val main = (streams?.get("main") as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            val hevc = (streams?.get("hevc") as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            val url = main.ifEmpty { hevc }

            if (url.isEmpty()) Result.Unavailable("播放地址为空") else Result.Success(url)
        } catch (_: Exception) {
            Result.Unavailable("播放地址解析失败")
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
}
