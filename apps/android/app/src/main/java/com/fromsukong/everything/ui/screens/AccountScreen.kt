package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.R
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.CareerViewDto
import com.fromsukong.everything.career.buildSalaryStepPoints
import com.fromsukong.everything.career.findCurrentCareerRole
import com.fromsukong.everything.career.formatCareerDateRange
import com.fromsukong.everything.career.formatCareerDuration
import com.fromsukong.everything.career.formatChangePercent
import com.fromsukong.everything.career.formatExpectedLastDay
import com.fromsukong.everything.domain.AccountHistoryEntry
import com.fromsukong.everything.domain.buildAccountHistory
import com.fromsukong.everything.domain.calendarsStatusLine
import com.fromsukong.everything.domain.healthConnectStatusLine
import com.fromsukong.everything.domain.notificationsStatusLine
import com.fromsukong.everything.domain.serverStatusLine
import com.fromsukong.everything.domain.shouldShowSyncSettings
import com.fromsukong.everything.domain.syncStatusLine
import com.fromsukong.everything.domain.trackingStatusLine
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.formatProfileSummary
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.SettingsPage
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.PlusGlyph
import com.fromsukong.everything.ui.components.ProfileAvatar
import com.fromsukong.everything.ui.components.SalaryStepChart
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.figureTextStyle
import java.time.LocalDate

