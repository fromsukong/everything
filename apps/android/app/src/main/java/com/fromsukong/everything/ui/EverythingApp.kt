package com.fromsukong.everything.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.EventRemoveScope
import com.fromsukong.everything.calendar.NewCalendarEventDraft
import com.fromsukong.everything.data.PatchTaskOutboxPayload
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.PutGoalRequest
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.habits.PutHabitRequest
import com.fromsukong.everything.money.HoldingInput
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.PutOweRequest
import com.fromsukong.everything.tracking.PhoneSource
import java.time.LocalDate
import java.time.LocalTime
import com.fromsukong.everything.ui.components.BottomNavBar
import com.fromsukong.everything.ui.screens.AccountScreen
import com.fromsukong.everything.ui.screens.BodyScreen
import com.fromsukong.everything.ui.screens.FirstRunScreen
import com.fromsukong.everything.ui.screens.GoalsScreen
import com.fromsukong.everything.ui.screens.HabitsScreen
import com.fromsukong.everything.ui.screens.MoneyScreen
import com.fromsukong.everything.ui.screens.ParaScreen
import com.fromsukong.everything.ui.screens.SettingsScreen
import com.fromsukong.everything.ui.screens.TasksScreen
import com.fromsukong.everything.ui.screens.TimeScreen
import com.fromsukong.everything.ui.screens.TodayScreen

