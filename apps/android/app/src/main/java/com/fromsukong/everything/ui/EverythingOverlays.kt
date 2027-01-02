package com.fromsukong.everything.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.fromsukong.everything.calendar.matchPeopleForEvent
import com.fromsukong.everything.calendar.writableCalendarsOf
import com.fromsukong.everything.domain.GROCERY_TASK_TITLE
import com.fromsukong.everything.domain.activeProjectsAndAreasOf
import com.fromsukong.everything.domain.findGroceryTask
import com.fromsukong.everything.domain.isTaskClosed
import com.fromsukong.everything.domain.isTaskGitHubSynced
import com.fromsukong.everything.ui.components.BlockSheetContent
import com.fromsukong.everything.ui.components.CareerPaySheetContent
import com.fromsukong.everything.ui.components.CareerRoleSheetContent
import com.fromsukong.everything.ui.components.EventSheetContent
import com.fromsukong.everything.ui.components.GoalSheetContent
import com.fromsukong.everything.ui.components.HabitSheetContent
import com.fromsukong.everything.ui.components.MoneyBankAppsSheetContent
import com.fromsukong.everything.ui.components.MoneyBudgetSheetContent
import com.fromsukong.everything.ui.components.MoneyContactSheetContent
import com.fromsukong.everything.ui.components.MoneyHoldingSheetContent
import com.fromsukong.everything.ui.components.MoneyQuickOweSheetContent
import com.fromsukong.everything.ui.components.MoneyTransactionSheetContent
import com.fromsukong.everything.ui.components.NfcLinkSheetContent
import com.fromsukong.everything.ui.components.PlaceSheetContent
import com.fromsukong.everything.ui.components.ProfileEditSheetContent
import com.fromsukong.everything.ui.components.ParaEditSheetContent
import com.fromsukong.everything.ui.components.PurposeEditSheetContent
import com.fromsukong.everything.ui.components.QuickCaptureSheetContent
import com.fromsukong.everything.ui.components.RoutineSheetContent
import com.fromsukong.everything.ui.components.SheetOverlayFrame
import com.fromsukong.everything.ui.components.TaskDetailSheetContent

