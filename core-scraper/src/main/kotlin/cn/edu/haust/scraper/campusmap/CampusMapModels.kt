package cn.edu.haust.scraper.campusmap

import kotlinx.serialization.Serializable

@Serializable
enum class MapCampusId(val id: String, val shortLabel: String, val fullName: String, val assetFile: String) {
    KAIYUAN("kaiyuan", "开元", "河南科技大学开元校区", "map/kaiyuan-campus.json"),
    XIYUAN("xiyuan", "西苑", "河南科技大学西苑校区", "map/xiyuan-campus.json"),
}

@Serializable
data class CampusBuildingPoi(
    val id: String,
    val name: String,
    val category: String,
    val height: Double,
    val lng: Double,
    val lat: Double,
    val campusId: MapCampusId,
    val badge: String = "",
    val desc: String = "",
    val isPoi: Boolean = false,
)

object CampusMapCatalog {
    val categoryLabels: Map<String, String> = mapOf(
        "teaching" to "教学楼",
        "lab" to "实验/中心",
        "library" to "图书馆",
        "dorm" to "学生公寓",
        "dining" to "食堂餐厅",
        "sports" to "体育场馆",
        "admin" to "会议/行政",
        "bath" to "澡堂/浴池",
        "express" to "快递站点",
        "charger" to "充电桩",
        "gate" to "校门出入口",
        "other" to "其他设施",
    )

