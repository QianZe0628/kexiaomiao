package cn.edu.haust.scraper.eams

import cn.edu.haust.scraper.model.ScrapeResult
import java.text.Normalizer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

object CourseTableParser {
    private const val STAGE = "eams.timetable"
    private const val LAST_WEEK = 52
    private const val MAX_PERIOD = 20
    private val emptyCourses = Regex("""(?:暂无|没有)(?:相关|任何)?(?:课表|课程|实验)(?:安排|记录|数据)?|无课程安排|无实验安排""")
    private val unknownTime = Regex("""^(?:[-—]+|未安排|待安排|未排课|自主预约|待定|无固定节次)$""")
    private val coursePrefix = Regex("""^\[([^\]]+)\]\s*""")
    private val trailingSectionCode = Regex("""\s*[(（]\d{5,}(?:\.\d+)?[)）]\s*$""")
    private val sectionCodeInParens = Regex("""[(（](\d{5,})(?:\.\d+)?[)）]""")
    private val scriptMeta = { key: String ->
        Regex("""\baddInput\s*\(\s*[\w.$]+,\s*['"]${Regex.escape(key)}['"]\s*,\s*['"]?(\d+(?:\s*,\s*\d+)*)(?=['"\s,)])""")
    }
    private val idsInput = scriptMeta("ids")
    private val semesterInput = scriptMeta("semester.id")
    private val semesterAssignment = Regex("""\bsemester\.id\s*=\s*['"]?(\d+)\b""")
    private val jsString = """(?:"(?:\\[\s\S]|[^"\\])*"|'(?:\\[\s\S]|[^'\\])*')"""
    private val taskDefinition = """(?<task>[\w$]+)\s*=\s*new\s+TaskActivity\s*\("""
    private val tableDefinition = """new\s+(?:TaskTable|CourseTable)\s*\(|table\d+\.activities\s*=\s*(?:new\s+Array\s*\(|\[\s*\])"""
    private val scriptEvent = Regex(
        """//[^\r\n]*|/\*[\s\S]*?\*/|$jsString|""" +
            """\b(?:$taskDefinition|(?<table>$tableDefinition)|(?<unsupportedTask>new\s+TaskActivity\s*\()|""" +
            """unitCount\s*=\s*(?<units>\d+)\b|""" +
            """index\s*=\s*(?<index>\d+(?:\s*\*\s*unitCount\s*\+\s*\d+)?)\s*(?=[;\r\n\}]|$)|""" +
            """table\d+\.activities\s*\[\s*index\s*\]\s*(?:\[\s*table\d+\.activities\s*\[\s*index\s*\]\s*\.length\s*\]\s*=\s*|\.\s*push\s*\(\s*)(?<placed>[\w$]+)\b|""" +
            """(?<array>[\w$]+)\s*=\s*\[(?<teachers>\s*\{[^\]]*\}|\s*)\]\s*(?=[;\r\n]|$)|""" +
            """(?<teacherAlias>\w*[Tt]eachers)\s*=\s*(?<teacherSource>[\w$]+)\s*(?=[;\r\n]|$))""",
    )
    private val jsEscape = Regex("""\\(?:u([a-fA-F0-9]{4})|x([a-fA-F0-9]{2})|(\r\n|[\s\S]))""")
    private val jsTeacherName = Regex("""(?:\bname|['"]name['"])\s*:\s*($jsString)""")
    private val jsJoinExpr = Regex("""^([\w$]+)\s*\.\s*join\s*\(.*\)$""")
    private val bitmap = Regex("[01]{53}")
    private val dayToken = """[一二三四五六日天1-7]"""
    private val dayPattern = Regex("""^(?:(?:星期|礼拜|周)\s*)?($dayToken)$""")
    private val separator = """[\s,，、:：]"""
    private val rangeMark = """[-~～—–至]"""
    private val periodNumbers = """\d+(?:\s*$rangeMark\s*\d+)?(?:\s*[,，、]\s*\d+(?:\s*$rangeMark\s*\d+)?)*"""
    private val meetingPattern = Regex(
        """(?:星期|礼拜|周)\s*($dayToken)(?!\d)$separator*""" +
            """(?:[\[【(（]\s*([^\]】)）]+)[\]】)）]|((?:第\s*)?$periodNumbers\s*节)|""" +
            """((?:第\s*)?$periodNumbers)(?![\d\s]*周)(?=\s*$))""",
    )
    private val weekPattern = Regex("""(?:第\s*)?(\d+)(?:\s*$rangeMark\s*(\d+))?""")
    private val separators = Regex("""[,，、\s]+""")
    private val rangeSpacing = Regex("""\s*$rangeMark\s*""")
    private val sectionSeparator = Regex("""[;；\r\n]+""")

