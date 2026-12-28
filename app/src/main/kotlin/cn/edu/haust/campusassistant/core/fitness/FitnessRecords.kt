package cn.edu.haust.campusassistant.core.fitness

import cn.edu.haust.campusassistant.feature.schedule.SchoolLocalStorage
import java.math.BigDecimal
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class FitnessMetric(val name: String, val value: String, val score: String = "", val level: String = "")

@Serializable
internal data class FitnessRecord(val year: String, val total: String, val level: String, val metrics: List<FitnessMetric>)

@Serializable
internal data class FitnessRecords(val capturedAt: Long, val records: List<FitnessRecord>) {
    fun save(store: SchoolLocalStorage?, owner: SchoolLocalStorage.Owner?): Boolean =
        store?.write(owner, CACHE_KEY, Json.encodeToString(this)) == true

    companion object {
        private const val CACHE_KEY = "fitness_scores"

        fun load(store: SchoolLocalStorage?, owner: SchoolLocalStorage.Owner?): FitnessRecords? =
            decode(store?.read(owner, CACHE_KEY))

        fun observe(store: SchoolLocalStorage?, owner: SchoolLocalStorage.Owner?) =
            store?.observe(owner, CACHE_KEY)?.map(::decode)

        private fun decode(raw: String?): FitnessRecords? =
            raw?.let { runCatching { Json.decodeFromString<FitnessRecords>(it) }.getOrNull() }
    }
}

internal object FitnessRecordParser {
    private val yearPattern = Regex("""20\d{2}\s*[-—~]\s*20\d{2}\s*学年|20\d{2}\s*年度?""")
    private val unitPattern = Regex("""[(（]\s*(cm|厘米|m|米|kg|公斤|千克|kg/m[²2]|ml|毫升|s|秒|次|个|分秒|分)\s*[)）]""", RegexOption.IGNORE_CASE)
    private val quantity = Regex("""^(-?\d+(?:\.\d+)?)\s*(cm|厘米|m|米|kg|公斤|千克|kg/m[²2]|ml|毫升|s|秒|次|个|分)?$""", RegexOption.IGNORE_CASE)
    private val units = linkedMapOf(
        "身高" to "cm", "体重" to "kg", "BMI" to "kg/m²", "肺活量" to "ml", "50米跑" to "秒",
        "坐位体前屈" to "cm", "立定跳远" to "cm", "引体向上" to "个", "仰卧起坐" to "个",
        "800米跑" to "秒", "1000米跑" to "秒", "附加分" to "分",
    )
    private val totals = Regex("总分|总成绩|总评|标准分|综合分")
    private val levels = Regex("不及格|优秀|良好|及格")
    private val numericPrefix = Regex("""^-?\d+(?:\.\d+)?(?:\s*(?:cm|厘米|m(?!l)|米|kg|公斤|千克|ml|毫升|s|秒|次|个))?""", RegexOption.IGNORE_CASE)
    private val endurancePrefix = Regex("""^\d{1,2}[:：'′分.]\d{1,2}["″秒]?|^\d{3}(?:\s*秒)?""")
    private val lineScore = Regex("""^(\d{1,3}(?:\.\d+)?)\s*分?$""")
    private val inlineScore = Regex("""(\d{1,3}(?:\.\d+)?)\s*分""")
    private val yearColumn = Regex("学年|年度|学期|年级")
    private val whitespace = Regex("""\s+""")

    // The portal exposes row-oriented, year-oriented, key/value and plain-text records.
    fun parse(tables: List<List<List<String>>>, lines: List<String>): List<FitnessRecord> {
        val year = lines.firstNotNullOfOrNull { yearPattern.find(it)?.value }?.replace(whitespace, "") ?: "最新体测"
        return tables.flatMap { parseTable(it, year) }.ifEmpty { listOfNotNull(parseText(lines, year)) }.distinct()
    }

    private fun parseTable(rows: List<List<String>>, year: String): List<FitnessRecord> {
        val header = rows.firstOrNull() ?: return emptyList()
        val yearIndex = header.indexOfFirst(yearColumn::containsMatchIn)
        val totalIndex = header.indexOfFirst(totals::containsMatchIn)
        val levelIndex = header.indexOfFirst { "等级" in it || "评定" in it }
        if (yearIndex >= 0 && (totalIndex >= 0 || header.any { name(it) in units })) {
            return rows.drop(1).mapNotNull { row ->
                val rowYear = row.at(yearIndex).takeIf(String::isNotBlank) ?: return@mapNotNull null
                val metrics = header.mapIndexedNotNull { index, label -> metric(label, row.at(index)) }
                record(rowYear, row.at(totalIndex), row.at(levelIndex), metrics)
            }
        }
        val itemIndex = header.indexOfFirst { "项目" in it || "测试项" in it || "指标" in it }
        val rawIndex = header.indexOfFirst { listOf("成绩", "实测", "原始", "数值").any(it::contains) }
        val scoreIndex = header.indexOfFirst { "得分" in it || "分数" in it || "标准分" in it }
        if (itemIndex >= 0 && (rawIndex >= 0 || scoreIndex >= 0 || levelIndex >= 0)) {
            var total = ""
            var level = ""
            val metrics = rows.drop(1).mapNotNull { row ->
                val label = row.at(itemIndex)
                if (totals.containsMatchIn(label) || "综合评定" in label) {
                    total = row.at(scoreIndex).ifBlank { row.at(rawIndex) }.ifBlank { total }
                    level = row.at(levelIndex).ifBlank { level }
                    null
                } else metric(label, row.at(rawIndex), row.at(scoreIndex), row.at(levelIndex), header.at(rawIndex))
            }
            return listOfNotNull(record(year, total, level, metrics))
        }
        val pairs = rows.flatMap { it.zipWithNext() }
        val total = pairs.firstOrNull { totals.containsMatchIn(it.first) && lineScore.matches(it.second) }?.second.orEmpty()
        val level = pairs.firstOrNull { ("等级" in it.first || "评定" in it.first) && levels.matches(it.second) }?.second.orEmpty()
        return listOfNotNull(record(year, total, level, pairs.mapNotNull { metric(it.first, it.second) }, true))
    }

