package cn.edu.haust.campusassistant.feature.electives

import cn.edu.haust.campusassistant.feature.academics.PublicElectiveBucketId
import cn.edu.haust.campusassistant.feature.academics.PublicElectiveCalculator
import cn.edu.haust.scraper.eams.CourseItem
import java.text.Normalizer

data class HaustOnlineElectiveEntry(
    val code: String,
    val name: String,
    val category: String,
    val platform: String,
    val credits: Double,
)

data class ElectiveSlot(
    val weekday: Int,
    val periods: List<Int>,
    val weeks: Set<Int>,
    val room: String,
)

data class ElectiveCourse(
    val lessonId: String,
    val no: String,
    val code: String,
    val name: String,
    val credits: Double,
    val teachers: String,
    val category: String,
    val publicBucket: PublicElectiveBucketId?,
    val isPublicElective: Boolean,
    val campus: String,
    val remark: String,
    val scheduleText: String,
    val slots: List<ElectiveSlot>,
    val isOnline: Boolean,
    val onlineLabel: String,
    val limitCount: Int?,
    val stdCount: Int?,
    val elected: Boolean,
    val scheduled: Boolean? = null,
    val preElected: Boolean = false,
    val fromOtherRound: Boolean = false,
    val teachClass: String = "",
    val weeks: String = "",
    val courseId: String = "",
    val limitGrade: String = "",
    val limitMajors: String = "",
    val limitAdminclasses: String = "",
)

/**
 * 河科大官方线上公选课目录（超星 / 智慧树，共 130 门纯静态公开元数据）及 4 级线上识别与冲突检测（对齐 PR #40）。
 */
