package com.togouni.core.model

import kotlinx.serialization.Serializable

@Serializable
data class BellSlot(
  val period: Int,
  val startTime: String, // "HH:mm"
  val endTime: String,   // "HH:mm"
  val label: String = "第${period}节",
)

@Serializable
data class CourseSession(
  val id: String,
  val courseCode: String,
  val sequenceNumber: String,
  val courseName: String,
  val teacherName: String,
  val campusName: String,
  val buildingName: String,
  val classroomName: String,
  val dayOfWeek: Int,       // 1 = Monday .. 7 = Sunday
  val startPeriod: Int,     // 1..10
  val periodSpan: Int,      // consecutive periods
  val weekMask: String,     // 24-char '0'/'1' bitmask, index (week - 1)
  val weekDescription: String,
  val credit: Double,
  val propertyName: String,
) {
  val endPeriod: Int get() = startPeriod + periodSpan - 1

  val locationDisplay: String
    get() = listOf(buildingName, classroomName)
      .filter { it.isNotBlank() }
      .joinToString(" ")
      .ifBlank { campusName }

  fun isActiveInWeek(week: Int): Boolean {
    if (week < 1 || week > weekMask.length) return false
    return weekMask[week - 1] == '1'
  }
}

@Serializable
data class TermSchedule(
  val termCode: String,
  val totalWeeks: Int,
  val weekOneMondayIso: String? = null,
  val bellSlots: List<BellSlot> = TianGongDefaultBells.slots,
  val sessions: List<CourseSession> = emptyList(),
)

@Serializable
data class GpaSummary(
  val gpaName: String,
  val gpa: Double,
  val totalCourses: Int,
  val passedCourses: Int,
  val termCode: String,
  val isHoliday: Boolean,
)

@Serializable
data class JwxsExamItem(
  val id: String,
  val courseName: String,
  val examName: String = "",
  val timeText: String = "",
  val place: String = "",
  val seat: String = "",
  val startEpochMs: Long? = null,
  val courseCode: String = "",
  val examNotice: String = "",
  val admissionTicket: String = "",
)

/** Verified 10-period Tiangong University bell table from jwxs jcsjbs. */
object TianGongDefaultBells {
  val slots: List<BellSlot> = listOf(
    BellSlot(1, "08:20", "09:05", "第一节"),
    BellSlot(2, "09:15", "10:00", "第二节"),
    BellSlot(3, "10:20", "11:05", "第三节"),
    BellSlot(4, "11:15", "12:00", "第四节"),
    BellSlot(5, "14:00", "14:45", "第五节"),
    BellSlot(6, "14:55", "15:40", "第六节"),
    BellSlot(7, "16:00", "16:45", "第七节"),
    BellSlot(8, "16:55", "17:40", "第八节"),
    BellSlot(9, "18:30", "19:15", "第九节"),
    BellSlot(10, "19:25", "20:10", "第十节"),
  )
}
