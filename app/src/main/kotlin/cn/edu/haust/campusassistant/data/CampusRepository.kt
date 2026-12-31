package cn.edu.haust.campusassistant.data

import android.content.Context
import android.os.SystemClock
import androidx.room.withTransaction
import cn.edu.haust.campusassistant.alarm.CourseAlarmScheduler
import cn.edu.haust.campusassistant.alarm.DdlAlertScheduler
import cn.edu.haust.campusassistant.core.database.AccountMetaDao
import cn.edu.haust.campusassistant.core.database.AccountMetaEntity
import cn.edu.haust.campusassistant.core.database.AppPreferencesDataStore
import cn.edu.haust.campusassistant.core.database.AppSettings
import cn.edu.haust.campusassistant.core.database.CourseDao
import cn.edu.haust.campusassistant.core.database.CourseEntity
import cn.edu.haust.campusassistant.core.database.DiagnosticCacheEntity
import cn.edu.haust.campusassistant.core.database.ExamDao
import cn.edu.haust.campusassistant.core.database.ExamEntity
import cn.edu.haust.campusassistant.core.database.GradeDao
import cn.edu.haust.campusassistant.core.database.GradeEntity
import cn.edu.haust.campusassistant.core.database.KeXiaoMiaoDatabase
import cn.edu.haust.campusassistant.core.network.CampusService
import cn.edu.haust.campusassistant.core.network.CredentialsStore
import cn.edu.haust.campusassistant.core.network.HttpOutcome
import cn.edu.haust.campusassistant.core.network.RouteMode
import cn.edu.haust.campusassistant.core.network.SavedCredentials
import cn.edu.haust.campusassistant.core.network.SchoolAuthService
import cn.edu.haust.campusassistant.core.network.SchoolHttpClient
import cn.edu.haust.campusassistant.core.network.SchoolLoginOutcome
import cn.edu.haust.campusassistant.core.network.SyncedCookieJar
import cn.edu.haust.campusassistant.core.push.BedtimeConfig
import cn.edu.haust.campusassistant.core.push.CourseSegment
import cn.edu.haust.campusassistant.core.push.LiveCourseConfig
import cn.edu.haust.campusassistant.core.push.LiveCourseSession
import cn.edu.haust.campusassistant.core.push.NativePushManager
import cn.edu.haust.campusassistant.core.push.NoticeDigestCollege
import cn.edu.haust.campusassistant.core.push.NoticeDigestConfig
import cn.edu.haust.campusassistant.core.push.NoticeDigestItem
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushPrefsBridge
import cn.edu.haust.campusassistant.core.push.PushReminder
import cn.edu.haust.campusassistant.core.push.jsonArray
import cn.edu.haust.campusassistant.core.push.objects
import cn.edu.haust.campusassistant.core.push.pushPreferences
import cn.edu.haust.campusassistant.feature.academics.ExamDismissStore
import cn.edu.haust.campusassistant.feature.academics.GradeRadarStore
import cn.edu.haust.campusassistant.feature.academics.examOccurrences
import cn.edu.haust.campusassistant.feature.electricity.ElectricityTrendStore
import cn.edu.haust.campusassistant.feature.electives.EamsElectivesClient
import cn.edu.haust.campusassistant.feature.electives.ElectiveSessionStore
import cn.edu.haust.campusassistant.feature.evaluation.EamsEvaluationClient
import cn.edu.haust.campusassistant.feature.evaluation.resetEvaluationMemoryState
import cn.edu.haust.campusassistant.feature.focus.FocusSessionStore
import cn.edu.haust.campusassistant.feature.parcels.ParcelLocalStore
import cn.edu.haust.campusassistant.widget.CampusWidgetStore
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.CourseTableParser
import cn.edu.haust.scraper.eams.EamsMeta
import cn.edu.haust.scraper.eams.ExamItem
import cn.edu.haust.scraper.eams.ExamsParser
import cn.edu.haust.scraper.eams.GradeItem
import cn.edu.haust.scraper.eams.GradesParser
import cn.edu.haust.scraper.eams.LiveSessionBuilder
import cn.edu.haust.scraper.model.DataTrustLevel
import cn.edu.haust.scraper.model.ScrapeResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class CampusData<T>(
    val items: List<T> = emptyList(),
    val trust: DataTrustLevel? = null,
    val fetchedAt: Long? = null,
    val message: String? = null,
) {
    val hasSnapshot: Boolean get() = fetchedAt != null
}

data class CampusSnapshot(
    val username: String = "",
    val account: AccountMetaEntity? = null,
    val courses: CampusData<CourseItem> = CampusData(),
    val grades: CampusData<GradeItem> = CampusData(),
    val exams: CampusData<ExamItem> = CampusData(),
) {
    val authExpired: Boolean
        get() = listOf(courses.trust, grades.trust, exams.trust).contains(DataTrustLevel.AUTH_EXPIRED)
}

internal val CampusZone: ZoneId = ZoneId.of("Asia/Shanghai")

internal fun AppSettings.termMonday(): LocalDate? =
    runCatching { LocalDate.parse(termStartDateIso) }.getOrNull()
        ?.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