    fun extractMeta(html: String): EamsMeta = extractMeta(Jsoup.parse(html))

    fun parse(
        html: String,
        pageUrl: String? = null,
        fetchedAtEpochMs: Long = System.currentTimeMillis(),
    ): ScrapeResult<List<CourseItem>> = parseEamsPage(html, pageUrl, STAGE) { doc ->
        val script = doc.select("script").joinToString("\n") { it.data() }
        val scripted = parseActivities(script) ?: return@parseEamsPage parseError(STAGE, "Invalid TaskActivity timetable")
        val tables = doc.select("table").map(Element::tableRows)
        val theory = tables.firstOrNull { rows ->
            rows.firstOrNull()?.cells()?.map(Element::text)?.let { headers ->
                "任课教师" in headers && "学分" in headers && headers.any { "课程" in it }
            } == true
        }
        val theoryMeta = theory?.let(::parseTheoryMetadata).orEmpty()
        val courses = when {
            scripted.items.isNotEmpty() -> enrichWithTheoryMetadata(scripted.items, theoryMeta)
            theory != null -> parseTheoryRows(theory.drop(1), theory.firstOrNull()?.cells()?.map(Element::text).orEmpty())
                ?: return@parseEamsPage parseError(STAGE, "Invalid timetable row")
            else -> emptyList()
        }
        val experiments = parseExperiments(tables.filter { it !== theory }, doc)
            ?: return@parseEamsPage parseError(STAGE, "Invalid experiment timetable row")
        val merged = mergePeriods(courses + experiments)
        when {
            merged.isNotEmpty() -> ScrapeResult.TrustedData(merged, fetchedAtEpochMs)
            theory != null || scripted.recognized ||
                doc.selectFirst("table#courseTable, table.courseTable, table#TaskTable0")?.let { table ->
                    table.text().contains("星期一") && table.text().contains("星期日")
                } == true -> ScrapeResult.TrustedEmpty(fetchedAtEpochMs)
            else -> parseError(STAGE, "Timetable not found")
        }
    }

    private fun extractMeta(doc: Document): EamsMeta {
        val scripts = doc.select("script").joinToString("\n") { it.data() }
        fun value(selector: String) = doc.selectFirst(selector)?.let { element ->
            if (element.hasAttr("value")) element.attr("value") else element.text()
        }.orEmpty()

        val ids = value("input[name=ids], input#ids").ifBlank { idsInput.find(scripts)?.groupValues?.get(1).orEmpty() }
        val semester = value("""input#semesterCalendar_target, input[name="semester.id"], select[name="semester.id"] option[selected]""")
            .ifBlank { semesterInput.find(scripts)?.groupValues?.get(1).orEmpty() }
            .ifBlank { semesterAssignment.find(scripts)?.groupValues?.get(1).orEmpty() }
        return EamsMeta(
            ids = ids.replace(Regex("""\s+"""), ""),
            semesterId = semester,
            semesterName = doc.semesterName(),
            studentName = value("input[name=studentName], #studentName"),
            studentId = value("input[name=studentId], #studentId"),
        )
    }

    private data class ScriptTimetable(val items: List<CourseItem>, val recognized: Boolean)

