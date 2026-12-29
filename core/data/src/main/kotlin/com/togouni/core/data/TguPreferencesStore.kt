package com.togouni.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.togouni.core.model.CampusCardWidgetMode
import com.togouni.core.model.GpaSummary
import com.togouni.core.model.JwxsExamItem
import com.togouni.core.model.JwxsFreeClassroomCacheSnapshot
import com.togouni.core.model.PendingAlipayElectricityBridge
import com.togouni.core.model.SavedElectricityState
import com.togouni.core.model.TodayQuickAction
import com.togouni.core.model.TodayQuickActionDefaults
import com.togouni.core.model.TodayWidgetConfig
import com.togouni.core.model.TodayWidgetDefaults
import com.togouni.core.model.TurnoverStats
import com.togouni.core.model.UjingActiveSession
import com.togouni.core.model.UjingBalance
import com.togouni.core.model.UjingStoreDeviceSlot
import com.togouni.core.model.UjingStoreSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

private val Context.tguPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "togouni_preferences",
  corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

data class TguAppPreferences(
  val themeModeKey: String = "SYSTEM",
  val pureBlackDark: Boolean = false,
  val fontFamilyKey: String = "GOOGLE_SANS",
  val layoutModeKey: String = "AUTO",
  val visualPerformanceTierKey: String = "HIGH",
  val customWallpaperPath: String? = null,
  val wallpaperBlurDp: Float = 8f,
  val wallpaperScrimAlpha: Float = 0.24f,
  val cardBlurDp: Float = 14f,
  val cardOpacity: Float = 0.78f,
  val jwxsKeepAliveEnabled: Boolean = true,
  val timetableGridView: Boolean = true,
  val termCode: String = "",
  val weekOneMondayIso: String? = null,
  val weekOneManualTermCode: String? = null,
  val totalWeeks: Int = 19,
  val gpaSummary: GpaSummary? = null,
  val classReminderEnabled: Boolean = false,
  val classReminderMinutesBefore: Int = 15,
  val examReminderEnabled: Boolean = false,
  val examReminderMinutesBefore: Int = 120,
  val electricityAlertEnabled: Boolean = false,
  val electricityAlertThreshold: Int = 20,
  val ujingBalanceAlertEnabled: Boolean = false,
  val ujingBalanceAlertThresholdYuan: Int = 5,
  val chaoxingAlertEnabled: Boolean = false,
  val backgroundSyncEnabled: Boolean = false,
  val backgroundSyncIntervalMinutes: Int = 60,
  val chaoxingShowOverdueUnsubmitted: Boolean = true,
  val savedJwxsExams: List<JwxsExamItem> = emptyList(),
  val payCodeAntiScreenshot: Boolean = true,
  val developerModeEnabled: Boolean = false,
  val wxyktAccountId: String? = null,
  val jwxsStudentId: String? = null,
  val savedElectricity: SavedElectricityState? = null,
  val pendingAlipayBridge: PendingAlipayElectricityBridge? = null,
  val monthlyStats: TurnoverStats? = null,
  val todayWidgets: List<TodayWidgetConfig> = TodayWidgetDefaults.defaultWidgets(),
  val todayQuickActions: List<TodayQuickAction> = TodayQuickActionDefaults.defaultActions(),
  val campusCardWidgetMode: CampusCardWidgetMode = CampusCardWidgetMode.BALANCE,
  val activeUjingSession: UjingActiveSession? = null,
  val ujingBalance: UjingBalance? = null,
  val ujingSubjectId: Int = 38057,
  val ujingShowerSubjectId: Int = 0,
  val ujingPreferredStoreId: String? = null,
  val ujingPreferredStoreName: String? = null,
  val ujingPreferredStoreDevicesStoreId: String? = null,
  val ujingPreferredStoreDevices: List<UjingStoreDeviceSlot> = emptyList(),
  val ujingCachedStores: List<UjingStoreSummary> = emptyList(),
  val ujingCachedStoresAtMs: Long = 0L,
  val ujingPreferredShowerStoreId: String? = null,
  val ujingDeviceAliases: Map<String, String> = emptyMap(),
  val chaoxingAccountHint: String? = null,
  val campusCardLastSection: Int = 0,
  val ujingLastCategory: String = "WASHER",
  val chaoxingLastSection: Int = 0,
  val jwxsLastSection: Int = 0,
  val jwxsRememberCredentials: Boolean = false,
  val jwxsDefaultFreeZone: String = com.togouni.core.model.TiangongFreeClassroomZone.DEFAULT_KEY,
) {
  val isWeekOneManuallyCalibratedForTerm: Boolean
    get() = !weekOneManualTermCode.isNullOrBlank() &&
      (termCode.isBlank() || weekOneManualTermCode == termCode || weekOneManualTermCode == TguPreferencesStore.MANUAL_TERM_UNBOUND)

  fun effectiveWeekOneMondayIso(): String? =
    TguPreferencesStore.resolveEffectiveWeekOneMondayIso(
      weekOneMondayIso = weekOneMondayIso,
      termCode = termCode,
      isManualForTerm = isWeekOneManuallyCalibratedForTerm,
    )

  fun computeCurrentWeek(today: LocalDate = LocalDate.now(TguPreferencesStore.CHINA_ZONE)): Int =
    TguPreferencesStore.computeCurrentWeek(
      weekOneMondayIso = weekOneMondayIso,
      totalWeeks = totalWeeks.coerceIn(19, 24),
      today = today,
      termCode = termCode,
      isManualForTerm = isWeekOneManuallyCalibratedForTerm,
    )
}