@Composable
fun AccountScreen(
    state: MainUiState,
    onOpenProfileEdit: () -> Unit,
    onPickProfilePhoto: () -> Unit,
    onCopyProfileField: (label: String, value: String) -> Unit,
    onRefreshProfile: () -> Unit,
    onRefreshCareer: () -> Unit,
    onAddCareerRole: () -> Unit,
    onOpenCareerRole: (CareerRoleDto) -> Unit,
    onOpenProjects: () -> Unit,
    onOpenPlaces: () -> Unit,
    onOpenSettingsPage: (SettingsPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val isConfigured = state.config.isConfigured

    val history = remember(state.goals, state.paraItems) {
        buildAccountHistory(state.goals, state.paraItems)
    }

    val showSync = shouldShowSyncSettings(
        deadOutboxCount = state.deadOutboxCount,
        authError = state.authError,
        lastSyncError = state.lastSyncError,
        isConfigured = isConfigured,
    )

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_account",
        header = { HeaderBar(leadingText = "Account") },
    ) {
        // 1. Profile card (hidden silently when older server returns 404)
        if (state.profileSupported) {
            val hasDetails = state.profile?.hasAnyDetail() == true || state.profilePhotoBytes != null
            SectionHeader(
                title = "PROFILE",
                trailing = if (hasDetails) {
                    {
                        Text(
                            text = "Edit",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(role = Role.Button, onClick = onOpenProfileEdit)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else {
                    null
                },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                ProfileCard(
                    profile = state.profile,
                    photoBytes = state.profilePhotoBytes,
                    loading = state.profileLoading,
                    error = state.profileError,
                    isConfigured = isConfigured,
                    today = today,
                    onEdit = onOpenProfileEdit,
                    onPickPhoto = onPickProfilePhoto,
                    onCopyField = onCopyProfileField,
                    onRetry = onRefreshProfile,
                )
            }
        }

        // 2. Career card
        SectionHeader(
            title = "CAREER",
            trailing = {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .semantics { contentDescription = "Add role" }
                        .clickable(role = Role.Button, onClick = onAddCareerRole),
                    contentAlignment = Alignment.Center,
                ) {
                    PlusGlyph(color = colors.accent, modifier = Modifier.size(16.dp))
                }
            },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            CareerCard(
                career = state.career,
                loading = state.careerLoading,
                error = state.careerError,
                isConfigured = isConfigured,
                today = today,
                onAddRole = onAddCareerRole,
                onOpenRole = onOpenCareerRole,
                onRetry = onRefreshCareer,
            )
        }

        // 3. History block (hidden when empty)
        if (history.isNotEmpty()) {
            SectionHeader(title = "HISTORY")
            HairlineDivider()
            history.forEach { entry ->
                HistoryRow(entry = entry)
            }
        }

        // 4. My world section (title kept in one string resource so it can be renamed)
        SectionHeader(title = stringResource(R.string.account_my_world_title))
        HairlineDivider()
        SettingsListRow(
            title = "Projects and areas",
            status = when {
                state.activeProjects.isNotEmpty() -> "${state.activeProjects.size} active"
                else -> "Projects and areas"
            },
            isWarn = false,
            onClick = onOpenProjects,
        )
        if (state.places.supported) {
            SettingsListRow(
                title = "Places",
                status = when {
                    state.places.items.isNotEmpty() -> "${state.places.items.size} saved"
                    else -> "Saved locations"
                },
                isWarn = false,
                onClick = onOpenPlaces,
            )
        }

        // 5. Existing settings rows, unchanged, at the bottom
        SectionHeader(title = "SETTINGS")
        HairlineDivider()
        SettingsListRow(
            title = "Server",
            status = serverStatusLine(isConfigured, state.authError, state.lastSyncError),
            isWarn = state.authError || !isConfigured,
            onClick = { onOpenSettingsPage(SettingsPage.SERVER) },
        )
        SettingsListRow(
            title = "Calendars",
            status = calendarsStatusLine(
                permissionGranted = state.calendarPermissionGranted,
                calendarCount = state.deviceCalendars.size,
                syncError = state.calendarSyncError,
            ),
            isWarn = !state.calendarSyncError.isNullOrBlank(),
            onClick = { onOpenSettingsPage(SettingsPage.CALENDARS) },
        )
        SettingsListRow(
            title = "Tracking",
            status = trackingStatusLine(state.trackingStatus),
            isWarn = false,
            onClick = { onOpenSettingsPage(SettingsPage.TRACKING) },
        )
        SettingsListRow(
            title = "Health Connect",
            status = healthConnectStatusLine(
                availability = state.healthAvailability,
                permissionState = state.healthPermissionState,
                lastError = state.lastHealthError,
            ),
            isWarn = !state.lastHealthError.isNullOrBlank(),
            onClick = { onOpenSettingsPage(SettingsPage.HEALTH_CONNECT) },
        )
        SettingsListRow(
            title = "Notifications",
            status = notificationsStatusLine(state.notificationPermissionGranted),
            isWarn = !state.notificationPermissionGranted,
            onClick = { onOpenSettingsPage(SettingsPage.NOTIFICATIONS) },
        )
        if (showSync) {
            SettingsListRow(
                title = "Sync",
                status = syncStatusLine(state.deadOutboxCount, state.authError),
                isWarn = true,
                onClick = { onOpenSettingsPage(SettingsPage.SYNC) },
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun AccountCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    val base = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(colors.sheet)
        .border(1.dp, colors.line, shape)
    val interactive = if (onClick != null) {
        base.clickable(role = Role.Button, onClick = onClick)
    } else {
        base
    }
    Column(
        modifier = interactive.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

@Composable
private fun ProfileCard(
    profile: ProfileViewDto?,
    photoBytes: ByteArray?,
    loading: Boolean,
    error: String?,
    isConfigured: Boolean,
    today: LocalDate,
    onEdit: () -> Unit,
    onPickPhoto: () -> Unit,
    onCopyField: (label: String, value: String) -> Unit,
    onRetry: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val periods = profile?.periods
    val name = profile?.name?.trim()?.takeIf { it.isNotEmpty() }
    val phone = profile?.phone?.trim()?.takeIf { it.isNotEmpty() }
    val email = profile?.email?.trim()?.takeIf { it.isNotEmpty() }
    val location = profile?.location?.trim()?.takeIf { it.isNotEmpty() }
    val hasPhoto = photoBytes != null || profile?.hasPhoto == true
    val hasAnyDetail = name != null || phone != null || email != null || location != null || periods != null || hasPhoto

    when {
        hasAnyDetail -> {
            val contactFields = buildList {
                if (phone != null) add("Phone" to phone)
                if (email != null) add("Email" to email)
                if (location != null) add("Location" to location)
            }
            AccountCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileAvatar(
                        photoBytes = photoBytes,
                        name = name,
                        size = 58.dp,
                        onClick = onPickPhoto,
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(role = Role.Button, onClick = onEdit),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (name != null) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (periods != null) {
                            val summary = formatProfileSummary(periods, today)
                            Text(
                                text = summary.headline,
                                style = figureTextStyle(
                                    summary.headline,
                                    if (name != null) {
                                        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                    } else {
                                        MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                                    },
                                ),
                                color = colors.ink,
                                maxLines = 1,
                            )
                            Text(
                                text = summary.quarterRange,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                maxLines = 1,
                            )
                            if (summary.daysLeftLabel.isNotEmpty()) {
                                Text(
                                    text = summary.daysLeftLabel,
                                    style = figureTextStyle(
                                        summary.daysLeftLabel,
                                        MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    ),
                                    color = colors.accent,
                                    maxLines = 1,
                                )
                            }
                        } else if (name == null && contactFields.isEmpty()) {
                            Text(
                                text = "Add your details",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted,
                            )
                        }
                    }
                }
                if (contactFields.isNotEmpty()) {
                    HairlineDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        contactFields.forEach { (label, value) ->
                            ProfileCopyRow(
                                label = label,
                                value = value,
                                onCopy = { onCopyField(label, value) },
                            )
                        }
                    }
                }
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                    )
                }
            }
        }
        !isConfigured -> AccountCard {
            Text(
                text = "Set up server to load profile.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
            )
        }
        !error.isNullOrBlank() -> AccountCard(onClick = onRetry) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.warn,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                )
            }
        }
        loading && profile == null -> AccountCard {
            Text(
                text = "Loading…",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
            )
        }
        else -> AccountCard(onClick = onEdit) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Add your details",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.ink,
                )
                ChevronRightGlyph(color = colors.muted)
            }
        }
    }
}

