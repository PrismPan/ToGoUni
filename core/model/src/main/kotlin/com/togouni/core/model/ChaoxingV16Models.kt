package com.togouni.core.model

import kotlinx.serialization.Serializable

/**
 * V1.6 compliant manual Chaoxing domain models grounded in real Tiangong University (fid=2276)
 * read-only protocol diagnostics (R1-R3).
 */

@Serializable
data class ChaoxingLibraryRoom(
  val roomId: String,
  val campusName: String = "",
  val roomName: String,
  val capacity: Int = 0,
  val availableCount: Int? = null,
  val openTimeText: String = "",
  val deptId: String = "",
)

@Serializable
data class ChaoxingLibrarySeat(
  val seatId: String,
  val seatNum: String,
  val roomId: String,
  val statusCode: Int = 0,
  val isAvailable: Boolean = true,
)

@Serializable
data class ChaoxingLibraryFavorite(
  val id: String,
  val roomId: String,
  val campusName: String = "",
  val roomName: String,
  val seatNum: String = "",
  val note: String = "",
  val pinnedAtEpochMs: Long = 0L,
)

@Serializable
data class ChaoxingLibraryReservation(
  val reservationId: String,
  val roomId: String = "",
  val roomName: String,
  val seatNum: String = "",
  val dayText: String = "",
  val timeSlotText: String = "",
  val statusText: String = "",
  val isActive: Boolean = false,
  val startEpochMs: Long? = null,
  val endEpochMs: Long? = null,
  val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class ChaoxingWorkDraft(
  val workId: String,
  val courseId: String = "",
  val courseName: String = "",
  val workTitle: String = "",
  val answerText: String = "",
  val attachmentUrisJson: String = "[]",
  val detailUrl: String = "",
  val updatedAtEpochMs: Long = 0L,
)

@Serializable
enum class ChaoxingSignInType(val label: String) {
  NORMAL("普通/拍照签到"),
  QR_CODE("二维码签到"),
  GESTURE("手势签到"),
  LOCATION("位置签到"),
  SIGN_CODE("签到码签到"),
  OTHER("课堂签到"),
  ;

  companion object {
    fun fromOtherId(otherId: Int): ChaoxingSignInType = when (otherId) {
      0 -> NORMAL
      2 -> QR_CODE
      3 -> GESTURE
      4 -> LOCATION
      5 -> SIGN_CODE
      else -> OTHER
    }
  }
}

@Serializable
enum class ChaoxingSignInUserState {
  SIGNED,
  UNSIGNED,
  UNKNOWN,
}

@Serializable
data class ChaoxingSignInDetail(
  val activeId: String,
  val otherId: Int = -1,
  val ifOpenAddress: Boolean = false,
  val locationText: String = "",
  val locationRangeMeters: Int? = null,
  val locationLatitudeBd09: Double? = null,
  val locationLongitudeBd09: Double? = null,
  val locationLatitudeGcj02: Double? = null,
  val locationLongitudeGcj02: Double? = null,
  val requiresPhoto: Boolean = false,
  val requiresVCode: Boolean = false,
  val requiresFace: Boolean = false,
  val openPreventCheat: Boolean = false,
  val refreshQrEnabled: Boolean = false,
  val serverSignState: ChaoxingSignInUserState = ChaoxingSignInUserState.UNKNOWN,
  val attendNum: Int? = null,
  val releaseNum: Int? = null,
  val timeHint: String = "",
)

@Serializable
data class ChaoxingSignInActivity(
  val activeId: String,
  val courseId: String,
  val clazzId: String,
  val courseName: String,
  val title: String,
  val otherId: Int,
  val signInType: ChaoxingSignInType = ChaoxingSignInType.fromOtherId(otherId),
  val statusCode: Int = 2,
  val userStatus: Int = -1,
  val signState: ChaoxingSignInUserState = ChaoxingSignInUserState.UNKNOWN,
  val attendNum: Int = 0,
  val releaseNum: Int = 0,
  val startTimeText: String = "",
  val endTimeText: String = "",
  val startTimeEpochMs: Long? = null,
  val detailUrl: String = "",
) {
  /** Chaoxing mobilelearn status=1 means active/ongoing; status=2 means ended. */
  val isOngoing: Boolean
    get() = statusCode == 1

  /** Confirmed signed state (never inferred from ambiguous activelist userStatus=1). */
  val isSigned: Boolean
    get() = signState == ChaoxingSignInUserState.SIGNED

  /** Confirmed missed state for ended sign-ins only. */
  val isMissed: Boolean
    get() = !isOngoing && signState == ChaoxingSignInUserState.UNSIGNED

  /** True when activelist did not expose a reliable per-student attendance state. */
  val isStatusUnknown: Boolean
    get() = signState == ChaoxingSignInUserState.UNKNOWN

  /** Best-effort activity timestamp in epoch ms for chronological sorting and recency filtering. */
  fun effectiveEpochMs(nowEpochMs: Long = System.currentTimeMillis()): Long? =
    startTimeEpochMs
      ?: parseChaoxingNoticeEpochMs(startTimeText, nowEpochMs)
      ?: parseChaoxingNoticeEpochMs(endTimeText, nowEpochMs)
}

@Serializable
data class ChaoxingChapterNode(
  val id: String,
  val courseId: String,
  val clazzId: String,
  val parentNodeId: String = "",
  val label: String = "",
  val name: String,
  val layer: Int = 1,
  val indexOrder: Int = 0,
)

@Serializable
enum class ChaoxingWorkQuestionType(val label: String) {
  SINGLE_CHOICE("单选题"),
  MULTI_CHOICE("多选题"),
  TRUE_FALSE("判断题"),
  FILL_BLANK("填空题"),
  SHORT_ANSWER("简答题"),
  UNSUPPORTED("复杂题型"),
  ;

  val isNativeEditable: Boolean
    get() = this != UNSUPPORTED

  companion object {
    fun fromTypeCodeOrLabel(code: String, label: String): ChaoxingWorkQuestionType {
      when (code.trim()) {
        "0" -> return SINGLE_CHOICE
        "1" -> return MULTI_CHOICE
        "2" -> return FILL_BLANK
        "3" -> return TRUE_FALSE
        "4", "5", "6", "7", "8" -> return SHORT_ANSWER
      }
      val normalized = label.trim()
      return when {
        normalized.contains("单选") -> SINGLE_CHOICE
        normalized.contains("多选") -> MULTI_CHOICE
        normalized.contains("判断") -> TRUE_FALSE
        normalized.contains("填空") -> FILL_BLANK
        normalized.contains("简答") ||
          normalized.contains("论述") ||
          normalized.contains("问答") ||
          normalized.contains("名词解释") ||
          normalized.contains("作文") ||
          normalized.contains("主观") -> SHORT_ANSWER
        else -> UNSUPPORTED
      }
    }
  }
}

@Serializable
data class ChaoxingRichSegment(
  val text: String = "",
  val imageUrl: String = "",
) {
  val isImage: Boolean get() = imageUrl.isNotBlank()
}

@Serializable
data class ChaoxingWorkOption(
  val key: String,
  val text: String,
  val images: List<String> = emptyList(),
  val richSegments: List<ChaoxingRichSegment> = emptyList(),
)

@Serializable
data class ChaoxingWorkAttachment(
  val name: String,
  val url: String,
  val fileType: String = "",
)

@Serializable
data class ChaoxingWorkQuestion(
  val index: Int,
  val questionId: String = "",
  val questionType: ChaoxingWorkQuestionType = ChaoxingWorkQuestionType.UNSUPPORTED,
  val typeLabel: String = "",
  val scoreText: String = "",
  val earnedScoreText: String = "",
  val isCorrect: Boolean? = null,
  val stemText: String,
  val stemImages: List<String> = emptyList(),
  val stemSegments: List<ChaoxingRichSegment> = emptyList(),
  val options: List<String> = emptyList(),
  val optionItems: List<ChaoxingWorkOption> = emptyList(),
  val myAnswer: String = "",
  val myAnswerImages: List<String> = emptyList(),
  val correctAnswer: String = "",
  val analysisText: String = "",
  val attachments: List<ChaoxingWorkAttachment> = emptyList(),
)

@Serializable
data class ChaoxingWorkDetail(
  val workId: String,
  val title: String,
  val courseName: String = "",
  val statusText: String = "",
  val deadlineText: String = "",
  val scoreText: String = "",
  val teacherComment: String = "",
  val reportSummary: String = "",
  val questions: List<ChaoxingWorkQuestion> = emptyList(),
  val attachments: List<ChaoxingWorkAttachment> = emptyList(),
  val hasComplexContent: Boolean = false,
  val canRedo: Boolean = false,
  val canNativeSubmit: Boolean = false,
  val nativeFallbackReason: String = "",
  val isExamLike: Boolean = false,
  val submitUrl: String = "",
  val hiddenFormFields: Map<String, String> = emptyMap(),
  val detailUrl: String = "",
  val fetchedAtEpochMs: Long = 0L,
)

@Serializable
data class ChaoxingWorkSubmitOutcome(
  val success: Boolean,
  val isTempSave: Boolean,
  val message: String,
  val requiresWebFallback: Boolean = false,
)