    val kaiyuanExtraPois: List<CampusBuildingPoi> = listOf(
        CampusBuildingPoi("poi-bath-qianyuan", "乾园浴池", "bath", 12.0, 112.423986, 34.602348, MapCampusId.KAIYUAN, "10:00-21:00", "营业 10:00–21:00（冬季 20:30 / 夏季 21:00 停止发钥匙）；需在入口圈存机圈存浴资（与嘉园不通用），有插座可带吹风机。", true),
        CampusBuildingPoi("poi-bath-jiayuan", "嘉园浴池", "bath", 12.0, 112.40935, 34.60488, MapCampusId.KAIYUAN, "10:00-21:00", "营业 10:00–21:00；有锁柜需 20 元现金押金，无锁柜可自带锁；需在入口圈存机圈存浴资（与乾园不通用），可自带吹风机。", true),
        CampusBuildingPoi("poi-bath-jingyuan", "菁园楼内浴室", "bath", 12.0, 112.4130, 34.5975, MapCampusId.KAIYUAN, "大白U帮", "菁园 1–14 号楼每栋一楼均设有浴室，使用「大白U帮」App 充值预约（最低充值 30 元，余额可退）。", true),
        CampusBuildingPoi("poi-express-jiayuan", "嘉园快递点", "express", 10.0, 112.41085, 34.60418, MapCampusId.KAIYUAN, "极兔", "代收：极兔（全科大）。位于嘉园 12 号楼附近。", true),
        CampusBuildingPoi("poi-express-jingyuan6", "菁园6号楼快递点", "express", 10.0, 112.41297, 34.59718, MapCampusId.KAIYUAN, "申通", "代收：申通（地址填写菁园 / 嘉园 / 科大）。", true),
        CampusBuildingPoi("poi-express-jingyuan11", "菁园11号楼快递点", "express", 10.0, 112.414053, 34.596929, MapCampusId.KAIYUAN, "京东/顺丰", "代收：京东（地址写科大 / 菁园）、顺丰（地址写菁园）。", true),
        CampusBuildingPoi("poi-express-qianyuan-street", "乾园商业街快递点", "express", 10.0, 112.42270, 34.60305, MapCampusId.KAIYUAN, "圆通/中通等", "代收：圆通、中通、韵达、丹鸟、邮政、京东（嘉园 / 乾园）、顺丰（科大 / 嘉园 / 菁园）。", true),
        CampusBuildingPoi("poi-express-qianyuan-cabin", "乾园小木屋快递点", "express", 10.0, 112.42365, 34.60312, MapCampusId.KAIYUAN, "申通", "位于乾园商业街东侧；代收：申通（地址填写科大 / 嘉园 / 乾园）。", true),
        CampusBuildingPoi("poi-gate-north", "开元校区北门", "gate", 8.0, 112.415912, 34.610098, MapCampusId.KAIYUAN, "主校门", "开元大道 263 号主校门，机动车与访客预约主出入口。", true),
        CampusBuildingPoi("poi-gate-small-north", "开元校区小北门", "gate", 8.0, 112.411445, 34.607468, MapCampusId.KAIYUAN, "", "紧邻嘉园生活区，步行、骑行与外卖快捷通道。", true),
        CampusBuildingPoi("poi-gate-west", "开元校区西门", "gate", 8.0, 112.409011, 34.60046, MapCampusId.KAIYUAN, "", "靠近菁园与嘉园西侧，人员快捷出入口。", true),
        CampusBuildingPoi("poi-lost-jiayuan", "嘉园失物招领（学区之家）", "other", 10.0, 112.410719, 34.604723, MapCampusId.KAIYUAN, "失物招领", "位于嘉园 10 号楼二楼「学区之家」，开放时间：周一至周五 8:00–18:00。", true),
        CampusBuildingPoi("poi-lost-jingyuan", "菁园失物招领（农科1号楼116）", "other", 10.0, 112.414462, 34.599767, MapCampusId.KAIYUAN, "失物招领", "位于农科 1 号楼 116 室，开放时间：周一至周日 8:00–18:00。", true),
        CampusBuildingPoi("poi-lost-qianyuan", "乾园失物招领（一站式服务中心）", "other", 10.0, 112.422179, 34.601926, MapCampusId.KAIYUAN, "失物招领", "位于乾园 8 号楼一楼「一站式服务中心」，开放时间：周一至周日 7:00–22:00。", true),
        CampusBuildingPoi("poi-hall-net", "网络信息中心服务大厅", "other", 12.0, 112.415134, 34.608489, MapCampusId.KAIYUAN, "校园网", "位于开元校区图书馆二楼，可现场办理校园网缴费、账号与一卡通相关业务。", true),
        CampusBuildingPoi("poi-hall-jiayuan", "嘉园一卡通自助服务大厅", "other", 10.0, 112.40935, 34.604618, MapCampusId.KAIYUAN, "一卡通", "位于嘉园餐厅一楼，支持一卡通自助领款、补卡与挂失等服务。", true),
        CampusBuildingPoi("poi-deyuan-compound", "科大·德园", "dorm", 14.0, 112.42095, 34.60855, MapCampusId.KAIYUAN, "教工区", "位于开元校区东北角（西区/东区/南区），含河科大附属幼儿园、社区卫生服务站与德园充电桩。", true),
        CampusBuildingPoi("poi-jiayuan-17", "嘉园17号楼", "dorm", 18.0, 112.40985, 34.60332, MapCampusId.KAIYUAN, "新公寓", "嘉园新建学生公寓楼（位于贾谊路南侧、自强路与程颐路之间）。", true),
        CampusBuildingPoi("poi-jingyuan-15", "菁园15号楼", "dorm", 18.0, 112.41578, 34.59738, MapCampusId.KAIYUAN, "新宿舍", "菁园新建学生宿舍（中建八局菁园 15/16 号学生宿舍项目）。", true),
        CampusBuildingPoi("poi-jingyuan-16", "菁园16号楼", "dorm", 18.0, 112.41598, 34.59688, MapCampusId.KAIYUAN, "新宿舍", "菁园新建学生宿舍（中建八局菁园 15/16 号学生宿舍项目）。", true),
        CampusBuildingPoi("poi-pe-college", "体育学院", "teaching", 16.0, 112.41635, 34.59895, MapCampusId.KAIYUAN, "", "位于开元南操场西侧、新体育馆旁。", true),
        CampusBuildingPoi("poi-longmen-lab", "龙门实验室", "lab", 18.0, 112.41055, 34.59795, MapCampusId.KAIYUAN, "科研平台", "河南省重点科创平台，位于开元校区南部牡丹大道侧。", true),
        CampusBuildingPoi("poi-life-science", "生命科学馆", "lab", 16.0, 112.41199, 34.59987, MapCampusId.KAIYUAN, "", "位于开元校区医学院南侧立柱入口处、篮球场北侧。", true),
        CampusBuildingPoi("poi-jiayuan-plaza", "嘉园广场", "other", 2.0, 112.41026, 34.60452, MapCampusId.KAIYUAN, "", "位于嘉园餐厅东侧的校园活动广场。", true),
        CampusBuildingPoi("poi-badminton-hall", "风雨操场 / 羽毛球馆", "sports", 14.0, 112.40718, 34.60302, MapCampusId.KAIYUAN, "", "开元校区西侧体育运动区室内场馆，紧邻嘉园田径场。", true),
        CampusBuildingPoi("poi-intl-edu", "国际教育学院", "teaching", 16.0, 112.41578, 34.60885, MapCampusId.KAIYUAN, "", "位于开元校区图书馆东侧、博学路旁。", true),
        CampusBuildingPoi("poi-fitness-center", "体质健康检测中心", "sports", 14.0, 112.41395, 34.60815, MapCampusId.KAIYUAN, "", "位于开元校区图书馆/会议中心南侧、博学路旁，负责学生体测相关服务。", true),
    )

