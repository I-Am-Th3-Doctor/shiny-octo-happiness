package dev.searchlight.lookout.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class InsetReportTest {
    private fun r(status: Boolean, ime: Boolean, fg: String?) = InsetReport(status, ime, fg, 0L)

    @Test fun noReportsFailsOpen() = assertEquals(true to false, InsetReport.combine(emptyList(), "app"))

    @Test fun fullScreenVideoHides() =
        assertEquals(false to false, InsetReport.combine(listOf(r(false, false, "yt"), r(false, false, "yt")), "yt"))

    @Test fun leavingTheVideoAppClearsTheRuleEvenWithoutNewReports() =
        assertEquals(true to false, InsetReport.combine(listOf(r(false, false, "yt"), r(false, true, "yt")), "launcher"))

    @Test fun oneWindowSeeingTheStatusBarWins() =
        assertEquals(true to false, InsetReport.combine(listOf(r(false, false, "a"), r(true, false, "a")), "a"))

    @Test fun keyboardUpIfAnyFreshReportSaysSo() =
        assertEquals(true to true, InsetReport.combine(listOf(r(true, false, "a"), r(true, true, "a")), "a"))

    @Test fun staleKeyboardFromAnotherAppIgnored() =
        assertEquals(true to false, InsetReport.combine(listOf(r(true, true, "chat"), r(true, false, "browser")), "browser"))
}
