package io.github.gloriouslegacy.ytdownloader.rules

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    private val hour = 60L * 60 * 1000

    // T12.1
    @Test
    fun semverComparison() {
        assertTrue(Versions.isNewer("1.2.0", "1.0.0"))
        assertFalse(Versions.isNewer("1.0.0", "1.2.0"))
        assertTrue(Versions.isNewer("v1.2.0", "1.0.0"))
        assertTrue(Versions.isNewer("1.2.0", "v1.0.0"))
        assertTrue(Versions.isNewer("1.10.0", "1.9.0"))
        assertFalse(Versions.isNewer("v1.0.0", "1.0.0"))
        assertTrue(Versions.isNewer("2.0.0", "1.99.99"))
        assertTrue(Versions.isNewer("1.0.1", "1.0.0"))
    }

    // T12.2
    @Test
    fun prereleaseAndNonSemverIgnored() {
        assertFalse(Versions.isNewer("v1.2.0-rc.1", "1.0.0"))
        assertFalse(Versions.isNewer("1.2.0-beta", "1.0.0"))
        assertFalse(Versions.isNewer("1.2.0+build.5", "1.0.0"))
        assertFalse(Versions.isNewer("1.2", "1.0.0"))
        assertFalse(Versions.isNewer("latest", "1.0.0"))
        assertFalse(Versions.isNewer("", "1.0.0"))
        assertFalse(Versions.isNewer("1.2.0", "garbage"))
    }

    @Test
    fun ytDlpDateVersionComparison() {
        assertTrue(Versions.isNewerYtDlp("2026.11.20", "2026.10.01"))
        assertFalse(Versions.isNewerYtDlp("2026.10.01", "2026.11.20"))
        assertFalse(Versions.isNewerYtDlp("2026.11.20", "2026.11.20"))
        assertTrue(Versions.isNewerYtDlp("2026.11.20.1", "2026.11.20"))
        assertTrue(Versions.isNewerYtDlp("2026.11.20.10", "2026.11.20.9"))
        assertFalse(Versions.isNewerYtDlp("2026.11.20", "2026.11.20.1"))
        assertFalse(Versions.isNewerYtDlp("v1.0.0", "2026.11.20"))
        assertFalse(Versions.isNewerYtDlp("2026.11.20", "unknown"))
    }

    // T2.2
    @Test
    fun dueForCheckAfter24Hours() {
        val last = 1_700_000_000_000L
        assertFalse(Versions.dueForCheck(last, last + 23 * hour))
        assertTrue(Versions.dueForCheck(last, last + 25 * hour))
        assertTrue(Versions.dueForCheck(last, last + 24 * hour))
        assertTrue(Versions.dueForCheck(null, last))
    }

    // T2.2 시계가 과거로 돌아가 저장 시각이 미래면 확인한다(멈춤 방지)
    @Test
    fun dueForCheckWhenLastIsInFuture() {
        val last = 1_700_000_000_000L
        assertTrue(Versions.dueForCheck(last, last - 1))
        assertTrue(Versions.dueForCheck(last, last - 30 * hour))
    }
}
