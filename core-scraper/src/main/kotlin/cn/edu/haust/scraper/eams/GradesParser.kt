package cn.edu.haust.scraper.eams

import cn.edu.haust.scraper.model.ScrapeResult
import org.jsoup.nodes.Element

object GradesParser {
    private const val STAGE = "eams.grades"
    private val emptyGrades = Regex("""(?:暂无|没有|无)(?:相关|任何|课程)?成绩(?:记录|数据)?[。.!！]?""")
    private val missingValues = setOf("", "-", "--", "—", "暂无", "未公布", "未录入", "未录成绩", "待发布")
    private val retakeMarker = Regex("""重修|重考|补考""")
    private val scoreAnnotation = Regex("""\s*[(（](?:重修|重考|补考)[)）]\s*$""")
    private val failMarker = Regex("""不及格|不合格|未通过|不通过|未达标|缺考|旷考|作弊""")
    private val passMarker = Regex("""优秀|良好|中等|合格|及格|通过|达标""")
    private val summaryRowMarker = Regex("""^(?:总计|合计|总学分|平均学分绩点|在校汇总|统计)[:：]?""")

    fun parse(
        html: String,
        pageUrl: String? = null,
        fetchedAtEpochMs: Long = System.currentTimeMillis(),
    ): ScrapeResult<GradesSummary> = parseEamsPage(html, pageUrl, STAGE) { doc ->
        for (table in doc.select("table")) {
            val rows = table.tableRows()
            val headerIndex = rows.indexOfFirst { row ->
                val headers = row.cells().map(Element::text)
                headers.field("课程名称", "课程名") >= 0 && headers.field("学分", "课程学分") >= 0 &&
                    headers.scoreColumn() >= 0
            }
            if (headerIndex >= 0) {
                return@parseEamsPage parseRows(rows.drop(headerIndex + 1), rows[headerIndex].cells().map(Element::text),
                    doc.semesterName(), fetchedAtEpochMs)
            }
        }
        if (doc.body().ownText().let(emptyGrades::matches) ||
            doc.body().children().any { emptyGrades.matches(it.text()) }
        ) {
            ScrapeResult.TrustedEmpty(fetchedAtEpochMs)
        } else {
            parseError(STAGE, "Grade table not found")
        }
    }

    private fun List<String>.scoreColumn() =
        field("最终成绩", "最终", "总评成绩", "总评", "课程成绩", "成绩", "成绩等级", "得分")

    private fun parseRows(
        rows: List<Element>,
        header: List<String>,
        pageSemester: String,
        fetchedAtEpochMs: Long,
    ): ScrapeResult<GradesSummary> {
        val courseNameColumn = header.field("课程名称", "课程名")
        val creditsColumn = header.field("学分", "课程学分")
        val scoreColumn = header.scoreColumn()
        val finalScoreColumn = header.field("最终成绩", "最终")
        val totalScoreColumn = header.field("总评成绩", "总评")
        val codeColumn = header.field("课程代码", "课程编号", "课程号", "课程序号")
        val semesterColumn = header.field("学年学期", "学年 - 学期", "学年-学期", "学期", "开课学期")
        val gpaColumn = header.field("绩点", "课程绩点", "学分绩点", "GPA")
        val categoryColumn = header.field("课程类别", "课程性质", "课程类型", "类别", "性质")
        val statusColumn = header.field("是否通过", "是否及格", "成绩状态", "通过状态", "状态")
        val retakeColumn = header.field("是否重修", "重修")
        val items = mutableListOf<GradeItem>()
        var passedCount = 0
        var failedCount = 0
        val minRequiredCols = maxOf(courseNameColumn, creditsColumn, scoreColumn, finalScoreColumn, totalScoreColumn) + 1
        for (row in rows) {
            val cellElements = row.cells()
            val cells = cellElements.map(Element::text)
            val rowText = cells.joinToString("")
            if (rowText.isBlank() || cells == header || isEmptyTableMessage(rowText) || emptyGrades.matches(rowText)) continue
            val hasColspan = cellElements.any { (it.attr("colspan").toIntOrNull() ?: 1) > 1 }
            if ((cells.size < minRequiredCols && summaryRowMarker.containsMatchIn(rowText)) ||
                (hasColspan && (cells.size < header.size || summaryRowMarker.containsMatchIn(rowText)))
            ) continue

            val courseName = cells.valueAt(courseNameColumn)
            val credits = cells.valueAt(creditsColumn).finiteNumber()?.takeIf { it >= 0 }
            val gpaText = cells.valueAt(gpaColumn)
            val gpa = gpaText.finiteNumber()?.takeIf { it >= 0 }
            if (cells.size != header.size || courseName.isBlank() || credits == null ||
                gpa == null && gpaText !in missingValues
            ) return parseError(STAGE, "Invalid grade row")

            val rawFinal = cells.valueAt(finalScoreColumn)
            val rawTotal = cells.valueAt(totalScoreColumn)
            val score = if (finalScoreColumn >= 0 && totalScoreColumn >= 0) {
                if (rawFinal.isNotBlank() && rawFinal !in missingValues) rawFinal else rawTotal
            } else {
                cells[scoreColumn]
            }
            val numericScore = score.replace(scoreAnnotation, "").finiteNumber()?.takeIf { it in 0.0..100.0 }
            val status = cells.valueAt(statusColumn)
            val passed = when {
                status == "否" || failMarker.containsMatchIn(status) -> false
                status == "是" || passMarker.containsMatchIn(status) -> true
                failMarker.containsMatchIn(score) -> false
                passMarker.containsMatchIn(score) -> true
                numericScore != null -> numericScore >= 60
                else -> null
            }
            if (passed == true) passedCount++
            if (passed == false) failedCount++
            items += GradeItem(
                courseCode = cells.valueAt(codeColumn),
                courseName = courseName,
                semester = cells.valueAt(semesterColumn).ifBlank { pageSemester },
                credits = credits,
                scoreText = score,
                numericScore = numericScore,
                gpa = gpa,
                category = cells.valueAt(categoryColumn),
                passed = passed ?: true,
                isRetake = cells.valueAt(retakeColumn) in setOf("是", "√", "1") || cells.indices.any { index ->
                    (index == scoreColumn || index == finalScoreColumn || index == totalScoreColumn ||
                        header[index] in setOf("成绩类型", "考试类型", "考核方式", "考试性质", "备注", "成绩标记", "是否重修", "重修")) &&
                        retakeMarker.containsMatchIn(cells[index]) && cells[index] !in setOf("非重修", "未重修")
                },
            )
        }
        if (items.isEmpty()) return ScrapeResult.TrustedEmpty(fetchedAtEpochMs)

        val graded = items.filter { it.credits > 0 && it.gpa != null }
        val gradedCredits = graded.sumOf { it.credits }
        val scores = items.mapNotNull { it.numericScore }
        val summary = GradesSummary(
            items = items,
            totalCredits = items.sumOf { it.credits },
            weightedGpa = if (gradedCredits > 0) graded.sumOf { it.credits * requireNotNull(it.gpa) } / gradedCredits else 0.0,
            averageScore = scores.takeIf { it.isNotEmpty() }?.average(),
            passedCount = passedCount,
            failedCount = failedCount,
        )
        return ScrapeResult.TrustedData(summary, fetchedAtEpochMs)
    }
}