    private fun parseActivities(script: String): ScriptTimetable? {
        val definitions = mutableMapOf<String, Pair<Int, CourseItem>>()
        val teachers = mutableMapOf<String, String>()
        val pending = mutableSetOf<Int>()
        val items = mutableListOf<CourseItem>()
        var unitCount: Int? = null
        var position: Pair<Int, Int>? = null
        var recognized = false
        for (event in scriptEvent.findAll(script)) {
            fun group(name: String) = event.groups[name]?.value
            val task = group("task")
            val units = group("units")
            val index = group("index")
            val placed = group("placed")
            val array = group("array")
            val teacherAlias = group("teacherAlias")
            when {
                group("unsupportedTask") != null -> return null
                group("table") != null -> recognized = true
                task != null -> {
                    val args = activityArguments(script, event.range.last + 1) ?: return null
                    val item = activity(args, teachers) ?: return null
                    definitions[task] = event.range.first to item
                    pending += event.range.first
                }
                units != null -> unitCount = units.toIntOrNull()?.takeIf { it in 1..MAX_PERIOD } ?: return null
                index != null -> position = activityPosition(index, unitCount)
                placed != null -> {
                    val (definition, item) = definitions[placed] ?: return null
                    val (day, period) = position ?: return null
                    pending -= definition
                    recognized = true
                    if (item.weeks.isNotEmpty()) items += item.copy(dayOfWeek = day, startPeriod = period, endPeriod = period)
                }
                array != null -> teachers[array] = teacherNames(group("teachers").orEmpty())
                teacherAlias != null -> teachers[teacherAlias] = teachers[group("teacherSource")].orEmpty()
            }
        }
        return if (pending.isEmpty()) ScriptTimetable(items, recognized) else null
    }

    private fun activityPosition(expression: String, unitCount: Int?): Pair<Int, Int>? {
        val parts = expression.replace(Regex("""\s+"""), "").split("*unitCount+")
        val index = parts.first().toIntOrNull() ?: return null
        val day: Int
        val period: Int
        if (parts.size == 2) {
            day = index
            period = parts[1].toIntOrNull() ?: return null
        } else {
            val units = unitCount ?: return null
            day = index / units
            period = index % units
        }
        return if (day in 0..6 && period in 0 until (unitCount ?: MAX_PERIOD)) day + 1 to period + 1 else null
    }

    // Split JavaScript arguments without evaluating any of the page's scripts.
    private fun activityArguments(script: String, start: Int): List<String>? {
        val args = mutableListOf<String>()
        var fieldStart = start
        var quote: Char? = null
        var depth = 0
        var i = start
        while (i < script.length) {
            val c = script[i]
            when {
                quote != null -> when (c) {
                    '\\' -> i++
                    quote -> quote = null
                    else -> Unit
                }
                c == '\'' || c == '"' -> quote = c
                c == ')' && depth == 0 -> return args + script.substring(fieldStart, i).trim()
                c in "([{" -> depth++
                c in ")]}" -> depth--
                c == ',' && depth == 0 -> {
                    args += script.substring(fieldStart, i).trim()
                    fieldStart = i + 1
                }
            }
            i++
        }
        return null
    }

    private fun activity(args: List<String>, teachers: Map<String, String>): CourseItem? {
        val values = args.map(::jsValue)
        val weekIndex = values.indexOfFirst(bitmap::matches)
        if (weekIndex < 5) return null
        val id = values[weekIndex - 4]
        val name = Jsoup.parse(values[weekIndex - 3]).text().replace(coursePrefix, "").trim()
        if (id.isBlank() || name.isBlank()) return null
        val code = sectionCodeInParens.find(id)?.groupValues?.get(1)
            ?: sectionCodeInParens.find(name)?.groupValues?.get(1)
            ?: ""
        val teacherArg = args[weekIndex - 5]
        val teacher = resolveTeacher(teacherArg, teachers)
        // Bit zero is the unused EAMS week-zero slot.
        val weeks = (1..LAST_WEEK).filter { values[weekIndex][it] == '1' }
        return CourseItem(id, name, teacher, values[weekIndex - 1], 0, 0, 0, weeks, weekText(weeks), code = code)
    }

