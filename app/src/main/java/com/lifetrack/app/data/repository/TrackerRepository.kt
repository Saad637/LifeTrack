package com.lifetrack.app.data.repository

import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.TrackerEntity
import com.lifetrack.app.data.db.TrackerEntryEntity
import com.lifetrack.app.domain.TimeSource
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

data class TrackerInput(
    val name: String,
    val unit: String = "",
    val target: Double? = null,
    val higherIsBetter: Boolean = true,
    val cumulative: Boolean = false,
    val colorIndex: Int = 0
)

/** Custom progress trackers (body weight, savings, pages read, ...). */
class TrackerRepository(private val db: AppDatabase, private val time: TimeSource) {
    private val dao = db.trackerDao()

    val trackers: Flow<List<TrackerEntity>> = dao.observeAll()
    val entries: Flow<List<TrackerEntryEntity>> = dao.observeEntries()
    fun tracker(id: Long) = dao.observe(id)

    private fun validate(i: TrackerInput) {
        if (i.name.isBlank()) throw ValidationException("Please enter a name")
        if (i.name.trim().length > 60) throw ValidationException("Name must be 60 characters or fewer")
        if (i.unit.length > 15) throw ValidationException("Unit must be 15 characters or fewer")
        if (i.target != null && !i.target.isFinite()) throw ValidationException("Invalid target")
    }

    suspend fun add(i: TrackerInput): Long {
        validate(i)
        return dao.insert(TrackerEntity(name = i.name.trim(), unit = i.unit.trim(), target = i.target, higherIsBetter = i.higherIsBetter, cumulative = i.cumulative, colorIndex = i.colorIndex, createdAt = time.currentMillis()))
    }

    suspend fun update(id: Long, i: TrackerInput) {
        validate(i)
        val t = dao.get(id) ?: return
        dao.update(t.copy(name = i.name.trim(), unit = i.unit.trim(), target = i.target, higherIsBetter = i.higherIsBetter, cumulative = i.cumulative, colorIndex = i.colorIndex))
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun addEntry(trackerId: Long, value: Double, date: LocalDate = time.today(), note: String = ""): Long {
        if (!value.isFinite()) throw ValidationException("Enter a number")
        if (date.isAfter(time.today())) throw ValidationException("Can't add an entry in the future")
        dao.get(trackerId) ?: throw ValidationException("Tracker no longer exists")
        return dao.insertEntry(TrackerEntryEntity(trackerId = trackerId, date = date, value = value, note = note.trim().take(200), createdAt = time.currentMillis()))
    }

    suspend fun deleteEntry(id: Long) = dao.deleteEntry(id)
}