@Singleton
class CampusRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val http: SchoolHttpClient,
    private val cookies: SyncedCookieJar,
    private val auth: SchoolAuthService,
    private val credentials: CredentialsStore,
    private val database: KeXiaoMiaoDatabase,
    private val courses: CourseDao,
    private val grades: GradeDao,
    private val exams: ExamDao,
    private val accounts: AccountMetaDao,
    private val preferences: AppPreferencesDataStore,
    private val push: NativePushManager,
) {
    private val appContext = context.applicationContext
    private val pushPreferences = context.pushPreferences()
    private val parcelStore = ParcelLocalStore(context)
    private val cache = database.diagnosticCacheDao()
    private val operations = Mutex()
    private val submoduleRecoverMutex = Mutex()
    @Volatile
    private var lastSubmoduleRecoverOkMs: Long = 0L
    @Volatile
    var silentWebViewRecover: (suspend (SchoolLoginOutcome.NeedsInteractiveAuth) -> Boolean)? = null
    @Volatile
    private var interactiveRoute: RouteMode? = null
    @Volatile
    private var cachedRouteMode: RouteMode = RouteMode.AUTO
    @Volatile
    private var pendingSilentInteractive: Pair<SchoolLoginOutcome.NeedsInteractiveAuth, Long>? = null
    private val snapshot = MutableStateFlow(CampusSnapshot())
    val data = snapshot.asStateFlow()
    val settings = preferences.settings

    init {
        val recover: suspend () -> Boolean = { recoverEamsSessionForSubmodule() }
        val routeModeProvider: () -> RouteMode = { cachedRouteMode }
        val activeRouteHint: () -> RouteMode? = { interactiveRoute ?: http.lastWorkingRoute(CampusService.EAMS) }
        EamsElectivesClient.recoverSession = recover
        EamsElectivesClient.routeModeProvider = routeModeProvider
        EamsElectivesClient.activeRouteHint = activeRouteHint
        EamsEvaluationClient.recoverSession = recover
        EamsEvaluationClient.routeModeProvider = routeModeProvider
        EamsEvaluationClient.activeRouteHint = activeRouteHint
    }

    private suspend fun recoverEamsSessionForSubmodule(): Boolean = submoduleRecoverMutex.withLock {
        val now = SystemClock.elapsedRealtime()
        if (lastSubmoduleRecoverOkMs > 0L && now - lastSubmoduleRecoverOkMs < 5_000L) {
            cookies.flush()
            return@withLock true
        }
        val mode = runCatching { RouteMode.valueOf(preferences.settings.first().routeMode) }
            .getOrDefault(RouteMode.AUTO)
        cachedRouteMode = mode
        val preferWebVpn = when (mode) {
            RouteMode.DIRECT -> false
            RouteMode.WEBVPN -> true
            RouteMode.AUTO -> (interactiveRoute ?: http.lastWorkingRoute(CampusService.EAMS)) != RouteMode.DIRECT
        }
        suspend fun attempt(useWebVpn: Boolean): SchoolLoginOutcome? =
            auth.trySilentAutoLogin(force = true, preferWebVpn = useWebVpn)

        var outcome = attempt(preferWebVpn)
        if (mode == RouteMode.AUTO && outcome is SchoolLoginOutcome.NetworkError) {
            outcome = attempt(!preferWebVpn)
        }
        when (outcome) {
            is SchoolLoginOutcome.Success -> {
                cookies.flush()
                lastSubmoduleRecoverOkMs = SystemClock.elapsedRealtime()
                true
            }
            is SchoolLoginOutcome.NeedsInteractiveAuth -> {
                val ok = silentWebViewRecover?.invoke(outcome) == true
                if (ok) {
                    cookies.flush()
                    lastSubmoduleRecoverOkMs = SystemClock.elapsedRealtime()
                }
                ok
            }
            else -> false
        }
    }

    fun hasPendingSilentInteractive(): Boolean {
        val cached = pendingSilentInteractive ?: return false
        return SystemClock.elapsedRealtime() - cached.second < SILENT_INTERACTIVE_TTL_MS
    }

    fun markAuthExpired(detail: String = "教务登录已过期，请重新登录") {
        val current = snapshot.value
        if (current.username.isBlank()) return
        val expired = ScrapeResult.AuthExpired("eams", detail)
        snapshot.value = current.copy(
            courses = current.courses.updated(expired),
            grades = current.grades.updated(expired),
            exams = current.exams.updated(expired),
        )
    }

    suspend fun loadCache() = operations.withLock {
        val settings = preferences.settings.first()
        cachedRouteMode = runCatching { RouteMode.valueOf(settings.routeMode) }.getOrDefault(RouteMode.AUTO)
        val username = settings.activeUsername
        if (username.isBlank() || snapshot.value.username == username) return@withLock
        snapshot.value = database.withTransaction {
            val account = accounts.observeAll().first().singleOrNull()
            val ownedAccount = account?.takeIf { it.studentId == username }
            val courseRows = courses.observeAll().first()
            val gradeRows = grades.observeAll().first()
            val examRows = exams.observeAll().first()
            CampusSnapshot(
                username = username,
                account = ownedAccount,
                courses = cached(COURSES, username, courseRows.map(CourseEntity::toItem),
                    courseRows.maxOfOrNull(CourseEntity::fetchedAtEpochMs).takeIf { ownedAccount != null }),
                grades = cached(GRADES, username, gradeRows.map(GradeEntity::toItem),
                    gradeRows.maxOfOrNull(GradeEntity::fetchedAtEpochMs).takeIf { ownedAccount != null }),
                exams = cached(EXAMS, username, examRows.map(ExamEntity::toItem),
                    examRows.maxOfOrNull(ExamEntity::fetchedAtEpochMs).takeIf { ownedAccount != null }),
            )
        }
        if (snapshot.value.courses.hasSnapshot) {
            syncPush(settings, snapshot.value.courses.items)
            CampusWidgetStore.syncFromCampus(appContext, snapshot.value, settings)
            CourseAlarmScheduler.sync(appContext, snapshot.value, settings)
        }
    }

    private suspend fun <T> cached(key: String, username: String, items: List<T>, legacyTime: Long?): CampusData<T> {
        val marker = cache.getByKey(key)
        val time = if (marker == null) legacyTime else marker.updatedAtEpochMs.takeIf { marker.value == username }
        return if (time == null) CampusData() else CampusData(items, DataTrustLevel.STALE_CACHE, time)
    }

    suspend fun refresh() = operations.withLock {
        val settings = preferences.settings.first()
        val username = settings.activeUsername
        if (username.isBlank()) return@withLock
        val previous = snapshot.value.takeIf { it.username == username } ?: CampusSnapshot(username = username)
        val preference = RouteMode.valueOf(settings.routeMode)
        cachedRouteMode = preference
        var mode = if (preference == RouteMode.AUTO) interactiveRoute ?: RouteMode.WEBVPN else preference
        var attemptedSilentRelogin = false
        var lastSilentOutcome: SchoolLoginOutcome? = null

        suspend fun trySilentReloginOnce(): Boolean {
            if (attemptedSilentRelogin) return false
            attemptedSilentRelogin = true
            val outcome = auth.trySilentAutoLogin(force = true)
            lastSilentOutcome = outcome
            if (outcome is SchoolLoginOutcome.Success && outcome.username == username) {
                pendingSilentInteractive = null
                interactiveRoute = null
                mode = if (preference == RouteMode.AUTO) RouteMode.WEBVPN else preference
                return true
            }
            if (outcome is SchoolLoginOutcome.NeedsInteractiveAuth) {
                pendingSilentInteractive = outcome to SystemClock.elapsedRealtime()
            }
            return false
        }

        suspend fun fetchGrades(currentMode: RouteMode, currentMeta: EamsMeta?): ScrapeResult<List<GradeItem>> {
            val gradeRefererHost = if (currentMode == RouteMode.WEBVPN) CampusService.EAMS.webVpnHost else CampusService.EAMS.directHost
            val gradeHeaders = mapOf("Referer" to "https://$gradeRefererHost$GRADES_HOME")
            val history = fetchParsed(GRADES_HISTORY, currentMode, GradesParser::parse, headers = gradeHeaders)
            val fallbackSemesterId = currentMeta?.semesterId?.takeIf { semesterId.matches(it) }
            return (if (
                (history is ScrapeResult.NetworkOrParseError || history is ScrapeResult.TrustedEmpty) &&
                fallbackSemesterId != null
            ) {
                delay(1200)
                val fallback = fetchParsed(
                    "$GRADES_SEARCH?semesterId=$fallbackSemesterId&projectType=",
                    currentMode,
                    GradesParser::parse,
                    headers = gradeHeaders,
                )
                if (fallback.isTrusted()) fallback else history
            } else history).mapData { it.items }
        }

        val refreshed = run {
            // EAMS enforces strict per-session anti-burst protection ("请不要过快点击");
            // fetch timetable, grades, and exams sequentially with short spacing.
            var (courseResult, meta) = fetchTimetable(mode)
            var differentAccount = meta?.studentId?.let { it.isNotBlank() && it != username } == true
            if (!differentAccount && courseResult is ScrapeResult.AuthExpired && trySilentReloginOnce()) {
                delay(600)
                val retried = fetchTimetable(mode)
                courseResult = retried.first
                meta = retried.second
                differentAccount = meta?.studentId?.let { it.isNotBlank() && it != username } == true
            }
            if (differentAccount || courseResult is ScrapeResult.AuthExpired) {
                if (differentAccount) discardInteractiveSession()
                // Keep cached login state while silent WebView fallback is pending or on transient network error
                // (mirrors legacy haust-app finalizeLoggedOut policy to avoid false "session expired" banners).
                val hasSavedCreds = runCatching {
                    withContext(Dispatchers.IO) { credentials.readSchool() != null }
                }.getOrDefault(false)
                val deferredOrTransient = !differentAccount && (
                    lastSilentOutcome is SchoolLoginOutcome.NeedsInteractiveAuth ||
                        lastSilentOutcome is SchoolLoginOutcome.NetworkError ||
                        (lastSilentOutcome == null && hasSavedCreds)
                )
                if (deferredOrTransient) {
                    return@run previous
                }
                val expiredMessage = when (val silent = lastSilentOutcome) {
                    is SchoolLoginOutcome.InvalidCredentials -> silent.message
                    is SchoolLoginOutcome.AccountLocked -> silent.message
                    else -> "教务登录已过期，请重新登录"
                }
                val expired = ScrapeResult.AuthExpired("eams", expiredMessage)
                return@run previous.copy(
                    courses = previous.courses.updated(expired),
                    grades = previous.grades.updated(expired),
                    exams = previous.exams.updated(expired),
                )
            }
            delay(1100)
            var gradeResult = fetchGrades(mode, meta)
            if (gradeResult is ScrapeResult.AuthExpired && trySilentReloginOnce()) {
                delay(800)
                gradeResult = fetchGrades(mode, meta)
            }

            delay(1100)
            var examResult = fetchParsed(EXAMS_PATH, mode, ExamsParser::parse)
            if (examResult is ScrapeResult.AuthExpired && trySilentReloginOnce()) {
                delay(800)
                examResult = fetchParsed(EXAMS_PATH, mode, ExamsParser::parse)
            }

            val courseData = previous.courses.updated(courseResult)
            val gradeData = previous.grades.updated(gradeResult)
            val examData = previous.exams.updated(examResult)
            val account = if (courseResult.isTrusted() && meta != null) {
                AccountMetaEntity(
                    studentId = username,
                    studentName = meta.studentName.ifBlank { previous.account?.studentName.orEmpty() },
                    eamsIds = meta.ids.ifBlank { previous.account?.eamsIds.orEmpty() },
                    semesterId = meta.semesterId.ifBlank { previous.account?.semesterId.orEmpty() },
                    semesterName = meta.semesterName.ifBlank { previous.account?.semesterName.orEmpty() },
                    lastSyncEpochMs = checkNotNull(courseData.fetchedAt),
                )
            } else previous.account
            database.withTransaction {
                if (courseResult.isTrusted()) {
                    store(COURSES, username, courseData) { rows, at ->
                        courses.replaceAll(rows.mapIndexed { i, item -> item.toEntity(i, at) })
                    }
                    if (account != null) accounts.replaceAll(listOf(account))
                }
                if (gradeResult.isTrusted()) {
                    store(GRADES, username, gradeData) { rows, at ->
                        grades.replaceAll(rows.mapIndexed { i, item -> item.toEntity(i, at) })
                    }
                }
                if (examResult.isTrusted()) {
                    store(EXAMS, username, examData) { rows, at ->
                        exams.replaceAll(rows.mapIndexed { i, item -> item.toEntity(i, at) })
                    }
                }
            }
            CampusSnapshot(username, account, courseData, gradeData, examData)
        }
        snapshot.value = refreshed
        if (refreshed.grades.trust == DataTrustLevel.TRUSTED_LIVE) {
            GradeRadarStore.onTrustedGradesSynced(appContext, username, refreshed.grades.items)
        }
        if (refreshed.courses.trust in setOf(DataTrustLevel.TRUSTED_EMPTY, DataTrustLevel.TRUSTED_LIVE)) {
            syncPush(settings, refreshed.courses.items)
            CampusWidgetStore.syncFromCampus(appContext, refreshed, settings)
            CourseAlarmScheduler.sync(appContext, refreshed, settings)
        }
    }

    suspend fun trySilentAutoLogin() = operations.withLock {
        val cached = pendingSilentInteractive
        pendingSilentInteractive = null
        val outcome = if (cached != null && SystemClock.elapsedRealtime() - cached.second < SILENT_INTERACTIVE_TTL_MS) {
            cached.first
        } else {
            auth.trySilentAutoLogin()
        }
        outcome.also {
            if (it is SchoolLoginOutcome.Success) {
                interactiveRoute = null
                showAccount(it.username)
            }
        }
    }

    suspend fun login(username: String, password: String, remember: Boolean) = operations.withLock {
        pendingSilentInteractive = null
        if (preferences.settings.first().activeUsername.let { it.isNotBlank() && it != username }) {
            clearIdentity(clearRememberedCredentials = true)
        }
        auth.loginWithPassword(username, password, remember).also {
            if (it is SchoolLoginOutcome.Success) {
                interactiveRoute = null
                showAccount(it.username)
            }
        }
    }

    suspend fun readSavedSchoolCredentials(expectedUsername: String? = null): SavedCredentials? =
        withContext(Dispatchers.IO) {
            runCatching { credentials.readSchool() }.getOrNull()?.takeIf { saved ->
                expectedUsername.isNullOrBlank() || saved.username.trim() == expectedUsername.trim()
            }
        }

    suspend fun readSavedSchoolUsername(): String? =
        readSavedSchoolCredentials()?.username?.trim()?.takeIf(String::isNotBlank)

    // Interactive authentication may produce a different identity from the one typed in the sheet.
    // Require the student ID returned by EAMS before binding any local records or credentials.
    suspend fun finishInteractiveLogin(
        username: String,
        password: String,
        remember: Boolean,
        landingUrl: String,
        manual: Boolean = false,
        silent: Boolean = false,
    ): SchoolLoginOutcome = operations.withLock {
        val mode = if (landingUrl.toHttpUrlOrNull()?.host == CampusService.EAMS.webVpnHost) {
            RouteMode.WEBVPN
        } else RouteMode.DIRECT
        val home = http.fetchWithAutoRoute(CampusService.EAMS, HOME, mode = mode)
        if (home !is HttpOutcome.Success || !isEamsUrl(home.finalUrl)) {
            if (!silent) discardInteractiveSession()
            else pendingSilentInteractive = null
            return@withLock SchoolLoginOutcome.NetworkError("无法确认教务登录，请重新认证")
        }

        val homeMeta = withContext(Dispatchers.Default) { CourseTableParser.extractMeta(home.body) }
        val studentId = if (homeMeta.studentId.isNotBlank()) {
            homeMeta.studentId
        } else {
            val (timetable, meta) = fetchTimetable(mode)
            if (timetable is ScrapeResult.AuthExpired) {
                if (!silent) discardInteractiveSession()
                else pendingSilentInteractive = null
                return@withLock SchoolLoginOutcome.NetworkError("网页认证尚未建立教务会话，请重试")
            }
            meta?.studentId.orEmpty()
        }
        if (manual && studentId.isBlank()) {
            discardInteractiveSession()
            return@withLock SchoolLoginOutcome.NetworkError("无法确认网页认证的学号，请重试")
        }
        if (username.isNotBlank() && studentId.isNotBlank() && studentId != username) {
            discardInteractiveSession()
            return@withLock SchoolLoginOutcome.InvalidCredentials("网页认证的学号与输入的学号不一致")
        }
        val verifiedUsername = studentId.ifBlank { username }
        withContext(Dispatchers.IO) {
            cookies.flush()
            if (remember && password.isNotEmpty()) credentials.writeSchool(verifiedUsername, password)
            else if (!remember) credentials.clearSchool()
            preferences.setSchoolLogin(verifiedUsername, remember)
        }
        auth.markInteractiveAuthSucceeded()
        pendingSilentInteractive = null
        interactiveRoute = mode
        showAccount(verifiedUsername)
        SchoolLoginOutcome.Success(verifiedUsername, viaSilentAutoLogin = silent)
    }

    suspend fun clearPendingSilentInteractive() = operations.withLock {
        pendingSilentInteractive = null
    }

    suspend fun cancelInteractiveLogin() = operations.withLock { discardInteractiveSession() }

    suspend fun prepareManualLogin(username: String) = operations.withLock {
        val active = preferences.settings.first().activeUsername
        if (active.isNotBlank() && active != username) clearIdentity(clearRememberedCredentials = true)
    }

    suspend fun clearBusinessCache() = operations.withLock {
        withContext(NonCancellable) {
            database.withTransaction {
                courses.clearAll()
                grades.clearAll()
                exams.clearAll()
                cache.clearAll()
            }
            snapshot.value = snapshot.value.copy(courses = CampusData(), grades = CampusData(), exams = CampusData())
            preferences.clearElectricityBalanceCache()
            ElectricityTrendStore.clearForLogout(appContext)
            ExamDismissStore.clearAll(appContext)
            CampusWidgetStore.clearForLogout(appContext)
            CourseAlarmScheduler.clearForLogout(appContext)
            syncPush(preferences.settings.first(), emptyList(), clearAcademicReminders = true)
        }
    }

    suspend fun logout() = operations.withLock { clearIdentity(clearRememberedCredentials = true) }

    private suspend fun clearIdentity(clearRememberedCredentials: Boolean) = withContext(NonCancellable) {
        // Cancel timetable alarms even if a later disk operation fails.
        snapshot.value = CampusSnapshot()
        ElectiveSessionStore.clear()
        EamsElectivesClient.resetElectiveMemoryState()
        resetEvaluationMemoryState()
        interactiveRoute = null
        pendingSilentInteractive = null
        preferences.clearElectricityBalanceCache()
        ElectricityTrendStore.clearForLogout(appContext)
        ExamDismissStore.clearAll(appContext)
        GradeRadarStore.clearForLogout(appContext)
        FocusSessionStore.clearForLogout(appContext)
        appContext.getSharedPreferences("home_drawer", Context.MODE_PRIVATE).edit().remove(
            cn.edu.haust.campusassistant.feature.home.EXAM_SPRINT_KEY,
        ).apply()
        parcelStore.clearForLogout()
        CampusWidgetStore.clearForLogout(appContext)
        CourseAlarmScheduler.clearForLogout(appContext)
        DdlAlertScheduler.clearForLogout(appContext)
        try {
            syncPush(preferences.settings.first(), emptyList(), clearAcademicReminders = true)
        } finally {
            try {
                database.withTransaction {
                    // Invalidate the per-table ownership records before clearing identity data.
                    listOf(COURSES, GRADES, EXAMS).forEach { cache.upsert(DiagnosticCacheEntity(it, "", 0L)) }
                }
            } finally {
                auth.logoutAndSwitchIdentity(clearRememberedCredentials)
            }
        }
    }

    private suspend fun discardInteractiveSession() = withContext(NonCancellable + Dispatchers.IO) {
        interactiveRoute = null
        pendingSilentInteractive = null
        http.cancelAllInFlight()
        cookies.clearDomainCookies("haust.edu.cn")
    }

    private fun showAccount(username: String) {
        val current = snapshot.value
        if (current.username != username) {
            snapshot.value = CampusSnapshot(username = username)
        } else if (current.authExpired) {
            snapshot.value = current.copy(
                courses = current.courses.clearAuthExpired(),
                grades = current.grades.clearAuthExpired(),
                exams = current.exams.clearAuthExpired(),
            )
        }
    }

    private fun <T> CampusData<T>.clearAuthExpired(): CampusData<T> =
        if (trust == DataTrustLevel.AUTH_EXPIRED) {
            copy(trust = if (hasSnapshot) DataTrustLevel.STALE_CACHE else null, message = null)
        } else {
            this
        }

    suspend fun setLiveCourseEnabled(enabled: Boolean) = operations.withLock {
        preferences.setLiveCourseEnabled(enabled)
        syncPush(preferences.settings.first(), snapshot.value.courses.items)
    }

    suspend fun setRemindLeadMinutes(minutes: Int) = operations.withLock {
        preferences.setRemindLeadMinutes(minutes.coerceIn(0, 60))
        syncPush(preferences.settings.first(), snapshot.value.courses.items)
    }

    suspend fun setRouteMode(mode: RouteMode) = operations.withLock {
        interactiveRoute = null
        cachedRouteMode = mode
        EamsElectivesClient.resetElectiveMemoryState()
        resetEvaluationMemoryState()
        preferences.setRouteMode(mode.name)
    }

    private suspend fun fetchTimetable(mode: RouteMode): Pair<ScrapeResult<List<CourseItem>>, EamsMeta?> {
        val index = fetchEamsWithAntiBurstRetry(TIMETABLE_INDEX, mode)
        val initial = parseResponse(index, CourseTableParser::parse)
        if (index !is HttpOutcome.Success || !isEamsUrl(index.finalUrl) || initial is ScrapeResult.AuthExpired) {
            return initial to null
        }
        val extracted = withContext(Dispatchers.Default) { CourseTableParser.extractMeta(index.body) }
        val cookieSemester = index.finalUrl.toHttpUrlOrNull()?.let { url ->
            cookies.loadForRequest(url).firstOrNull { it.name == "semester.id" }?.value.orEmpty()
        }.orEmpty()
        val meta = extracted.copy(semesterId = extracted.semesterId.ifBlank { cookieSemester })
        if (initial.isTrusted()) return initial to meta
        if (!idList.matches(meta.ids)) return initial to meta

        delay(550)
        val params = buildList {
            add("ignoreHead=1")
            if (semesterId.matches(meta.semesterId)) add("semester.id=${meta.semesterId}")
            add("setting.kind=std")
            add("startWeek=")
            add("ids=${meta.ids}")
        }.joinToString("&")
        val page = fetchEamsWithAntiBurstRetry(
            path = "$TIMETABLE_DATA?$params",
            mode = mode,
            headers = mapOf("Referer" to index.finalUrl),
        )
        val details = if (page is HttpOutcome.Success && isEamsUrl(page.finalUrl)) {
            withContext(Dispatchers.Default) { CourseTableParser.extractMeta(page.body) }
        } else null
        return parseResponse(page, CourseTableParser::parse) to (details?.let {
            meta.copy(
                semesterName = it.semesterName.ifBlank { meta.semesterName },
                studentName = it.studentName.ifBlank { meta.studentName },
                studentId = meta.studentId.ifBlank { it.studentId },
            )
        } ?: meta)
    }

    private suspend fun fetchEamsWithAntiBurstRetry(
        path: String,
        mode: RouteMode,
        headers: Map<String, String> = emptyMap(),
    ): HttpOutcome {
        var attempt = http.fetchWithAutoRoute(CampusService.EAMS, path, headers = headers, mode = mode)
        repeat(2) {
            if (attempt is HttpOutcome.Success && attempt.body.contains("请不要过快点击")) {
                delay(2200)
                attempt = http.fetchWithAutoRoute(CampusService.EAMS, path, headers = headers, mode = mode)
            } else {
                return attempt
            }
        }
        return attempt
    }

    private suspend fun <T> fetchParsed(
        path: String,
        mode: RouteMode,
        parser: (String, String?, Long) -> ScrapeResult<T>,
        headers: Map<String, String> = emptyMap(),
    ): ScrapeResult<T> = parseResponse(fetchEamsWithAntiBurstRetry(path, mode, headers = headers), parser)

    private suspend fun <T> parseResponse(
        response: HttpOutcome,
        parser: (String, String?, Long) -> ScrapeResult<T>,
    ): ScrapeResult<T> = withContext(Dispatchers.Default) {
        when (response) {
            is HttpOutcome.Success -> if (isEamsUrl(response.finalUrl)) {
                try {
                    parser(response.body, response.finalUrl, System.currentTimeMillis())
                } catch (error: CancellationException) {
                    throw error
                } catch (_: RuntimeException) {
                    ScrapeResult.NetworkOrParseError("eams", "无法解析教务页面")
                }
            } else ScrapeResult.NetworkOrParseError("eams", "教务服务跳转到了未知页面")
            is HttpOutcome.AuthRequired -> ScrapeResult.AuthExpired("eams", "教务登录已过期，请重新登录")
            is HttpOutcome.NetworkError -> ScrapeResult.NetworkOrParseError(
                "eams",
                response.statusCode?.let { "无法连接教务服务（HTTP $it），请重试" } ?: "无法连接教务服务，请重试",
            )
        }
    }

    private fun isEamsUrl(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.port == 443 && parsed.username.isEmpty() && parsed.password.isEmpty() &&
            parsed.encodedPath.startsWith("/eams/") &&
            parsed.host in setOf(CampusService.EAMS.directHost, CampusService.EAMS.webVpnHost)
    }

    private suspend fun <T> store(
        key: String,
        username: String,
        data: CampusData<T>,
        replace: suspend (List<T>, Long) -> Unit,
    ) {
        val time = checkNotNull(data.fetchedAt)
        replace(data.items, time)
        cache.upsert(DiagnosticCacheEntity(key, username, time))
    }

    suspend fun resyncPush() {
        val current = snapshot.value
        val currentSettings = preferences.settings.first()
        syncPush(
            settings = currentSettings,
            timetable = current.courses.items,
            clearAcademicReminders = current.username.isBlank(),
        )
    }

    private suspend fun syncPush(
        settings: AppSettings,
        timetable: List<CourseItem>,
        clearAcademicReminders: Boolean = false,
    ) = withContext(Dispatchers.Main.immediate) {
        val now = System.currentTimeMillis()
        val masterEnabled = PushPrefsBridge.isMasterEnabled(pushPreferences) && !clearAcademicReminders
        val slots = if (masterEnabled) {
            settings.termMonday()?.let {
                LiveSessionBuilder.build(timetable, it, now, settings.remindLeadMinutes.coerceIn(0, 60))
            }.orEmpty()
        } else emptyList()
        val sessions = slots.map { slot ->
            LiveCourseSession(
                name = slot.name, room = slot.room, timeText = slot.timeText, muteKey = slot.muteKey,
                startAt = slot.startAtMs, endAt = slot.endAtMs, remindAt = slot.remindAtMs,
                segments = slot.segments.map { (start, end) -> CourseSegment(start, end) },
            )
        }
        val existing = pushPreferences.jsonArray(PushContract.SCHEDULES)?.objects()?.mapNotNull { row ->
            val channel = row.optString("channel")
            val at = row.optLong("triggerAt")
            val id = row.optInt("id")
            val title = row.optString("title")
            if (channel == PushContract.CHANNEL_COURSE || channel == PushContract.CHANNEL_EXAM ||
                at <= now + 5_000 || id <= 0 || title.isBlank()
            ) null else PushReminder(id, at, channel, title, row.optString("body"), row.optString("route", "home"))
        }?.toList().orEmpty()
        val usedIds = existing.mapTo(mutableSetOf(), PushReminder::id)
        val courseReminders = if (masterEnabled) {
            slots.filter { it.remindAtMs > now + 5_000 }.map { slot ->
                var id = 1_000_000_000 + (slot.muteKey.hashCode() and 0x1fff_ffff)
                while (!usedIds.add(id)) id++
                PushReminder(id, slot.remindAtMs, PushContract.CHANNEL_COURSE, slot.name,
                    listOf(slot.timeText, slot.room).filter(String::isNotBlank).joinToString(" · "), "schedule")
            }
        } else emptyList()
        val examReminders = if (masterEnabled && PushPrefsBridge.isExamCountdownEnabled(pushPreferences)) {
            buildExamReminders(snapshot.value.exams.items, now, usedIds)
        } else emptyList()
        with(pushPreferences) {
            push.syncSchedules(
                reminders = if (masterEnabled) existing + courseReminders + examReminders else emptyList(),
                liveConfig = LiveCourseConfig(
                    enabled = masterEnabled && settings.liveCourseEnabled,
                    chipMode = getString("live_chip_mode", "countdown") ?: "countdown",
                    showActions = getBoolean("live_show_actions", true),
                    duringClass = getBoolean("live_during_class", true),
                    breakStatus = getBoolean("live_break_status", true),
                    autoDnd = masterEnabled && getBoolean(PushPrefsBridge.KEY_AUTO_DND, false),
                    autoMuteMedia = masterEnabled && getBoolean(PushPrefsBridge.KEY_AUTO_MUTE_MEDIA, false),
                    soundMode = getString(PushPrefsBridge.KEY_SOUND_MODE, "silent") ?: "silent",
                    quietLeadMinutes = getInt("live_quiet_lead_minutes", 0),
                    quietDelayRestoreMinutes = getInt("live_quiet_restore_minutes", 0),
                ),
                sessions = sessions,
                bedtimeConfig = BedtimeConfig(
                    masterEnabled && getBoolean(PushPrefsBridge.KEY_BEDTIME_ENABLED, false),
                    getString(PushPrefsBridge.KEY_BEDTIME_TIME, "22:00") ?: "22:00",
                ),
                noticeDigestConfig = NoticeDigestConfig(
                    enabled = masterEnabled && getBoolean(PushPrefsBridge.KEY_NOTICE_DIGEST_ENABLED, false),
                    time = getString(PushPrefsBridge.KEY_NOTICE_DIGEST_TIME, "12:00") ?: "12:00",
                    colleges = jsonArray("notice_digest_colleges_json")?.objects()?.map {
                        NoticeDigestCollege(it.optString("id"), it.optString("shortName"), it.optString("listUrl"))
                    }?.toList().orEmpty(),
                    fallbackNotices = jsonArray("notice_digest_fallback_json")?.objects()?.map {
                        NoticeDigestItem(it.optString("key"), it.optString("sourceName"),
                            it.optString("title"), it.optString("date"))
                    }?.toList().orEmpty(),
                ),
            )
        }
        if (clearAcademicReminders) {
            PushPrefsBridge.clearPowerCooldown(appContext)
            ExamDismissStore.clearAll(appContext)
        }
    }

    private fun buildExamReminders(
        examItems: List<ExamItem>,
        now: Long,
        usedIds: MutableSet<Int>,
    ): List<PushReminder> {
        if (examItems.isEmpty()) return emptyList()
        val out = mutableListOf<PushReminder>()
        examOccurrences(examItems).forEach { occ ->
            val date = occ.date ?: return@forEach
            val course = occ.exam.courseName.trim().ifBlank { "考试" }
            // 考前 7 天 & 3 天 09:00 复习提醒（跳资料页查看考前推荐）
            listOf(7L, 3L).forEach { daysBefore ->
                val at = date.minusDays(daysBefore).atTime(9, 0).atZone(CampusZone).toInstant().toEpochMilli()
                if (at > now + 5_000L) {
                    var id = 1_200_000_000 + (("${occ.exam.id}:$course:$daysBefore").hashCode() and 0x0fff_ffff)
                    while (!usedIds.add(id)) id++
                    out += PushReminder(
                        id = id,
                        triggerAt = at,
                        channel = PushContract.CHANNEL_EXAM,
                        title = "距《$course》考试还有 $daysBefore 天",
                        body = "已为你整理本地考前复习资料，点击查看。${occ.context}",
                        route = "resources",
                    )
                }
            }
            // 考前 1 小时考场提醒
            val startAt = occ.start
            if (startAt != null && startAt - 3_600_000L > now + 5_000L) {
                var id = 1_300_000_000 + (("${occ.exam.id}:$course:1h").hashCode() and 0x0fff_ffff)
                while (!usedIds.add(id)) id++
                out += PushReminder(
                    id = id,
                    triggerAt = startAt - 3_600_000L,
                    channel = PushContract.CHANNEL_EXAM,
                    title = "1 小时后考试：$course",
                    body = occ.context.ifBlank { "请提前携带学生证与文具前往考场" },
                    route = "exam",
                )
            }
        }
        return out.sortedBy(PushReminder::triggerAt).take(40)
    }

    internal companion object {
        const val HOME = "/eams/homeExt.action"
        const val TIMETABLE_INDEX = "/eams/courseTableForStd.action"
        private const val TIMETABLE_DATA = "/eams/courseTableForStd!courseTable.action"
        private const val GRADES_HOME = "/eams/teach/grade/course/person.action"
        private const val GRADES_HISTORY = "/eams/teach/grade/course/person!historyCourseGrade.action?projectType=MAJOR"
        private const val GRADES_SEARCH = "/eams/teach/grade/course/person!search.action"
        private const val EXAMS_PATH = "/eams/stdExamTable!examTable.action"
        private const val COURSES = "phase1.courses"
        private const val GRADES = "phase1.grades"
        private const val EXAMS = "phase1.exams"
        private const val SILENT_INTERACTIVE_TTL_MS = 15_000L
        private val idList = Regex("""\d+(,\d+)*""")
        private val semesterId = Regex("""\d+""")
    }
}

