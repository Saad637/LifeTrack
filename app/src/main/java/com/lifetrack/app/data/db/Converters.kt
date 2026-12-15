package com.lifetrack.app.data.db

import androidx.room.TypeConverter
import java.time.LocalDate

/** Dates are stored as epoch days so range queries and ordering are exact and timezone independent. */
class Converters {
    @TypeConverter
    fun fromDate(date: LocalDate?): Long? = date?.toEpochDay()

    @TypeConverter
    fun toDate(value: Long?): LocalDate? = value?.let { LocalDate.ofEpochDay(it) }
}
