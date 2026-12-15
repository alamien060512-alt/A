package app.kiln

import android.app.ApplicationExitInfo
import app.kiln.diag.CrashReport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportTest {
    @Test fun onlyUnexpectedExitsAreReported() {
        assertTrue(CrashReport.isUnexpected(ApplicationExitInfo.REASON_CRASH_NATIVE, 11, "app.kiln"))
        assertTrue(CrashReport.isUnexpected(ApplicationExitInfo.REASON_LOW_MEMORY, 0, "app.kiln:sd"))
        assertTrue(CrashReport.isUnexpected(ApplicationExitInfo.REASON_CRASH, 1, "app.kiln"))
        assertFalse(CrashReport.isUnexpected(ApplicationExitInfo.REASON_USER_REQUESTED, 0, "app.kiln"))
        assertFalse(CrashReport.isUnexpected(ApplicationExitInfo.REASON_EXIT_SELF, 0, "app.kiln"))
        // Kiln ends its own picture process with a kill when it lets go of it; that is normal.
        assertFalse(CrashReport.isUnexpected(ApplicationExitInfo.REASON_SIGNALED, 9, "app.kiln:sd"))
        assertTrue(CrashReport.isUnexpected(ApplicationExitInfo.REASON_SIGNALED, 9, "app.kiln"))
        assertTrue(CrashReport.reasonName(ApplicationExitInfo.REASON_LOW_MEMORY).contains("memory"))
    }
}