    val xiyuanExtraPois: List<CampusBuildingPoi> = listOf(
        CampusBuildingPoi("poi-xiyuan-gate-north-south", "西苑北院南门", "gate", 8.0, 112.36668, 34.66454, MapCampusId.XIYUAN, "主校门", "西苑路 48 号北院主校门（紧邻西苑天桥），与南院隔西苑路相对。", true),
        CampusBuildingPoi("poi-xiyuan-gate-north-north", "西苑北院北门", "gate", 8.0, 112.36685, 34.66732, MapCampusId.XIYUAN, "", "位于郑青路侧、10 号楼北侧，北院北侧出入口。", true),
        CampusBuildingPoi("poi-xiyuan-gate-south-north", "西苑南院北门", "gate", 8.0, 112.36820, 34.66389, MapCampusId.XIYUAN, "主校门", "西苑南院沿西苑路正门（平面图标注为南门、高德标注为北门），正对玉兰路、国旗广场与 3 号楼。", true),
        CampusBuildingPoi("poi-xiyuan-gate-south-south", "西苑南院南门", "gate", 8.0, 112.36582, 34.66018, MapCampusId.XIYUAN, "", "位于联盟路侧、体育馆南侧，紧邻南门菜鸟驿站。", true),
        CampusBuildingPoi("poi-xiyuan-overpass", "西苑人行天桥", "gate", 8.0, 112.36633, 34.66456, MapCampusId.XIYUAN, "南北院通道", "横跨西苑路连接南院（7 号楼旁）与北院（北院南门旁）的快捷步行天桥。", true),
        CampusBuildingPoi("poi-xiyuan-bath-south", "西苑澡堂", "bath", 12.0, 112.366549, 34.660787, MapCampusId.XIYUAN, "南院浴池", "位于西苑南院 4 号公寓楼北侧、3 号公寓楼南侧，支持校园一卡通或扫码洗浴。", true),
        CampusBuildingPoi("poi-xiyuan-express-49", "科大49号菜鸟驿站", "express", 10.0, 112.36581, 34.66414, MapCampusId.XIYUAN, "菜鸟驿站", "位于 7 号楼西北侧、西苑人行天桥南侧（科大 49 号菜鸟驿站）。", true),
        CampusBuildingPoi("poi-xiyuan-express-west", "菜鸟驿站（西苑西侧）", "express", 10.0, 112.36549, 34.66468, MapCampusId.XIYUAN, "菜鸟驿站", "位于西苑路北侧、10 号公寓楼西南侧沿街驿站。", true),
        CampusBuildingPoi("poi-xiyuan-lab-north", "北苑实验楼群", "lab", 14.0, 112.36662, 34.66635, MapCampusId.XIYUAN, "", "西苑北苑实验楼群（1 号楼与 10 号楼、齿轮制造工程实验室之间）。", true),
        CampusBuildingPoi("poi-xiyuan-lab-south", "南苑实验楼群", "lab", 14.0, 112.36725, 34.66025, MapCampusId.XIYUAN, "", "西苑南苑实验楼群（1/2 号公寓楼南侧、田径场西南侧）。", true),
        CampusBuildingPoi("poi-xiyuan-flag-plaza", "国旗广场", "other", 16.0, 112.36768, 34.66254, MapCampusId.XIYUAN, "", "位于 3 号楼北侧、玉兰路南端中轴，西苑南院国旗广场。", true),
        CampusBuildingPoi("poi-xiyuan-taiji-plaza", "太极拳广场", "sports", 6.0, 112.36679, 34.66354, MapCampusId.XIYUAN, "", "位于露天游泳池南侧，晨练与太极拳活动广场。", true),
        CampusBuildingPoi("poi-xiyuan-snack-street", "青滇路小吃街", "dining", 10.0, 112.36821, 34.66603, MapCampusId.XIYUAN, "小吃街", "西苑北院东侧青滇路沿街小吃街，夜宵与特色小吃聚集地。", true),
        CampusBuildingPoi("poi-xiyuan-girls-dorm", "西苑女生宿舍区", "dorm", 18.0, 112.36635, 34.66065, MapCampusId.XIYUAN, "", "西苑南院 4/5/6 号女生公寓楼区，紧邻西苑澡堂。", true),
        CampusBuildingPoi("poi-xiyuan-express-south-south", "菜鸟驿站（南院南门）", "express", 10.0, 112.36605, 34.66035, MapCampusId.XIYUAN, "菜鸟驿站", "位于西苑南院体育馆南侧、南门门卫旁（高德地图实测标注）。", true),
        CampusBuildingPoi("poi-xiyuan-express-south-ne", "菜鸟驿站（南院东北角）", "express", 10.0, 112.37025, 34.66345, MapCampusId.XIYUAN, "菜鸟驿站", "位于西苑南院东北角、网球场东侧，方便 2/8 号楼与东侧宿舍区取件。", true),
        CampusBuildingPoi("poi-xiyuan-charger-north", "北院充电桩", "charger", 10.0, 112.36745, 34.66638, MapCampusId.XIYUAN, "北院", "位于西苑北院 10 号楼南侧停车处东侧、北苑餐厅北侧。", true),
        CampusBuildingPoi("poi-xiyuan-service-south", "南院商业服务区", "other", 10.0, 112.36661, 34.66128, MapCampusId.XIYUAN, "超市/开水/营业厅", "集中分布移动营业厅、理发店、超市与开水房，位于 3 号公寓楼西侧、南院食堂南侧。", true),
    )