data class EverythingAppActions(
    val onNavigate: (AppDestination) -> Unit = {},
    val onOpenSpaces: () -> Unit = {},
    val onDismissSpaces: () -> Unit = {},
    val onSelectSpace: (SpaceSelection) -> Unit = {},
    val onTimeModeChange: (TimeMode) -> Unit = {},
    val onTimeTabChange: (TimeTab) -> Unit = {},
    val onTimeDateChange: (LocalDate) -> Unit = {},
    val onEventClick: (DeviceCalendarEvent) -> Unit = {},
    val onOpenEventInCalendarApp: (DeviceCalendarEvent) -> Unit = {},
    val onRequestRemoveEvent: () -> Unit = {},
    val onEventRemoveScopeChange: (EventRemoveScope) -> Unit = {},
    val onCancelEventRemoval: () -> Unit = {},
    val onConfirmRemoveEvent: () -> Unit = {},
    val onDismissEventSheet: () -> Unit = {},
    val onOpenNewBlock: (LocalDate, LocalTime) -> Unit = { _, _ -> },
    val onOpenBlockForTask: (TaskDto) -> Unit = {},
    val onOpenExistingBlock: (PlanBlockDto) -> Unit = {},
    val onBlockMoveOrResize: (PlanBlockDto, LocalDate, DragTimeRange) -> Unit = { _, _, _ -> },
    val onBlockSheetModeChange: (BlockSheetMode) -> Unit = {},
    val onCreateCalendarEvent: (NewCalendarEventDraft) -> Unit = {},
    val onRequestWriteCalendarPermission: () -> Unit = {},
    val onDismissBlockSheet: () -> Unit = {},
    val onSaveBlock: (PlanBlockDto?, BlockEditScope, BlockDraft) -> Unit = { _, _, _ -> },
    val onRemoveBlock: (PlanBlockDto, BlockEditScope) -> Unit = { _, _ -> },
    val onOpenCapture: () -> Unit = {},
    val onDismissCapture: () -> Unit = {},
    val onCaptureKindChange: (CaptureKind) -> Unit = {},
    val onCaptureSpaceChange: (String?) -> Unit = {},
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
    val onOpenKeyCalendars: () -> Unit = {},
    val onDismissKeyCalendars: () -> Unit = {},
    val onToggleKeyCalendar: (Long) -> Unit = {},
    val onSetCalendarSpace: (Long, String?) -> Unit = { _, _ -> },
    val onSyncCalendarsNow: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onOpenSettingsPage: (SettingsPage) -> Unit = { onOpenSettings() },
    val onOpenTrackingSettings: () -> Unit = { onOpenSettingsPage(SettingsPage.TRACKING) },
    val onCloseSettings: () -> Unit = {},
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
    val onCompleteGoal: (GoalDto) -> Unit = {},
    val onDropGoal: (GoalDto) -> Unit = {},
    val onReopenGoal: (GoalDto) -> Unit = {},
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
    val onOpenMoneyBudget: () -> Unit = {},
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
    val onDismissContactSheet: () -> Unit = {},
    val onSaveContact: (String, String, String?) -> Unit = { _, _, _ -> },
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
) {
    val colors = EverythingThemeTokens.colors
    val snackbarHostState = remember { SnackbarHostState() }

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

    val anyOverlayOpen = state.showSpacesSheet ||
        state.showQuickCaptureSheet ||
        state.showKeyCalendarsSheet ||
        state.showMoneyBankPicker ||
        state.showMoneyBudgetSheet ||
        state.selectedMoneyTx != null ||
        state.holdingSheet != null ||
        state.moneyOwes.contactSheet != null ||
        state.moneyOwes.showQuickOweSheet ||
        state.habitSheet != null ||
        state.nfcLinkSheet != null ||
        state.goalSheet != null ||
        state.blockSheet != null ||
        state.eventSheet != null ||
        state.selectedTask != null ||
        state.activeSettingsPage != null

    val isFirstRun = !state.config.isConfigured && state.activeSettingsPage == null
    val shouldHandleBack = anyOverlayOpen || (!isFirstRun && state.activeDestination != AppDestination.TODAY)

    BackHandler(enabled = shouldHandleBack) {
        when {
            state.showQuickCaptureSheet -> actions.onDismissCapture()
            state.showKeyCalendarsSheet -> actions.onDismissKeyCalendars()
            state.showMoneyBankPicker -> actions.onDismissMoneyBankPicker()
            state.showMoneyBudgetSheet -> actions.onDismissMoneyBudget()
            state.selectedMoneyTx != null -> actions.onSelectMoneyTx(null)
            state.holdingSheet != null -> actions.onDismissHolding()
            state.moneyOwes.showQuickOweSheet -> actions.onDismissQuickOwe()
            state.moneyOwes.contactSheet != null -> actions.onDismissContactSheet()
            state.nfcLinkSheet != null -> actions.onDismissNfcLink()
            state.habitSheet != null -> actions.onDismissHabitSheet()
            state.goalSheet != null -> actions.onDismissGoalSheet()
            state.blockSheet != null -> actions.onDismissBlockSheet()
            state.eventSheet != null -> actions.onDismissEventSheet()
            state.selectedTask != null -> actions.onSelectTask(null)
            state.showSpacesSheet -> actions.onDismissSpaces()
            state.activeSettingsPage != null -> actions.onCloseSettings()
            !isFirstRun && state.activeDestination != AppDestination.TODAY -> actions.onNavigate(AppDestination.TODAY)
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        val settingsPage = state.activeSettingsPage
        if (settingsPage != null) {
            SettingsScreen(
                page = settingsPage,
                state = state,
                onClose = actions.onCloseSettings,
                onTestConnection = actions.onTestConnection,
                onSaveServer = actions.onSaveServer,
                onClearCredentials = actions.onClearCredentials,
                onToggleKeyCalendar = actions.onToggleKeyCalendar,
                onSetCalendarSpace = actions.onSetCalendarSpace,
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
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    ActiveDestinationContent(state = state, actions = actions)
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = colors.ink,
                            contentColor = colors.bg,
                            actionColor = colors.accent,
                        )
                    }
                }
                BottomNavBar(
                    activeDestination = state.activeDestination,
                    onHome = { actions.onNavigate(AppDestination.TODAY) },
                    onAdd = actions.onOpenCapture,
                    onAccount = { actions.onNavigate(AppDestination.ACCOUNT) },
                )
            }
        }
        EverythingOverlays(state = state, actions = actions)
    }
}

