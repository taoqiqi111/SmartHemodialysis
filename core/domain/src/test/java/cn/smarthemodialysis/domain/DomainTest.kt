package cn.smarthemodialysis.domain

import cn.smarthemodialysis.domain.Field.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DomainTest {
    private val today = LocalDate.of(2026, 3, 1)
    private val valid = mapOf(NUMBER to "SYNTH-A", NAME to "SYNTH-甲", FACILITY to "SYNTH-1")
    @Test fun syntheticOnly() {
        for (f in listOf(NUMBER, NAME, FACILITY)) {
            assertNotNull(Profile(valid + (f to "unmarked")).issue())
        }
        assertNull(Profile(valid).issue())
    }

    @Test fun missingIsNotZero() {
        assertEquals("未知", Profile(valid).dialysisDuration())
        assertNull(Profile(valid).approximateAge())
        assertNull(Profile(valid + (URINE to "0")).issue())
        for (raw in listOf("0", "-1", "1e4", "12kg", "1.23456"))
            assertNotNull(Profile(valid + (WEIGHT to raw)).issue())
    }

    @Test fun timePrecisionAndValidation() {
        val p = Profile(valid + mapOf(START to "2024-02-29", BIRTH to "2000-04"))
        assertEquals("2 年 0 月 1 天", p.dialysisDuration(today))
        assertEquals(25L, p.approximateAge(today))
        for (date in listOf("2025-02-29", "2026-03-02", "1990-04-03"))
            assertNotNull(Profile(p.values + (START to date)).issue(today))
    }

    @Test fun noClinicalReleaseOrUnknownApproval() {
        for (review in ClinicalSafety.Review.entries) {
            val expected = if (review == ClinicalSafety.Review.APPROVED)
                ClinicalSafety.Block.RELEASE_NOT_VALIDATED else ClinicalSafety.Block.RULE_NOT_APPROVED
            assertEquals(expected, ClinicalSafety.blockReason(review))
        }
    }

    @Test fun rejectsSecretsAndEndpoints() {
        for (id in listOf("", "sk-invalid", "https://example.invalid", "test test"))
            assertFalse(ModelSpec.isValid(id))
        assertTrue(ModelSpec.isValid("SYNTH-example/model"))
    }

    @Test fun randomAuthenticatedBackups() {
        val secret = "SYNTH-example-passphrase".toCharArray()
        val data = "SYNTH-test".toByteArray()
        val first = ArchiveCipher.seal(data, secret)
        assertFalse(first.contentEquals(ArchiveCipher.seal(data, secret)))
        assertArrayEquals(data, ArchiveCipher.open(first, secret))
        assertThrows(IllegalArgumentException::class.java) { ArchiveCipher.seal(data, "short".toCharArray()) }
        assertThrows(IllegalArgumentException::class.java) { ArchiveCipher.open(first.take(3).toByteArray(), secret) }
    }
}
