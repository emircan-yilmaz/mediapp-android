package app.mediapp.scheduling

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs the engine against the fixtures shared with the backend. Every failing file is listed, not just the first. */
class EngineFixturesTest {
    // Gradle runs unit tests from the module folder (app/); fixtures/ is at the repository root.
    private val fixtures = File("../fixtures")

    private fun cases(folder: String) =
        File(fixtures, folder).listFiles { f -> f.extension == "json" }!!.sortedBy { it.name }.map { it.name to Json.parseToJsonElement(it.readText()).jsonObject }

    @Test
    fun schedules() {
        val cases = cases("schedules")
        assertEquals(19, cases.size)
        val failures = cases.mapNotNull { (name, case) ->
            val schedule = case.getValue("schedule").jsonObject
            val taken = case["taken"]?.jsonArray.orEmpty().associate {
                it.jsonObject.instant("scheduledFor")!! to it.jsonObject.instant("takenAt")!!
            }
            val actual = scheduleRuleFromJson(schedule.getValue("rule").toString()).occurrences(
                startDate = schedule.date("startDate")!!,
                endDate = schedule.date("endDate"),
                zone = ZoneId.of(case.string("timeZone")),
                from = case.date("from")!!,
                to = case.date("to")!!,
                takenAt = taken,
            ).map { it.toOffsetDateTime() }
            // OffsetDateTime equality checks the local time and the offset, not only the instant.
            val expected = case.getValue("expected").jsonArray.map { OffsetDateTime.parse(it.jsonPrimitive.content) }
            if (actual == expected) null else "$name\n  expected $expected\n  actual   $actual"
        }
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }

    @Test
    fun asNeeded() {
        val cases = cases("as-needed")
        assertEquals(10, cases.size)
        val failures = cases.mapNotNull { (name, case) ->
            val rule = scheduleRuleFromJson(case.getValue("rule").toString()) as ScheduleRule.AsNeeded
            val takenAt = case.getValue("takenAt").jsonArray.map { OffsetDateTime.parse(it.jsonPrimitive.content).toInstant() }
            val actual = rule.statusAt(takenAt, case.instant("now")!!)
            val e = case.getValue("expected").jsonObject
            val expected = AsNeededStatus(
                lastTakenAt = e.instant("lastTakenAt"),
                nextAllowedAt = e.instant("nextAllowedAt"),
                takenInLast24Hours = e.getValue("takenInLast24Hours").jsonPrimitive.int,
                canTakeNow = e.getValue("canTakeNow").jsonPrimitive.booleanOrNull,
            )
            if (actual == expected) null else "$name\n  expected $expected\n  actual   $actual"
        }
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }

    private fun JsonObject.value(key: String): String? = get(key)?.takeUnless { it is JsonNull }?.let { (it as JsonElement).jsonPrimitive.content }
    private fun JsonObject.string(key: String) = value(key)!!
    private fun JsonObject.date(key: String) = value(key)?.let(LocalDate::parse)
    private fun JsonObject.instant(key: String): Instant? = value(key)?.let { OffsetDateTime.parse(it).toInstant() }
}