    private fun resolveTeacher(teacherArg: String, teachers: Map<String, String>): String {
        val joinMatch = jsJoinExpr.matchEntire(teacherArg)
        if (joinMatch != null) {
            val base = joinMatch.groupValues[1]
            val candidates = buildList {
                add(base)
                if (base == "actTeacherName") add("actTeachers")
                if (base == "teacherName") {
                    add("teachers")
                    add("actTeachers")
                }
                if (base.endsWith("Name")) add("${base.removeSuffix("Name")}s")
            }
            return candidates.firstNotNullOfOrNull { key -> teachers[key]?.takeIf(String::isNotBlank) }.orEmpty()
        }
        if (".join(" in teacherArg) return ""
        return teachers[teacherArg] ?: if (teacherArg.startsWith("[")) teacherNames(teacherArg) else jsValue(teacherArg)
    }

    private fun teacherNames(raw: String): String =
        jsTeacherName.findAll(raw).map { jsValue(it.groupValues[1]) }.filter(String::isNotEmpty).distinct().joinToString("、")

    private fun jsValue(raw: String): String {
        if (raw == "null" || raw == "undefined") return ""
        if (raw.length < 2 || raw.first() !in "'\"" || raw.last() != raw.first()) return raw
        val value = jsEscape.replace(raw.substring(1, raw.lastIndex)) { match ->
            val hex = match.groupValues[1].ifEmpty { match.groupValues[2] }
            if (hex.isNotEmpty()) hex.toInt(16).toChar().toString()
            else when (val escaped = match.groupValues[3]) {
                "n", "r", "t" -> " "
                "\r", "\n", "\r\n" -> ""
                else -> escaped
            }
        }
        return Parser.unescapeEntities(value, false).trim()
    }

    private data class TheoryCourseMeta(
        val no: String,
        val code: String,
        val name: String,
        val teacher: String,
        val credits: Double?,
        val weeksText: String,
        val category: String,
    )

    private fun normMetaKey(value: String): String =
        normalize(value).replace(trailingSectionCode, "").lowercase().filterNot(Char::isWhitespace)

    private fun parseTheoryMetadata(rows: List<Element>): List<TheoryCourseMeta> {
        val header = rows.firstOrNull()?.cells()?.map(Element::text).orEmpty()
        val courseCol = header.field("课程", "课程名称", "课程名").takeIf { it >= 0 } ?: 1
        val teacherCol = header.field("任课教师", "教师").takeIf { it >= 0 } ?: 2
        val creditsCol = header.field("学分", "课程学分").takeIf { it >= 0 } ?: 3
        val weeksCol = header.field("起止周", "周次").takeIf { it >= 0 } ?: 7
        val categoryCol = header.field("课程类别", "类别", "课程性质").takeIf { it >= 0 } ?: 9
        val out = mutableListOf<TheoryCourseMeta>()
        for (row in rows.drop(1)) {
            val cells = row.cells().map { it.wholeText().trim() }
            if (cells.size < 12 || cells[0].isEmpty() || !cells[0].all(Char::isDigit)) continue
            val rawName = cells.valueAt(courseCol)
            val code = coursePrefix.find(rawName)?.groupValues?.get(1)?.trim().orEmpty()
            val name = rawName.replace(coursePrefix, "").trim()
            if (name.isBlank()) continue
            out += TheoryCourseMeta(
                no = cells[0],
                code = code,
                name = name,
                teacher = cells.valueAt(teacherCol),
                credits = cells.valueAt(creditsCol).finiteNumber(),
                weeksText = cells.valueAt(weeksCol),
                category = cells.valueAt(categoryCol),
            )
        }
        return out
    }

    private fun enrichWithTheoryMetadata(items: List<CourseItem>, theoryMeta: List<TheoryCourseMeta>): List<CourseItem> {
        if (theoryMeta.isEmpty()) return items
        val byCode = theoryMeta.filter { it.code.isNotBlank() }.associateBy { normMetaKey(it.code) }
        val byName = theoryMeta.associateBy { normMetaKey(it.name) }
        val matched = mutableSetOf<TheoryCourseMeta>()
        val enriched = items.map { item ->
            val meta = item.code.takeIf(String::isNotBlank)?.let { byCode[normMetaKey(it)] }
                ?: byName[normMetaKey(item.name)]
            if (meta != null) {
                matched += meta
                item.copy(
                    code = item.code.ifBlank { meta.code },
                    credits = item.credits ?: meta.credits,
                    category = item.category.ifBlank { meta.category },
                    teacher = item.teacher.ifBlank { meta.teacher },
                )
            } else {
                item
            }
        }
        val unscheduled = theoryMeta.filterNot { it in matched }.map { meta ->
            CourseItem(
                id = "theory:${meta.code.ifBlank { meta.no }}",
                name = meta.name,
                teacher = meta.teacher,
                room = "",
                dayOfWeek = 0,
                startPeriod = 0,
                endPeriod = 0,
                weeks = parseWeeks(meta.weeksText),
                weeksText = meta.weeksText,
                isExperiment = false,
                credits = meta.credits,
                code = meta.code,
                category = meta.category,
            )
        }
        return enriched + unscheduled
    }

