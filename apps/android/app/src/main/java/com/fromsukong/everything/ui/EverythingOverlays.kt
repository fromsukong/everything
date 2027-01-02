package com.fromsukong.everything.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.fromsukong.everything.calendar.writableCalendarsForSpace
import com.fromsukong.everything.domain.GROCERY_TASK_TITLE
import com.fromsukong.everything.domain.findGroceryTask
import com.fromsukong.everything.domain.isTaskClosed
import com.fromsukong.everything.domain.partitionTasksForSpace
import com.fromsukong.everything.domain.spaceDisplayLabel
import com.fromsukong.everything.ui.components.AppsSheetContent
import com.fromsukong.everything.ui.components.BlockSheetContent
import com.fromsukong.everything.ui.components.EventSheetContent
import com.fromsukong.everything.ui.components.KeyCalendarsSheetContent
import com.fromsukong.everything.ui.components.MoneyBankAppsSheetContent
import com.fromsukong.everything.ui.components.MoneyBudgetSheetContent
import com.fromsukong.everything.ui.components.MoneyHoldingSheetContent
import com.fromsukong.everything.ui.components.MoneyTransactionSheetContent
import com.fromsukong.everything.ui.components.QuickCaptureSheetContent
import com.fromsukong.everything.ui.components.SheetOverlayFrame
import com.fromsukong.everything.ui.components.SpacesSheetContent
import com.fromsukong.everything.ui.components.TaskDetailSheetContent

