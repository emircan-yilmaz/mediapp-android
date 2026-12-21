package app.mediapp.sync

import app.mediapp.medications.Schedule
import app.mediapp.scheduling.ScheduleRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeTest {
    private val ten = Instant.parse("2026-12-20T10:00:00Z")
    private val eleven = Instant.parse("2026-12-20T11:00:00Z")
    private val noon = Instant.parse("2026-12-20T12:00:00Z")

    @Test
    fun `a pulled copy replaces a row the phone has sent`() {
        assertFalse(keepsLocal(updatedAt = ten, serverUpdatedAt = ten, deletedAt = null, pulledUpdatedAt = eleven, pulledDeletedAt = null))
    }

    @Test
    fun `an unsent edit stays when it is newer and goes when it is older`() {
        assertTrue(keepsLocal(updatedAt = noon, serverUpdatedAt = ten, deletedAt = null, pulledUpdatedAt = eleven, pulledDeletedAt = null))
        assertFalse(keepsLocal(updatedAt = eleven, serverUpdatedAt = ten, deletedAt = null, pulledUpdatedAt = noon, pulledDeletedAt = null))
    }

    @Test
    fun `the phone's own row coming back is taken as sent`() {
        assertFalse(keepsLocal(updatedAt = eleven, serverUpdatedAt = ten, deletedAt = null, pulledUpdatedAt = eleven, pulledDeletedAt = null))
    }

    @Test
    fun `a deletion wins either way`() {
        assertFalse(keepsLocal(updatedAt = noon, serverUpdatedAt = ten, deletedAt = null, pulledUpdatedAt = eleven, pulledDeletedAt = eleven))
        assertTrue(keepsLocal(updatedAt = eleven, serverUpdatedAt = ten, deletedAt = eleven, pulledUpdatedAt = noon, pulledDeletedAt = null))
    }

    @Test
    fun `a plan changed on one phone is left as it is`() {
        val first = schedule("a", start = "2026-12-01", end = "2026-12-19", created = ten)
        val second = schedule("b", start = "2026-12-20", created = eleven)

        assertEquals(emptyList<Schedule>(), tidyPlans(listOf(first, second), noon))
    }

    @Test
    fun `when two phones changed a plan the newest change holds from its start`() {
        // Both phones ended the old plan and opened their own version.
        val old = schedule("a", start = "2026-12-01", end = "2026-12-20", created = ten)
        val fromToday = schedule("b", start = "2026-12-21", created = eleven)
        val fromTomorrow = schedule("c", start = "2026-12-22", created = noon)

        val tidied = tidyPlans(listOf(old, fromToday, fromTomorrow), noon).associateBy { it.id }

        assertEquals(LocalDate.parse("2026-12-21"), tidied.getValue("b").endDate)
        assertEquals(setOf("b"), tidied.keys)
    }

    @Test
    fun `an older change starting the same day or later goes`() {
        val old = schedule("a", start = "2026-12-01", end = "2026-12-20", created = ten)
        val later = schedule("b", start = "2026-12-22", created = eleven)
        val newest = schedule("c", start = "2026-12-21", created = noon)

        val tidied = tidyPlans(listOf(old, later, newest), noon).single()

        assertEquals("b", tidied.id)
        assertEquals(noon, tidied.deletedAt)
    }

    @Test
    fun `changes made the same moment are ordered by id on every phone`() {
        val one = schedule("a", start = "2026-12-21", created = noon)
        val other = schedule("b", start = "2026-12-21", created = noon)

        assertEquals("a", tidyPlans(listOf(other, one), noon).single().id)
    }

    private fun schedule(id: String, start: String, end: String? = null, created: Instant) = Schedule(
        id = id, medicationId = "m", startDate = LocalDate.parse(start), endDate = end?.let(LocalDate::parse), doseAmount = 1.0,
        doseUnit = "tablet", rule = ScheduleRule.Daily(listOf(LocalTime.of(8, 0))), createdAt = created, updatedAt = created,
    )
}