    private fun parseTheoryRows(rows: List<Element>, header: List<String> = emptyList()): List<CourseItem>? {
        val courseCol = header.field("课程", "课程名称", "课程名").takeIf { it >= 0 } ?: 1
        val teacherCol = header.field("任课教师", "教师").takeIf { it >= 0 } ?: 2
        val creditsCol = header.field("学分", "课程学分").takeIf { it >= 0 } ?: 3
        val weeksCol = header.field("起止周", "周次").takeIf { it >= 0 } ?: 7
        val categoryCol = header.field("课程类别", "类别", "课程性质").takeIf { it >= 0 } ?: 9
        val items = mutableListOf<CourseItem>()
        var course: CourseItem? = null
        var weeks = ""
        for (row in rows) {
            val cells = row.cells().map { it.wholeText().trim() }
            val joined = cells.joinToString("")
            if (skipRow(joined) || "任课教师" in cells || "周次" in cells && "节次" in cells) continue
            val start = when {
                cells.size >= 12 && cells[0].all(Char::isDigit) && cells[0].isNotEmpty() -> {
                    val rawName = cells.valueAt(courseCol)
                    val code = coursePrefix.find(rawName)?.groupValues?.get(1)?.trim().orEmpty()
                    val name = rawName.replace(coursePrefix, "").trim()
                    if (name.isBlank()) return null
                    course = CourseItem(
                        cells[0],
                        name,
                        cells.valueAt(teacherCol),
                        "",
                        0,
                        0,
                        0,
                        emptyList(),
                        "",
                        credits = cells.valueAt(creditsCol).finiteNumber(),
                        code = code,
                        category = cells.valueAt(categoryCol),
                    )
                    weeks = cells.valueAt(weeksCol)
                    11
                }
                cells.size < 12 && course != null -> 0
                else -> return null
            }
            var i = start
            var scheduled = false
            while (i < cells.size) {
                var meetings = meetings(cells[i], weeks)
                if (meetings.isEmpty() && i + 1 < cells.size) {
                    val newWeeks = cells[i].ifBlank { weeks }
                    meetings = meetings(cells[i + 1], newWeeks)
                    if (meetings.isNotEmpty()) {
                        weeks = newWeeks
                        i++
                    }
                }
                i++
                if (meetings.isEmpty()) continue
                val roomCandidate = cells.valueAt(i)
                val hasNextMeeting = meetings(roomCandidate, weeks).isNotEmpty() ||
                    roomCandidate.isNotBlank() && parseWeeks(roomCandidate).isNotEmpty() &&
                    meetings(cells.valueAt(i + 1), roomCandidate).isNotEmpty()
                val room = if (hasNextMeeting) "" else roomCandidate.also { i++ }
                for (meeting in meetings) {
                    appendMeeting(items, requireNotNull(course).copy(room = room), meeting) || return null
                }
                scheduled = true
            }
            val scheduleCells = cells.drop(start).filter(String::isNotBlank)
            if (!scheduled) {
                if (!scheduleCells.all(unknownTime::matches)) return null
                course?.let { unsched ->
                    if (start == 11) {
                        items += unsched.copy(weeks = parseWeeks(weeks), weeksText = weeks)
                    }
                }
            }
        }
        return items
    }

    private data class Meeting(val day: Int, val periods: List<Int>, val weeksText: String)