object HaustOnlineElectives {
    val entries: List<HaustOnlineElectiveEntry> = listOf(
        HaustOnlineElectiveEntry("6111001", "带您走进西藏", "人文社科类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111015", "逻辑学导论", "人文社科类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111018", "影视鉴赏", "艺体教育类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111026", "声光影的内心感动：电影视听语言", "人文社科类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111039", "漫画艺术欣赏与创作", "艺体教育类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111041", "艺术鉴赏", "艺体教育类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111043", "情绪管理", "心理健康类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111045", "幸福心理学", "心理健康类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111047", "大学生就业指导", "就业指导类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111048", "职业生涯提升", "就业指导类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111052", "创新创业大赛赛前特训", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111057", "创业人生", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111058", "敦煌的艺术", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111059", "走进故宫", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111075", "中原文化（文学篇）", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111077", "孙子兵法中的思维智慧", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111103", "音乐鉴赏", "艺体教育类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111105", "“非遗”之首——昆曲经典艺术欣赏", "艺体教育类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111115", "领导力与高效能组织", "就业指导类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111118", "成功求职六步走", "就业指导类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111124", "商业计划书制作与演示", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111140", "思辨与创新", "创新创业类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111154", "管理百年", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111166", "对话诺奖大师", "人文社科类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111167", "园林艺术概论", "艺术教育类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111169", "宋崇导演教你拍摄微电影", "人文社科类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111170", "人工智能与信息社会", "自然科学类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111175", "无人机设计导论", "自然科学类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111184", "人力资源招聘与选拔", "就业指导类", "超星", 3.0),
        HaustOnlineElectiveEntry("6111190", "实验安全你我他", "自然科学类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111204", "中华水文化", "人文社科类", "智慧树", 1.5),
        HaustOnlineElectiveEntry("6111218", "《道德经》的智慧启示", "人文社科类", "智慧树", 2.5),
        HaustOnlineElectiveEntry("6111221", "品三国，论领导艺术", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111230", "批判性思维", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111231", "纺织非遗：让世界读懂中国之美", "艺术教育类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111233", "丝绸之路上的民族", "人文社科类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111239", "生态文明——撑起美丽中国梦", "自然科学类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111243", "华人的心理、行为与文化", "人文社科类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111276", "中华传统文化之戏曲瑰宝", "艺术教育类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111301", "脑洞大开背后的创新思维", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111302", "人力资源管理：基于创新创业视角", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111303", "创新、发明与专利实务", "创新创业类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111338", "解码国家安全", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111352", "书法鉴赏", "艺体教育类", "超星", 2.5),
        HaustOnlineElectiveEntry("6111353", "戏曲鉴赏", "艺体教育类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111354", "艺术导论", "艺体教育类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111357", "魅力科学", "自然科学类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111359", "女性学：女性精神在现代社会中的挑战", "人文社科类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111372", "文艺复兴:欧洲由衰及盛的转折点", "人文社科类", "超星", 1.5),
        HaustOnlineElectiveEntry("6111383", "机器的征途：空天科技", "自然科学类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111396", "中医养生学", "自然科学类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111397", "探寻中国茶：一片树叶的传奇之旅", "人文社科类", "超星", 1.5),
        HaustOnlineElectiveEntry("6111399", "突发事件及自救互救", "自然科学类", "超星", 1.5),
        HaustOnlineElectiveEntry("6111419", "法律与社会", "人文社科类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111429", "《诗经》导读", "人文社科类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111434", "大学美育", "艺术教育类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111454", "美学原理", "艺术教育类", "超星", 1.5),
        HaustOnlineElectiveEntry("6111456", "美术鉴赏", "艺体教育类", "智慧树", 2.5),
        HaustOnlineElectiveEntry("6111457", "戏剧鉴赏", "艺体教育类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111458", "舞蹈鉴赏", "艺体教育类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111469", "走进西方音乐", "艺体教育类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111482", "古埃及文明", "人文社科类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111502", "中国戏曲剧种鉴赏", "艺术教育类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111511", "健康与健康能力", "艺体教育类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111534", "公共治理与非政府组织", "人文社科类", "超星", 1.5),
        HaustOnlineElectiveEntry("6111545", "“性”福好“孕”课堂：妊娠与分娩", "自然科学类", "智慧树", 1.5),
        HaustOnlineElectiveEntry("6111550", "运动康复——守护关节健康", "艺体教育类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111582", "中华文化才艺", "艺体教育类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111590", "拉美文化", "人文社科类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111597", "生命安全与救援", "自然科学类", "超星", 1.5),
        HaustOnlineElectiveEntry("6111600", "恋爱心理学", "心理健康类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111602", "毒品危害与防范", "心理健康类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111623", "人工智能与科学之美", "自然科学类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111632", "辐射与防护", "自然科学类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111648", "改革开放与新时代", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111666", "说说员工与老板的那些事", "就业指导类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111667", "精益——大学生创新与创业", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111678", "大学生安全文化", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111679", "你不知道的毒品真相", "自然科学类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111685", "人工智能与国家安全", "人文社科类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111686", "公务员考试理论与实践", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111689", "做自己的心理压力调节师", "心理健康类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111707", "网络空间安全概论", "自然科学类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111713", "前沿科学与创新", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111716", "创新创业：核心技能与行动地图", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111717", "初入职场必备技能", "就业指导类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111718", "大学生创业法律服务", "创新创业类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111720", "心理健康：自我认知与情绪管理", "心理健康类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111723", "园林花卉文化与鉴赏", "艺体教育类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111725", "鸿蒙系统应用开发基础知识", "自然科学类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111753", "国家安全教育", "人文社科类", "超星", 2.0),
        HaustOnlineElectiveEntry("6111759", "创新设计梦工场", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111766", "我从地球来", "自然科学类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111779", "创新创业实战", "创新创业类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111780", "花儿", "艺术教育类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111782", "大学生朋辈心理辅导", "心理健康类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111790", "无人驾驶车辆", "自然科学类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111800", "人工智能安全与伦理", "人文社科类", "超星", 1.0),
        HaustOnlineElectiveEntry("6111803", "跨文化认知与文明互鉴：伊朗", "人文社科类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111806", "化学与中国文明", "自然科学类", "超星", 1.5),
        HaustOnlineElectiveEntry("6111807", "微生物星球", "自然科学类", "超星", 0.5),
        HaustOnlineElectiveEntry("6111808", "AI赋能科研全流程", "自然科学类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111809", "毒品与艾滋病预防", "自然科学类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111810", "生态文明通识", "自然科学类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111811", "脂肪的秘密——认识肥胖与健康", "自然科学类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111812", "健康中国我行动—传统体育养生篇", "艺体教育类", "智慧树", 1.5),
        HaustOnlineElectiveEntry("6111813", "中华传统文化趣味谈", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111814", "国学与国学前沿", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111815", "中国非物质文化遗产", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111816", "文化遗产保护与研究概论", "人文社科类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111817", "组织行为与领导力", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111818", "国际金融风云与智慧投资", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111819", "普通话水平测试", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111820", "趣读财务报表", "人文社科类", "智慧树", 1.0),
        HaustOnlineElectiveEntry("6111821", "可持续金融", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111822", "解读经济学密码", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111823", "金融资产定价", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111824", "西方经济学面面观", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111825", "客户关系管理", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111826", "商业伦理与社会责任", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111827", "商业伦理与职业道德", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111828", "“戏”说民商法", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111829", "经济外交", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111830", "低空政策与法规", "人文社科类", "智慧树", 1.5),
        HaustOnlineElectiveEntry("6111831", "乡村旅游与休闲农业", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111832", "乡村经营理论与实务", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111833", "社会保险", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111834", "中国传世名画鉴赏", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111835", "中国石窟艺术", "人文社科类", "智慧树", 2.0),
        HaustOnlineElectiveEntry("6111836", "舞蹈鉴赏——领略西部少数民族舞蹈之美", "人文社科类", "智慧树", 1.0),
    )

    private val byCode = entries.associateBy { normalizeCode(it.code) }
    private val byName = entries.associateBy { normalizeName(it.name) }
    private val onlineRegex = Regex(
        "线上|网课|网络课|网络教学|慕课|MOOC|超星|尔雅|智慧树|知到|雨课堂|翻转课堂|在线学习|在线开放|线上线下|自主学习",
        RegexOption.IGNORE_CASE,
    )
    private val emptyRoomRegex = Regex("^(无|待定|暂无|[-—]+|不排教室)$")
    private val onlineCodeRegex = Regex("^6111\\d{3}$")

    private fun normalizeCode(v: String) = Normalizer.normalize(v, Normalizer.Form.NFKC).trim().lowercase()
    private fun normalizeName(v: String) = Normalizer.normalize(v, Normalizer.Form.NFKC)
        .lowercase()
        .replace(Regex("""[\s:：—–\-《》“”"'()（）,，。.、；;]"""), "")

    fun lookup(code: String, name: String): HaustOnlineElectiveEntry? =
        if (code.isBlank()) byName[normalizeName(name)] else byCode[normalizeCode(code)]

    private fun isPhysicalRoom(room: String): Boolean {
        val t = room.trim()
        return t.isNotEmpty() && !emptyRoomRegex.matches(t) && !onlineRegex.containsMatchIn(t)
    }

    fun detectOnline(
        code: String,
        name: String,
        category: String,
        remark: String,
        scheduleText: String,
        rooms: List<String>,
        isPublicElective: Boolean,
        scheduled: Boolean? = null,
        hasSlots: Boolean = false,
        teachers: String = "",
        teachClass: String = "",
    ): Pair<Boolean, String> {
        val hasPhysical = rooms.any(::isPhysicalRoom)
        val hit = lookup(code, name)
        if (hit != null) {
            return true to if (hasPhysical) "线上线下" else "线上 · ${hit.platform}"
        }
        val combined = listOf(name, category, teachClass, remark, scheduleText).plus(rooms).joinToString(" ")
        val match = onlineRegex.find(combined)?.value
        if (match != null) {
            return when {
                hasPhysical || match == "线上线下" -> true to "线上线下"
                Regex("超星|尔雅", RegexOption.IGNORE_CASE).containsMatchIn(match) -> true to "线上 · 超星"
                Regex("智慧树|知到", RegexOption.IGNORE_CASE).containsMatchIn(match) -> true to "线上 · 智慧树"
                match in setOf("引进在线", "在线公选", "在线课程") -> true to "线上课程"
                else -> true to match
            }
        }
        if (!hasPhysical && onlineCodeRegex.matches(code.trim())) return true to "线上课程"
        if (!hasPhysical && !hasSlots && teachers.isBlank() && scheduled != true && isPublicElective) {
            return true to "线上 · 无实体教室"
        }
        return false to ""
    }

    /** 检测选修课与当前课表的周次×星期×节次冲突（纯线上课免冲突）。 */
    fun findConflict(course: ElectiveCourse, existing: List<CourseItem>): String? {
        if (course.isOnline && course.onlineLabel != "线上线下") return null
        if (course.slots.isEmpty() || existing.isEmpty()) return null
        for (slot in course.slots) {
            for (item in existing) {
                if (item.dayOfWeek != slot.weekday || item.startPeriod <= 0) continue
                val itemPeriods = (item.startPeriod..item.endPeriod).toSet()
                if (slot.periods.none { it in itemPeriods }) continue
                val weekOverlap = slot.weeks.isEmpty() || item.weeks.isEmpty() || slot.weeks.any { it in item.weeks }
                if (weekOverlap) {
                    return "与《${item.name}》周${"一二三四五六日"[slot.weekday - 1]}第${item.startPeriod}-${item.endPeriod}节冲突"
                }
            }
        }
        return null
    }
}