    private fun parseText(lines: List<String>, year: String): FitnessRecord? {
        var total = ""
        var level = ""
        val metrics = mutableListOf<FitnessMetric>()
        val aliases = listOf("50米", "800米", "1000米", "体重指数", "1分钟仰卧起坐", "一分钟仰卧起坐")
        lines.forEachIndexed { index, line ->
            val next = lines.at(index + 1)
            if (total.isEmpty()) {
                totals.find(line)?.let {
                    total = lineScore.matchEntire(line.substring(it.range.last + 1).trimStart(' ', '：', ':').ifBlank { next })
                        ?.groupValues?.get(1).orEmpty()
                }
            }
            if (level.isEmpty() && ("等级" in line || "综合评定" in line)) {
                level = (levels.find(line) ?: levels.matchEntire(next))?.value.orEmpty()
            }
            val label = (aliases + units.keys).filter(line::startsWith).maxByOrNull(String::length) ?: return@forEachIndexed
            val rest = line.substring(label.length).trim()
            val annotation = unitPattern.find(rest)?.takeIf { it.range.first == 0 }?.value.orEmpty()
            val inline = rest.removePrefix(annotation).trimStart(' ', '：', ':')
            val regex = if (name(label) in setOf("800米跑", "1000米跑")) endurancePrefix else numericPrefix
            val value = regex.find(inline.ifBlank { next }) ?: return@forEachIndexed
            val after = if (inline.isNotBlank()) inline.substring(value.range.last + 1).trim() else lines.at(index + 2)
            val score = (if (inline.isNotBlank()) inlineScore.find(after) else lineScore.matchEntire(after))
                ?.groupValues?.get(1)?.takeIf { (it.toDoubleOrNull() ?: 121.0) <= 120 }.orEmpty()
            metric(label, value.value, score, levels.find(after)?.value.orEmpty(), annotation)?.let(metrics::add)
        }
        return record(year, total, level, metrics, true)
    }

    private fun record(
        year: String, total: String, level: String, metrics: List<FitnessMetric>, requireMetrics: Boolean = false,
    ): FitnessRecord? {
        val score = lineScore.matchEntire(total)?.groupValues?.get(1).orEmpty()
        val items = metrics.distinctBy(FitnessMetric::name)
        if (requireMetrics && items.size < 2 && (items.isEmpty() || score.isEmpty())) return null
        if (items.isEmpty() && score.isEmpty()) return null
        return FitnessRecord(year, score.ifBlank { "—" }, levels.find(level)?.value.orEmpty(), items)
    }

    private fun metric(label: String, raw: String, score: String = "", level: String = "", header: String = ""): FitnessMetric? {
        val name = name(label)
        if (name !in units || (raw.firstOrNull()?.let { it.isDigit() || it == '-' } != true && score.isBlank())) return null
        if (raw in setOf("-", "--", "—") && score.isBlank()) return null
        val normalized = quantity.matchEntire(raw)?.let { match ->
            val digits = match.groupValues[1]
            val value = digits.toDouble()
            val unit = match.groupValues[2].ifBlank {
                (unitPattern.find(label) ?: unitPattern.find(header))?.groupValues?.get(1).orEmpty()
            }
            val meters = unit.equals("m", true) || unit == "米" || (unit.isEmpty() &&
                ((name == "身高" && value in 1.0..2.5) || (name == "立定跳远" && value in 0.8..3.5)))
            val clock = digits.takeIf { name in setOf("800米跑", "1000米跑") && unit in setOf("", "分秒") }
                ?.let { Regex("""(\d{1,2})\.([0-5]\d)""").matchEntire(it) }?.takeIf { it.groupValues[1].toInt() < 16 }
            when {
                meters && name in setOf("身高", "立定跳远") -> BigDecimal(digits).movePointRight(2).stripTrailingZeros().toPlainString() + " cm"
                clock != null -> clock.groupValues[1] + ":" + clock.groupValues[2]
                else -> digits + " " + unit.ifBlank { units.getValue(name) }
            }
        } ?: raw
        return FitnessMetric(name, normalized, lineScore.matchEntire(score)?.groupValues?.get(1).orEmpty(), levels.find(level)?.value.orEmpty())
    }

    private fun name(value: String): String {
        val clean = value.replace(unitPattern, "").replace(whitespace, "").trimEnd('：', ':')
            .removePrefix("1分钟").removePrefix("一分钟")
        return when (clean.uppercase()) {
            "体重指数", "BMI" -> "BMI"
            "50米", "800米", "1000米" -> clean + "跑"
            else -> clean
        }
    }

    private fun List<String>.at(index: Int) = getOrNull(index).orEmpty().trim()
}