class TguPreferencesStore(context: Context) : TguPreferencesGateway {
  private val appContext = context.applicationContext
  private val json = Json { ignoreUnknownKeys = true }

  private class CachedJsonField<T>(private val decode: (String?) -> T) {
    private var lastRaw: Any? = UNSET
    private var lastValue: T? = null

    @Suppress("UNCHECKED_CAST")
    fun resolve(raw: String?): T {
      if (lastRaw === UNSET || lastRaw != raw) {
        lastRaw = raw
        lastValue = decode(raw)
      }
      return lastValue as T
    }

    private companion object {
      val UNSET = Any()
    }
  }

  val preferences: Flow<TguAppPreferences> = flow {
    // Per-collector raw-string cache avoids re-parsing all 10 JSON fields whenever an unrelated preference changes.
    val gpaCache = CachedJsonField<GpaSummary?> { raw ->
      raw?.let { runCatching { json.decodeFromString<GpaSummary>(it) }.getOrNull() }
    }
    val elecCache = CachedJsonField<SavedElectricityState?> { raw ->
      raw?.let { runCatching { json.decodeFromString<SavedElectricityState>(it) }.getOrNull() }
    }
    val bridgeCache = CachedJsonField<PendingAlipayElectricityBridge?> { raw ->
      raw?.let { runCatching { json.decodeFromString<PendingAlipayElectricityBridge>(it) }.getOrNull() }
    }
    val statsCache = CachedJsonField<TurnoverStats?> { raw ->
      raw?.let { runCatching { json.decodeFromString<TurnoverStats>(it) }.getOrNull() }
    }
    val widgetsCache = CachedJsonField<List<TodayWidgetConfig>> { raw ->
      val parsed = raw?.let { runCatching { json.decodeFromString<List<TodayWidgetConfig>>(it) }.getOrNull() }
      TodayWidgetDefaults.normalize(parsed)
    }
    val quickActionsCache = CachedJsonField<List<TodayQuickAction>> { raw ->
      val parsed = raw?.let { runCatching { json.decodeFromString<List<TodayQuickAction>>(it) }.getOrNull() }
      TodayQuickActionDefaults.normalize(parsed)
    }
    val activeUjingCache = CachedJsonField<UjingActiveSession?> { raw ->
      raw?.let { runCatching { json.decodeFromString<UjingActiveSession>(it) }.getOrNull() }
    }
    val ujingBalCache = CachedJsonField<UjingBalance?> { raw ->
      raw?.let { runCatching { json.decodeFromString<UjingBalance>(it) }.getOrNull() }
    }
    val jwxsExamsCache = CachedJsonField<List<JwxsExamItem>> { raw ->
      raw?.let { runCatching { json.decodeFromString<List<JwxsExamItem>>(it) }.getOrNull() }.orEmpty()
    }
    val ujingAliasesCache = CachedJsonField<Map<String, String>> { raw ->
      raw?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
    }
    val ujingCachedStoresCache = CachedJsonField<List<UjingStoreSummary>> { raw ->
      raw?.let { runCatching { json.decodeFromString<List<UjingStoreSummary>>(it) }.getOrNull() }.orEmpty()
    }
    val ujingPreferredStoreDevicesCache = CachedJsonField<List<UjingStoreDeviceSlot>> { raw ->
      raw?.let { runCatching { json.decodeFromString<List<UjingStoreDeviceSlot>>(it) }.getOrNull() }.orEmpty()
    }

    appContext.tguPrefsDataStore.data.collect { p ->
      val cardMode = p[KEY_CAMPUS_CARD_WIDGET_MODE]?.let { raw ->
        runCatching { CampusCardWidgetMode.valueOf(raw) }.getOrNull()
      } ?: CampusCardWidgetMode.BALANCE
      emit(
        TguAppPreferences(
          themeModeKey = p[KEY_THEME_MODE] ?: "SYSTEM",
          pureBlackDark = p[KEY_PURE_BLACK_DARK] ?: false,
          fontFamilyKey = p[KEY_FONT_FAMILY] ?: "GOOGLE_SANS",
          layoutModeKey = p[KEY_LAYOUT_MODE] ?: "AUTO",
          visualPerformanceTierKey = p[KEY_VISUAL_PERFORMANCE_TIER] ?: "HIGH",
          customWallpaperPath = p[KEY_CUSTOM_WALLPAPER_PATH],
          wallpaperBlurDp = (p[KEY_WALLPAPER_BLUR_DP] ?: 8f).coerceIn(0f, 28f),
          wallpaperScrimAlpha = (p[KEY_WALLPAPER_SCRIM_ALPHA] ?: 0.24f).coerceIn(0f, 0.65f),
          cardBlurDp = (p[KEY_CARD_BLUR_DP] ?: 14f).coerceIn(0f, 26f),
          cardOpacity = (p[KEY_CARD_OPACITY] ?: 0.78f).coerceIn(0.45f, 0.96f),
          jwxsKeepAliveEnabled = p[KEY_JWXS_KEEP_ALIVE_ENABLED] ?: true,
          timetableGridView = p[KEY_TIMETABLE_GRID_VIEW] ?: true,
          termCode = p[KEY_TERM_CODE] ?: "",
          weekOneMondayIso = p[KEY_WEEK_ONE_MONDAY],
          weekOneManualTermCode = p[KEY_WEEK_ONE_MANUAL_TERM],
          totalWeeks = p[KEY_TOTAL_WEEKS] ?: 19,
          gpaSummary = gpaCache.resolve(p[KEY_GPA_JSON]),
          classReminderEnabled = p[KEY_REMINDER_ENABLED] ?: false,
          classReminderMinutesBefore = p[KEY_REMINDER_MINUTES] ?: 15,
          examReminderEnabled = p[KEY_EXAM_REMINDER_ENABLED] ?: false,
          examReminderMinutesBefore = p[KEY_EXAM_REMINDER_MINUTES] ?: 120,
          electricityAlertEnabled = p[KEY_ELECTRICITY_ALERT_ENABLED] ?: false,
          electricityAlertThreshold = p[KEY_ELECTRICITY_ALERT_THRESHOLD] ?: 20,
          ujingBalanceAlertEnabled = p[KEY_UJING_ALERT_ENABLED] ?: false,
          ujingBalanceAlertThresholdYuan = p[KEY_UJING_ALERT_THRESHOLD_YUAN] ?: 5,
          chaoxingAlertEnabled = p[KEY_CHAOXING_ALERT_ENABLED] ?: false,
          backgroundSyncEnabled = p[KEY_BG_SYNC_ENABLED] ?: false,
          backgroundSyncIntervalMinutes = p[KEY_BG_SYNC_INTERVAL_MINUTES] ?: 60,
          chaoxingShowOverdueUnsubmitted = p[KEY_CHAOXING_SHOW_OVERDUE] ?: true,
          savedJwxsExams = jwxsExamsCache.resolve(p[KEY_JWXS_EXAMS_JSON]),
          payCodeAntiScreenshot = p[KEY_PAYCODE_ANTI_SCREENSHOT] ?: true,
          developerModeEnabled = p[KEY_DEVELOPER_MODE] ?: false,
          wxyktAccountId = p[KEY_WXYKT_ACCOUNT],
          jwxsStudentId = p[KEY_JWXS_STUDENT_ID],
          savedElectricity = elecCache.resolve(p[KEY_SAVED_ELECTRICITY_JSON]),
          pendingAlipayBridge = bridgeCache.resolve(p[KEY_PENDING_ALIPAY_BRIDGE_JSON]),
          monthlyStats = statsCache.resolve(p[KEY_MONTHLY_STATS_JSON]),
          todayWidgets = widgetsCache.resolve(p[KEY_TODAY_WIDGETS_JSON]),
          todayQuickActions = quickActionsCache.resolve(p[KEY_TODAY_QUICK_ACTIONS_JSON]),
          campusCardWidgetMode = cardMode,
          activeUjingSession = activeUjingCache.resolve(p[KEY_ACTIVE_UJING_SESSION_JSON]),
          ujingBalance = ujingBalCache.resolve(p[KEY_UJING_BALANCE_JSON]),
          ujingSubjectId = p[KEY_UJING_SUBJECT_ID] ?: 38057,
          ujingShowerSubjectId = p[KEY_UJING_SHOWER_SUBJECT_ID] ?: 0,
          ujingPreferredStoreId = p[KEY_UJING_STORE_ID],
          ujingPreferredStoreName = p[KEY_UJING_STORE_NAME],
          ujingPreferredStoreDevicesStoreId = p[KEY_UJING_STORE_DEVICES_STORE_ID],
          ujingPreferredStoreDevices = ujingPreferredStoreDevicesCache.resolve(p[KEY_UJING_STORE_DEVICES_JSON]),
          ujingCachedStores = ujingCachedStoresCache.resolve(p[KEY_UJING_CACHED_STORES_JSON]),
          ujingCachedStoresAtMs = p[KEY_UJING_CACHED_STORES_AT_MS] ?: 0L,
          ujingPreferredShowerStoreId = p[KEY_UJING_SHOWER_STORE_ID],
          ujingDeviceAliases = ujingAliasesCache.resolve(p[KEY_UJING_DEVICE_ALIASES_JSON]),
          chaoxingAccountHint = p[KEY_CHAOXING_ACCOUNT_HINT],
          campusCardLastSection = (p[KEY_CAMPUS_CARD_LAST_SECTION] ?: 0).coerceIn(0, 2),
          ujingLastCategory = p[KEY_UJING_LAST_CATEGORY]?.takeIf { it.isNotBlank() } ?: "WASHER",
          chaoxingLastSection = (p[KEY_CHAOXING_LAST_SECTION] ?: 0).coerceIn(0, 3),
          jwxsLastSection = (p[KEY_JWXS_LAST_SECTION] ?: 0).coerceIn(0, 3),
          jwxsRememberCredentials = p[KEY_JWXS_REMEMBER_CREDENTIALS] ?: false,
          jwxsDefaultFreeZone = com.togouni.core.model.TiangongFreeClassroomZone.fromKeyOrDefault(p[KEY_JWXS_DEFAULT_FREE_ZONE]).key,
        ),
      )
    }
  }.flowOn(Dispatchers.Default)

