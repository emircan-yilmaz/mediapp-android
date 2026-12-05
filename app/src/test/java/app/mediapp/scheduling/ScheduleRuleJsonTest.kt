package app.mediapp.scheduling

import java.io.File
import java.time.LocalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleRuleJsonTest {
    // Gradle runs unit tests from the module folder (app/); fixtures/ is at the repository root.
    private val fixtures = File("../fixtures")

    @Test
    fun everyFixtureRuleSurvivesARoundTrip() {
        val files = listOf("schedules", "as-needed").flatMap { File(fixtures, it).listFiles { f -> f.extension == "json" }!!.toList() }
        assertEquals(31, files.size)
        for (file in files) {
            val root = Json.parseToJsonElement(file.readText()).jsonObject
            val rule = root["schedule"]?.jsonObject?.get("rule") ?: root.getValue("rule")
            val back = Json.parseToJsonElement(scheduleRuleFromJson(rule.toString()).toJson())
            assertEquals(file.name, rule, back)
        }
    }

    @Test
    fun kindDoesNotHaveToComeFirst() {
        assertEquals(
            ScheduleRule.Daily(listOf(LocalTime.of(8, 0))),
            scheduleRuleFromJson("""{ "times": ["08:00"], "kind": "daily" }"""),
        )
    }

    @Test
    fun limitsLeftOutAreNotWritten() {
        assertEquals("""{"kind":"asNeeded"}""", ScheduleRule.AsNeeded().toJson())
        assertEquals(
            """{"kind":"interval","everyHours":8,"firstDoseAt":"12:00","shiftOnLateDose":false}""",
            ScheduleRule.Interval(8, LocalTime.of(12, 0), shiftOnLateDose = false).toJson(),
        )
    }
}