private fun ScrapeResult<*>.isTrusted() = this is ScrapeResult.TrustedData || this is ScrapeResult.TrustedEmpty

private fun <T, R> ScrapeResult<T>.mapData(transform: (T) -> R): ScrapeResult<R> = when (this) {
    is ScrapeResult.TrustedData -> ScrapeResult.TrustedData(transform(data), fetchedAtEpochMs, source)
    is ScrapeResult.StaleCache -> ScrapeResult.StaleCache(transform(cachedData), cachedAtEpochMs, refreshError)
    is ScrapeResult.TrustedEmpty -> this
    is ScrapeResult.AuthExpired -> this
    is ScrapeResult.NetworkOrParseError -> this
    is ScrapeResult.NotIntegrated -> this
}

private fun <T> CampusData<T>.updated(result: ScrapeResult<List<T>>): CampusData<T> = when (result) {
    is ScrapeResult.TrustedData -> CampusData(result.data, result.trustLevel, result.fetchedAtEpochMs)
    is ScrapeResult.TrustedEmpty -> CampusData(trust = result.trustLevel, fetchedAt = result.fetchedAtEpochMs)
    is ScrapeResult.StaleCache -> CampusData(result.cachedData, result.trustLevel, result.cachedAtEpochMs, result.refreshError)
    is ScrapeResult.AuthExpired -> copy(trust = result.trustLevel, message = "教务登录已过期，请重新登录")
    is ScrapeResult.NetworkOrParseError -> copy(
        trust = if (hasSnapshot) DataTrustLevel.STALE_CACHE else result.trustLevel,
        message = if (result.detail.startsWith("无法连接")) result.detail else "无法读取教务页面，请稍后重试",
    )
    is ScrapeResult.NotIntegrated -> copy(trust = result.trustLevel)
}