  override suspend fun getCurrent(): TguAppPreferences = preferences.first()

  suspend fun setThemeModeKey(key: String) {
    appContext.tguPrefsDataStore.edit { it[KEY_THEME_MODE] = key }
  }

  suspend fun setPureBlackDark(enabled: Boolean) {
    appContext.tguPrefsDataStore.edit { it[KEY_PURE_BLACK_DARK] = enabled }
  }

  suspend fun setFontFamilyKey(key: String) {
    appContext.tguPrefsDataStore.edit { it[KEY_FONT_FAMILY] = key }
  }

  suspend fun setLayoutModeKey(key: String) {
    appContext.tguPrefsDataStore.edit { it[KEY_LAYOUT_MODE] = key }
  }

  suspend fun setVisualPerformanceTierKey(key: String) {
    val clean = key.trim().uppercase().ifBlank { "HIGH" }
    appContext.tguPrefsDataStore.edit { it[KEY_VISUAL_PERFORMANCE_TIER] = clean }
  }

  suspend fun setTimetableGridView(isGrid: Boolean) {
    appContext.tguPrefsDataStore.edit { it[KEY_TIMETABLE_GRID_VIEW] = isGrid }
  }

  suspend fun setJwxsKeepAliveEnabled(enabled: Boolean) {
    appContext.tguPrefsDataStore.edit { it[KEY_JWXS_KEEP_ALIVE_ENABLED] = enabled }
  }