@Composable
internal fun EverythingOverlays(
    state: MainUiState,
    actions: EverythingAppActions,
) {
    state.selectedTask?.let { task ->
        SheetOverlayFrame(
            onDismiss = { actions.onSelectTask(null) },
            modifier = Modifier.fillMaxSize(),
            clearFocusOnNonTextTap = true,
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
        val openTasks = state.allTasks
            .filterNot { isTaskClosed(it) || isTaskGitHubSynced(it) || it.id in state.optimisticallyCompletedIds }
        val paraChoices = activeProjectsAndAreasOf(state.paraItems)
        val writableCalendars = writableCalendarsOf(state.deviceCalendars)
        val rememberedCalendarId = state.lastEventCalendarId
        SheetOverlayFrame(
            onDismiss = actions.onDismissBlockSheet,
            modifier = Modifier.fillMaxSize(),
            clearFocusOnNonTextTap = true,
        ) {
            BlockSheetContent(
                sheet = sheet,
                openTasks = openTasks,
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
                contacts = state.moneyOwes.contacts,
                onCreateContact = actions.onCreateContact,
                places = state.places.items,
                placesSupported = state.places.supported,
                onOpenInMaps = actions.onOpenInMaps,
            )
        }
    }

    state.eventSheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissEventSheet,
            modifier = Modifier.fillMaxSize(),
            clearFocusOnNonTextTap = true,
        ) {
            EventSheetContent(
                sheet = sheet,
                onOpenInCalendarApp = { actions.onOpenEventInCalendarApp(sheet.event) },
                onRequestRemove = actions.onRequestRemoveEvent,
                onScopeChange = actions.onEventRemoveScopeChange,
                onCancelRemove = actions.onCancelEventRemoval,
                onConfirmRemove = actions.onConfirmRemoveEvent,
                showPeopleRow = state.eventPeople.supported,
                people = matchPeopleForEvent(state.config.deviceId, sheet.event, state.eventPeople.byEvent),
                contacts = state.moneyOwes.contacts,
                peopleSaving = state.eventPeople.saving,
                onCreateContact = actions.onCreateContact,
                onAddPerson = { contact -> actions.onAddEventPerson(sheet.event, contact) },
                onRemovePerson = { contactId -> actions.onRemoveEventPerson(sheet.event, contactId) },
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
        val budgetSpaceKey = (state.moneyBudgetSpace ?: DEFAULT_BUDGET_SPACE_PARAM)
            .takeUnless { it == "all" } ?: DEFAULT_BUDGET_SPACE_PARAM
        val budgetLabel = state.paraItems.firstOrNull { it.id == budgetSpaceKey }?.title ?: "Personal"
        val budgetMonth = state.moneySpaceMonths[budgetSpaceKey]
        SheetOverlayFrame(
            onDismiss = actions.onDismissMoneyBudget,
            modifier = Modifier.fillMaxSize(),
        ) {
            MoneyBudgetSheetContent(
                spaceLabel = budgetLabel,
                currentBudgetSatang = budgetMonth?.budgetSatang,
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
                contacts = state.moneyOwes.contacts,
                txOweBusy = state.moneyOwes.txOweBusy,
                txOweError = state.moneyOwes.txOweError,
                onCreateContact = actions.onCreateContact,
                onSaveTxOwes = { entries, onDone -> actions.onSaveTxOwes(tx, entries, onDone) },
                onDeleteOwe = { oweId -> actions.onDeleteOwe(oweId, null) },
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

    state.moneyOwes.contactSheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissContactSheet,
            modifier = Modifier.fillMaxSize(),
        ) {
            MoneyContactSheetContent(
                sheet = sheet,
                today = state.todayBkk,
                onSaveContact = actions.onSaveContact,
                onDeleteContact = actions.onDeleteContact,
                onSaveOwe = { cid, personId, kind, amt, date, note ->
                    actions.onSaveStandaloneOwe(cid, personId, kind, amt, date, note, false)
                },
                onDeleteOwe = actions.onDeleteOwe,
            )
        }
    }

    if (state.moneyOwes.showQuickOweSheet) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissQuickOwe,
            modifier = Modifier.fillMaxSize(),
        ) {
            MoneyQuickOweSheetContent(
                initialKind = state.moneyOwes.quickOweMode,
                contacts = state.moneyOwes.contacts,
                today = state.todayBkk,
                saving = state.moneyOwes.quickOweSaving,
                errorMessage = state.moneyOwes.quickOweError,
                onCreateContact = actions.onCreateContact,
                onSave = { cid, personId, kind, amt, date, note ->
                    actions.onSaveStandaloneOwe(cid, personId, kind, amt, date, note, true)
                },
            )
        }
    }

    state.habitSheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissHabitSheet,
            modifier = Modifier.fillMaxSize(),
        ) {
            HabitSheetContent(
                sheet = sheet,
                onSave = actions.onSaveHabit,
                onDelete = actions.onDeleteHabit,
            )
        }
    }

    state.nfcLinkSheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissNfcLink,
            modifier = Modifier.fillMaxSize(),
        ) {
            NfcLinkSheetContent(
                sheet = sheet,
                onOpenNfcSettings = actions.onOpenNfcSettings,
                onTryAgain = actions.onRetryNfcLink,
                onDone = actions.onDismissNfcLink,
            )
        }
    }

    state.goalSheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissGoalSheet,
            modifier = Modifier.fillMaxSize(),
        ) {
            GoalSheetContent(
                sheet = sheet,
                habits = state.habits,
                careerRoles = state.career?.roles.orEmpty(),
                periods = state.profile?.periods,
                today = state.todayBkk,
                onSave = actions.onSaveGoal,
                onDelete = actions.onDeleteGoal,
            )
        }
    }

    state.careerRoleSheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissCareerRoleSheet,
            modifier = Modifier.fillMaxSize(),
        ) {
            CareerRoleSheetContent(
                sheet = sheet,
                today = state.todayBkk,
                onSave = { request, monthlySatang -> actions.onSaveCareerRole(request, monthlySatang) },
                onDelete = actions.onDeleteCareerRole,
                onAddPay = { actions.onAddCareerPay(sheet.id) },
                onEditPay = { pay -> actions.onEditCareerPay(sheet.id, pay) },
                onRetryPay = actions.onRetryCareerRolePay,
            )
        }
    }

    state.careerPaySheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissCareerPaySheet,
            modifier = Modifier.fillMaxSize(),
        ) {
            CareerPaySheetContent(
                sheet = sheet,
                today = state.todayBkk,
                onSave = actions.onSaveCareerPay,
                onDelete = actions.onDeleteCareerPay,
            )
        }
    }

    if (state.showProfileEditSheet) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissProfileEdit,
            modifier = Modifier.fillMaxSize(),
            clearFocusOnNonTextTap = true,
        ) {
            ProfileEditSheetContent(
                profile = state.profile,
                photoBytes = state.profilePhotoBytes,
                saving = state.profileSaving,
                photoSaving = state.profilePhotoSaving,
                error = state.profileSheetError,
                today = state.todayBkk,
                onPickPhoto = actions.onPickProfilePhoto,
                onRemovePhoto = actions.onRemoveProfilePhoto,
                onSave = actions.onSaveProfile,
            )
        }
    }

    if (state.showPurposeEditSheet) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissPurposeEdit,
            modifier = Modifier.fillMaxSize(),
            clearFocusOnNonTextTap = true,
        ) {
            PurposeEditSheetContent(
                profile = state.profile,
                saving = state.profileSaving,
                error = state.profileSheetError,
                onSave = actions.onSaveProfile,
            )
        }
    }

    state.places.sheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissPlaceSheet,
            modifier = Modifier.fillMaxSize(),
            clearFocusOnNonTextTap = true,
        ) {
            PlaceSheetContent(
                sheet = sheet,
                contacts = state.moneyOwes.contacts,
                onCreateContact = actions.onCreateContact,
                onSave = actions.onSavePlace,
                onDelete = actions.onDeletePlace,
            )
        }
    }

    state.routines.sheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissRoutineSheet,
            modifier = Modifier.fillMaxSize(),
            clearFocusOnNonTextTap = true,
        ) {
            RoutineSheetContent(
                sheet = sheet,
                onSave = actions.onSaveRoutine,
                onDelete = actions.onDeleteRoutine,
            )
        }
    }

    state.paraEditSheet?.let { sheet ->
        SheetOverlayFrame(
            onDismiss = actions.onDismissParaEditSheet,
            modifier = Modifier.fillMaxSize(),
        ) {
            ParaEditSheetContent(
                sheet = sheet,
                thumbnailBytes = state.paraThumbnails[sheet.item.id],
                periods = state.profile?.periods,
                today = state.todayBkk,
                onPickImage = actions.onPickParaImage,
                onRemoveImage = actions.onRemoveParaImage,
                onSave = actions.onSaveParaItem,
            )
        }
    }

    if (state.showQuickCaptureSheet) {
        SheetOverlayFrame(
            onDismiss = actions.onDismissCapture,
            modifier = Modifier.fillMaxSize(),
            clearFocusOnNonTextTap = true,
        ) {
            QuickCaptureSheetContent(
                initialText = state.quickCaptureInitialText,
                kind = state.quickCaptureKind,
                selectedParaItemId = state.quickCaptureParaItemId,
                paraChoices = activeProjectsAndAreasOf(state.paraItems),
                today = state.todayBkk,
                shared = state.quickCaptureShared,
                groceryListTitle = findGroceryTask(
                    state.allTasks.filterNot { it.id in state.optimisticallyCompletedIds },
                )?.title ?: GROCERY_TASK_TITLE,
                error = state.quickCaptureError,
                onSubmitGrocery = actions.onSubmitGrocery,
                onKindChange = actions.onCaptureKindChange,
                onParaItemChange = actions.onCaptureParaChange,
                onSubmitTask = actions.onSubmitTask,
                onSubmitWeight = actions.onSubmitWeight,
            )
        }
    }
}
