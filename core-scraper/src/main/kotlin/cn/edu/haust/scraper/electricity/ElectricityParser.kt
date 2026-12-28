package cn.edu.haust.scraper.electricity

import java.math.BigDecimal
import kotlin.math.abs
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

object ElectricityParser {
    const val CWPAY_ORIGIN = "https://cwpay.haust.edu.cn"
    const val CWPAY_CAS_LOGIN_URL = "$CWPAY_ORIGIN/xysf/CasLogin.aspx"
    const val CWPAY_APP_REFERER = "$CWPAY_ORIGIN/xysf/aAppPage/index.aspx?type=3"
    const val AIRCON_BASE = "https://h5cloud.17wanxiao.com:18443/CloudPayment"

    private const val DORM_AUTH_MESSAGE = "统一支付平台登录已过期，请刷新重试"
    private const val JS_SPACE = """\u0009-\u000d\u0020\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000\ufeff"""
    private val edgeWhitespace = Regex("\\A[$JS_SPACE]+|[$JS_SPACE]+\\z")
    private val dormAuthBounce = Regex(
        """login\.aspx|统一身份认证|window\.location\.href|Object moved""",
        RegexOption.IGNORE_CASE,
    )
    private val dormId = Regex("[A-Za-z0-9._-]{1,100}")
    private val airconId = Regex("[A-Za-z0-9-]{1,100}")
    private val decimal = Regex("""-?[0-9]+(?:\.[0-9]+)?""")
    private val jsonNumber = Regex("""-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?""")
    private val jsonLiterals = setOf("null", "true", "false")
    private val kwhUnits = setOf("度", "kwh", "千瓦时")
    private val kwhUnitPattern = Regex("度|kwh|千瓦时", RegexOption.IGNORE_CASE)
    private val airconError = Regex(
        """^RspBaseVO[$JS_SPACE]*\[(?s:.*?)[,\[][$JS_SPACE]*msg[$JS_SPACE]*=[$JS_SPACE]*([^\r\n]{1,160}?)(?=,[$JS_SPACE]*subCode[$JS_SPACE]*=|\][$JS_SPACE]*\z)""",
    )

    fun parseKwhNumber(raw: String?): Double? =
        parseDecimal(raw.orEmpty().trimLegacy().replace(kwhUnitPattern, "").trimLegacy())

    fun parseDormOptions(rawJson: String): OptionParseResult {
        val parsed = parseJson(rawJson)
        val payload = parsed as? JsonObject
        if (isDormAuthBounce(rawJson, payload) || payload?.get("RetCode").field() == "N") {
            return OptionParseResult.AuthRequired(DORM_AUTH_MESSAGE)
        }
        if (parsed !is JsonObject && parsed !is JsonArray) {
            return OptionParseResult.Failure("宿舍电费服务返回了无法识别的列表格式")
        }
        val rows = payload?.get("Content") as? JsonArray
        if (payload?.get("IsSuccess") != JsonPrimitive(true) || rows == null) {
            return OptionParseResult.Failure(payload?.get("RetMsg").field().ifEmpty { "宿舍选项读取失败，请重试" })
        }

        val options = linkedMapOf<String, DormOption>()
        for (item in rows) {
            val row = item as? JsonObject ?: continue
            val id = (row["value"].takeUnless { it == JsonNull } ?: row["id"]).field()
            val name = (row["label"].takeUnless { it == JsonNull } ?: row["name"]).field()
            if (!dormId.matches(id) || id == "-1" || name.isEmpty() || name == "请选择" || id in options) continue
            options[id] = DormOption(id, name)
        }
        return OptionParseResult.Ok(options.values.toList())
    }

    fun parseDormBalance(
        rawJson: String,
        room: DormRoomSelection,
        fetchedAtEpochMs: Long = System.currentTimeMillis(),
    ): DormPowerBalance? {
        val payload = parseJson(rawJson) as? JsonObject ?: return null
        if (isDormAuthBounce(rawJson, payload)) return null
        val model = dormModel(payload) ?: return null
        val status = model["RetCode"].field()
        if (status != "T") return null
        val content = model["Content"] as? JsonObject ?: return null
        if (content["Succ"] == JsonPrimitive(false)) return null
        val third = content["CzThirdInfo"] as? JsonObject ?: return null
        val remainKwh = parseKwhNumber(third["DepName"].field()) ?: return null

        return DormPowerBalance(
            roomLabel = third["Czxm"].field().ifEmpty { "${room.campusName}/${room.buildingName}/${room.roomName}" },
            remainKwh = remainKwh,
            remainYuan = null,
            rawStatus = status,
            fetchedAtEpochMs = fetchedAtEpochMs,
        )
    }

