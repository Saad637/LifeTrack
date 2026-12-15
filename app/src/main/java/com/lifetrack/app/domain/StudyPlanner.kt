package com.lifetrack.app.domain

import com.lifetrack.app.data.db.AttendanceEntity
import com.lifetrack.app.data.db.AttendanceStatus
import com.lifetrack.app.data.db.ClassSlotEntity
import com.lifetrack.app.data.db.CourseEntity
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Attendance for one subject. Counting rules: Present and Late count as attended, Absent counts as
 * missed, Cancelled classes and classes not marked yet don't count either way.
 */
data class AttendanceStats(val attended: Int, val missed: Int, val cancelled: Int) {
    val held: Int get() = attended + missed
    val percent: Int? get() = if (held == 0) null else Math.round(attended * 100f / held)

    /** How many more classes in a row must be attended to reach [target]%, or 0 if already there. */
    fun neededFor(target: Int): Int {
        if (target <= 0) return 0
        if (target >= 100) return if (missed > 0) Int.MAX_VALUE else 0
        var a = attended; var h = held; var n = 0
        while (h > 0 && a * 100 < target * h) { a++; h++; n++ }
        return n
    }

    /** How many classes can still be missed while staying at or above [target]%. */
    fun canMiss(target: Int): Int {
        if (target <= 0) return Int.MAX_VALUE
        var m = 0
        while (attended * 100 >= target * (held + m + 1)) m++
        return m
    }
}

data class GradeOption(val label: String, val points: Double)

data class SemesterGpa(val semester: String, val gpa: Double?, val credits: Int, val gradedCourses: Int, val courses: List<CourseEntity>)

object StudyPlanner {
    /** Common 4.0 scale used by Pakistani (HEC) and most other universities. */
    val gradeScale = listOf(
        GradeOption("A", 4.0), GradeOption("A-", 3.67), GradeOption("B+", 3.33), GradeOption("B", 3.0), GradeOption("B-", 2.67),
        GradeOption("C+", 2.33), GradeOption("C", 2.0), GradeOption("C-", 1.67), GradeOption("D+", 1.33), GradeOption("D", 1.0), GradeOption("F", 0.0)
    )

    fun gradeLabel(points: Double?): String? = points?.let { p -> gradeScale.minByOrNull { kotlin.math.abs(it.points - p) }?.label }

    fun attendance(courseId: Long, records: List<AttendanceEntity>): AttendanceStats {
        val mine = records.filter { it.courseId == courseId }
        return AttendanceStats(
            attended = mine.count { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE },
            missed = mine.count { it.status == AttendanceStatus.ABSENT },
            cancelled = mine.count { it.status == AttendanceStatus.CANCELLED }
        )
    }

    /** GPA = sum(grade points × credit hours) / sum(credit hours), over graded courses only. */
    fun gpa(courses: List<CourseEntity>): Double? {
        val graded = courses.filter { it.gradePoints != null && it.creditHours > 0 }
        val credits = graded.sumOf { it.creditHours }
        if (credits == 0) return null
        return graded.sumOf { it.gradePoints!! * it.creditHours } / credits
    }

    /** Semester GPAs (grouped by the subject's semester name), in the order subjects were added. */
    fun semesters(courses: List<CourseEntity>): List<SemesterGpa> =
        courses.sortedBy { it.createdAt }.groupBy { it.semester.trim().ifBlank { "No semester set" } }.map { (sem, list) ->
            SemesterGpa(sem, gpa(list), list.filter { it.gradePoints != null }.sumOf { it.creditHours }, list.count { it.gradePoints != null }, list)
        }

    /** The classes on [date], in time order. */
    fun classesOn(date: LocalDate, slots: List<ClassSlotEntity>) = slots.filter { it.dayOfWeek == date.dayOfWeek.value }.sortedBy { it.startMinutes }

    /** The next class starting after [now] (within the next 7 days), with its date. */
    fun nextClass(now: LocalDateTime, slots: List<ClassSlotEntity>): Pair<LocalDate, ClassSlotEntity>? {
        for (d in 0..7) {
            val date = now.toLocalDate().plusDays(d.toLong())
            classesOn(date, slots).firstOrNull { d > 0 || it.startMinutes > now.hour * 60 + now.minute }?.let { return date to it }
        }
        return null
    }
}
