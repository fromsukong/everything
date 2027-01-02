package com.fromsukong.everything.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.EventRemoveScope
import com.fromsukong.everything.calendar.NewCalendarEventDraft
import com.fromsukong.everything.career.CareerPayDto
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.PutCareerPayRequest
import com.fromsukong.everything.career.PutCareerRoleRequest
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PatchTaskOutboxPayload
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.SummaryCardKey
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.PutGoalRequest
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.habits.PutHabitRequest
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactPhotoCache
import com.fromsukong.everything.money.HoldingInput
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.OweKind
import com.fromsukong.everything.money.PutOweRequest
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.places.PutPlaceRequest
import com.fromsukong.everything.profile.PutProfileRequest
import com.fromsukong.everything.para.ColorPatch
import com.fromsukong.everything.periods.DatePatch
import com.fromsukong.everything.routines.PutRoutineRequest
import com.fromsukong.everything.routines.RoutineDto
import com.fromsukong.everything.tracking.PhoneSource
import com.fromsukong.everything.ui.components.BottomNavBar
import com.fromsukong.everything.ui.screens.AccountScreen
import com.fromsukong.everything.ui.screens.BodyScreen
import com.fromsukong.everything.ui.screens.ContactDetailScreen
import com.fromsukong.everything.ui.screens.ContactsScreen
import com.fromsukong.everything.ui.screens.FirstRunScreen
import com.fromsukong.everything.ui.screens.GoalsScreen
import com.fromsukong.everything.ui.screens.HabitsScreen
import com.fromsukong.everything.ui.screens.MoneyScreen
import com.fromsukong.everything.ui.screens.ParaDetailScreen
import com.fromsukong.everything.ui.screens.ParaScreen
import com.fromsukong.everything.ui.screens.PeaceOfMindScreen
import com.fromsukong.everything.ui.screens.PlacesScreen
import com.fromsukong.everything.ui.screens.RoutinesScreen
import com.fromsukong.everything.ui.screens.SettingsScreen
import com.fromsukong.everything.ui.screens.TasksScreen
import com.fromsukong.everything.ui.screens.TimeScreen
import com.fromsukong.everything.ui.screens.TodayScreen
import java.time.LocalDate
import java.time.LocalTime

private const val NAV_ANIM_DURATION_MS = 220