  suspend fun setCustomWallpaperPath(path: String?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (path.isNullOrBlank()) p.remove(KEY_CUSTOM_WALLPAPER_PATH) else p[KEY_CUSTOM_WALLPAPER_PATH] = path
    }
  }

  suspend fun setWallpaperEffects(
    wallpaperBlurDp: Float,
    wallpaperScrimAlpha: Float,
    cardBlurDp: Float,
    cardOpacity: Float,
  ) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_WALLPAPER_BLUR_DP] = wallpaperBlurDp.coerceIn(0f, 28f)
      p[KEY_WALLPAPER_SCRIM_ALPHA] = wallpaperScrimAlpha.coerceIn(0f, 0.65f)
      p[KEY_CARD_BLUR_DP] = cardBlurDp.coerceIn(0f, 26f)
      p[KEY_CARD_OPACITY] = cardOpacity.coerceIn(0.45f, 0.96f)
    }
  }

  override suspend fun saveTermMetadata(
    termCode: String,
    weekOneMondayIso: String?,
    totalWeeks: Int,
    studentId: String?,
    gpaSummary: GpaSummary?,
  ) {
    appContext.tguPrefsDataStore.edit { p ->
      val previousTerm = p[KEY_TERM_CODE].orEmpty()
      val effectiveTerm = termCode.ifBlank { previousTerm }
      if (effectiveTerm.isNotBlank()) p[KEY_TERM_CODE] = effectiveTerm
      p[KEY_TOTAL_WEEKS] = totalWeeks.coerceIn(19, 24)
      val transition = resolveManualTermTransition(
        previousTermCode = previousTerm,
        incomingTermCode = effectiveTerm,
        manualTermCode = p[KEY_WEEK_ONE_MANUAL_TERM],
      )
      if (transition.updatedManualTermCode == null) {
        p.remove(KEY_WEEK_ONE_MANUAL_TERM)
      } else {
        p[KEY_WEEK_ONE_MANUAL_TERM] = transition.updatedManualTermCode
      }
      if (!transition.keepManualWeekOne && !weekOneMondayIso.isNullOrBlank()) {
        val validated = resolveEffectiveWeekOneMondayIso(weekOneMondayIso, effectiveTerm, isManualForTerm = false)
        if (!validated.isNullOrBlank()) p[KEY_WEEK_ONE_MONDAY] = validated
      }
      if (!studentId.isNullOrBlank()) p[KEY_JWXS_STUDENT_ID] = studentId
      if (gpaSummary != null) p[KEY_GPA_JSON] = json.encodeToString(gpaSummary)
    }
  }

  suspend fun setClassReminder(enabled: Boolean, minutesBefore: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_REMINDER_ENABLED] = enabled
      p[KEY_REMINDER_MINUTES] = minutesBefore.coerceIn(5, 60)
    }
  }

  suspend fun setExamReminder(enabled: Boolean, minutesBefore: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_EXAM_REMINDER_ENABLED] = enabled
      p[KEY_EXAM_REMINDER_MINUTES] = minutesBefore.coerceIn(30, 2880)
    }
  }

  suspend fun setElectricityAlert(enabled: Boolean, threshold: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_ELECTRICITY_ALERT_ENABLED] = enabled
      p[KEY_ELECTRICITY_ALERT_THRESHOLD] = threshold.coerceIn(1, 200)
    }
  }

  suspend fun setUjingBalanceAlert(enabled: Boolean, thresholdYuan: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_UJING_ALERT_ENABLED] = enabled
      p[KEY_UJING_ALERT_THRESHOLD_YUAN] = thresholdYuan.coerceIn(1, 100)
    }
  }

  suspend fun setChaoxingAlert(enabled: Boolean) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_CHAOXING_ALERT_ENABLED] = enabled
    }
  }

  suspend fun setBackgroundSync(enabled: Boolean, intervalMinutes: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_BG_SYNC_ENABLED] = enabled
      p[KEY_BG_SYNC_INTERVAL_MINUTES] = intervalMinutes.coerceIn(15, 360)
    }
  }

  suspend fun setChaoxingShowOverdueUnsubmitted(show: Boolean) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_CHAOXING_SHOW_OVERDUE] = show
    }
  }

  override suspend fun saveJwxsExams(exams: List<JwxsExamItem>) {
    appContext.tguPrefsDataStore.edit { p ->
      if (exams.isEmpty()) {
        p.remove(KEY_JWXS_EXAMS_JSON)
      } else {
        p[KEY_JWXS_EXAMS_JSON] = json.encodeToString(exams)
      }
    }
  }

  suspend fun setPayCodeAntiScreenshot(enabled: Boolean) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_PAYCODE_ANTI_SCREENSHOT] = enabled
    }
  }

  suspend fun setDeveloperModeEnabled(enabled: Boolean) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_DEVELOPER_MODE] = enabled
    }
  }

  override suspend fun saveElectricityState(state: SavedElectricityState?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (state == null) {
        p.remove(KEY_SAVED_ELECTRICITY_JSON)
      } else {
        p[KEY_SAVED_ELECTRICITY_JSON] = json.encodeToString(state)
      }
    }
  }

  override suspend fun saveMonthlyStats(stats: TurnoverStats?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (stats == null) {
        p.remove(KEY_MONTHLY_STATS_JSON)
      } else {
        p[KEY_MONTHLY_STATS_JSON] = json.encodeToString(stats)
      }
    }
  }

  suspend fun setWeekOneMondayIso(iso: String) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_WEEK_ONE_MONDAY] = iso
      val term = p[KEY_TERM_CODE].orEmpty().ifBlank { MANUAL_TERM_UNBOUND }
      p[KEY_WEEK_ONE_MANUAL_TERM] = term
    }
  }

  suspend fun saveTodayWidgets(widgets: List<TodayWidgetConfig>) {
    val normalized = TodayWidgetDefaults.normalize(widgets)
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_TODAY_WIDGETS_JSON] = json.encodeToString(normalized)
    }
  }

  suspend fun saveTodayQuickActions(actions: List<TodayQuickAction>) {
    val normalized = TodayQuickActionDefaults.normalize(actions)
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_TODAY_QUICK_ACTIONS_JSON] = json.encodeToString(normalized)
    }
  }

  suspend fun setCampusCardWidgetMode(mode: CampusCardWidgetMode) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_CAMPUS_CARD_WIDGET_MODE] = mode.name
    }
  }

  suspend fun setCampusCardLastSection(section: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_CAMPUS_CARD_LAST_SECTION] = section.coerceIn(0, 2)
    }
  }

  suspend fun setUjingLastCategory(categoryKey: String) {
    val clean = categoryKey.trim().uppercase().ifBlank { "WASHER" }
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_UJING_LAST_CATEGORY] = clean
    }
  }

  suspend fun setChaoxingLastSection(section: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_CHAOXING_LAST_SECTION] = section.coerceIn(0, 3)
    }
  }

  suspend fun setJwxsLastSection(section: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_JWXS_LAST_SECTION] = section.coerceIn(0, 3)
    }
  }

  suspend fun setJwxsRememberCredentials(enabled: Boolean) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_JWXS_REMEMBER_CREDENTIALS] = enabled
    }
  }

  suspend fun setJwxsDefaultFreeZone(zoneKey: String) {
    val normalized = com.togouni.core.model.TiangongFreeClassroomZone.fromKeyOrDefault(zoneKey).key
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_JWXS_DEFAULT_FREE_ZONE] = normalized
    }
  }

  override suspend fun setWxyktAccountId(accountId: String?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (accountId.isNullOrBlank()) p.remove(KEY_WXYKT_ACCOUNT) else p[KEY_WXYKT_ACCOUNT] = accountId
    }
  }

  override suspend fun saveActiveUjingSession(session: UjingActiveSession?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (session == null) {
        p.remove(KEY_ACTIVE_UJING_SESSION_JSON)
      } else {
        p[KEY_ACTIVE_UJING_SESSION_JSON] = json.encodeToString(session)
      }
    }
  }

  override suspend fun saveUjingBalance(balance: UjingBalance?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (balance == null) {
        p.remove(KEY_UJING_BALANCE_JSON)
      } else {
        p[KEY_UJING_BALANCE_JSON] = json.encodeToString(balance)
      }
    }
  }

  override suspend fun setUjingSubjectId(subjectId: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_UJING_SUBJECT_ID] = subjectId
    }
  }

  override suspend fun setUjingShowerSubjectId(subjectId: Int) {
    appContext.tguPrefsDataStore.edit { p ->
      p[KEY_UJING_SHOWER_SUBJECT_ID] = subjectId
    }
  }

  override suspend fun saveUjingPreferredShowerStore(storeId: String?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (storeId.isNullOrBlank()) {
        p.remove(KEY_UJING_SHOWER_STORE_ID)
      } else {
        p[KEY_UJING_SHOWER_STORE_ID] = storeId
      }
    }
  }

  override suspend fun saveUjingPreferredStore(storeId: String?, storeName: String?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (storeId.isNullOrBlank()) {
        p.remove(KEY_UJING_STORE_ID)
        p.remove(KEY_UJING_STORE_NAME)
        p.remove(KEY_UJING_STORE_DEVICES_STORE_ID)
        p.remove(KEY_UJING_STORE_DEVICES_JSON)
      } else {
        if (p[KEY_UJING_STORE_DEVICES_STORE_ID] != storeId) {
          p.remove(KEY_UJING_STORE_DEVICES_STORE_ID)
          p.remove(KEY_UJING_STORE_DEVICES_JSON)
        }
        p[KEY_UJING_STORE_ID] = storeId
        p[KEY_UJING_STORE_NAME] = storeName.orEmpty()
      }
    }
  }

  override suspend fun saveUjingPreferredStoreDevices(storeId: String, devices: List<UjingStoreDeviceSlot>) {
    appContext.tguPrefsDataStore.edit { p ->
      if (storeId.isBlank() || devices.isEmpty()) {
        p.remove(KEY_UJING_STORE_DEVICES_STORE_ID)
        p.remove(KEY_UJING_STORE_DEVICES_JSON)
      } else {
        p[KEY_UJING_STORE_DEVICES_STORE_ID] = storeId
        p[KEY_UJING_STORE_DEVICES_JSON] = json.encodeToString(devices)
      }
    }
  }

  override suspend fun saveUjingCachedStores(stores: List<UjingStoreSummary>, fetchedAtMs: Long) {
    appContext.tguPrefsDataStore.edit { p ->
      if (stores.isEmpty()) {
        p.remove(KEY_UJING_CACHED_STORES_JSON)
        p.remove(KEY_UJING_CACHED_STORES_AT_MS)
      } else {
        p[KEY_UJING_CACHED_STORES_JSON] = json.encodeToString(stores)
        p[KEY_UJING_CACHED_STORES_AT_MS] = fetchedAtMs
      }
    }
  }

  override suspend fun setUjingDeviceAlias(deviceId: String, alias: String?) {
    if (deviceId.isBlank()) return
    appContext.tguPrefsDataStore.edit { p ->
      val current = p[KEY_UJING_DEVICE_ALIASES_JSON]?.let { raw ->
        runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrNull()
      }.orEmpty().toMutableMap()
      val trimmed = alias?.trim().orEmpty()
      if (trimmed.isBlank()) {
        current.remove(deviceId)
      } else {
        current[deviceId] = trimmed
      }
      if (current.isEmpty()) {
        p.remove(KEY_UJING_DEVICE_ALIASES_JSON)
      } else {
        p[KEY_UJING_DEVICE_ALIASES_JSON] = json.encodeToString(current)
      }
    }
  }

  override suspend fun setChaoxingAccountHint(accountHint: String?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (accountHint.isNullOrBlank()) p.remove(KEY_CHAOXING_ACCOUNT_HINT) else p[KEY_CHAOXING_ACCOUNT_HINT] = accountHint
    }
  }

  override suspend fun readJwxsFreeClassroomCache(): List<JwxsFreeClassroomCacheSnapshot> {
    val raw = appContext.tguPrefsDataStore.data.first()[KEY_JWXS_FREE_CLASSROOM_CACHE_JSON]
      ?: return emptyList()
    return kotlinx.coroutines.withContext(Dispatchers.Default) {
      runCatching { json.decodeFromString<List<JwxsFreeClassroomCacheSnapshot>>(raw) }
        .getOrDefault(emptyList())
    }
  }

  override suspend fun saveJwxsFreeClassroomCache(snapshots: List<JwxsFreeClassroomCacheSnapshot>) {
    val encoded = if (snapshots.isEmpty()) {
      null
    } else {
      kotlinx.coroutines.withContext(Dispatchers.Default) {
        json.encodeToString(snapshots)
      }
    }
    appContext.tguPrefsDataStore.edit { p ->
      if (encoded.isNullOrBlank()) {
        p.remove(KEY_JWXS_FREE_CLASSROOM_CACHE_JSON)
      } else {
        p[KEY_JWXS_FREE_CLASSROOM_CACHE_JSON] = encoded
      }
    }
  }

  suspend fun savePendingAlipayBridge(bridge: PendingAlipayElectricityBridge?) {
    appContext.tguPrefsDataStore.edit { p ->
      if (bridge == null) {
        p.remove(KEY_PENDING_ALIPAY_BRIDGE_JSON)
      } else {
        p[KEY_PENDING_ALIPAY_BRIDGE_JSON] = json.encodeToString(bridge)
      }
    }
  }

  data class ManualTermTransition(
    val keepManualWeekOne: Boolean,
    val updatedManualTermCode: String?,
  )

  companion object {
    val CHINA_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    const val MANUAL_TERM_UNBOUND = "manual"

    private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
    private val KEY_LAYOUT_MODE = stringPreferencesKey("layout_mode")
    private val KEY_VISUAL_PERFORMANCE_TIER = stringPreferencesKey("visual_performance_tier")
    private val KEY_CUSTOM_WALLPAPER_PATH = stringPreferencesKey("custom_wallpaper_path")
    private val KEY_WALLPAPER_BLUR_DP = floatPreferencesKey("wallpaper_blur_dp")
    private val KEY_WALLPAPER_SCRIM_ALPHA = floatPreferencesKey("wallpaper_scrim_alpha")
    private val KEY_CARD_BLUR_DP = floatPreferencesKey("card_blur_dp")
    private val KEY_CARD_OPACITY = floatPreferencesKey("card_opacity")
    private val KEY_JWXS_KEEP_ALIVE_ENABLED = booleanPreferencesKey("jwxs_keep_alive_enabled")
    private val KEY_TIMETABLE_GRID_VIEW = booleanPreferencesKey("timetable_grid_view")
    private val KEY_TERM_CODE = stringPreferencesKey("term_code")
    private val KEY_WEEK_ONE_MONDAY = stringPreferencesKey("week_one_monday_iso")
    private val KEY_WEEK_ONE_MANUAL_TERM = stringPreferencesKey("week_one_manual_term_code")
    private val KEY_TOTAL_WEEKS = intPreferencesKey("total_weeks")
    private val KEY_GPA_JSON = stringPreferencesKey("gpa_summary_json")
    private val KEY_REMINDER_ENABLED = booleanPreferencesKey("class_reminder_enabled")
    private val KEY_REMINDER_MINUTES = intPreferencesKey("class_reminder_minutes_before")
    private val KEY_EXAM_REMINDER_ENABLED = booleanPreferencesKey("exam_reminder_enabled")
    private val KEY_EXAM_REMINDER_MINUTES = intPreferencesKey("exam_reminder_minutes_before")
    private val KEY_ELECTRICITY_ALERT_ENABLED = booleanPreferencesKey("electricity_alert_enabled")
    private val KEY_ELECTRICITY_ALERT_THRESHOLD = intPreferencesKey("electricity_alert_threshold")
    private val KEY_UJING_ALERT_ENABLED = booleanPreferencesKey("ujing_alert_enabled")
    private val KEY_UJING_ALERT_THRESHOLD_YUAN = intPreferencesKey("ujing_alert_threshold_yuan")
    private val KEY_CHAOXING_ALERT_ENABLED = booleanPreferencesKey("chaoxing_alert_enabled")
    private val KEY_BG_SYNC_ENABLED = booleanPreferencesKey("background_sync_enabled")
    private val KEY_BG_SYNC_INTERVAL_MINUTES = intPreferencesKey("background_sync_interval_minutes")
    private val KEY_CHAOXING_SHOW_OVERDUE = booleanPreferencesKey("chaoxing_show_overdue_unsubmitted")
    private val KEY_JWXS_EXAMS_JSON = stringPreferencesKey("jwxs_exams_json")
    private val KEY_PAYCODE_ANTI_SCREENSHOT = booleanPreferencesKey("paycode_anti_screenshot")
    private val KEY_DEVELOPER_MODE = booleanPreferencesKey("developer_mode_enabled")
    private val KEY_WXYKT_ACCOUNT = stringPreferencesKey("wxykt_account_id")
    private val KEY_JWXS_STUDENT_ID = stringPreferencesKey("jwxs_student_id")
    private val KEY_SAVED_ELECTRICITY_JSON = stringPreferencesKey("saved_electricity_json")
    private val KEY_PENDING_ALIPAY_BRIDGE_JSON = stringPreferencesKey("pending_alipay_bridge_json")
    private val KEY_MONTHLY_STATS_JSON = stringPreferencesKey("wxykt_monthly_stats_json")
    private val KEY_TODAY_WIDGETS_JSON = stringPreferencesKey("today_widgets_json")
    private val KEY_TODAY_QUICK_ACTIONS_JSON = stringPreferencesKey("today_quick_actions_json")
    private val KEY_CAMPUS_CARD_WIDGET_MODE = stringPreferencesKey("campus_card_widget_mode")
    private val KEY_ACTIVE_UJING_SESSION_JSON = stringPreferencesKey("active_ujing_session_json")
    private val KEY_UJING_BALANCE_JSON = stringPreferencesKey("ujing_balance_json")
    private val KEY_UJING_SUBJECT_ID = intPreferencesKey("ujing_subject_id")
    private val KEY_UJING_SHOWER_SUBJECT_ID = intPreferencesKey("ujing_shower_subject_id")
    private val KEY_UJING_STORE_ID = stringPreferencesKey("ujing_preferred_store_id")
    private val KEY_UJING_STORE_NAME = stringPreferencesKey("ujing_preferred_store_name")
    private val KEY_UJING_STORE_DEVICES_STORE_ID = stringPreferencesKey("ujing_preferred_store_devices_store_id")
    private val KEY_UJING_STORE_DEVICES_JSON = stringPreferencesKey("ujing_preferred_store_devices_json")
    private val KEY_UJING_CACHED_STORES_JSON = stringPreferencesKey("ujing_cached_stores_json")
    private val KEY_UJING_CACHED_STORES_AT_MS = longPreferencesKey("ujing_cached_stores_at_ms")
    private val KEY_UJING_SHOWER_STORE_ID = stringPreferencesKey("ujing_preferred_shower_store_id")
    private val KEY_UJING_DEVICE_ALIASES_JSON = stringPreferencesKey("ujing_device_aliases_json")
    private val KEY_CHAOXING_ACCOUNT_HINT = stringPreferencesKey("chaoxing_account_hint")
    private val KEY_CAMPUS_CARD_LAST_SECTION = intPreferencesKey("campus_card_last_section")
    private val KEY_UJING_LAST_CATEGORY = stringPreferencesKey("ujing_last_category")
    private val KEY_CHAOXING_LAST_SECTION = intPreferencesKey("chaoxing_last_section")
    private val KEY_JWXS_LAST_SECTION = intPreferencesKey("jwxs_last_section")
    private val KEY_JWXS_REMEMBER_CREDENTIALS = booleanPreferencesKey("jwxs_remember_credentials")
    private val KEY_JWXS_DEFAULT_FREE_ZONE = stringPreferencesKey("jwxs_default_free_zone")
    private val KEY_JWXS_FREE_CLASSROOM_CACHE_JSON = stringPreferencesKey("jwxs_free_classroom_cache_json")
    private val KEY_PURE_BLACK_DARK = booleanPreferencesKey("pure_black_dark")
    private val KEY_FONT_FAMILY = stringPreferencesKey("font_family_key")

    private val TERM_CODE_REGEX = Regex("""^(\d{4})-(\d{4})-([12])(?:-.*)?$""")

    /**
     * Infers Tiangong University's standard semester Week-1 Monday from URP termCode
     * (e.g. "2026-2027-1-1" autumn -> last Monday on/before Sep 1 = 2026-08-31;
     * spring term "-2-" -> last Monday of February) when server calendar metadata is absent.
     */
    fun inferTermWeekOneMondayIso(termCode: String?): String? {
      if (termCode.isNullOrBlank()) return null
      val m = TERM_CODE_REGEX.matchEntire(termCode.trim()) ?: return null
      val startYear = m.groupValues[1].toIntOrNull() ?: return null
      val endYear = m.groupValues[2].toIntOrNull() ?: return null
      val termNum = m.groupValues[3]
      val anchor = if (termNum == "1") {
        LocalDate.of(startYear, 9, 1)
      } else {
        LocalDate.of(endYear, 3, 1).minusDays(1)
      }
      return anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    }

    fun resolveEffectiveWeekOneMondayIso(
      weekOneMondayIso: String?,
      termCode: String?,
      isManualForTerm: Boolean = false,
    ): String? {
      val inferred = inferTermWeekOneMondayIso(termCode)
      val saved = weekOneMondayIso?.takeIf { it.isNotBlank() }
      if (saved != null) {
        if (isManualForTerm || inferred == null) return saved
        val savedDate = runCatching { LocalDate.parse(saved) }.getOrNull()
        val inferredDate = runCatching { LocalDate.parse(inferred) }.getOrNull()
        if (savedDate != null && inferredDate != null) {
          val diffDays = kotlin.math.abs(ChronoUnit.DAYS.between(inferredDate, savedDate))
          // Reject implausible auto-derived dates (e.g. current-month-only calendar returning Week 1 in December)
          return if (diffDays <= 35L) saved else inferred
        }
        return saved
      }
      return inferred
    }

    /**
     * Preserves pre-sync manual week calibration (`MANUAL_TERM_UNBOUND`) when the first real
     * `termCode` arrives, while clearing stale calibration when advancing to a different semester.
     */
    fun resolveManualTermTransition(
      previousTermCode: String,
      incomingTermCode: String,
      manualTermCode: String?,
    ): ManualTermTransition {
      if (manualTermCode.isNullOrBlank()) {
        return ManualTermTransition(keepManualWeekOne = false, updatedManualTermCode = null)
      }
      if (incomingTermCode.isBlank()) {
        return ManualTermTransition(keepManualWeekOne = true, updatedManualTermCode = manualTermCode)
      }
      if (manualTermCode == incomingTermCode) {
        return ManualTermTransition(keepManualWeekOne = true, updatedManualTermCode = manualTermCode)
      }
      if (manualTermCode == MANUAL_TERM_UNBOUND && previousTermCode.isBlank()) {
        return ManualTermTransition(keepManualWeekOne = true, updatedManualTermCode = incomingTermCode)
      }
      return ManualTermTransition(keepManualWeekOne = false, updatedManualTermCode = null)
    }

    /** Computes current clamped teaching week (1..totalWeeks) from Week-1 Monday ISO or termCode fallback. */
    fun computeCurrentWeek(
      weekOneMondayIso: String?,
      totalWeeks: Int = 19,
      today: LocalDate = LocalDate.now(CHINA_ZONE),
      termCode: String = "",
      isManualForTerm: Boolean = false,
    ): Int {
      val effectiveIso = resolveEffectiveWeekOneMondayIso(weekOneMondayIso, termCode, isManualForTerm) ?: return 1
      val start = runCatching { LocalDate.parse(effectiveIso) }.getOrNull() ?: return 1
      val days = ChronoUnit.DAYS.between(start, today)
      val week = if (days < 0) 1 else (days / 7).toInt() + 1
      return week.coerceIn(1, totalWeeks.coerceAtLeast(1))
    }
  }
}