    private val prefixRegex = Regex("""^(?:开元|西苑|景华)(?:校区)?""")
    private val normalizeRegex = Regex("""[\s\-－—()（）【】\[\]教学号楼]+""")
    private val qianyuanDormRegex = Regex("""^乾园\d+号楼$""")
    private val jingyuanDormRegex = Regex("""^菁园\d+号楼$""")
    private val jingyuanFourBedRegex = Regex("""^菁园(3|6|10|11)号楼$""")

    private val buildingTipsMap: Map<String, String> = mapOf(
        "图书馆" to "二楼设网络信息中心服务大厅；阅览室座位无需预约、无人即可入座，馆内校园网免费。",
        "公教4教学楼" to "考研自习室：4-301 / 4-302 / 4-305 多媒体教室（每间约 266 座）。",
        "公教5教学楼" to "考研自习室：5-502 多媒体教室（约 200 座）。",
        "校医院" to "大学生普通门诊可按规定报销，就诊请携带校园一卡通与医保凭证。",
        "嘉园餐厅" to "一楼设一卡通自助服务大厅；餐厅免费覆盖校园 Wi-Fi，支持一卡通或扫码付款。",
        "菁园餐厅" to "原第二学生食堂；餐厅免费覆盖校园 Wi-Fi，支持一卡通或二维码付款。",
        "乾元餐厅" to "餐厅免费覆盖校园 Wi-Fi，支持一卡通或二维码付款。",
        "嘉园1号楼" to "六人间 · 上床下桌；网口 100M，寝室电费在入口刷卡机充值，空调电费在「我i科大」充值。",
        "嘉园2号楼" to "六人间 · 上下铺 · 独卫；网口 100M，寝室电费入口刷卡机充值，空调电费「我i科大」充值。",
        "嘉园3号楼" to "四人间 · 上床下桌 · 独卫；网口 100M，寝室电费入口刷卡机充值，空调电费「我i科大」充值。",
        "嘉园4号楼" to "四人间 · 上床下桌 · 独卫；网口 100M，寝室电费入口刷卡机充值，空调电费「我i科大」充值。",
        "嘉园5号楼" to "六人间 · 上床下桌；网口 100M，寝室电费在入口刷卡机充值，空调电费在「我i科大」充值。",
        "嘉园6号楼" to "六人间 · 上下铺 · 独卫；网口 100M，寝室电费入口刷卡机充值，空调电费「我i科大」充值。",
        "嘉园7号楼" to "六人间 · 上下铺 · 独卫；网口 100M，寝室电费入口刷卡机充值，空调电费「我i科大」充值。",
        "嘉园8号楼" to "六人间 · 上下铺 · 独卫；网口 100M，寝室电费入口刷卡机充值，空调电费「我i科大」充值。",
        "嘉园9号楼" to "六人间 · 上下铺 · 独卫；网口 100M，寝室电费入口刷卡机充值，空调电费「我i科大」充值。",
        "嘉园10号楼" to "四人间 · 上床下桌 · 独卫；二楼设嘉园失物招领「学区之家」（周一至周五 8:00–18:00）。",
        "嘉园11号楼" to "四人间 · 上床下桌 · 独卫；网口 100M，寝室电费入口刷卡机充值，空调电费「我i科大」充值。",
        "嘉园12号楼" to "四人间 · 上床下桌 · 独卫；楼下附近设有嘉园极兔快递点。",
    )

