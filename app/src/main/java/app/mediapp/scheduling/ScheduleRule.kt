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

/**
 * When a medication is taken. The JSON form ("kind" plus the fields below) is the same as in the API and in
 * fixtures/; the backend's counterpart is MediApp.Scheduling/ScheduleRule.cs.
 */
@Serializable
sealed interface ScheduleRule {
    /** Every day at the same times. */
    @Serializable
    @SerialName("daily")
    data class Daily(val times: List<LocalTime>) : ScheduleRule

    /** On the given weekdays at the same times. */
    @Serializable
    @SerialName("weekly")
    data class Weekly(val weekdays: List<DayOfWeek>, val times: List<LocalTime>) : ScheduleRule

    /** Every n days, counted from the schedule's start date. */
    @Serializable
    @SerialName("everyNDays")
    data class EveryNDays(val n: Int, val times: List<LocalTime>) : ScheduleRule

    /**
     * "Every x hours", counted in real elapsed time. When [maxDosesPerDay] is set, the plan starts again at
     * [firstDoseAt] every day and stops after that many doses, so the night dose can be left out. A daily limit
     * fixes the times, so it cannot be combined with [shiftOnLateDose].
     */
    @Serializable
    @SerialName("interval")
    data class Interval(
        val everyHours: Int,
        val firstDoseAt: LocalTime,
        val shiftOnLateDose: Boolean,
        val maxDosesPerDay: Int? = null,
    ) : ScheduleRule

    /** Taken when needed. A limit left out is not written to JSON and is not applied. */
    @Serializable
    @SerialName("asNeeded")
    data class AsNeeded(val minHoursBetween: Int? = null, val maxPerDay: Int? = null) : ScheduleRule
}

// Like the backend: "kind" may appear anywhere in the object and unknown fields are ignored.
private val RuleJson = Json {
    classDiscriminator = "kind"
    ignoreUnknownKeys = true
}

fun ScheduleRule.toJson(): String = RuleJson.encodeToString<ScheduleRule>(this)

fun scheduleRuleFromJson(text: String): ScheduleRule = RuleJson.decodeFromString<ScheduleRule>(text)

/** "08:00": hours and minutes, no seconds (backend: HourMinuteJsonConverter). */
object HourMinute : KSerializer<LocalTime> {
    private val format = DateTimeFormatter.ofPattern("HH:mm")
    override val descriptor = PrimitiveSerialDescriptor("app.mediapp.HourMinute", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalTime) = encoder.encodeString(value.format(format))
    override fun deserialize(decoder: Decoder): LocalTime = LocalTime.parse(decoder.decodeString(), format)
}

/** ISO number: 1 is Monday, 7 is Sunday. */
object IsoWeekday : KSerializer<DayOfWeek> {
    override val descriptor = PrimitiveSerialDescriptor("app.mediapp.IsoWeekday", PrimitiveKind.INT)
    override fun serialize(encoder: Encoder, value: DayOfWeek) = encoder.encodeInt(value.value)
    override fun deserialize(decoder: Decoder): DayOfWeek = DayOfWeek.of(decoder.decodeInt())
}
