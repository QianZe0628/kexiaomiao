package cn.edu.haust.campusassistant.feature.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellRouteDispatchTest {
    @Test
    fun returnsNullForBlankOrNullRoutes() {
        assertNull(resolveShellRoute(null))
        assertNull(resolveShellRoute(""))
        assertNull(resolveShellRoute("   "))
    }

    @Test
    fun resolvesShortcutAndTileRoutesWithQueriesOrPaths() {
        assertEquals(ShellRouteTarget.CHARGERS, resolveShellRoute("chargers"))
        assertEquals(ShellRouteTarget.CHARGERS, resolveShellRoute("chargers?from=tile"))
        assertEquals(ShellRouteTarget.SCHEDULE, resolveShellRoute("schedule"))
        assertEquals(ShellRouteTarget.SCHEDULE, resolveShellRoute("schedule/today"))
        assertEquals(ShellRouteTarget.SCHEDULE, resolveShellRoute("courses"))
        assertEquals(ShellRouteTarget.ELECTIVES, resolveShellRoute("electives"))
        assertEquals(ShellRouteTarget.ELECTIVES, resolveShellRoute("course_selection"))
        assertEquals(ShellRouteTarget.GRADES, resolveShellRoute("grades"))
        assertEquals(ShellRouteTarget.GRADES, resolveShellRoute("academics"))
        assertEquals(ShellRouteTarget.EXAMS, resolveShellRoute("exams"))
        assertEquals(ShellRouteTarget.EXAMS, resolveShellRoute("exam"))
        assertEquals(ShellRouteTarget.EVALUATION, resolveShellRoute("evaluation"))
        assertEquals(ShellRouteTarget.EVALUATION, resolveShellRoute("evaluate"))
        assertEquals(ShellRouteTarget.NOTICES, resolveShellRoute("notices"))
        assertEquals(ShellRouteTarget.NOTICES, resolveShellRoute("notice"))
        assertEquals(ShellRouteTarget.MENTORS, resolveShellRoute("mentors"))
        assertEquals(ShellRouteTarget.STUDY, resolveShellRoute("chaoxing"))
        assertEquals(ShellRouteTarget.STUDY, resolveShellRoute("study"))
        assertEquals(ShellRouteTarget.RESOURCES, resolveShellRoute("resources"))
        assertEquals(ShellRouteTarget.PROFILE, resolveShellRoute("profile"))
        assertEquals(ShellRouteTarget.PROFILE, resolveShellRoute("settings"))
    }

    @Test
    fun fallsBackToHomeForUnknownRoute() {
        assertEquals(ShellRouteTarget.HOME, resolveShellRoute("unknown_route"))
        assertEquals(ShellRouteTarget.HOME, resolveShellRoute("HOME"))
    }
}