    /** 按建筑名称返回来自 HAUST-guide 的楼栋实用功能说明 */
    fun getBuildingGuideTip(name: String): String {
        val trimmed = name.trim()
        buildingTipsMap[trimmed]?.let { return it }
        if (qianyuanDormRegex.matches(trimmed)) {
            val extra = if (trimmed == "乾园8号楼") "一楼设「一站式服务中心」与失物招领（7:00–22:00）；" else ""
            return "${extra}六人间 · 上下铺 · 独卫；千兆 1000M 网口，1/5 层有自动售货机，寝室与空调电费均可在「我i科大」充值。"
        }
        if (jingyuanDormRegex.matches(trimmed)) {
            val fourBed = jingyuanFourBedRegex.matches(trimmed)
            val extra = when (trimmed) {
                "菁园6号楼" -> "楼下有申通快递点；"
                "菁园11号楼" -> "楼下有京东/顺丰快递点；"
                else -> ""
            }
            return "$extra${if (fourBed) "四人间 · 上床下桌 · 独卫" else "六人间"}；每栋一楼设浴室（「大白U帮」预约），网口 100M。"
        }
        return ""
    }

    /**
     * Match a classroom building name (e.g. "开元公教1" / "公教1教学楼" / "工科2号楼")
     * against a list of campus building POIs for bidirectional map <-> classroom linkage.
     */
    fun matchBuilding(query: String, candidates: List<CampusBuildingPoi>): CampusBuildingPoi? {
        val raw = query.trim()
        if (raw.isEmpty()) return null
        val cleaned = raw.replace(prefixRegex, "").trim()
        val normQuery = cleaned.replace(normalizeRegex, "").lowercase()
        if (normQuery.isEmpty()) return null

        candidates.firstOrNull { it.name.equals(raw, ignoreCase = true) || it.name.equals(cleaned, ignoreCase = true) }
            ?.let { return it }

        return candidates.firstOrNull { poi ->
            val normPoi = poi.name.replace(prefixRegex, "").replace(normalizeRegex, "").lowercase()
            normPoi == normQuery || normPoi.contains(normQuery) || normQuery.contains(normPoi)
        }
    }
}
