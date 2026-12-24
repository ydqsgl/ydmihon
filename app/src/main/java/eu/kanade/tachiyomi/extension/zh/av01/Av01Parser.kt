package eu.kanade.tachiyomi.extension.zh.av01

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.Instant

/**
 * Pure parsing of AV01's `/api/v1` JSON responses so the shape can be checked against saved
 * payloads without performing any network access.
 */
internal object Av01Parser {

    val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class ListingItem(
        val url: String,
        val title: String,
        val thumbnailUrl: String?,
        val dateUpload: Long,
    )

    data class ListingPage(
        val items: List<ListingItem>,
        val hasNext: Boolean,
    )

    data class Details(
        val title: String,
        val description: String,
        val genre: String?,
        val thumbnailUrl: String?,
        val dateUpload: Long,
    )

    /** Extracts the numeric video id from a site path or a bare id string. */
    private val VIDEO_ID = Regex("""/(?:video|videos)/(\d+)""")
    private val BARE_ID = Regex("""^\d+$""")

    fun videoIdFromPath(path: String): Int? {
        val trimmed = path.trim().substringBefore('?').substringBefore('#')
        return VIDEO_ID.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()
            ?: trimmed.takeIf { BARE_ID.matches(it) }?.toIntOrNull()
    }

    /** Site path used as the manga/chapter URL, so "open in browser" lands on the real page. */
    fun videoPath(item: JsonObject): String {
        val id = item["id"]?.asIntOrNull() ?: return ""
        val slug = (item["dvd_id"]?.asStringOrNull().orEmpty())
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
        return if (slug.isEmpty()) "/tw/video/$id" else "/tw/video/$id/$slug"
    }

    fun parseListing(payload: String, coverUrl: (Int) -> String): ListingPage {
        val root = json.parseToJsonElement(payload).jsonObject
        val videos = root["videos"]?.jsonArray.orEmpty()
        val items = videos.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item["id"]?.asIntOrNull() ?: return@mapNotNull null
            val path = videoPath(item)
            if (path.isEmpty()) return@mapNotNull null
            ListingItem(
                url = path,
                title = localizedTitle(item) ?: item["dvd_id"]?.asStringOrNull().orEmpty(),
                thumbnailUrl = coverUrl(id).takeIf { item["cover"]?.asBoolOrNull() != false },
                dateUpload = timestamp(item),
            )
        }
        val pagination = root["pagination"]?.jsonObject
        val page = pagination?.get("page")?.asIntOrNull() ?: 1
        val totalPages = pagination?.get("totalPages")?.asIntOrNull() ?: 1
        return ListingPage(items = items, hasNext = page < totalPages)
    }

    fun parseDetails(payload: String, coverUrl: (Int) -> String): Details {
        val item = json.parseToJsonElement(payload).jsonObject
        val id = item["id"]?.asIntOrNull() ?: 0
        val tags = item["tags"]?.jsonArray.orEmpty().mapNotNull { tag ->
            val obj = tag as? JsonObject ?: return@mapNotNull null
            localized(obj, "name_translations") ?: obj["name"]?.asStringOrNull()
        }.distinct().take(8)
        val maker = localized(item, "maker_translations") ?: item["maker"]?.asStringOrNull()
        val genre = (maker?.let { listOf(it) }.orEmpty() + tags)
            .distinct()
            .joinToString(", ")
            .takeIf { it.isNotBlank() }
        return Details(
            title = localizedTitle(item) ?: item["dvd_id"]?.asStringOrNull().orEmpty(),
            description = localized(item, "description_translations")
                ?: item["description"]?.asStringOrNull().orEmpty(),
            genre = genre,
            thumbnailUrl = coverUrl(id).takeIf { item["cover"]?.asBoolOrNull() != false },
            dateUpload = timestamp(item),
        )
    }

    /** Prefer Traditional Chinese (the `/tw` locale), then Simplified Chinese, then the raw title. */
    private fun localizedTitle(item: JsonObject): String? =
        localized(item, "title_translations") ?: item["title"]?.asStringOrNull()

    private fun localized(item: JsonObject, field: String, lang: String = "tw"): String? {
        val translations = item[field] as? JsonObject ?: return null
        return translations[lang]?.asStringOrNull()
            ?: translations["cn"]?.asStringOrNull()
            ?: translations["en"]?.asStringOrNull()
    }

    private fun timestamp(item: JsonObject): Long {
        val raw = item["published_time"]?.asStringOrNull()
            ?: item["uploaded_time"]?.asStringOrNull()
            ?: return 0L
        return runCatching { Instant.parse(raw).toEpochMilli() }.getOrDefault(0L)
    }
}

private fun JsonElement.asIntOrNull(): Int? =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toIntOrNull()

private fun JsonElement.asStringOrNull(): String? =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

private fun JsonElement.asBoolOrNull(): Boolean? =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