private fun String.sourceId() = if (startsWith("phase1:")) substringAfter(':').substringAfter(':') else this

private fun CourseEntity.toItem() = CourseItem(
    id.sourceId(), name, teacher, room, dayOfWeek, startPeriod, endPeriod,
    weeksCsv.split(',').mapNotNull(String::toIntOrNull), weeksText, isExperiment, credits, code, category,
)
private fun CourseItem.toEntity(index: Int, at: Long) = CourseEntity(
    "phase1:$index:$id", name, teacher, room, dayOfWeek, startPeriod, endPeriod,
    weeks.joinToString(","), weeksText, isExperiment, credits, at, code, category,
)
private fun GradeEntity.toItem() = GradeItem(
    courseCode, courseName, semester, credits, scoreText, numericScore, gpa, category, passed, isRetake,
)
private fun GradeItem.toEntity(index: Int, at: Long) = GradeEntity(
    "$index:$semester:$courseCode", courseCode, courseName, semester, credits,
    scoreText, numericScore, gpa, category, passed, isRetake, at,
)
private fun ExamEntity.toItem() = ExamItem(id.sourceId(), courseName, dateText, timeText, room, seatNumber, status, semester)
private fun ExamItem.toEntity(index: Int, at: Long) =
    ExamEntity("phase1:$index:$id", courseName, dateText, timeText, room, seatNumber, status, semester, at)
