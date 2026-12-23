package com.togouni.core.data

import com.togouni.core.model.GpaSummary
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingStoreSummary

/**
 * Lightweight preference gateway consumed by upstream campus sync coordinators
 * so coordinator flows are testable without Android Context or DataStore I/O.
 */
interface TguPreferencesGateway {
  suspend fun getCurrent(): TguAppPreferences
  suspend fun saveTermMetadata(
    termCode: String,
    weekOneMondayIso: String?,
    totalWeeks: Int,
    studentId: String?,
    gpaSummary: GpaSummary?,
  )
  suspend fun saveJwxsExams(exams: List<JwxsExamItem>)
  suspend fun setWxyktAccountId(accountId: String?)
  suspend fun saveMonthlyStats(stats: TurnoverStats?)
  suspend fun saveElectricityState(state: SavedElectricityState?)
  suspend fun setUjingSubjectId(subjectId: Int)
  suspend fun setUjingShowerSubjectId(subjectId: Int)
  suspend fun saveUjingPreferredStore(storeId: String?, storeName: String?)
  suspend fun saveUjingPreferredShowerStore(storeId: String?)
  suspend fun saveUjingCachedStores(stores: List<UjingStoreSummary>, fetchedAtMs: Long)
  suspend fun saveUjingBalance(balance: UjingBalance?)
  suspend fun saveActiveUjingSession(session: UjingActiveSession?)
  suspend fun setUjingDeviceAlias(deviceId: String, alias: String?)
  suspend fun setChaoxingAccountHint(accountHint: String?)
}
