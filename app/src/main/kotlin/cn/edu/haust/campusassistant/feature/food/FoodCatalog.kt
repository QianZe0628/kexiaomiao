package cn.edu.haust.campusassistant.feature.food

import android.content.ContentResolver
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import cn.edu.haust.scraper.campusmap.MapCampusId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

data class FoodSpot(
    val id: String,
    val name: String,
    val canteen: String,
    val category: String,
    val priceHint: String = "",
    val note: String = "",
    val address: String = "",
    val spicy: String = "optional",
    val menu: List<String> = emptyList(),
    val photos: List<String> = emptyList(),
    val contributor: String = "",
    val avatar: String = "🐱",
    val campus: String = "",
    val mapBuilding: String = "",
)

internal data class FoodMapTarget(val campus: String?, val building: String)

private val foodXiyuanRegex = Regex("西苑|北苑餐厅|南苑餐厅|南院食堂|青滇路|涧西|万达")
private val foodKaiyuanRegex = Regex("开元|嘉园|菁园|乾园|乾元|龙翔街|龙祥街|洛宜路|学子街|泉舜|正大|洛龙|小北门|龙门实验室")

internal fun FoodSpot.inferredCampus(): MapCampusId? {
    val normCampus = campus.trim().lowercase()
    if (normCampus == "xiyuan" || "西苑" in normCampus) return MapCampusId.XIYUAN
    if (normCampus == "kaiyuan" || "开元" in normCampus) return MapCampusId.KAIYUAN
    val text = "$name $canteen $address $mapBuilding"
    return when {
        foodXiyuanRegex.containsMatchIn(text) -> MapCampusId.XIYUAN
        foodKaiyuanRegex.containsMatchIn(text) -> MapCampusId.KAIYUAN
        else -> null
    }
}

internal fun FoodSpot.mapTarget(): FoodMapTarget? {
    val location = "$name $canteen $address"
    val building = mapBuilding.ifBlank {
        when {
            "嘉园" in location -> "嘉园餐厅"
            "菁园" in location -> "菁园餐厅"
            "乾园" in location || "乾元" in location -> "乾元餐厅"
            "青滇路" in location -> "青滇路小吃街"
            "南院食堂" in location || "南苑餐厅" in location -> "南院食堂（南苑餐厅）"
            "北苑餐厅" in location || "西苑" in location -> "北苑餐厅"
            else -> return null
        }
    }.replace("乾园餐厅", "乾元餐厅")
    val campusHint = when {
        campus == "xiyuan" || "西苑" in building || "西苑" in location ||
            "北苑餐厅" in building || "南苑餐厅" in building || "南院食堂" in building || "青滇路" in building -> "西苑"
        campus == "kaiyuan" || "开元" in location ||
            building in setOf("嘉园餐厅", "菁园餐厅", "乾元餐厅") -> "开元"
        else -> null
    }
    return FoodMapTarget(campusHint, building)
}

internal val foodCategories = linkedMapOf(
    "canteen" to "校内食堂", "offcampus" to "校外美食", "delivery" to "校园外卖",
    "drink" to "奶茶饮品", "wishlist" to "宝藏待探", "diy" to "宿舍料理",
    "dessert" to "冰品甜点", "fitness" to "减脂轻食", "quirky" to "猎奇榜单",
)

internal val canteenAreas = listOf("开元 · 嘉园", "开元 · 菁园", "开元 · 乾园", "西苑 · 北苑餐厅", "西苑 · 南院食堂", "西苑食堂")
internal val foodAvatars = listOf("🐱", "🐶", "🦊", "🐼", "🐰", "🐻", "🍜", "🧋", "🍰", "🌶️")
private const val FOOD_ORIGIN = "https://charge.qianze.top"
private const val MAX_CATALOG_BYTES = 4 * 1024 * 1024
private const val MAX_PHOTO_BYTES = 8 * 1024 * 1024

private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key).trim()

private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else
    List(length()) { optString(it, "").trim() }.filter(String::isNotBlank)

private fun JSONObject.toDish(): FoodSpot? {
    val id = text("id")
    val name = text("name")
    if (id.isBlank() || name.isBlank()) return null
    val author = optJSONObject("contributor")
    return FoodSpot(
        id = id,
        name = name,
        canteen = text("area"),
        category = text("category").takeIf(foodCategories::containsKey) ?: "offcampus",
        priceHint = text("price"),
        note = text("recommend"),
        address = text("address"),
        spicy = text("spicy").ifBlank { "optional" },
        menu = optJSONArray("menu").strings(),
        photos = optJSONArray("photos").strings().map { if (it.startsWith("/api/")) FOOD_ORIGIN + it else it }
            .filter { it.startsWith("https://", true) || it.startsWith("http://", true) || it.startsWith("data:image/") },
        contributor = author?.text("name").orEmpty(),
        avatar = author?.text("avatar").orEmpty().ifBlank { "🐱" },
        campus = text("campus"),
        mapBuilding = text("mapBuilding"),
    )
}

private fun FoodSpot.payload(includePhoto: Boolean): JSONObject = JSONObject()
    .put("name", name).put("category", category).put("area", canteen)
    .put("address", address).put("price", priceHint).put("recommend", note)
    .put("menu", JSONArray(menu)).put("spicy", spicy)
    .put("contributor", JSONObject().put("name", contributor.ifBlank { "热心同学" }).put("avatar", avatar))
    .apply { if (includePhoto) photos.firstOrNull()?.let { put("photoDataUrl", it) } }

private fun decodeDishes(array: JSONArray): List<FoodSpot> =
    (0 until array.length()).mapNotNull { array.optJSONObject(it)?.toDish() }.distinctBy(FoodSpot::id)

