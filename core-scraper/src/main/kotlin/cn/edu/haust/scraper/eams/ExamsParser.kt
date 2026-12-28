package cn.edu.haust.scraper.eams

import cn.edu.haust.scraper.model.ScrapeResult
import org.jsoup.nodes.Element

object ExamsParser {
    private const val STAGE = "eams.exams"
    private val emptyExams = Regex("""(?:暂无|没有)(?:相关|任何)?考试(?:安排|数据)?|无考试安排""")

    fun parse(
        html: String,
        pageUrl: String? = null,
        fetchedAtEpochMs: Long = System.currentTimeMillis(),
    ): ScrapeResult<List<ExamItem>> = parseEamsPage(html, pageUrl, STAGE) { doc ->
        for (table in doc.select("table")) {
            val rows = table.tableRows()
            val headerIndex = rows.indexOfFirst { row ->
                val headers = row.cells().map(Element::text)
                "考试批次" in headers && "课程名称" in headers
            }
            if (headerIndex >= 0) {
                return@parseEamsPage parseRows(rows.drop(headerIndex + 1), rows[headerIndex].cells().map(Element::text),
                    doc.semesterName(), fetchedAtEpochMs)
            }
        }
        if (emptyExams.containsMatchIn(doc.body().text())) {
            ScrapeResult.TrustedEmpty(fetchedAtEpochMs)
        } else {
            parseError(STAGE, "Exam table not found")
        }
    }

    private fun parseRows(
        rows: List<Element>,
        header: List<String>,
        pageSemester: String,
        fetchedAtEpochMs: Long,
    ): ScrapeResult<List<ExamItem>> {
        val exams = mutableListOf<ExamItem>()
        for (row in rows) {
            val cells = row.cells().map(Element::text)
            val rowText = cells.joinToString("")
            if (rowText.isBlank() || cells == header || isEmptyTableMessage(rowText) ||
                emptyExams.matches(rowText.trimEnd('。', '！', '.'))
            ) continue

            fun field(vararg names: String) = cells.valueAt(header.field(*names))
            val name = field("课程名称")
            if (cells.size != header.size || name.isBlank()) return parseError(STAGE, "Invalid exam row")
            val batch = field("考试批次")
            val code = field("课程序号", "课程代码", "课程编号")
            val date = field("考试日期", "日期")
            val time = field("考试安排", "考试时间")
            val room = field("考试地点", "考场", "考试教室")
            val seat = field("考场座位号", "座位号", "座位")
            val semester = field("学年学期", "学期").ifBlank { pageSemester }
            val id = row.attr("data-exam-id").ifBlank {
                listOf(semester, batch, code.ifBlank { name }, date, time).joinToString("|")
            }
            exams += ExamItem(id, name, date, time, room, seat, field("考试情况", "考试状态", "状态"), semester)
        }
        return if (exams.isEmpty()) ScrapeResult.TrustedEmpty(fetchedAtEpochMs)
        else ScrapeResult.TrustedData(exams, fetchedAtEpochMs)
    }
}