data class EverythingAppActions(
    val onNavigate: (NavRoute) -> Unit = {},
    val onSwitchTab: (NavRoute) -> Unit = onNavigate,
    val onResetTo: (NavRoute, NavRoute) -> Unit = { _, target -> onNavigate(target) },
    val onBack: () -> Unit = {},
    val onTimeDateChange: (LocalDate) -> Unit = {},
    val onSummaryToggle: (SummaryCardKey, Boolean) -> Unit = { _, _ -> },
    val onEventClick: (DeviceCalendarEvent) -> Unit = {},
    val onOpenEventInCalendarApp: (DeviceCalendarEvent) -> Unit = {},
    val onRequestRemoveEvent: () -> Unit = {},
    val onEventRemoveScopeChange: (EventRemoveScope) -> Unit = {},
    val onCancelEventRemoval: () -> Unit = {},
    val onConfirmRemoveEvent: () -> Unit = {},
    val onDismissEventSheet: () -> Unit = {},
    val onOpenNewBlock: (LocalDate, LocalTime) -> Unit = { _, _ -> },
    val onOpenNewBlockForPara: (String) -> Unit = {},
    val onOpenBlockForTask: (TaskDto) -> Unit = {},
    val onOpenExistingBlock: (PlanBlockDto) -> Unit = {},
    val onBlockMoveOrResize: (PlanBlockDto, LocalDate, DragTimeRange) -> Unit = { _, _, _ -> },
    val onBlockSheetModeChange: (BlockSheetMode) -> Unit = {},
    val onCreateCalendarEvent: (NewCalendarEventDraft) -> Unit = {},
    val onRequestWriteCalendarPermission: () -> Unit = {},
    val onDismissBlockSheet: () -> Unit = {},
    val onSaveBlock: (PlanBlockDto?, BlockEditScope, BlockDraft) -> Unit = { _, _, _ -> },
    val onRemoveBlock: (PlanBlockDto, BlockEditScope) -> Unit = { _, _ -> },
    val onOpenCapture: (CaptureKind) -> Unit = {},
    val onOpenCaptureForPara: (String?) -> Unit = { onOpenCapture(CaptureKind.TASK) },
    val onDismissCapture: () -> Unit = {},
    val onCaptureKindChange: (CaptureKind) -> Unit = {},
    val onCaptureParaChange: (String?) -> Unit = {},
    val onSubmitTask: (NewTaskInput) -> Boolean = { false },
    val onSubmitWeight: (String) -> Boolean = { false },
    val onSubmitGrocery: (List<String>) -> Unit = {},
    val onCompleteTask: (TaskDto) -> Unit = {},
    val onRescheduleTask: (String, String, Boolean, String?) -> Unit = { _, _, _, _ -> },
    val onPatchTask: (PatchTaskOutboxPayload) -> Unit = {},
    val onAddTaskItem: (String, String) -> Int = { _, _ -> 0 },
    val onSetTaskItemDone: (String, String, Boolean) -> Unit = { _, _, _ -> },
    val onRemoveTaskItem: (String, String) -> Unit = { _, _ -> },
    val onUndoComplete: (Long) -> Unit = {},
    val onCommitUndo: (Long) -> Unit = {},
    val onSelectTask: (TaskDto?) -> Unit = {},
    val onRequestCalendarPermission: () -> Unit = {},
    val onRequestNotificationPermission: () -> Unit = {},
    val onSyncCalendarsNow: () -> Unit = {},
    val onOpenSettingsPage: (SettingsPage) -> Unit = { onNavigate(NavRoute.Settings(it)) },
    val onOpenTrackingSettings: () -> Unit = { onResetTo(NavRoute.Home, NavRoute.Settings(SettingsPage.TRACKING)) },
    val onOpenCalendarSettingsNotice: () -> Unit = { onResetTo(NavRoute.Home, NavRoute.Settings(SettingsPage.CALENDARS)) },
    val onRefreshHabits: () -> Unit = {},
    val onNewHabit: () -> Unit = {},
    val onEditHabit: (HabitProgressDto) -> Unit = {},
    val onDismissHabitSheet: () -> Unit = {},
    val onSaveHabit: (PutHabitRequest) -> Unit = {},
    val onDeleteHabit: () -> Unit = {},
    val onLinkHabitTag: (HabitProgressDto) -> Unit = {},
    val onDismissNfcLink: () -> Unit = {},
    val onOpenNfcSettings: () -> Unit = {},
    val onRetryNfcLink: () -> Unit = {},
    val onRefreshGoals: () -> Unit = {},
    val onNewGoal: () -> Unit = {},
    val onEditGoal: (GoalDto) -> Unit = {},
    val onDismissGoalSheet: () -> Unit = {},
    val onSaveGoal: (PutGoalRequest) -> Unit = {},
    val onDeleteGoal: () -> Unit = {},
    val onToggleGoalStep: (GoalDto, String) -> Unit = { _, _ -> },
    val onDropGoal: (GoalDto) -> Unit = {},
    val onReopenGoal: (GoalDto) -> Unit = {},
    val onSaveBirthDate: (String) -> Unit = {},
    val onOpenProfileEdit: () -> Unit = {},
    val onDismissProfileEdit: () -> Unit = {},
    val onOpenPurposeEdit: () -> Unit = {},
    val onDismissPurposeEdit: () -> Unit = {},
    val onSaveProfile: (PutProfileRequest) -> Unit = {},
    val onPickProfilePhoto: () -> Unit = {},
    val onRemoveProfilePhoto: () -> Unit = {},
    val onCopyText: (label: String, value: String) -> Unit = { _, _ -> },
    val onOpenInMaps: (String) -> Unit = {},
    val onRefreshProfile: () -> Unit = {},
    val onRefreshPlaces: () -> Unit = {},
    val onAddPlace: () -> Unit = {},
    val onEditPlace: (PlaceDto) -> Unit = {},
    val onDismissPlaceSheet: () -> Unit = {},
    val onSavePlace: (PutPlaceRequest) -> Unit = {},
    val onDeletePlace: () -> Unit = {},
    val onRefreshRoutines: () -> Unit = {},
    val onAddRoutine: () -> Unit = {},
    val onEditRoutine: (RoutineDto) -> Unit = {},
    val onDismissRoutineSheet: () -> Unit = {},
    val onSaveRoutine: (PutRoutineRequest) -> Unit = {},
    val onDeleteRoutine: () -> Unit = {},
    val onRefreshCareer: () -> Unit = {},
    val onAddCareerRole: () -> Unit = {},
    val onOpenCareerRole: (CareerRoleDto) -> Unit = {},
    val onDismissCareerRoleSheet: () -> Unit = {},
    val onSaveCareerRole: (PutCareerRoleRequest, Long?) -> Unit = { _, _ -> },
    val onRetryCareerRolePay: () -> Unit = {},
    val onDeleteCareerRole: () -> Unit = {},
    val onAddCareerPay: (String) -> Unit = {},
    val onEditCareerPay: (String, CareerPayDto) -> Unit = { _, _ -> },
    val onDismissCareerPaySheet: () -> Unit = {},
    val onSaveCareerPay: (PutCareerPayRequest) -> Unit = {},
    val onDeleteCareerPay: () -> Unit = {},
    val onEditParaItem: (ParaItemDto) -> Unit = {},
    val onDismissParaEditSheet: () -> Unit = {},
    val onPickParaImage: (String) -> Unit = {},
    val onRemoveParaImage: (String) -> Unit = {},
    val onSaveParaItem: (DatePatch, DatePatch, ColorPatch) -> Unit = { _, _, _ -> },
    val onRefreshContacts: () -> Unit = {},
    val onTestConnection: (String) -> Unit = {},
    val onSaveServer: (String, String, String) -> String? = { _, _, _ -> null },
    val onClearCredentials: () -> Unit = {},
    val onRequestHealthPermissions: () -> Unit = {},
    val onOpenHealthSettings: () -> Unit = {},
    val onRetryFailedSync: () -> Unit = {},
    val onDiscardFailedSync: () -> Unit = {},
    val onClearTransientMessage: () -> Unit = {},
    val onOpenNotificationAccessSettings: () -> Unit = {},
    val onSetTrackingEnabled: (Boolean) -> Unit = {},
    val onRequestTrackingLocation: () -> Unit = {},
    val onRequestBatteryUnrestricted: () -> Unit = {},
    val onOpenUsageAccessSettings: () -> Unit = {},
    val onRequestPhoneSource: (PhoneSource) -> Unit = {},
    val onOpenMoneyBankPicker: () -> Unit = {},
    val onDismissMoneyBankPicker: () -> Unit = {},
    val onToggleMoneyBankApp: (String, Boolean) -> Unit = { _, _ -> },
    val onImportStatement: () -> Unit = {},
    val onMoneyPrevMonth: () -> Unit = {},
    val onMoneyNextMonth: () -> Unit = {},
    val onMoneySelectMonth: (String) -> Unit = {},
    val onSelectMoneySegment: (MoneySegment) -> Unit = {},
    val onOpenMoneyBudget: () -> Unit = {},
    val onOpenMoneyBudgetForSpace: (String) -> Unit = {},
    val onDismissMoneyBudget: () -> Unit = {},
    val onSaveMoneyBudget: (String) -> Unit = {},
    val onRemoveMoneyBudget: () -> Unit = {},
    val onSelectMoneyTx: (MoneyMonthTxDto?) -> Unit = {},
    val onAddHolding: () -> Unit = {},
    val onSelectHolding: (MoneyHoldingDto) -> Unit = {},
    val onDismissHolding: () -> Unit = {},
    val onSaveHolding: (HoldingInput) -> Unit = {},
    val onRemoveHolding: () -> Unit = {},
    val onSaveMoneyTx: (MoneyMonthTxDto, String, String, Boolean) -> Unit = { _, _, _, _ -> },
    val onCreateContact: suspend (String, String) -> Result<ContactDto> = { _, _ ->
        Result.failure(IllegalStateException("Not available"))
    },
    val onAddPerson: () -> Unit = {},
    val onSelectPerson: (ContactDto) -> Unit = {},
    val onOpenContactDetail: (ContactDto) -> Unit = {},
    val onLoadContactDetail: (String, Boolean) -> Unit = { _, _ -> },
    val onLogMeetingToday: (String, String?) -> Unit = { _, _ -> },
    val onFetchContactPhoto: (String) -> Unit = {},
    val onPickContactPhoto: (ContactDto, Uri) -> Unit = { _, _ -> },
    val onRemoveContactPhoto: (String) -> Unit = {},
    val onOpenContactOwe: (ContactDto, String) -> Unit = { _, _ -> },
    val onDismissContactSheet: () -> Unit = {},
    val onSaveContact: (String, ContactProfileDraft) -> Unit = { _, _ -> },
    val onDeleteContact: (String) -> Unit = {},
    val onOpenQuickOwe: (String) -> Unit = {},
    val onDismissQuickOwe: () -> Unit = {},
    val onSaveStandaloneOwe: (String, String, String, String, String, String?, Boolean) -> Unit = { _, _, _, _, _, _, _ -> },
    val onSaveTxOwes: (MoneyMonthTxDto, List<Pair<String, PutOweRequest>>, () -> Unit) -> Unit = { _, _, _ -> },
    val onDeleteOwe: (String, String?) -> Unit = { _, _ -> },
    val onAddEventPerson: (DeviceCalendarEvent, ContactDto) -> Unit = { _, _ -> },
    val onRemoveEventPerson: (DeviceCalendarEvent, String) -> Unit = { _, _ -> },
)

