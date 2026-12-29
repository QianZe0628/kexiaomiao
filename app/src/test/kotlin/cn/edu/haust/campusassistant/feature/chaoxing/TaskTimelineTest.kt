package cn.edu.haust.campusassistant.feature.chaoxing

import cn.edu.haust.scraper.chaoxing.ChaoxingExam
import cn.edu.haust.scraper.chaoxing.ChaoxingParser
import cn.edu.haust.scraper.chaoxing.ChaoxingWork
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskTimelineTest {
    private val at = LocalDateTime.of(2026, 12, 31, 22, 0)
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun relativeTimeCountsDownFromSyncAndCrossesExactThresholds() {
        val work = ChaoxingWork("work", "course", "class", "报告", "物理", "剩余3小时20分钟", "待提交", true, url = "")
        val source = listOf(work)
        val stamp = at + 4312
        val timeline = TaskTimeline(source, emptyList(), emptyList(), stamp)
        val tasks = ChaoxingParser.buildTodos(source, emptyList(), now = stamp)
        val boundary = stamp + 20 * MINUTE_MS
        assertEquals(1L, timeline.nextTick(boundary - 1))
        assertNull(timeline.critical(tasks.single(), boundary - 1))
        assertEquals(boundary + CRITICAL_DDL_MS, timeline.critical(tasks.single(), boundary)?.at)
        assertEquals(180, timeline.active(tasks, boundary).single().minutes)
        assertTrue(timeline.active(tasks, boundary + CRITICAL_DDL_MS).isEmpty())
        val archive = taskArchives(ChaoxingTodoFilter.WORK, emptyList(), timeline, boundary + CRITICAL_DDL_MS, source, emptyList(), emptyList())
        assertEquals("已截止", archive.single().rows.single().status)
    }

    @Test fun examTransitionsFromWaitingToActiveToEndedAcrossNewYear() {
        val exam = ChaoxingExam("final", "course", "class", "测验", "实验", "2026-12-31 23:00 至 2027-01-01 00:30", "待考", false, false, url = "")
        val timeline = TaskTimeline(emptyList(), listOf(exam), emptyList(), at)
        val tasks = ChaoxingParser.buildTodos(emptyList(), listOf(exam), now = at)
        val start = at + 60 * MINUTE_MS
        val end = start + 90 * MINUTE_MS
        assertTrue(timeline.critical(tasks.single(), at)!!.opens)
        assertEquals(start, timeline.critical(tasks.single(), at)?.at)
        assertEquals(90, timeline.active(tasks, start).single().minutes)
        assertFalse(timeline.critical(tasks.single(), start)!!.opens)
        assertEquals(end, timeline.critical(tasks.single(), start)?.at)
        assertTrue(timeline.active(tasks, end).isEmpty())
    }
}
