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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.career.CAREER_MASKED_PAY
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.CareerViewDto
import com.fromsukong.everything.career.buildSalaryStepPoints
import com.fromsukong.everything.career.formatCareerDateRange
import com.fromsukong.everything.career.formatCareerDuration
import com.fromsukong.everything.career.formatChangePercent
import com.fromsukong.everything.domain.AccountHistoryEntry
import com.fromsukong.everything.domain.buildAccountHistory
import com.fromsukong.everything.domain.calendarsStatusLine
import com.fromsukong.everything.domain.healthConnectStatusLine
import com.fromsukong.everything.domain.notificationsStatusLine
import com.fromsukong.everything.domain.parseIsoDateOrNull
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
import com.fromsukong.everything.ui.components.MondayFirstDatePickerDialog
import com.fromsukong.everything.ui.components.PlusGlyph
import com.fromsukong.everything.ui.components.SalaryStepChart
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.figureTextStyle
import java.time.LocalDate

@Composable
fun AccountScreen(
    state: MainUiState,
    onSaveBirthDate: (String) -> Unit,
    onRefreshProfile: () -> Unit,
    onRefreshCareer: () -> Unit,
    onAddCareerRole: () -> Unit,
    onOpenCareerRole: (CareerRoleDto) -> Unit,
    onOpenSettingsPage: (SettingsPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val isConfigured = state.config.isConfigured
    var showBirthDatePicker by remember { mutableStateOf(false) }
    // Pay visibility is strictly transient in-memory UI state and never persisted.
    var payRevealed by remember { mutableStateOf(false) }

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
        // 1. Profile card
        SectionHeader(title = "PROFILE")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            ProfileCard(
                profile = state.profile,
                loading = state.profileLoading,
                error = state.profileError,
                isConfigured = isConfigured,
                today = today,
                onPickBirthDate = { showBirthDatePicker = true },
                onRetry = onRefreshProfile,
            )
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
                payRevealed = payRevealed,
                onTogglePayRevealed = { payRevealed = !payRevealed },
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

        // 4. Existing settings rows, unchanged, at the bottom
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

    if (showBirthDatePicker) {
        val initial = parseIsoDateOrNull(state.profile?.birthDate) ?: today.minusYears(30)
        MondayFirstDatePickerDialog(
            initialDate = initial,
            onDismiss = { showBirthDatePicker = false },
            onConfirm = { picked ->
                showBirthDatePicker = false
                onSaveBirthDate(picked.toString())
            },
        )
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
    loading: Boolean,
    error: String?,
    isConfigured: Boolean,
    today: LocalDate,
    onPickBirthDate: () -> Unit,
    onRetry: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val periods = profile?.periods

    when {
        periods != null -> {
            val summary = formatProfileSummary(periods, today)
            AccountCard(onClick = onPickBirthDate) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = summary.headline,
                            style = figureTextStyle(
                                summary.headline,
                                MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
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
                    }
                    if (summary.daysLeftLabel.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = summary.daysLeftLabel,
                            style = figureTextStyle(
                                summary.daysLeftLabel,
                                MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            ),
                            color = colors.accent,
                            maxLines = 1,
                        )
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
        else -> AccountCard(onClick = onPickBirthDate) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Add your birth date",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.ink,
                )
                ChevronRightGlyph(color = colors.muted)
            }
        }
    }
}

@Composable
private fun CareerCard(
    career: CareerViewDto?,
    loading: Boolean,
    error: String?,
    isConfigured: Boolean,
    payRevealed: Boolean,
    onTogglePayRevealed: () -> Unit,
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
            val currentRole = career.roles.firstOrNull { it.endDate.isNullOrBlank() } ?: career.roles.first()
            val summary = career.summary
            val payText = when {
                !payRevealed -> CAREER_MASKED_PAY
                summary.currentMonthlySatang != null -> formatBaht(summary.currentMonthlySatang)
                else -> "—"
            }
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

                // Monthly pay (masked until eye tapped) + change since first pay
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = payText,
                            style = figureTextStyle(
                                payText,
                                MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            ),
                            color = colors.ink,
                            maxLines = 1,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .semantics {
                                    contentDescription = if (payRevealed) "Hide pay" else "Show pay"
                                }
                                .clickable(role = Role.Button, onClick = onTogglePayRevealed),
                            contentAlignment = Alignment.Center,
                        ) {
                            EyeGlyph(revealed = payRevealed, color = colors.muted)
                        }
                    }
                    summary.changePercent?.let { pct ->
                        Text(
                            text = "${formatChangePercent(pct)} since first",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (pct > 0L) colors.success else colors.muted,
                            maxLines = 1,
                        )
                    }
                }

                // Salary step chart (quiet, dashed gridlines, values hidden until revealed)
                if (stepPoints.isNotEmpty()) {
                    SalaryStepChart(
                        points = stepPoints,
                        revealed = payRevealed,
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
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val dotColor = if (isFirst && role.endDate.isNullOrBlank()) colors.accent else colors.muted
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
                text = "${formatCareerDateRange(role.startDate, role.endDate)} · ${formatCareerDuration(role.months)}",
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
private fun EyeGlyph(
    revealed: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(18.dp)) {
        val stroke = 1.6.dp.toPx()
        val w = size.width
        val h = size.height
        val eyePath = Path().apply {
            moveTo(w * 0.08f, h * 0.50f)
            quadraticTo(w * 0.50f, h * 0.14f, w * 0.92f, h * 0.50f)
            quadraticTo(w * 0.50f, h * 0.86f, w * 0.08f, h * 0.50f)
            close()
        }
        drawPath(
            path = eyePath,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawCircle(
            color = color,
            radius = h * 0.14f,
            center = Offset(w * 0.50f, h * 0.50f),
            style = Stroke(width = stroke),
        )
        if (!revealed) {
            drawLine(
                color = color,
                start = Offset(w * 0.18f, h * 0.82f),
                end = Offset(w * 0.82f, h * 0.18f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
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
