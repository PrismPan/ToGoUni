package com.togouni.core.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.togouni.core.model.ChaoxingLibraryFavorite
import com.togouni.core.model.ChaoxingLibraryReservation
import com.togouni.core.model.ChaoxingWorkDraft

@Entity(
  tableName = "chaoxing_library_favorites",
  indices = [
    Index(value = ["roomId", "pinnedAtEpochMs"], name = "index_chaoxing_library_favorites_roomId_pinnedAt"),
  ],
)
data class ChaoxingLibraryFavoriteEntity(
  @PrimaryKey val id: String,
  val roomId: String,
  val campusName: String,
  val roomName: String,
  val seatNum: String,
  val note: String,
  val pinnedAtEpochMs: Long,
) {
  fun toDomain(): ChaoxingLibraryFavorite = ChaoxingLibraryFavorite(
    id = id,
    roomId = roomId,
    campusName = campusName,
    roomName = roomName,
    seatNum = seatNum,
    note = note,
    pinnedAtEpochMs = pinnedAtEpochMs,
  )
}

fun ChaoxingLibraryFavorite.toEntity(): ChaoxingLibraryFavoriteEntity = ChaoxingLibraryFavoriteEntity(
  id = id,
  roomId = roomId,
  campusName = campusName,
  roomName = roomName,
  seatNum = seatNum,
  note = note,
  pinnedAtEpochMs = pinnedAtEpochMs,
)

@Entity(
  tableName = "chaoxing_library_reservations",
  indices = [
    Index(value = ["isActive", "updatedAtEpochMs"], name = "index_chaoxing_library_reservations_active_updatedAt"),
  ],
)
data class ChaoxingLibraryReservationEntity(
  @PrimaryKey val reservationId: String,
  val roomId: String,
  val roomName: String,
  val seatNum: String,
  val dayText: String,
  val timeSlotText: String,
  val statusText: String,
  val isActive: Boolean,
  val startEpochMs: Long?,
  val endEpochMs: Long?,
  val updatedAtEpochMs: Long,
) {
  fun toDomain(): ChaoxingLibraryReservation = ChaoxingLibraryReservation(
    reservationId = reservationId,
    roomId = roomId,
    roomName = roomName,
    seatNum = seatNum,
    dayText = dayText,
    timeSlotText = timeSlotText,
    statusText = statusText,
    isActive = isActive,
    startEpochMs = startEpochMs,
    endEpochMs = endEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
  )
}

fun ChaoxingLibraryReservation.toEntity(): ChaoxingLibraryReservationEntity = ChaoxingLibraryReservationEntity(
  reservationId = reservationId,
  roomId = roomId,
  roomName = roomName,
  seatNum = seatNum,
  dayText = dayText,
  timeSlotText = timeSlotText,
  statusText = statusText,
  isActive = isActive,
  startEpochMs = startEpochMs,
  endEpochMs = endEpochMs,
  updatedAtEpochMs = updatedAtEpochMs,
)

@Entity(
  tableName = "chaoxing_work_drafts",
  indices = [
    Index(value = ["courseId", "updatedAtEpochMs"], name = "index_chaoxing_work_drafts_courseId_updatedAt"),
  ],
)
data class ChaoxingWorkDraftEntity(
  @PrimaryKey val workId: String,
  val courseId: String,
  val courseName: String,
  val workTitle: String,
  val answerText: String,
  val attachmentUrisJson: String,
  val detailUrl: String,
  val updatedAtEpochMs: Long,
) {
  fun toDomain(): ChaoxingWorkDraft = ChaoxingWorkDraft(
    workId = workId,
    courseId = courseId,
    courseName = courseName,
    workTitle = workTitle,
    answerText = answerText,
    attachmentUrisJson = attachmentUrisJson,
    detailUrl = detailUrl,
    updatedAtEpochMs = updatedAtEpochMs,
  )
}

fun ChaoxingWorkDraft.toEntity(): ChaoxingWorkDraftEntity = ChaoxingWorkDraftEntity(
  workId = workId,
  courseId = courseId,
  courseName = courseName,
  workTitle = workTitle,
  answerText = answerText,
  attachmentUrisJson = attachmentUrisJson,
  detailUrl = detailUrl,
  updatedAtEpochMs = updatedAtEpochMs,
)