    fun parseAirconOptions(rawJson: String): OptionParseResult {
        val parsed = parseJson(rawJson)
        val payload = parsed as? JsonObject
        val rows = payload?.get("roomlist") as? JsonArray
        if (payload?.get("code") != JsonPrimitive("SUCCESS") || rows == null) {
            val message = sequenceOf("subMsg", "returnmsg", "msg")
                .map { payload?.get(it).stringField() }
                .firstOrNull { it.isNotEmpty() }
                ?: if (parsed == null) {
                    airconError.find(rawJson.trimLegacy())?.groupValues?.get(1)?.trimLegacy().orEmpty()
                        .ifEmpty { "电控服务返回了无法识别的响应" }
                } else {
                    "宿舍列表读取失败，请重试"
                }
            return OptionParseResult.Failure(message.take(160))
        }

        val options = linkedMapOf<String, DormOption>()
        for (item in rows) {
            val row = item as? JsonObject ?: continue
            val id = row["id"].field()
            val name = row["name"].stringField()
            if (!airconId.matches(id) || name.isEmpty() || id in options) continue
            options[id] = DormOption(id, name)
        }
        if (rows.isNotEmpty() && options.isEmpty()) return OptionParseResult.Failure("宿舍列表格式无法识别")
        return OptionParseResult.Ok(options.values.toList())
    }

    fun parseAirconBalance(
        rawJson: String,
        room: AirconSelection,
        fetchedAtEpochMs: Long = System.currentTimeMillis(),
    ): AirconBalance? {
        val payload = parseJson(rawJson) as? JsonObject ?: return null
        val code = payload["returncode"] as? JsonPrimitive ?: return null
        val status = if (code.isString) code.content else code.field()
        if (status != "100") return null
        if (payload["quantityunit"].stringField().lowercase() !in kwhUnits) return null
        val remainKwh = parseDecimal(payload["quantity"].field()) ?: return null
        val description = payload["description"].stringField()
        return AirconBalance(
            roomLabel = description.takeIf { it.length in 1..100 } ?: room.roomName,
            remainYuan = null,
            remainKwh = remainKwh,
            rawStatus = status,
            fetchedAtEpochMs = fetchedAtEpochMs,
        )
    }

    private fun isDormAuthBounce(rawJson: String, payload: JsonObject?): Boolean {
        val model = payload?.let(::dormModel)
        return dormAuthBounce.containsMatchIn(rawJson) || model?.get("RetCode").field() == "N" ||
            model?.get("code").field() == "2000"
    }

    private fun dormModel(payload: JsonObject): JsonObject? = when (val inner = payload["d"]) {
        is JsonObject -> inner
        is JsonArray -> null
        else -> payload
    }

    private fun parseJson(raw: String): JsonElement? = try {
        // The JSON tree decoder also accepts bare text tokens, which JSON.parse rejects.
        Json.parseToJsonElement(raw.trimLegacy()).takeUnless {
            it is JsonPrimitive && !it.isString && it.content !in jsonLiterals && !jsonNumber.matches(it.content)
        }
    } catch (_: SerializationException) {
        null
    }

    private fun parseDecimal(raw: String): Double? =
        if (decimal.matches(raw)) raw.toDoubleOrNull()?.takeIf { it.isFinite() } else null

    private fun JsonElement?.stringField(): String =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trimLegacy().orEmpty()

    private fun JsonElement?.field(): String {
        val primitive = this as? JsonPrimitive ?: return ""
        if (primitive.isString) return primitive.content.trimLegacy()
        if (!jsonNumber.matches(primitive.content)) return ""
        val number = primitive.content.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return ""
        // The old client sees JSON numbers as JavaScript Number values, including exponent-form input.
        val normalized = BigDecimal.valueOf(number).stripTrailingZeros()
        return if (number == 0.0 || abs(number) in 1e-6..<1e21) {
            normalized.toPlainString()
        } else {
            normalized.toString().lowercase()
        }
    }

    private fun String.trimLegacy(): String = replace(edgeWhitespace, "")
}
