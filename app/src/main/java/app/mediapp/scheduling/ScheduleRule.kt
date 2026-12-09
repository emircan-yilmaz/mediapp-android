@file:UseSerializers(HourMinute::class, IsoWeekday::class)

package app.mediapp.scheduling

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

// Same JSON as the API and fixtures/ (backend: MediApp.Scheduling/ScheduleRule.cs).
@Serializable
sealed interface ScheduleRule {
    @Serializable
    @SerialName("daily")
    data class Daily(val times: List<LocalTime>) : ScheduleRule

    @Serializable
    @SerialName("weekly")
    data class Weekly(val weekdays: List<DayOfWeek>, val times: List<LocalTime>) : ScheduleRule

    // Counted from the schedule's start date.
    @Serializable
    @SerialName("everyNDays")
    data class EveryNDays(val n: Int, val times: List<LocalTime>) : ScheduleRule

    // Real elapsed hours. maxDosesPerDay restarts the plan at firstDoseAt daily (to skip the night dose) and
    // can't be combined with shiftOnLateDose.
    @Serializable
    @SerialName("interval")
    data class Interval(
        val everyHours: Int,
        val firstDoseAt: LocalTime,
        val shiftOnLateDose: Boolean,
        val maxDosesPerDay: Int? = null,
    ) : ScheduleRule

    // A limit left out isn't written to JSON and isn't applied.
    @Serializable
    @SerialName("asNeeded")
    data class AsNeeded(val minHoursBetween: Int? = null, val maxPerDay: Int? = null) : ScheduleRule
}

// Like the backend: "kind" may come anywhere and unknown fields are ignored.
private val RuleJson = Json {
    classDiscriminator = "kind"
    ignoreUnknownKeys = true
}

fun ScheduleRule.toJson(): String = RuleJson.encodeToString<ScheduleRule>(this)

fun scheduleRuleFromJson(text: String): ScheduleRule = RuleJson.decodeFromString<ScheduleRule>(text)

// "08:00", no seconds (backend: HourMinuteJsonConverter)
object HourMinute : KSerializer<LocalTime> {
    private val format = DateTimeFormatter.ofPattern("HH:mm")
    override val descriptor = PrimitiveSerialDescriptor("app.mediapp.HourMinute", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalTime) = encoder.encodeString(value.format(format))
    override fun deserialize(decoder: Decoder): LocalTime = LocalTime.parse(decoder.decodeString(), format)
}

// ISO: 1 is Monday.
object IsoWeekday : KSerializer<DayOfWeek> {
    override val descriptor = PrimitiveSerialDescriptor("app.mediapp.IsoWeekday", PrimitiveKind.INT)
    override fun serialize(encoder: Encoder, value: DayOfWeek) = encoder.encodeInt(value.value)
    override fun deserialize(decoder: Decoder): DayOfWeek = DayOfWeek.of(decoder.decodeInt())
}