@Composable
fun EverythingApp(
    state: MainUiState,
    actions: EverythingAppActions,
    photoCache: ContactPhotoCache? = null,
) {
    val colors = EverythingThemeTokens.colors
    val snackbarHostState = remember { SnackbarHostState() }
    val stateHolder = rememberSaveableStateHolder()
    val previousIds = remember { mutableStateOf(state.navStack.entries.map { it.id }.toSet()) }

    LaunchedEffect(state.navStack) {
        val currentIds = state.navStack.entries.map { it.id }.toSet()
        // Keep root tab states alive across tab switches so all four root tabs preserve scroll position.
        (previousIds.value - currentIds - NavStack.RootIds).forEach { removedId ->
            stateHolder.removeState(removedId)
        }
        previousIds.value = currentIds
    }

    LaunchedEffect(state.pendingUndo?.token) {
        val pending = state.pendingUndo ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = "Completed · ${pending.task.title}",
            actionLabel = "Undo",
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) {
            actions.onUndoComplete(pending.token)
        } else {
            actions.onCommitUndo(pending.token)
        }
    }

    LaunchedEffect(state.transientMessage) {
        val msg = state.transientMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
        actions.onClearTransientMessage()
    }

    val anyOverlayOpen = state.showQuickCaptureSheet ||
        state.showMoneyBankPicker ||
        state.showMoneyBudgetSheet ||
        state.selectedMoneyTx != null ||
        state.holdingSheet != null ||
        state.moneyOwes.contactSheet != null ||
        state.moneyOwes.showQuickOweSheet ||
        state.habitSheet != null ||
        state.nfcLinkSheet != null ||
        state.goalSheet != null ||
        state.showProfileEditSheet ||
        state.showPurposeEditSheet ||
        state.places.sheet != null ||
        state.routines.sheet != null ||
        state.careerPaySheet != null ||
        state.careerRoleSheet != null ||
        state.paraEditSheet != null ||
        state.blockSheet != null ||
        state.eventSheet != null ||
        state.selectedTask != null

    val isFirstRun = !state.config.isConfigured && state.navStack.currentSettingsPage == null
    val shouldHandleBack = anyOverlayOpen || (!isFirstRun && state.navStack.shouldInterceptBack())

    BackHandler(enabled = shouldHandleBack) {
        when {
            state.showQuickCaptureSheet -> actions.onDismissCapture()
            state.showMoneyBankPicker -> actions.onDismissMoneyBankPicker()
            state.showMoneyBudgetSheet -> actions.onDismissMoneyBudget()
            state.selectedMoneyTx != null -> actions.onSelectMoneyTx(null)
            state.holdingSheet != null -> actions.onDismissHolding()
            state.moneyOwes.showQuickOweSheet -> actions.onDismissQuickOwe()
            state.moneyOwes.contactSheet != null -> actions.onDismissContactSheet()
            state.nfcLinkSheet != null -> actions.onDismissNfcLink()
            state.habitSheet != null -> actions.onDismissHabitSheet()
            state.goalSheet != null -> actions.onDismissGoalSheet()
            state.showProfileEditSheet -> actions.onDismissProfileEdit()
            state.showPurposeEditSheet -> actions.onDismissPurposeEdit()
            state.places.sheet != null -> actions.onDismissPlaceSheet()
            state.routines.sheet != null -> actions.onDismissRoutineSheet()
            state.careerPaySheet != null -> actions.onDismissCareerPaySheet()
            state.careerRoleSheet != null -> actions.onDismissCareerRoleSheet()
            state.paraEditSheet != null -> actions.onDismissParaEditSheet()
            state.blockSheet != null -> actions.onDismissBlockSheet()
            state.eventSheet != null -> actions.onDismissEventSheet()
            state.selectedTask != null -> actions.onSelectTask(null)
            !isFirstRun && state.navStack.shouldInterceptBack() -> actions.onBack()
        }
    }

    if (isFirstRun) {
        FirstRunScreen(
            initialConfig = state.config,
            isTestingConnection = state.isTestingConnection,
            connectionTestStatus = state.connectionTestStatus,
            onTestConnection = actions.onTestConnection,
            onSave = actions.onSaveServer,
        )
        return
    }

    val showBottomBar = state.navStack.isRootOnTop

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        AnimatedContent(
            targetState = state.navStack,
            contentKey = { it.top },
            transitionSpec = {
                when {
                    targetState.size > initialState.size -> (
                        slideInHorizontally(tween(NAV_ANIM_DURATION_MS)) { it } +
                            fadeIn(tween(NAV_ANIM_DURATION_MS))
                        ).togetherWith(
                        slideOutHorizontally(tween(NAV_ANIM_DURATION_MS)) { -it / 4 } +
                            fadeOut(tween(NAV_ANIM_DURATION_MS)),
                    ).using(SizeTransform(clip = false))
                    targetState.size < initialState.size -> (
                        slideInHorizontally(tween(NAV_ANIM_DURATION_MS)) { -it / 4 } +
                            fadeIn(tween(NAV_ANIM_DURATION_MS))
                        ).togetherWith(
                        slideOutHorizontally(tween(NAV_ANIM_DURATION_MS)) { it } +
                            fadeOut(tween(NAV_ANIM_DURATION_MS)),
                    ).using(SizeTransform(clip = false))
                    else -> fadeIn(tween(150)).togetherWith(fadeOut(tween(150)))
                }
            },
            modifier = Modifier.fillMaxSize(),
            label = "navStack",
        ) { stack ->
            val route = stack.top
            stateHolder.SaveableStateProvider(route.id) {
                NavRouteContent(route = route, state = state, actions = actions, photoCache = photoCache)
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (showBottomBar) 65.dp else 0.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) { data ->
            Snackbar(
                snackbarData = data,
                containerColor = colors.softFill,
                contentColor = colors.ink,
                actionColor = colors.accent,
            )
        }
        EverythingOverlays(state = state, actions = actions)
    }
}