private fun readCatalog(raw: String): List<FoodSpot> =
    JSONObject(raw).optJSONArray("items")?.let(::decodeDishes).orEmpty()

internal suspend fun loadFoodCatalog(prefs: SharedPreferences): List<FoodSpot> = withContext(Dispatchers.IO) {
    runCatching { readCatalog(prefs.getString("catalog", "").orEmpty()) }.getOrDefault(emptyList())
        .ifEmpty { readCatalog(bundledFoodCatalog) }
}

internal suspend fun loadPrivateDishes(prefs: SharedPreferences): List<FoodSpot> = withContext(Dispatchers.IO) {
    runCatching { decodeDishes(JSONArray(prefs.getString("custom", "[]"))) }.getOrDefault(emptyList())
}

internal suspend fun savePrivateDishes(prefs: SharedPreferences, dishes: List<FoodSpot>) = withContext(Dispatchers.IO) {
    val entries = dishes.map {
        it.payload(false).put("id", it.id).put("photos", JSONArray(it.photos))
            .put("campus", it.campus).put("mapBuilding", it.mapBuilding)
    }
    prefs.edit().putString("custom", JSONArray(entries).toString()).apply()
}

internal suspend fun syncFoodCatalog(prefs: SharedPreferences, force: Boolean): List<FoodSpot>? =
    withContext(Dispatchers.IO) {
        runCatching {
            val etag = if (force) null else prefs.getString("etag", null)
            val reply = requestFood("catalog", etag = etag)
            if (reply.status == 304) return@runCatching readCatalog(prefs.getString("catalog", "").orEmpty())
            if (reply.status != 200) return@runCatching null
            readCatalog(reply.body).takeIf { it.isNotEmpty() }?.also {
                prefs.edit().putString("catalog", reply.body).putString("etag", reply.etag).apply()
            }
        }.getOrNull()
    }

internal data class FoodSubmissionResult(val ok: Boolean, val message: String)

internal suspend fun submitFood(dish: FoodSpot): FoodSubmissionResult = withContext(Dispatchers.IO) {
    runCatching {
        val reply = requestFood("submissions", dish.payload(true))
        val body = runCatching { JSONObject(reply.body) }.getOrElse { JSONObject() }
        val ok = reply.status in 200..299 && body.optBoolean("ok", true)
        val message = if (ok) body.text("message").ifBlank { "已提交审核，通过后将在美食榜单展示。" }
        else body.text("error").ifBlank { "审核服务暂不可用（HTTP ${reply.status}）。" }
        FoodSubmissionResult(ok, message)
    }.getOrElse { FoodSubmissionResult(false, "审核服务暂未连接，请稍后再试。") }
}

private data class FoodReply(val status: Int, val body: String, val etag: String?)

private fun requestFood(route: String, payload: JSONObject? = null, etag: String? = null): FoodReply {
    val primary = foodRequest("$FOOD_ORIGIN/api/v1/food/$route", payload, etag)
    return if (primary.status == 404 || primary.status == 405) {
        foodRequest("$FOOD_ORIGIN/api/v1/food-$route", payload, etag)
    } else primary
}

private fun foodRequest(url: String, payload: JSONObject?, etag: String?): FoodReply {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = if (payload == null) 7000 else 8000
        connection.readTimeout = if (payload == null) 8000 else 15000
        connection.setRequestProperty("Accept", "application/json")
        if (etag != null) connection.setRequestProperty("If-None-Match", etag)
        if (payload != null) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.use { it.readLimited(MAX_CATALOG_BYTES).toString(Charsets.UTF_8) }.orEmpty()
        return FoodReply(status, body, connection.getHeaderField("ETag"))
    } finally {
        connection.disconnect()
    }
}

private val photoCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
}

internal suspend fun loadFoodPhoto(source: String): Bitmap? = withContext(Dispatchers.IO) {
    photoCache.get(source) ?: runCatching {
        val bytes = if (source.startsWith("data:image/")) {
            require(source.length <= MAX_PHOTO_BYTES * 2)
            Base64.decode(source.substringAfter(";base64,", ""), Base64.DEFAULT)
        } else {
            downloadPhoto(source)
        }
        decodeFoodPhoto(bytes, 2048)?.also { photoCache.put(source, it) }
    }.getOrNull()
}

private fun downloadPhoto(source: String): ByteArray {
    val url = URL(source)
    require(url.protocol in setOf("https", "http") && url.userInfo == null)
    val connection = url.openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 7000
        connection.setRequestProperty("Accept", "image/*")
        require(connection.responseCode in 200..299)
        if (connection.contentLength > MAX_PHOTO_BYTES) throw IOException("Image exceeds limit")
        return connection.inputStream.use { it.readLimited(MAX_PHOTO_BYTES) }
    } finally {
        connection.disconnect()
    }
}

private fun decodeFoodPhoto(bytes: ByteArray, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

internal suspend fun prepareFoodPhoto(resolver: ContentResolver, uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = resolver.openInputStream(uri)?.use { it.readLimited(MAX_PHOTO_BYTES) } ?: return@runCatching null
        val bitmap = decodeFoodPhoto(bytes, 720) ?: return@runCatching null
        val jpeg = ByteArrayOutputStream()
        try {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 76, jpeg)) return@runCatching null
            "data:image/jpeg;base64," + Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
    }.getOrNull()
}

private fun InputStream.readLimited(maxBytes: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return result.toByteArray()
        if (result.size() + count > maxBytes) throw IOException("Response exceeds limit")
        result.write(buffer, 0, count)
    }
}

