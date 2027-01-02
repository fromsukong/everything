package com.fromsukong.everything.ui

import androidx.compose.ui.graphics.Color
import com.fromsukong.everything.calendar.CalendarSendState
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.career.CareerViewDto
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ItemSuggestionDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SummaryCardKey
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.domain.AccountActivitySnapshot
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.activeProjectIdsOf
import com.fromsukong.everything.domain.activeProjectsOf
import com.fromsukong.everything.domain.resolveStoredSpace
import com.fromsukong.everything.domain.spaceColorArgbFor
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.money.BankAppEntry
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.MoneyHoldingsDto
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.MoneySummaryDto
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.tracking.TrackingStatus
import java.time.Instant
import java.time.LocalDate

enum class AppDestination(val id: String, val label: String) {
    TODAY("today", "Today"),
    TASKS("tasks", "Tasks"),
    TIME("time", "Time"),
    HABITS("habits", "Habits"),
    GOALS("goals", "Goals"),
    BODY("body", "Body"),
    MONEY("money", "Wealth"),
    PARA("para", "PARA"),
    CONTACTS("contacts", "Contacts"),
    ACCOUNT("account", "Account"),
    ;

    fun toRoute(): NavRoute = when (this) {
        TODAY -> NavRoute.Home
        TASKS -> NavRoute.Tasks
        TIME -> NavRoute.Time
        HABITS -> NavRoute.Habits
        GOALS -> NavRoute.Goals
        BODY -> NavRoute.Body
        MONEY -> NavRoute.Money
        PARA -> NavRoute.Projects
        CONTACTS -> NavRoute.Contacts
        ACCOUNT -> NavRoute.Account
    }

    companion object {
        fun fromId(id: String, fallback: AppDestination): AppDestination =
            entries.firstOrNull { it.id == id } ?: fallback
    }
}

enum class CaptureKind(val label: String) {
    TASK("Task"),
    GROCERY("Grocery list"),
    WEIGHT("Weight"),
}

data class PendingTaskUndo(
    val task: TaskDto,
    val token: Long,
    val idempotencyKey: String,
)

data class NewTaskInput(
    val rawText: String,
    val spaceId: String? = null,
    val plannedDate: String? = null,
    val plannedTime: String? = null,
    val dueDate: String? = null,
    val repeat: String? = null,
    val notify: Boolean = true,
)

/** Active sub-view inside the Money screen. */
enum class MoneySegment(val label: String) {
    SPENDING("Spending"),
    WEALTH("Wealth"),
}

/** The open add/edit sheet for one holding. */
data class HoldingSheetState(
    val id: String,
    val existing: MoneyHoldingDto? = null,
    val saving: Boolean = false,
    val error: String? = null,
)

enum class SettingsPage(val id: String, val title: String) {
    SERVER("server", "Server"),
    CALENDARS("calendars", "Calendars"),
    TRACKING("tracking", "Tracking"),
    HEALTH_CONNECT("health_connect", "Health Connect"),
    NOTIFICATIONS("notifications", "Notifications"),
    SYNC("sync", "Sync"),
}

data class AccountStatsUiState(
    val doneTasks: List<TaskDto> = emptyList(),
    val doneTasksLoaded: Boolean = false,
    val doneTasksError: String? = null,
    val tasksLoaded: Boolean = false,
    val habitsLoaded: Boolean = false,
    val goalsLoaded: Boolean = false,
    val contactsLoaded: Boolean = false,
    val accountMoneyMonth: MoneyMonthDto? = null,
    val accountMoneyError: String? = null,
    val activitySnapshot: AccountActivitySnapshot? = null,
    val activityAvailability: HealthAvailability = HealthAvailability.UNAVAILABLE,
    val activityStepsAllowed: Boolean = false,
    val activityWorkoutsAllowed: Boolean = false,
    val activityLoaded: Boolean = false,
    val activityError: String? = null,
)

