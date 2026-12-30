package cn.edu.haust.campusassistant.feature.parcels

import cn.edu.haust.scraper.campusmap.MapCampusId
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

internal object ParcelParser {
    private val excluded = Regex(
        "验证码|校验码|动态码|登录|支付|密码|退款|退款码|寄件码|寄件凭证|退货码|优惠券|红包|口令|" +
            "已取走|已取件|已领取|取件成功|已签收|已失效|已过期|已取消|已出库",
    )
    private const val token = """(?:[A-Z0-9]{1,4}(?:-[A-Z0-9]{1,6}){1,3}|[A-Z]{0,3}[0-9]{4,8}[A-Z]?)(?![A-Z0-9*#•…-]|\.{2}|[.:/]\d|\s+\d{1,3}(?!\d)|[年月日时分点元])"""
    private val labeled = Regex(
        """(?:取件码|取货码|提货码|取件凭证|快递码|开柜码|开箱码|自提码|取包裹码|包裹码)[\s为是分别:【\[（(「]*($token(?:[、,\s/]+$token){0,9})""",
    )
    private val withCode = Regex(
        """(?:请)?凭(?:此码|码)?\s*[:【\[]?\s*($token)\s*[】\]]?\s*(?:到[^，,。]{1,24})?(?:取件|取货|领取包裹|开柜|提货)""",
    )
    private val shelf = Regex("""(?<![A-Z0-9*-])([A-Z]{0,2}\d{1,3}-\d{1,3}-\d{2,5})(?![A-Z0-9*…-]|\.{2})""")
    private val shelfExcluded = Regex("""运单|订单|尾号|电话|联系|单号|点击查看|\*""")
    private val separators = Regex("""[、,\s/]+""")
    private val longNumber = Regex("""\d{9,}""")
    private val date = Regex("""20\d\d-\d{1,2}-\d{1,2}|(?:0?[1-9]|1[0-2])-(?:0?[1-9]|[12]\d|3[01])""")
    private val serviceNumber = Regex("""95\d{3,4}""")
    private val dashes = Regex("[–—−_]")
    private val dashSpaces = Regex("""[ \t]*-[ \t]*""")
    private val shipment = Regex("您的(?:.{0,12})?(?:包裹|快递|快件)|已(?:到达?|存放|送达|放入|投递)|待领取|请(?:凭|及时领取|到)")
    private val trustedSignature = Regex(
        """【[^】]*(?:快递|驿站|菜鸟|淘宝|顺丰|京东|丰巢|中通|圆通|申通|韵达|极兔|邮政)[^】]*】""",
    )
    private val batchBoundary = Regex(
        """\r?\n+|(?=【[^】]*(?:快递|驿站|菜鸟|淘宝|顺丰|京东|丰巢|中通|圆通|申通|韵达|极兔|邮政)[^】]*】)""",
    )

    private fun normalized(message: String): String =
        Normalizer.normalize(message, Normalizer.Form.NFKC).uppercase(Locale.ROOT)
            .replace(dashes, "-").replace(dashSpaces, "-")

    fun codes(message: String): Set<String> {
        if (message.length > 4096) return emptySet()
        val text = normalized(message)
        if (excluded.containsMatchIn(text)) return emptySet()
        val result = linkedSetOf<String>()
        fun add(code: String) {
            if (result.size < 10 && code.length in 4..16 && code.any { it in '0'..'9' } &&
                !longNumber.matches(code.replace("-", "")) && !date.matches(code) &&
                !serviceNumber.matches(code) && "XX" !in code
            ) result.add(code)
        }
        labeled.findAll(text).forEach { match -> match.groupValues[1].split(separators).forEach(::add) }
        withCode.findAll(text).forEach { add(it.groupValues[1]) }
        if (result.isEmpty() && ("取件" in text || "待领取" in text) &&
            ("驿站" in text || "快递柜" in text) && !shelfExcluded.containsMatchIn(text)
        ) {
            shelf.findAll(text).forEach { add(it.groupValues[1]) }
        }
        return result
    }

