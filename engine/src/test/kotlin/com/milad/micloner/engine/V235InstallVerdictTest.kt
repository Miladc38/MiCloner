package com.milad.micloner.engine

import com.milad.micloner.engine.InstallOutcome.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class V235InstallVerdictTest {
    @Test
    fun installedWinsOverAnyStatus() {
        assertEquals(Verdict.INSTALLED, InstallOutcome.verdict(1, "failure|", installedNow = true))
        assertEquals(Verdict.INSTALLED, InstallOutcome.verdict(6, "storage|INSTALL_FAILED_INSUFFICIENT_STORAGE", installedNow = true))
    }

    @Test
    fun cancelAndVagueFailuresAreNotInstalled() {
        assertEquals(Verdict.NOT_INSTALLED, InstallOutcome.verdict(3, "aborted|", false))
        assertEquals(Verdict.NOT_INSTALLED, InstallOutcome.verdict(1, "failure|INSTALL_FAILED_ABORTED: User rejected permissions", false))
        // HyperOS: Cancel reported as a bare generic failure
        assertEquals(Verdict.NOT_INSTALLED, InstallOutcome.verdict(1, "failure|", false))
        assertEquals(Verdict.NOT_INSTALLED, InstallOutcome.verdict(1, "failure|Session was abandoned", false))
        assertEquals(Verdict.NOT_INSTALLED, InstallOutcome.verdict(1, "failure|INSTALL_FAILED_INTERNAL_ERROR", false))
    }

    @Test
    fun realProblemsStillFail() {
        assertEquals(Verdict.FAILED, InstallOutcome.verdict(6, "storage|INSTALL_FAILED_INSUFFICIENT_STORAGE", false))
        assertEquals(Verdict.FAILED, InstallOutcome.verdict(5, "conflict|INSTALL_FAILED_UPDATE_INCOMPATIBLE", false))
        assertEquals(Verdict.FAILED, InstallOutcome.verdict(4, "invalid|INSTALL_PARSE_FAILED_NO_CERTIFICATES", false))
        assertEquals(Verdict.FAILED, InstallOutcome.verdict(1, "failure|INSTALL_FAILED_VERSION_DOWNGRADE", false))
        assertEquals(Verdict.FAILED, InstallOutcome.verdict(2, "blocked|", false))
        assertEquals(Verdict.FAILED, InstallOutcome.verdict(-1, "createSession failed", false))
    }
}
