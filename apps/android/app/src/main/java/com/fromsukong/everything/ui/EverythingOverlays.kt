package com.fromsukong.everything.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.fromsukong.everything.ui.components.AppsSheetContent
import com.fromsukong.everything.ui.components.KeyCalendarsSheetContent
import com.fromsukong.everything.ui.components.MoneyBankAppsSheetContent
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
                onKindChange = actions.onCaptureKindChange,
                onSpaceChange = actions.onCaptureSpaceChange,
                onSubmitTask = actions.onSubmitTask,
                onSubmitWeight = actions.onSubmitWeight,
            )
        }
    }
}
