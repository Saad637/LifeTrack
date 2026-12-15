package com.lifetrack.app.data.repository

import com.lifetrack.app.data.db.AppDatabase
import com.lifetrack.app.data.db.AttendanceEntity
import com.lifetrack.app.data.db.AttendanceStatus
import com.lifetrack.app.data.db.ClassKind
import com.lifetrack.app.data.db.ClassSlotEntity
import com.lifetrack.app.domain.TimeSource
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

data class SlotInput(
    val courseId: Long,
    val dayOfWeek: Int,
    val startMinutes: Int,
    val endMinutes: Int,
    val room: String = "",
    val kind: ClassKind = ClassKind.LECTURE
)

/** Weekly class timetable and attendance. Keeps class reminders in step with the timetable. */
class TimetableRepository(
    private val db: AppDatabase,
    private val time: TimeSource,
    /** Called after the timetable changes, with the id of a removed class (to cancel its reminders). */
    private val onChanged: suspend (removedId: Long?) -> Unit = {}
) {
    private val dao = db.timetableDao()

    val slots: Flow<List<ClassSlotEntity>> = dao.observeSlots()
    val attendance: Flow<List<AttendanceEntity>> = dao.observeAttendance()

    private suspend fun validate(input: SlotInput, ignoreId: Long = 0) {
        if (db.courseDao().get(input.courseId) == null) throw ValidationException("Choose a subject")
        if (input.dayOfWeek !in 1..7) throw ValidationException("Choose a day")
        if (input.startMinutes !in 0..1439 || input.endMinutes !in 1..1440) throw ValidationException("Choose a start and end time")
        if (input.endMinutes <= input.startMinutes) throw ValidationException("The class must end after it starts")
        if (input.endMinutes - input.startMinutes > 6 * 60) throw ValidationException("A class can't be longer than 6 hours")
        if (input.room.trim().length > 40) throw ValidationException("Room must be 40 characters or fewer")
        val clash = dao.getSlots().firstOrNull {
            it.id != ignoreId && it.dayOfWeek == input.dayOfWeek && input.startMinutes < it.endMinutes && it.startMinutes < input.endMinutes
        }
        if (clash != null) {
            val name = db.courseDao().get(clash.courseId)?.name ?: "another class"
            throw ValidationException("This overlaps with $name at the same time")
        }
    }

    suspend fun addSlot(input: SlotInput): Long {
        validate(input)
        val id = dao.insertSlot(ClassSlotEntity(courseId = input.courseId, dayOfWeek = input.dayOfWeek, startMinutes = input.startMinutes, endMinutes = input.endMinutes, room = input.room.trim(), kind = input.kind))
        onChanged(null)
        return id
    }

    suspend fun updateSlot(id: Long, input: SlotInput) {
        dao.getSlot(id) ?: throw ValidationException("This class no longer exists")
        validate(input, ignoreId = id)
        dao.updateSlot(ClassSlotEntity(id = id, courseId = input.courseId, dayOfWeek = input.dayOfWeek, startMinutes = input.startMinutes, endMinutes = input.endMinutes, room = input.room.trim(), kind = input.kind))
        onChanged(null)
    }

    suspend fun deleteSlot(id: Long) {
        dao.deleteSlot(id)
        onChanged(id)
    }

    /** Records attendance for one class; null removes the record. Future classes can't be marked. */
    suspend fun mark(courseId: Long, date: LocalDate, startMinutes: Int, status: AttendanceStatus?) {
        val now = time.now()
        if (date.isAfter(now.toLocalDate())) throw ValidationException("You can't mark attendance for a future class")
        if (db.courseDao().get(courseId) == null) return
        if (status == null) dao.deleteAttendance(courseId, date, startMinutes)
        else {
            val existing = dao.getAttendance(courseId, date, startMinutes)
            dao.upsertAttendance(AttendanceEntity(id = existing?.id ?: 0, courseId = courseId, date = date, startMinutes = startMinutes, status = status, updatedAt = time.currentMillis()))
        }
    }

    suspend fun allSlots() = dao.getSlots()
    suspend fun allAttendance() = dao.getAttendance()
}