    private fun meetings(text: String, fallbackWeeks: String): List<Meeting> =
        sectionSeparator.split(normalize(text)).flatMap { section ->
            var afterPrevious = 0
            meetingPattern.findAll(section).map { match ->
                val weeks = section.substring(afterPrevious, match.range.first).trim(' ', ',', '、', ':')
                afterPrevious = match.range.last + 1
                Meeting(
                    weekday(match.groupValues[1]),
                    parsePeriods(match.groupValues.drop(2).first(String::isNotEmpty)),
                    weeks.ifBlank { fallbackWeeks },
                )
            }.toList()
        }

    private fun appendMeeting(items: MutableList<CourseItem>, course: CourseItem, meeting: Meeting): Boolean {
        val weeks = parseWeeks(meeting.weeksText)
        if (meeting.periods.isEmpty() || weeks.isEmpty()) return false
        for (period in meeting.periods) {
            items += course.copy(
                dayOfWeek = meeting.day, startPeriod = period, endPeriod = period,
                weeks = weeks, weeksText = meeting.weeksText,
            )
        }
        return true
    }

    private fun parseExperiments(tables: List<List<Element>>, doc: Document): List<CourseItem>? {
        val items = mutableListOf<CourseItem>()
        for (rows in tables) {
            val headerIndex = rows.take(3).indexOfFirst { row ->
                val head = row.cells().map(Element::text)
                head.field("实验项目", "实验名称", "实验课程") >= 0 &&
                    head.field("实验地点", "实验室", "实验时间", "时间", "实验周次", "周次", "实验项目") >= 0 &&
                    head.size >= 2
            }
            if (headerIndex < 0) continue
            val header = rows[headerIndex].cells().map(Element::text)
            val remaining = IntArray(header.size)
            val spanning = Array(header.size) { "" }
            for (row in rows.drop(headerIndex + 1)) {
                val cells = row.cells()
                val text = cells.joinToString("") { it.text() }
                if (skipRow(text) || cells.map(Element::text) == header) continue
                val values = MutableList<String?>(header.size) { null }
                for (column in header.indices) {
                    if (remaining[column] > 0) {
                        values[column] = spanning[column]
                        remaining[column]--
                    }
                }
                var column = 0
                for (cell in cells) {
                    while (column < header.size && values[column] != null) column++
                    val colSpan = cell.attr("colspan").toIntOrNull()?.coerceIn(1, header.size) ?: 1
                    val rowSpan = cell.attr("rowspan").toIntOrNull()?.coerceAtLeast(1) ?: 1
                    if (column + colSpan > header.size) return null
                    repeat(colSpan) {
                        if (values[column] != null) return null
                        val value = cell.wholeText().trim()
                        values[column] = value
                        spanning[column] = value
                        remaining[column] = rowSpan - 1
                        column++
                    }
                }
                if (!appendExperiment(items, header.zip(values.map { it.orEmpty() }).toMap())) return null
            }
        }
        for (entry in doc.select(".experiment-list dl, #experimentList dl")) {
            val fields = entry.select("dt").mapNotNull { label ->
                label.nextElementSibling()?.takeIf { it.normalName() == "dd" }?.let { label.text() to it.wholeText().trim() }
            }.toMap()
            if (!appendExperiment(items, fields)) return null
        }
        return items
    }