data class MainUiState(
    val config: ServerConfig = ServerConfig(baseUrl = "", bearerToken = "", deviceId = ""),
    val today: TodayResponse? = null,
    val allTasks: List<TaskDto> = emptyList(),
    val blocks: List<PlanBlockDto> = emptyList(),
    val paraItems: List<ParaItemDto> = emptyList(),
    val itemSuggestions: List<ItemSuggestionDto> = emptyList(),
    val snapshotFetchedAtMs: Long? = null,
    val optimisticallyCompletedIds: Set<String> = emptySet(),
    val pendingUndo: PendingTaskUndo? = null,
    val pendingOutboxCount: Int = 0,
    val deadOutboxCount: Int = 0,
    val isSyncing: Boolean = false,
    val authError: Boolean = false,
    val lastSyncError: String? = null,
    val lastHealthError: String? = null,
    val healthAvailability: HealthAvailability = HealthAvailability.UNAVAILABLE,
    val healthPermissionsGranted: Boolean = false,
    val healthPermissionState: HealthPermissionState = HealthPermissionState(),
    val requestableHealthPermissions: Set<String> = HealthConnectReader.REQUIRED_PERMISSIONS,
    val calendarPermissionGranted: Boolean = false,
    val writeCalendarPermissionGranted: Boolean = false,
    val notificationPermissionGranted: Boolean = true,
    val requestNotificationPermissionNonce: Long = 0L,
    val deviceCalendars: List<DeviceCalendarInfo> = emptyList(),
    val calendarEvents: List<DeviceCalendarEvent> = emptyList(),
    val calendarSpaceIds: Map<Long, String> = emptyMap(),
    val lastEventCalendarBySpace: Map<String, Long> = emptyMap(),
    val calendarLastSentAtMs: Long? = null,
    val calendarSyncError: String? = null,
    val calendarSend: CalendarSendState? = null,
    val trackingStatus: TrackingStatus = TrackingStatus(),
    val navStack: NavStack = NavStack.Home,
    val selectedSpace: SpaceSelection = SpaceSelection.Personal,
    val timeSelectedDate: LocalDate? = null,
    val expandedSummaryCards: Set<SummaryCardKey> = emptySet(),
    val blockSheet: BlockSheetState? = null,
    val eventSheet: EventSheetState? = null,
    val showSpacesSheet: Boolean = false,
    val showQuickCaptureSheet: Boolean = false,
    val quickCaptureInitialText: String = "",
    val quickCaptureKind: CaptureKind = CaptureKind.TASK,
    val quickCaptureSpaceId: String? = null,
    /** Text shared from another app, which can become a task or grocery items. */
    val quickCaptureShared: Boolean = false,
    val quickCaptureError: String? = null,
    val showMoneyBankPicker: Boolean = false,
    val moneyAccessGranted: Boolean = false,
    val moneyApps: List<BankAppEntry> = emptyList(),
    val moneySummary: MoneySummaryDto? = null,
    val moneyMonthKey: String? = null,
    val moneyMonth: MoneyMonthDto? = null,
    val moneySegment: MoneySegment = MoneySegment.SPENDING,
    val moneyBudgetSpace: String? = null,
    val moneySpaceMonths: Map<String, MoneyMonthDto> = emptyMap(),
    val moneyLoading: Boolean = false,
    val moneyError: String? = null,
    val moneySheetSaving: Boolean = false,
    val moneySheetError: String? = null,
    val selectedMoneyTx: MoneyMonthTxDto? = null,
    val showMoneyBudgetSheet: Boolean = false,
    val moneyHoldings: MoneyHoldingsDto? = null,
    val moneyHoldingsError: String? = null,
    val holdingSheet: HoldingSheetState? = null,
    val moneyOwes: MoneyOwesUiState = MoneyOwesUiState(),
    val eventPeople: EventPeopleUiState = EventPeopleUiState(),
    val accountStats: AccountStatsUiState = AccountStatsUiState(),
    val habits: List<HabitProgressDto> = emptyList(),
    val habitsLoading: Boolean = false,
    val habitsError: String? = null,
    val habitSheet: HabitSheetState? = null,
    val nfcLinkSheet: NfcLinkSheetState? = null,
    val goals: List<GoalDto> = emptyList(),
    val goalsLoading: Boolean = false,
    val goalsError: String? = null,
    val goalSheet: GoalSheetState? = null,
    val profile: ProfileViewDto? = null,
    val profileSupported: Boolean = true,
    val profilePhotoBytes: ByteArray? = null,
    val profilePhotoSaving: Boolean = false,
    val showProfileEditSheet: Boolean = false,
    val profileSheetError: String? = null,
    val profileLoading: Boolean = false,
    val profileError: String? = null,
    val profileSaving: Boolean = false,
    val places: PlacesUiState = PlacesUiState(),
    val career: CareerViewDto? = null,
    val careerLoading: Boolean = false,
    val careerError: String? = null,
    val careerRoleSheet: CareerRoleSheetState? = null,
    val careerPaySheet: CareerPaySheetState? = null,
    val paraEditSheet: ParaEditSheetState? = null,
    val paraThumbnails: Map<String, ByteArray> = emptyMap(),
    val selectedTask: TaskDto? = null,
    val isTestingConnection: Boolean = false,
    val connectionTestStatus: String? = null,
    val nowInstant: Instant = Instant.now(),
    val transientMessage: String? = null,
) {
    val activeProjects: List<ParaItemDto>
        get() = activeProjectsOf(paraItems)

    val activeProjectIds: Set<String>
        get() = activeProjectIdsOf(paraItems)

    val effectiveSpace: SpaceSelection
        get() = resolveStoredSpace(selectedSpace, paraItems)

    val selectedProject: ParaItemDto?
        get() = (effectiveSpace as? SpaceSelection.Project)?.let { project ->
            activeProjects.firstOrNull { it.id == project.projectId }
        }

    val todayBkk: LocalDate
        get() = today?.todayDateBkk
            ?.takeIf { it.length >= 10 }
            ?.let { runCatching { LocalDate.parse(it.substring(0, 10)) }.getOrNull() }
            ?: nowInstant.atZone(BangkokZone).toLocalDate()

    val effectiveTimeDate: LocalDate
        get() = timeSelectedDate ?: todayBkk
}

fun spaceColorFor(key: String): Color = Color(spaceColorArgbFor(key))
