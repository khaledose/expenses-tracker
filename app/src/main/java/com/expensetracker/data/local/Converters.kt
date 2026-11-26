package com.expensetracker.data.local

import androidx.room.TypeConverter
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ParserType
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.domain.model.StructuredOutputMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionOrigin
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * Deterministic SQLite representation:
 * - Instant -> epoch milliseconds (UTC)
 * - LocalDate -> epoch day
 * - LocalTime -> nanosecond of day
 * - enums -> exact enum name
 */
class Converters {

    @TypeConverter
    fun instantToLong(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter
    fun longToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

    @TypeConverter
    fun localDateToLong(value: LocalDate?): Long? = value?.toEpochDay()

    @TypeConverter
    fun longToLocalDate(value: Long?): LocalDate? = value?.let(LocalDate::ofEpochDay)

    @TypeConverter
    fun localTimeToLong(value: LocalTime?): Long? = value?.toNanoOfDay()

    @TypeConverter
    fun longToLocalTime(value: Long?): LocalTime? = value?.let(LocalTime::ofNanoOfDay)

    @TypeConverter
    fun directionToString(value: Direction?): String? = value?.name

    @TypeConverter
    fun stringToDirection(value: String?): Direction? = value?.let(Direction::valueOf)

    @TypeConverter
    fun categoryToString(value: Category?): String? = value?.name

    @TypeConverter
    fun stringToCategory(value: String?): Category? = value?.let(Category::valueOf)

    @TypeConverter
    fun channelToString(value: Channel?): String? = value?.name

    @TypeConverter
    fun stringToChannel(value: String?): Channel? = value?.let(Channel::valueOf)

    @TypeConverter
    fun instrumentTypeToString(value: InstrumentType?): String? = value?.name

    @TypeConverter
    fun stringToInstrumentType(value: String?): InstrumentType? = value?.let(InstrumentType::valueOf)

    @TypeConverter
    fun timePrecisionToString(value: TimePrecision?): String? = value?.name

    @TypeConverter
    fun stringToTimePrecision(value: String?): TimePrecision? = value?.let(TimePrecision::valueOf)

    @TypeConverter
    fun parseStatusToString(value: ParseStatus?): String? = value?.name

    @TypeConverter
    fun stringToParseStatus(value: String?): ParseStatus? = value?.let(ParseStatus::valueOf)

    @TypeConverter
    fun parserModeToString(value: ParserMode?): String? = value?.name

    @TypeConverter
    fun stringToParserMode(value: String?): ParserMode? = value?.let(ParserMode::valueOf)

    @TypeConverter
    fun outboxStateToString(value: OutboxState?): String? = value?.name

    @TypeConverter
    fun stringToOutboxState(value: String?): OutboxState? = value?.let(OutboxState::valueOf)

    @TypeConverter
    fun outboxEntityTypeToString(value: OutboxEntityType?): String? = value?.name

    @TypeConverter
    fun stringToOutboxEntityType(value: String?): OutboxEntityType? =
        value?.let(OutboxEntityType::valueOf)

    @TypeConverter
    fun parserTypeToString(value: ParserType?): String? = value?.name

    @TypeConverter
    fun stringToParserType(value: String?): ParserType? = value?.let(ParserType::valueOf)

    @TypeConverter
    fun structuredOutputModeToString(value: StructuredOutputMode?): String? = value?.name

    @TypeConverter
    fun stringToStructuredOutputMode(value: String?): StructuredOutputMode? =
        value?.let(StructuredOutputMode::valueOf)

    @TypeConverter
    fun profileGroupTypeToString(value: ProfileGroupType?): String? = value?.name

    @TypeConverter
    fun stringToProfileGroupType(value: String?): ProfileGroupType? =
        value?.let(ProfileGroupType::valueOf)

    @TypeConverter
    fun profileTypeToString(value: ProfileType?): String? = value?.name

    @TypeConverter
    fun stringToProfileType(value: String?): ProfileType? = value?.let(ProfileType::valueOf)

    @TypeConverter
    fun transactionOriginToString(value: TransactionOrigin?): String? = value?.name

    @TypeConverter
    fun stringToTransactionOrigin(value: String?): TransactionOrigin? =
        value?.let(TransactionOrigin::valueOf)

    @TypeConverter
    fun budgetPeriodTypeToString(value: BudgetPeriodType?): String? = value?.name

    @TypeConverter
    fun stringToBudgetPeriodType(value: String?): BudgetPeriodType? =
        value?.let(BudgetPeriodType::valueOf)

    @TypeConverter
    fun reviewReasonToString(value: ReviewReason?): String? = value?.name

    @TypeConverter
    fun stringToReviewReason(value: String?): ReviewReason? = value?.let(ReviewReason::valueOf)
}