    private fun appendExperiment(items: MutableList<CourseItem>, fields: Map<String, String>): Boolean {
        fun field(vararg names: String) = names.firstNotNullOfOrNull { fields[it]?.takeIf(String::isNotBlank) }.orEmpty()
        val rawCourse = field("课程名称", "实验课程", "所属课程")
        val course = rawCourse.replace(coursePrefix, "").trim()
        val project = field("实验项目", "实验名称", "项目名称")
        val name = when {
            project.isBlank() -> course
            course.isBlank() || course in project -> project
            else -> "$course · $project"
        }
        val batch = field("批号", "批次", "实验批次", "组号")
        val code = field("课程序号", "课程代码").ifBlank { coursePrefix.find(rawCourse)?.groupValues?.get(1).orEmpty() }
        val item = CourseItem(
            id = listOf("lab", code.ifBlank { course }, project, batch).joinToString("|"),
            name = name, teacher = field("指导教师", "实验教师", "任课教师"),
            room = field("实验地点", "实验室", "上课地点", "地点", "教室"),
            dayOfWeek = 0, startPeriod = 0, endPeriod = 0, weeks = emptyList(), weeksText = "", isExperiment = true,
            credits = field("学分").finiteNumber(),
        )
        val weeks = field("周次", "实验周次", "上课周次", "起止周")
        val dayText = normalize(field("星期", "实验星期", "上课星期", "星期几"))
        val periodText = field("节次", "实验节次", "上课节次")
        val timeText = field("实验时间", "上课时间", "排课时间", "时间", "实验安排")
        val separate = dayPattern.matchEntire(dayText)?.let { day ->
            Meeting(weekday(day.groupValues[1]), parsePeriods(periodText), weeks)
        }
        val parsed = meetings(timeText, weeks)
        val meetings = if (parsed.isEmpty() && separate != null && separate.periods.isNotEmpty()) listOf(separate) else parsed
        if (meetings.isEmpty()) {
            return listOf(dayText, periodText, timeText).all { it.isBlank() || unknownTime.matches(it) }
        }
        return name.isNotBlank() && meetings.all { appendMeeting(items, item, it) }
    }

    private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC).trim()

    private fun weekday(token: String): Int =
        token.toIntOrNull() ?: if (token == "天") 7 else "一二三四五六日".indexOf(token) + 1

    private fun parsePeriods(text: String): List<Int> =
        normalize(text).replace(Regex("""[第节\[\]()【】]"""), "").replace(rangeSpacing, "-")
            .split(separators).flatMap { numberRange(it, MAX_PERIOD) }.distinct().sorted()

    private fun parseWeeks(text: String): List<Int> {
        if (text.isBlank() || "全周" in text || "每周" in text) return (1..LAST_WEEK).toList()
        val normalized = normalize(text)
        if (!Regex("""^[\d第周单双\s,，、;；\[\]()【】~～—–至\-]+$""").matches(normalized)) return emptyList()
        return sectionSeparator.split(normalized).flatMap { part ->
            val groups = part.split(Regex("[,，、]+"))
            val trailingParity = groups.lastOrNull()?.let { group -> parity(group) }
            val sharedParity = trailingParity.takeIf { "周" !in groups.dropLast(1).joinToString("") }
            groups.flatMap { group ->
                val parity = parity(group) ?: sharedParity
                weekPattern.findAll(group).flatMap { range ->
                    val (first, last) = range.destructured
                    numberRange(if (last.isEmpty()) first else "$first-$last", LAST_WEEK).asSequence()
                }.filter { parity == null || it % 2 == parity }.toList()
            }
        }.distinct().sorted()
    }

    private fun parity(text: String): Int? = when {
        "单" in text && "双" !in text -> 1
        "双" in text && "单" !in text -> 0
        else -> null
    }

    private fun numberRange(text: String, max: Int): IntRange {
        val first = text.substringBefore('-').toIntOrNull() ?: return IntRange.EMPTY
        val last = text.substringAfter('-', text).toIntOrNull() ?: return IntRange.EMPTY
        return if (first in 1..max && last in first..max) first..last else IntRange.EMPTY
    }

    private fun skipRow(text: String): Boolean =
        text.isBlank() || isEmptyTableMessage(text) || emptyCourses.matches(text.trimEnd('。', '！', '.'))

    private fun weekText(weeks: List<Int>): String = weeks.joinToString(",")

    private fun mergePeriods(courses: List<CourseItem>): List<CourseItem> {
        val groups = courses.groupBy { it.copy(startPeriod = 0, endPeriod = 0, weeksText = "") }
        return groups.values.flatMap { group ->
            val merged = mutableListOf<CourseItem>()
            for (item in group.sortedBy { it.startPeriod }) {
                val previous = merged.lastOrNull()
                if (previous != null && item.startPeriod <= previous.endPeriod + 1) {
                    merged[merged.lastIndex] = previous.copy(endPeriod = maxOf(previous.endPeriod, item.endPeriod))
                } else {
                    merged += item
                }
            }
            merged
        }.sortedWith(compareBy(CourseItem::dayOfWeek, CourseItem::startPeriod, CourseItem::id))
    }
}