@Composable
private fun ProfileCopyRow(
    label: String,
    value: String,
    onCopy: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onCopy)
            .semantics { contentDescription = "Copy $label" }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = "Copy",
            style = MaterialTheme.typography.labelMedium,
            color = colors.accent,
            maxLines = 1,
        )
    }
}

@Composable
private fun CareerCard(
    career: CareerViewDto?,
    loading: Boolean,
    error: String?,
    isConfigured: Boolean,
    today: LocalDate,
    onAddRole: () -> Unit,
    onOpenRole: (CareerRoleDto) -> Unit,
    onRetry: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors

    when {
        !isConfigured -> AccountCard {
            Text(
                text = "Set up server to load career.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
            )
        }
        career == null && loading -> AccountCard {
            Text(
                text = "Loading…",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
            )
        }
        !error.isNullOrBlank() && (career == null || career.roles.isEmpty()) -> AccountCard(onClick = onRetry) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.warn,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                )
            }
        }
        career == null || career.roles.isEmpty() -> AccountCard(onClick = onAddRole) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "No career history yet",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.ink,
                    )
                    Text(
                        text = "Add a role to track progression",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Add role",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                )
            }
        }
        else -> {
            val currentRole = remember(career.roles, today) {
                findCurrentCareerRole(career.roles, today) ?: career.roles.first()
            }
            val currentRoleId = remember(career.roles, today) {
                findCurrentCareerRole(career.roles, today)?.id
            }
            val expectedLastDay = remember(currentRole, today) {
                formatExpectedLastDay(currentRole, today)
            }
            val summary = career.summary
            val payText = summary.currentMonthlySatang?.let(::formatBaht) ?: "—"
            val stepPoints = remember(career.roles) { buildSalaryStepPoints(career.roles) }

            AccountCard {
                // Current role header + total experience
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = currentRole.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = currentRole.company,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (expectedLastDay != null) {
                            Text(
                                text = expectedLastDay,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted,
                                maxLines = 1,
                            )
                        }
                    }
                    if (summary.totalMonths > 0L) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = formatCareerDuration(summary.totalMonths),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.muted,
                            maxLines = 1,
                        )
                    }
                }

                // Monthly pay + change since first pay
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = payText,
                        style = figureTextStyle(
                            payText,
                            MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        ),
                        color = colors.ink,
                        maxLines = 1,
                    )
                    summary.changePercent?.let { pct ->
                        Text(
                            text = "${formatChangePercent(pct)} since first",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (pct > 0L) colors.success else colors.muted,
                            maxLines = 1,
                        )
                    }
                }

                // Salary step chart (quiet, dashed gridlines)
                if (stepPoints.isNotEmpty()) {
                    SalaryStepChart(
                        points = stepPoints,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }

                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                    )
                }

                HairlineDivider()

                // Role timeline (newest first)
                Column(modifier = Modifier.fillMaxWidth()) {
                    career.roles.forEachIndexed { index, role ->
                        RoleTimelineRow(
                            role = role,
                            isFirst = index == 0,
                            isLast = index == career.roles.lastIndex,
                            isCurrent = role.id == currentRoleId,
                            today = today,
                            onClick = { onOpenRole(role) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoleTimelineRow(
    role: CareerRoleDto,
    isFirst: Boolean,
    isLast: Boolean,
    isCurrent: Boolean,
    today: LocalDate,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val dotColor = if (isCurrent) colors.accent else colors.muted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .width(18.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .width(1.5.dp)
                    .weight(1f)
                    .background(if (isFirst) Color.Transparent else colors.line),
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Box(
                modifier = Modifier
                    .width(1.5.dp)
                    .weight(1f)
                    .background(if (isLast) Color.Transparent else colors.line),
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = role.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = role.company,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${formatCareerDateRange(role.startDate, role.endDate, today)} · ${formatCareerDuration(role.months)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        ChevronRightGlyph(color = colors.muted)
    }
}

@Composable
private fun HistoryRow(entry: AccountHistoryEntry) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.statusLabel,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
            )
        }
        if (entry.displayDate.isNotEmpty()) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = entry.displayDate,
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                maxLines = 1,
            )
        }
    }
    HairlineDivider()
}

@Composable
private fun SettingsListRow(
    title: String,
    status: String,
    isWarn: Boolean,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = if (isWarn) colors.warn else colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        ChevronRightGlyph(color = colors.muted)
    }
    HairlineDivider()
}

@Composable
private fun ChevronRightGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(width = 8.dp, height = 14.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.15f, size.height * 0.10f)
            lineTo(size.width * 0.85f, size.height * 0.50f)
            lineTo(size.width * 0.15f, size.height * 0.90f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