@Composable
internal fun EverythingOverlays(
    state: MainUiState,
    actions: EverythingAppActions,
) {
    if (state.showAppsSheet) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissApps,
            modifier = Modifier.fillMaxSize(),
        ) {
            AppsSheetContent(
                activeDestination = state.activeDestination,
                pinnedSlot1 = state.pinnedSlot1,
                pinnedSlot2 = state.pinnedSlot2,
                onSelectApp = actions.onNavigate,
                onPinToSlot = actions.onPinToSlot,
                onOpenSettings = actions.onOpenSettings,
            )
        }
    }

    if (state.showSpacesSheet) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissSpaces,
            modifier = Modifier.fillMaxSize(),
        ) {
            SpacesSheetContent(
                projects = state.activeProjects,
                selectedSpace = state.effectiveSpace,
                onSelectSpace = actions.onSelectSpace,
            )
        }
    }

    if (state.showKeyCalendarsSheet) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissKeyCalendars,
            modifier = Modifier.fillMaxSize(),
        ) {
            KeyCalendarsSheetContent(
                calendars = state.deviceCalendars,
                selectedIds = state.keyCalendarIds,
                onToggle = actions.onToggleKeyCalendar,
                onDone = actions.onDismissKeyCalendars,
            )
        }
    }

    state.selectedTask?.let { task ->
        SheetOverlayFrame(
            onDismiss = { actions.onSelectTask(null) },
            modifier = Modifier.fillMaxSize(),
        ) {
            TaskDetailSheetContent(
                task = task,
                space = state.paraItems.firstOrNull { it.id == task.paraItemId },
                today = state.todayBkk,
                suggestions = state.itemSuggestions,
                onComplete = {
                    actions.onSelectTask(null)
                    actions.onCompleteTask(it)
                },
                onReschedule = actions.onRescheduleTask,
                onPatch = actions.onPatchTask,
                onAddItem = actions.onAddTaskItem,
                onSetItemDone = actions.onSetTaskItemDone,
                onRemoveItem = actions.onRemoveTaskItem,
                onBlockTime = {
                    actions.onSelectTask(null)
                    actions.onOpenBlockForTask(it)
                },
            )
        }
    }

    state.blockSheet?.let { sheet ->
        val openTasksInSpace = partitionTasksForSpace(state.allTasks, state.effectiveSpace, state.paraItems)
            .ownTasks
            .filterNot { isTaskClosed(it) || it.id in state.optimisticallyCompletedIds }
        val paraChoices = state.paraItems.filter {
            it.status.equals("active", ignoreCase = true) &&
                (it.type.equals("project", ignoreCase = true) || it.type.equals("area", ignoreCase = true))
        }
        val writableCalendars = writableCalendarsForSpace(
            calendars = state.deviceCalendars,
            space = state.effectiveSpace,
            calendarSpaceMap = state.calendarSpaceIds,
            activeProjectIds = state.activeProjectIds,
        )
        val rememberedCalendarId = state.lastEventCalendarBySpace[state.effectiveSpace.storageKey]
        SheetOverlayFrame(
            onDismiss = actions.onDismissBlockSheet,
            modifier = Modifier.fillMaxSize(),
        ) {
            BlockSheetContent(
                sheet = sheet,
                openTasks = openTasksInSpace,
                paraChoices = paraChoices,
                today = state.todayBkk,
                onSave = { scope, draft -> actions.onSaveBlock(sheet.existing, scope, draft) },
                onRemove = { scope -> sheet.existing?.let { actions.onRemoveBlock(it, scope) } },
                writableCalendars = writableCalendars,
                rememberedCalendarId = rememberedCalendarId,
                onModeSelect = { mode ->
                    if (mode == BlockSheetMode.EVENT && !state.writeCalendarPermissionGranted) {
                        actions.onRequestWriteCalendarPermission()
                    } else {
                        actions.onBlockSheetModeChange(mode)
                    }
                },
                onCreateEvent = actions.onCreateCalendarEvent,
            )
        }
    }

    state.eventSheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissEventSheet,
            modifier = Modifier.fillMaxSize(),
        ) {
            EventSheetContent(
                sheet = sheet,
                onOpenInCalendarApp = { actions.onOpenEventInCalendarApp(sheet.event) },
                onRequestRemove = actions.onRequestRemoveEvent,
                onScopeChange = actions.onEventRemoveScopeChange,
                onCancelRemove = actions.onCancelEventRemoval,
                onConfirmRemove = actions.onConfirmRemoveEvent,
            )
        }
    }

    if (state.showMoneyBankPicker) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissMoneyBankPicker,
            modifier = Modifier.fillMaxSize(),
        ) {
            MoneyBankAppsSheetContent(
                apps = state.moneyApps,
                onToggle = actions.onToggleMoneyBankApp,
                onDone = actions.onDismissMoneyBankPicker,
            )
        }
    }

    if (state.showMoneyBudgetSheet) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissMoneyBudget,
            modifier = Modifier.fillMaxSize(),
        ) {
            MoneyBudgetSheetContent(
                spaceLabel = spaceDisplayLabel(state.effectiveSpace, state.paraItems),
                currentBudgetSatang = state.moneyMonth?.budgetSatang,
                isSaving = state.moneySheetSaving,
                errorMessage = state.moneySheetError,
                onSave = actions.onSaveMoneyBudget,
                onRemove = actions.onRemoveMoneyBudget,
            )
        }
    }

    state.selectedMoneyTx?.let { tx ->
        SheetOverlayFrame(
            onDismiss = { actions.onSelectMoneyTx(null) },
            modifier = Modifier.fillMaxSize(),
        ) {
            MoneyTransactionSheetContent(
                tx = tx,
                projects = state.activeProjects,
                isSaving = state.moneySheetSaving,
                errorMessage = state.moneySheetError,
                onSave = { spaceParam, treatment, always ->
                    actions.onSaveMoneyTx(tx, spaceParam, treatment, always)
                },
            )
        }
    }

    state.holdingSheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissHolding,
            modifier = Modifier.fillMaxSize(),
        ) {
            MoneyHoldingSheetContent(
                sheet = sheet,
                today = state.todayBkk,
                onSave = actions.onSaveHolding,
                onRemove = actions.onRemoveHolding,
            )
        }
    }

    if (state.showQuickCaptureSheet) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissCapture,
            modifier = Modifier.fillMaxSize(),
        ) {
            QuickCaptureSheetContent(
                initialText = state.quickCaptureInitialText,
                kind = state.quickCaptureKind,
                selectedSpaceId = state.quickCaptureSpaceId,
                spaces = state.activeProjects,
                today = state.todayBkk,
                shared = state.quickCaptureShared,
                groceryListTitle = findGroceryTask(
                    state.allTasks.filterNot { it.id in state.optimisticallyCompletedIds },
                )?.title ?: GROCERY_TASK_TITLE,
                error = state.quickCaptureError,
                onSubmitGrocery = actions.onSubmitGrocery,
                onKindChange = actions.onCaptureKindChange,
                onSpaceChange = actions.onCaptureSpaceChange,
                onSubmitTask = actions.onSubmitTask,
                onSubmitWeight = actions.onSubmitWeight,
            )
        }
    }
}
