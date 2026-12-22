package de.morgennews

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CrashReportTest {
    @Test fun `Absturz wird gemerkt und lässt sich ausblenden`() {
        val report = CrashReport(ApplicationProvider.getApplicationContext<Application>())
        assertNull(report.read())
        report.record(IllegalStateException("Testfehler"))
        assertTrue(report.read()!!.contains("Testfehler"))
        report.dismiss()
        assertNull(report.read())
    }
}