    private fun station(text: String): String = when {
        "西苑" in text || "49号" in text || "南院南门" in text || "南院东北角" in text || "西苑天桥" in text -> when {
            "南门" in text || "体育馆" in text -> "西苑南门"
            "东北角" in text || "网球场" in text -> "西苑东北角"
            "西侧" in text || "10号" in text -> "西苑西侧"
            "49号" in text || "北院" in text || "天桥" in text -> "西苑北院"
            else -> "西苑"
        }
        "嘉园" in text -> "嘉园"
        "菁园11" in text || "菁11" in text -> "菁园11"
        "菁园6" in text || "菁6" in text -> "菁园6"
        "乾园" in text || "乾元" in text -> if ("小木屋" in text) "乾园小木屋" else "乾园"
        "开元" in text -> "开元"
        else -> ""
    }

    fun stationCampus(station: String): MapCampusId? {
        val norm = normalized(station)
        return when {
            "西苑" in norm || "南院" in norm || "北院" in norm || "49号" in norm -> MapCampusId.XIYUAN
            "开元" in norm || "嘉园" in norm || "菁园" in norm || "乾园" in norm || "乾元" in norm -> MapCampusId.KAIYUAN
            else -> null
        }
    }

    fun sampleSmsForCampus(campus: MapCampusId): String = when (campus) {
        MapCampusId.XIYUAN -> listOf(
            "【菜鸟驿站】您的包裹已到河科大西苑49号菜鸟驿站（天桥南侧），请凭取件码 8-3-2046 及时领取。",
            "【顺丰速运】您的快件已存放至西苑南门体育馆旁驿站，取件码 SF5192，请下课后顺路取件。",
        ).joinToString("\n")
        MapCampusId.KAIYUAN -> sampleParcelSms
    }

    private fun brand(text: String): String = when {
        "菜鸟" in text -> "菜鸟驿站"
        "淘宝" in text -> "淘宝物流"
        "顺丰" in text || "SF速运" in text -> "顺丰速运"
        "京东" in text || "JD快递" in text -> "京东快递"
        "丰巢" in text -> "丰巢"
        "极兔" in text -> "极兔速递"
        "中通" in text -> "中通快递"
        "圆通" in text -> "圆通速递"
        "申通" in text -> "申通快递"
        "韵达" in text -> "韵达快递"
        "邮政" in text -> "中国邮政"
        else -> ""
    }

    fun parsePaste(input: String): List<LocalParcel> =
        input.split(batchBoundary).map(String::trim).filter(String::isNotEmpty)
            .flatMap { text ->
                val normalized = normalized(text)
                val brand = brand(normalized)
                if (!trustedSignature.containsMatchIn(text) &&
                    !(shipment.containsMatchIn(normalized) &&
                        (brand.isNotBlank() || station(normalized).isNotBlank() || "驿站" in normalized || "快递柜" in normalized))
                ) emptyList() else parseMessage(text, brand)
            }.distinctBy { it.station to it.code }

    fun parseNotification(packageName: String, message: String): List<LocalParcel> {
        val source = when (packageName) {
            "com.cainiao.wireless" -> "菜鸟驿站"
            "com.taobao.taobao" -> "淘宝物流"
            else -> return emptyList()
        }
        val text = normalized(message)
        return if (shipment.containsMatchIn(text) || trustedSignature.containsMatchIn(message)) {
            parseMessage(message, brand(text).ifBlank { source })
        } else emptyList()
    }

    private fun parseMessage(message: String, source: String): List<LocalParcel> {
        val station = station(normalized(message)).ifBlank { source.ifBlank { "未标注驿站" } }
        return codes(message).map { code -> LocalParcel(UUID.randomUUID().toString(), code, station, brand = source) }
    }
}

internal val sampleParcelSms = listOf(
    "【菜鸟驿站】您的包裹已到河科大开元乾园商业街菜鸟驿站，请凭取件码 12-3-4088、12-3-4089 及时领取。",
    "【顺丰速运】您的顺丰快件已存放至菁园11号楼快递点，取件码 SF6829，请下课后顺路取件。",
    "【京东快递】您的包裹已到嘉园驿站，请凭 6-2-1095 取件。",
).joinToString("\n")