@Composable
private fun ActiveDestinationContent(
    state: MainUiState,
    actions: EverythingAppActions,
) {
    val goHome: () -> Unit = { actions.onNavigate(AppDestination.TODAY) }
    when (state.activeDestination) {
        AppDestination.TODAY -> TodayScreen(
            state = state,
            onOpenSpaces = actions.onOpenSpaces,
            onTimeModeChange = actions.onTimeModeChange,
            onOpenTime = { actions.onNavigate(AppDestination.TIME) },
            onSelectEvent = actions.onEventClick,
            onSelectBlock = actions.onOpenExistingBlock,
            onOpenTasks = { actions.onNavigate(AppDestination.TASKS) },
            onOpenBody = { actions.onNavigate(AppDestination.BODY) },
            onOpenMoney = { actions.onNavigate(AppDestination.MONEY) },
            onNavigate = actions.onNavigate,
            onRequestCalendarPermission = actions.onRequestCalendarPermission,
            onOpenKeyCalendars = actions.onOpenKeyCalendars,
            onOpenSettings = { actions.onOpenSettingsPage(SettingsPage.CALENDARS) },
            onOpenTrackingSettings = actions.onOpenTrackingSettings,
            onCompleteTask = actions.onCompleteTask,
            onSelectTask = { actions.onSelectTask(it) },
            onRequestHealthPermissions = actions.onRequestHealthPermissions,
            onOpenHealthSettings = actions.onOpenHealthSettings,
            onRetryFailedSync = actions.onRetryFailedSync,
            onDiscardFailedSync = actions.onDiscardFailedSync,
        )
        AppDestination.TASKS -> TasksScreen(
            state = state,
            onOpenSpaces = actions.onOpenSpaces,
            onBack = goHome,
            onCompleteTask = actions.onCompleteTask,
            onSelectTask = { actions.onSelectTask(it) },
        )
        AppDestination.TIME -> TimeScreen(
            state = state,
            onOpenSpaces = actions.onOpenSpaces,
            onBack = goHome,
            onTimeModeChange = actions.onTimeModeChange,
            onTimeTabChange = actions.onTimeTabChange,
            onTimeDateChange = actions.onTimeDateChange,
            onRequestCalendarPermission = actions.onRequestCalendarPermission,
            onOpenKeyCalendars = actions.onOpenKeyCalendars,
            onOpenSettings = { actions.onOpenSettingsPage(SettingsPage.CALENDARS) },
            onEventClick = actions.onEventClick,
            onBlockClick = actions.onOpenExistingBlock,
            onBlockMoveOrResize = actions.onBlockMoveOrResize,
            onEmptySlotClick = actions.onOpenNewBlock,
        )
        AppDestination.HABITS -> HabitsScreen(
            state = state,
            onBack = goHome,
            onNewHabit = actions.onNewHabit,
            onEditHabit = actions.onEditHabit,
            onLinkTag = actions.onLinkHabitTag,
            onRefresh = actions.onRefreshHabits,
        )
        AppDestination.GOALS -> GoalsScreen(
            state = state,
            onBack = goHome,
            onNewGoal = actions.onNewGoal,
            onEditGoal = actions.onEditGoal,
            onToggleStep = actions.onToggleGoalStep,
            onCompleteGoal = actions.onCompleteGoal,
            onDropGoal = actions.onDropGoal,
            onReopenGoal = actions.onReopenGoal,
            onRefresh = actions.onRefreshGoals,
        )
        AppDestination.BODY -> BodyScreen(
            state = state,
            onBack = goHome,
            onLogWeight = actions.onSubmitWeight,
            onRequestHealthPermissions = actions.onRequestHealthPermissions,
            onOpenHealthSettings = actions.onOpenHealthSettings,
        )
        AppDestination.MONEY -> MoneyScreen(
            state = state,
            onOpenSpaces = actions.onOpenSpaces,
            onBack = goHome,
            onPrevMonth = actions.onMoneyPrevMonth,
            onNextMonth = actions.onMoneyNextMonth,
            onSelectMonth = actions.onMoneySelectMonth,
            onOpenBudget = actions.onOpenMoneyBudget,
            onSelectTransaction = { actions.onSelectMoneyTx(it) },
            onAddHolding = actions.onAddHolding,
            onSelectHolding = actions.onSelectHolding,
            onAddPerson = actions.onAddPerson,
            onSelectPerson = actions.onSelectPerson,
            onRecordCashPayment = { actions.onOpenQuickOwe(com.fromsukong.everything.money.OweKind.THEY_PAID) },
            onTheyPaidForMe = { actions.onOpenQuickOwe(com.fromsukong.everything.money.OweKind.I_OWE) },
            onOpenNotificationAccessSettings = actions.onOpenNotificationAccessSettings,
            onChooseApps = actions.onOpenMoneyBankPicker,
            onImportStatement = actions.onImportStatement,
        )
        AppDestination.PARA -> ParaScreen(
            state = state,
            onOpenSpaces = actions.onOpenSpaces,
            onBack = goHome,
        )
        AppDestination.ACCOUNT -> AccountScreen(
            state = state,
            onNavigate = actions.onNavigate,
            onOpenSettingsPage = actions.onOpenSettingsPage,
        )
    }
}
