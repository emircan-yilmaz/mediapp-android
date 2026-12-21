package app.mediapp.sync

import app.mediapp.appointments.Appointment
import app.mediapp.doses.DoseAction
import app.mediapp.doses.DoseEvent
import app.mediapp.doses.DoseEventSource
import app.mediapp.medications.MedicationForm
import app.mediapp.scheduling.ScheduleRule
import java.time.Instant
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RowsTest {
    @Test
    fun `a page from the API reads into the tables' rows`() {
        val page = SyncJson.decodeFromString<Changes>(
            """
            {
              "medications": [{ "id": "m", "name": "Parol", "form": "tablet", "strength": null, "notes": null, "color": null,
                "expiryDate": "2027-01-31", "openedOn": null, "discardDaysAfterOpening": null, "archivedAt": null,
                "createdAt": "2026-12-20T10:00:00.123+00:00", "updatedAt": "2026-12-20T10:00:00.123+00:00", "deletedAt": null }],
              "schedules": [{ "id": "s", "medicationId": "m", "startDate": "2026-12-01", "endDate": null, "doseAmount": 0.5,
                "doseUnit": "tablet", "instructions": null, "rule": { "kind": "daily", "times": ["08:00"] },
                "createdAt": "2026-12-20T10:00:00+00:00", "updatedAt": "2026-12-20T10:00:00+00:00", "deletedAt": null }],
              "doseEvents": [{ "id": "e", "medicationId": "m", "scheduleId": "s", "scheduledFor": "2026-12-20T05:00:00+00:00",
                "action": "taken", "occurredAt": "2026-12-20T05:10:00+00:00", "previousEventId": null, "source": "notification",
                "createdAt": "2026-12-20T05:10:00+00:00" }],
              "appointments": [],
              "cursor": 4,
              "hasMore": false
            }
            """,
        )

        val medication = page.medications.single().toMedication("p")
        assertEquals(MedicationForm.Tablet, medication.form)
        assertEquals(Instant.parse("2026-12-20T10:00:00.123Z"), medication.updatedAt)
        assertEquals(medication.updatedAt, medication.serverUpdatedAt)
        assertEquals(ScheduleRule.Daily(listOf(LocalTime.of(8, 0))), page.schedules.single().toSchedule().rule)
        val event = page.doseEvents.single().toDoseEvent("p")
        assertEquals(DoseAction.Taken to DoseEventSource.Notification, event.action to event.source)
        assertEquals(4L, page.cursor)
    }

    @Test
    fun `a pushed row has the API's names and leaves out what is empty`() {
        val now = Instant.parse("2026-12-20T10:00:00Z")
        val event = DoseEvent(
            id = "e", profileId = "p", medicationId = "m", action = DoseAction.Skipped, occurredAt = now, source = DoseEventSource.App,
            createdAt = now,
        )
        val appointment = Appointment(id = "a", profileId = "p", title = "Diş", startsAt = now, createdAt = now, updatedAt = now)

        val json = SyncJson.encodeToString(Changes(doseEvents = listOf(event.toRow()), appointments = listOf(appointment.toRow())))

        assertTrue(""""action":"skipped","occurredAt":"2026-12-20T10:00:00Z","source":"app"""" in json)
        // The API requires the list even when it's empty.
        assertTrue(""""reminders":[]""" in json)
        assertFalse("medications" in json)
        assertFalse("null" in json)
    }
}
