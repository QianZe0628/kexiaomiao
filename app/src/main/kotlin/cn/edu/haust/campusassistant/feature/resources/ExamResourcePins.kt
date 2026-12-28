package cn.edu.haust.campusassistant.feature.resources

import cn.edu.haust.campusassistant.feature.academics.ExamOccurrence
import cn.edu.haust.campusassistant.feature.academics.examOccurrences
import cn.edu.haust.scraper.eams.ExamItem
import cn.edu.haust.scraper.resources.ResourceItem
import java.text.Normalizer

internal data class ExamResourcePin(val occurrence: ExamOccurrence, val matches: List<ResourceItem>)

internal fun examResourcePins(
    exams: List<ExamItem>,
    resources: List<ResourceItem>,
    now: Long,
): List<ExamResourcePin> {
    val indexed = resources.map { resource ->
        val course = normalize(resource.course)
        val aliases = resource.aliases.map(::normalize).filter(String::isNotEmpty)
        IndexedResource(resource, course, aliases, normalize(resource.title), (aliases + course).mapNotNull(::family).toSet())
    }
    return examOccurrences(exams)
        .filter { it.isUpcoming(now) }
        .map { occurrence -> occurrence to normalize(occurrence.exam.courseName) }
        .filter { (_, name) -> name.isNotEmpty() }
        .distinctBy { (_, name) -> name }
        .map { (occurrence, target) ->
            val targetFamily = family(target)
            val matches = indexed.mapNotNull { item ->
                val score = when {
                    item.course == target || target in item.aliases -> 92
                    targetFamily != null && targetFamily in item.families -> 86
                    strongMatch(target, item.course) || item.aliases.any { strongMatch(target, it) } -> 76
                    target.length >= 3 && target !in genericTerms && target in item.title -> 68
                    else -> return@mapNotNull null
                }
                val examBonus = if (item.resource.examRelevant) 4 else 0
                val reviewBonus = if (reviewType.containsMatchIn(item.resource.materialType)) 3 else 0
                item.resource to score + examBonus + reviewBonus
            }.sortedWith(compareByDescending<Pair<ResourceItem, Int>> { it.second }.thenByDescending { it.first.publishedAt })
            ExamResourcePin(occurrence, matches.map { it.first })
        }
}

private data class IndexedResource(
    val resource: ResourceItem,
    val course: String,
    val aliases: List<String>,
    val title: String,
    val families: Set<Int>,
)

private val bracketNotes = Regex("""\([^)]*\)|\[[^\]]*\]|【[^】]*】""")
private val termTags = Regex("""\b20\d{2}\s*[-/~—–]\s*20\d{2}(?:\s*[-/~—–]\s*[123])?\b|\b20\d{2}\s*(?:春|秋|夏|冬|上|下)?(?:学期)?\b|第[一二三四1234]学期""")
private val separators = Regex("""[-_·•:：、，,。/\\\s]+""")
private val suffixes = listOf(
    Regex("""(?:ⅰ|ⅱ|ⅲ|ⅳ|ⅴ|ⅵ|iv|iii|ii|i)$""") to "",
    Regex("""[一二三四五六上中下]$""") to "",
    Regex("""([\u4e00-\u9fa5])[abcd][1-4]?$""") to "$1",
    Regex("""([\u4e00-\u9fa5])[1-6]$""") to "$1",
)
private val reviewType = Regex("期末|真题|重点|复习")
private val genericTerms = setOf(
    "大学", "基础", "导论", "概论", "原理", "技术", "实验", "实践", "设计", "工程", "系统",
    "课程", "综合", "专题", "通识", "选修", "必修", "上", "下", "一", "二", "三", "四",
)

private fun normalize(raw: String): String {
    var name = Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase()
        .replace(bracketNotes, " ").replace(termTags, " ").replace(separators, "")
    repeat(6) {
        val previous = name
        for ((pattern, replacement) in suffixes) {
            val stripped = name.replace(pattern, replacement)
            if (stripped.length >= 2) name = stripped
        }
        if (name == previous) return name
    }
    return name
}

private fun strongMatch(a: String, b: String): Boolean {
    val (shorter, longer) = if (a.length <= b.length) a to b else b to a
    return shorter.length >= 2 && shorter !in genericTerms && shorter in longer &&
        (shorter.length >= 3 || shorter.length.toDouble() / longer.length >= 0.45)
}

private fun family(name: String): Int? {
    if (name.length < 2 || name in genericTerms) return null
    val exact = families.indexOfFirst { name in it }
    if (exact >= 0) return exact
    return families.indexOfFirst { terms -> terms.any { it.length >= 4 && strongMatch(name, it) } }
        .takeIf { it >= 0 }
}

private val families = listOf(
    listOf("高等数学", "高数", "微积分", "工科数学分析"),
    listOf("线性代数", "线代", "工程数学线性代数"),
    listOf("概率论与数理统计", "概率论", "概率统计", "数理统计"),
    listOf("大学物理", "大物", "普通物理"),
    listOf("大学英语", "大英", "大学英语四六级", "大学英语四级", "大学英语六级", "英语四级", "英语六级", "cet4", "cet6", "四六级"),
    listOf("工程制图", "画法几何及工程制图", "画法几何与工程制图", "画法几何", "机械制图", "工图", "工程图学"),
    listOf("c语言程序设计", "c语言", "程序设计基础", "高级语言程序设计"),
    listOf("数据结构", "数据结构与算法"),
    listOf("计算机组成原理", "计组", "计算机组成与结构"),
    listOf("操作系统", "计算机操作系统"),
    listOf("计算机网络", "计网"),
    listOf("数据库原理", "数据库系统原理", "数据库系统概论", "数据库"),
    listOf("电路原理", "电路分析", "电路", "电工电子技术", "电工学"),
    listOf("模拟电子技术", "模电", "模拟电路"),
    listOf("数字电子技术", "数电", "数字逻辑", "数字电路"),
    listOf("理论力学", "理力"),
    listOf("材料力学", "材力"),
    listOf("机械原理", "机原"),
    listOf("机械设计", "机设", "机械设计基础"),
    listOf("马克思主义基本原理", "马克思主义基本原理概论", "马原"),
    listOf("中国近现代史纲要", "近现代史纲要", "近代史", "史纲"),
    listOf("毛泽东思想和中国特色社会主义理论体系概论", "毛概"),
    listOf("习近平新时代中国特色社会主义思想概论", "习概", "习思"),
    listOf("思想道德与法治", "思想道德修养与法律基础", "思修"),
    listOf("离散数学", "离散"),
)
