package app.mediapp.medications

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class LabelsTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val today = LocalDate.parse("2026-12-02")

    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone)

    @Test
    fun `a later dose says tomorrow, the weekday or the date`() {
        assertEquals("Yarın 10:30", dayAndTime(at("2026-12-03T10:30"), today, "Yarın"))
        assertEquals("Salı 09:00", dayAndTime(at("2026-12-08T09:00"), today, "Yarın"))
        assertEquals("9 Aralık 09:00", dayAndTime(at("2026-12-09T09:00"), today, "Yarın"))
        assertEquals("5 Ocak 2027 09:00", dayAndTime(at("2027-01-05T09:00"), today, "Yarın"))
    }
}