/**
 * Keeps the bottom bar inside each root route's own layout so pushing a page never shrinks
 * or expands the exiting root's scroll viewport (which would otherwise clamp ScrollState).
 */
@Composable
private fun RootTabScaffold(
    activeRoot: NavRoute,
    actions: EverythingAppActions,
    content: @Composable (Modifier) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        content(Modifier.weight(1f).fillMaxWidth())
        BottomNavBar(
            activeRoot = activeRoot,
            onHome = { actions.onSwitchTab(NavRoute.Home) },
            onTime = { actions.onSwitchTab(NavRoute.Time) },
            onAdd = { actions.onOpenCapture(CaptureKind.TASK) },
            onMoney = { actions.onSwitchTab(NavRoute.Money) },
            onAccount = { actions.onSwitchTab(NavRoute.Account) },
        )
    }
}

@Composable
private fun NavRouteContent(
    route: NavRoute,
    state: MainUiState,
    actions: EverythingAppActions,
    photoCache: ContactPhotoCache? = null,
) {
    when (route) {
        NavRoute.Home -> RootTabScaffold(activeRoot = NavRoute.Home, actions = actions) { contentMod ->
            TodayScreen(
                state = state,
                onOpenTasks = { actions.onNavigate(NavRoute.Tasks) },
                onOpenHabits = { actions.onNavigate(NavRoute.Habits) },
                onNavigate = actions.onNavigate,
                onOpenTrackingSettings = actions.onOpenTrackingSettings,
                onCompleteTask = actions.onCompleteTask,
                onSelectTask = { actions.onSelectTask(it) },
                onRetryFailedSync = actions.onRetryFailedSync,
                onDiscardFailedSync = actions.onDiscardFailedSync,
                modifier = contentMod,
            )
        }
        NavRoute.Tasks -> TasksScreen(
            state = state,
            onBack = actions.onBack,
            onAddTask = actions.onOpenCaptureForPara,
            onCompleteTask = actions.onCompleteTask,
            onSelectTask = { actions.onSelectTask(it) },
            summaryExpanded = SummaryCardKey.TASKS in state.expandedSummaryCards,
            onSummaryToggle = { expanded -> actions.onSummaryToggle(SummaryCardKey.TASKS, expanded) },
        )
        NavRoute.Time -> RootTabScaffold(activeRoot = NavRoute.Time, actions = actions) { contentMod ->
            TimeScreen(
                state = state,
                onTimeDateChange = actions.onTimeDateChange,
                onRequestCalendarPermission = actions.onRequestCalendarPermission,
                onEventClick = actions.onEventClick,
                onBlockClick = actions.onOpenExistingBlock,
                onBlockMoveOrResize = actions.onBlockMoveOrResize,
                onEmptySlotClick = actions.onOpenNewBlock,
                summaryExpanded = SummaryCardKey.TIME in state.expandedSummaryCards,
                onSummaryToggle = { expanded -> actions.onSummaryToggle(SummaryCardKey.TIME, expanded) },
                onOpenRoutines = { actions.onNavigate(NavRoute.Routines) },
                modifier = contentMod,
            )
        }
        NavRoute.Habits -> HabitsScreen(
            state = state,
            onBack = actions.onBack,
            onNewHabit = actions.onNewHabit,
            onEditHabit = actions.onEditHabit,
            onLinkTag = actions.onLinkHabitTag,
            onRefresh = actions.onRefreshHabits,
            summaryExpanded = SummaryCardKey.HABITS in state.expandedSummaryCards,
            onSummaryToggle = { expanded -> actions.onSummaryToggle(SummaryCardKey.HABITS, expanded) },
        )
        NavRoute.Goals -> GoalsScreen(
            state = state,
            onBack = actions.onBack,
            onEditPurpose = actions.onOpenPurposeEdit,
            onNewGoal = actions.onNewGoal,
            onEditGoal = actions.onEditGoal,
            onToggleStep = actions.onToggleGoalStep,
            onDropGoal = actions.onDropGoal,
            onReopenGoal = actions.onReopenGoal,
            onRefresh = actions.onRefreshGoals,
        )
        NavRoute.PeaceOfMind -> PeaceOfMindScreen(
            state = state,
            onBack = actions.onBack,
            onAddRelaxBlock = actions.onOpenNewBlockForPara,
            onBlockClick = actions.onOpenExistingBlock,
        )
        NavRoute.Body -> BodyScreen(
            state = state,
            onBack = actions.onBack,
            onAddWeight = { actions.onOpenCapture(CaptureKind.WEIGHT) },
            onLogWeight = actions.onSubmitWeight,
            onRequestHealthPermissions = actions.onRequestHealthPermissions,
            onOpenHealthSettings = actions.onOpenHealthSettings,
            summaryExpanded = SummaryCardKey.BODY in state.expandedSummaryCards,
            onSummaryToggle = { expanded -> actions.onSummaryToggle(SummaryCardKey.BODY, expanded) },
        )
        NavRoute.Money -> RootTabScaffold(activeRoot = NavRoute.Money, actions = actions) { contentMod ->
            MoneyScreen(
                state = state,
                onPrevMonth = actions.onMoneyPrevMonth,
                onNextMonth = actions.onMoneyNextMonth,
                onSelectMonth = actions.onMoneySelectMonth,
                onOpenBudget = actions.onOpenMoneyBudget,
                onSelectTransaction = { actions.onSelectMoneyTx(it) },
                onAddHolding = actions.onAddHolding,
                onSelectHolding = actions.onSelectHolding,
                onAddPerson = actions.onAddPerson,
                onSelectPerson = actions.onSelectPerson,
                onRecordCashPayment = { actions.onOpenQuickOwe(OweKind.THEY_PAID) },
                onTheyPaidForMe = { actions.onOpenQuickOwe(OweKind.I_OWE) },
                onOpenNotificationAccessSettings = actions.onOpenNotificationAccessSettings,
                onChooseApps = actions.onOpenMoneyBankPicker,
                onImportStatement = actions.onImportStatement,
                modifier = contentMod,
                onSelectSegment = actions.onSelectMoneySegment,
                onOpenBudgetForSpace = actions.onOpenMoneyBudgetForSpace,
            )
        }
        NavRoute.Projects -> ParaScreen(
            state = state,
            onBack = actions.onBack,
            onOpenParaItem = { item -> actions.onNavigate(NavRoute.ParaDetail(item.id)) },
        )
        is NavRoute.ParaDetail -> ParaDetailScreen(
            item = state.paraItems.firstOrNull { it.id == route.paraItemId },
            state = state,
            onBack = actions.onBack,
            onEdit = actions.onEditParaItem,
            onAddTask = actions.onOpenCaptureForPara,
            onCompleteTask = actions.onCompleteTask,
            onSelectTask = { actions.onSelectTask(it) },
        )
        NavRoute.Contacts -> ContactsScreen(
            state = state,
            onBack = actions.onBack,
            onAddContact = actions.onAddPerson,
            onOpenContactDetail = actions.onOpenContactDetail,
            onRefresh = actions.onRefreshContacts,
            onFetchContactPhoto = actions.onFetchContactPhoto,
            photoCache = photoCache,
        )
        NavRoute.Places -> PlacesScreen(
            state = state,
            onBack = actions.onBack,
            onAddPlace = actions.onAddPlace,
            onEditPlace = actions.onEditPlace,
            onCopyLink = { link -> actions.onCopyText("Link", link) },
            onCopyCoordinates = { coords -> actions.onCopyText("Coordinates", coords) },
            onOpenInMaps = actions.onOpenInMaps,
            onRefresh = actions.onRefreshPlaces,
        )
        NavRoute.Routines -> RoutinesScreen(
            state = state,
            onBack = actions.onBack,
            onAddRoutine = actions.onAddRoutine,
            onEditRoutine = actions.onEditRoutine,
            onRefresh = actions.onRefreshRoutines,
        )
        is NavRoute.ContactDetail -> {
            val contact = state.moneyOwes.contacts.firstOrNull { it.id == route.contactId }
            val detail = state.moneyOwes.contactDetails[route.contactId]
            ContactDetailScreen(
                contact = contact,
                detail = detail,
                today = state.todayBkk,
                onBack = actions.onBack,
                onEdit = { contact?.let(actions.onSelectPerson) },
                onLoadDetail = { force -> actions.onLoadContactDetail(route.contactId, force) },
                onLogMeeting = { note -> actions.onLogMeetingToday(route.contactId, note) },
                onFetchPhoto = { actions.onFetchContactPhoto(route.contactId) },
                onPickPhoto = actions.onPickContactPhoto,
                onRemovePhoto = { actions.onRemoveContactPhoto(route.contactId) },
                onRecordCashPayment = { contact?.let { actions.onOpenContactOwe(it, OweKind.THEY_PAID) } },
                onTheyPaidForMe = { contact?.let { actions.onOpenContactOwe(it, OweKind.I_OWE) } },
                photoCache = photoCache,
                photoCacheEpoch = state.moneyOwes.photoCacheEpoch,
                photoSupported = state.moneyOwes.photoSupported,
                photoUploading = state.moneyOwes.photoUploadingContactId == route.contactId,
                photoError = state.moneyOwes.photoError,
            )
        }
        NavRoute.Account -> RootTabScaffold(activeRoot = NavRoute.Account, actions = actions) { contentMod ->
            AccountScreen(
                state = state,
                onOpenProfileEdit = actions.onOpenProfileEdit,
                onPickProfilePhoto = actions.onPickProfilePhoto,
                onCopyProfileField = actions.onCopyText,
                onRefreshProfile = actions.onRefreshProfile,
                onRefreshCareer = actions.onRefreshCareer,
                onAddCareerRole = actions.onAddCareerRole,
                onOpenCareerRole = actions.onOpenCareerRole,
                onOpenProjects = { actions.onNavigate(NavRoute.Projects) },
                onOpenPlaces = { actions.onNavigate(NavRoute.Places) },
                onOpenSettingsPage = actions.onOpenSettingsPage,
                modifier = contentMod,
            )
        }
        is NavRoute.Settings -> SettingsScreen(
            page = route.page,
            state = state,
            onClose = actions.onBack,
            onTestConnection = actions.onTestConnection,
            onSaveServer = actions.onSaveServer,
            onClearCredentials = actions.onClearCredentials,
            onSyncCalendarsNow = actions.onSyncCalendarsNow,
            onRequestCalendarPermission = actions.onRequestCalendarPermission,
            onRequestNotificationPermission = actions.onRequestNotificationPermission,
            onRequestHealthPermissions = actions.onRequestHealthPermissions,
            onOpenHealthSettings = actions.onOpenHealthSettings,
            onOpenNotificationAccess = actions.onOpenNotificationAccessSettings,
            onSetTrackingEnabled = actions.onSetTrackingEnabled,
            onRequestTrackingLocation = actions.onRequestTrackingLocation,
            onRequestBatteryUnrestricted = actions.onRequestBatteryUnrestricted,
            onOpenUsageAccess = actions.onOpenUsageAccessSettings,
            onRequestPhoneSource = actions.onRequestPhoneSource,
            onRetryFailedSync = actions.onRetryFailedSync,
            onDiscardFailedSync = actions.onDiscardFailedSync,
        )
    }
}
