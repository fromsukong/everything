package com.fromsukong.everything.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.profile.PROFILE_MAX_EMAIL_CHARS
import com.fromsukong.everything.profile.PROFILE_MAX_LOCATION_CHARS
import com.fromsukong.everything.profile.PROFILE_MAX_NAME_CHARS
import com.fromsukong.everything.profile.PROFILE_MAX_PHONE_CHARS
import com.fromsukong.everything.profile.ProfileDraft
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.PutProfileRequest
import com.fromsukong.everything.profile.buildProfilePatch
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.time.LocalDate

@Composable
fun rememberDecodedPhotoBitmap(bytes: ByteArray?): ImageBitmap? =
    remember(bytes) {
        if (bytes == null || bytes.isEmpty()) return@remember null
        runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

@Composable
fun ProfileAvatar(
    photoBytes: ByteArray?,
    name: String?,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val bitmap = rememberDecodedPhotoBitmap(photoBytes)
    val initial = name?.trim()?.firstOrNull()?.uppercaseChar()?.toString()
    val a11y = if (bitmap != null) "Change profile photo" else "Add profile photo"

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(colors.accentSoft)
            .border(1.dp, colors.line, CircleShape)
            .semantics { contentDescription = a11y }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            !initial.isNullOrBlank() -> Text(
                text = initial,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
            )
            else -> PersonPlaceholderGlyph(
                color = colors.accent,
                modifier = Modifier.size(size * 0.46f),
            )
        }
    }
}

@Composable
private fun PersonPlaceholderGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val headRadius = size.minDimension * 0.22f
        drawCircle(
            color = color,
            radius = headRadius,
            center = Offset(size.width / 2f, size.height * 0.30f),
            style = Stroke(width = stroke),
        )
        drawArc(
            color = color,
            startAngle = 190f,
            sweepAngle = 160f,
            useCenter = false,
            topLeft = Offset(size.width * 0.12f, size.height * 0.54f),
            size = Size(size.width * 0.76f, size.height * 0.62f),
            style = Stroke(width = stroke),
        )
    }
}

@Composable
fun ProfileEditSheetContent(
    profile: ProfileViewDto?,
    photoBytes: ByteArray?,
    saving: Boolean,
    photoSaving: Boolean,
    error: String?,
    today: LocalDate,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onSave: (PutProfileRequest) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var name by remember(profile) { mutableStateOf(profile?.name.orEmpty()) }
    var phone by remember(profile) { mutableStateOf(profile?.phone.orEmpty()) }
    var email by remember(profile) { mutableStateOf(profile?.email.orEmpty()) }
    var location by remember(profile) { mutableStateOf(profile?.location.orEmpty()) }
    var birthDate by remember(profile) { mutableStateOf(profile?.birthDate.orEmpty()) }
    var localError by remember { mutableStateOf<String?>(null) }
    val hasPhoto = photoBytes != null || profile?.hasPhoto == true

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = "Your details",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProfileAvatar(
                photoBytes = photoBytes,
                name = name.ifBlank { profile?.name },
                size = 56.dp,
                onClick = onPickPhoto,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = when {
                        photoSaving -> "Updating photo…"
                        hasPhoto -> "Change photo"
                        else -> "Add photo"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier
                        .clickable(enabled = !photoSaving && !saving, role = Role.Button, onClick = onPickPhoto)
                        .padding(vertical = 2.dp),
                )
                if (hasPhoto && !photoSaving) {
                    Text(
                        text = "Remove photo",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.danger,
                        modifier = Modifier
                            .clickable(enabled = !saving, role = Role.Button, onClick = onRemovePhoto)
                            .padding(vertical = 2.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        SheetTextField(
            value = name,
            onValueChange = { name = it; localError = null },
            label = "Name",
            placeholder = "Your name",
        )
        SheetTextField(
            value = phone,
            onValueChange = { phone = it; localError = null },
            label = "Phone",
            placeholder = "+1 555 010 0199",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone),
        )
        SheetTextField(
            value = email,
            onValueChange = { email = it; localError = null },
            label = "Email",
            placeholder = "you@example.invalid",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        SheetTextField(
            value = location,
            onValueChange = { location = it; localError = null },
            label = "Location",
            placeholder = "City, country",
        )
        DateSelectorField(
            label = "Birth date",
            selectedIso = birthDate.takeIf { it.isNotBlank() },
            today = today.minusYears(30),
            optional = true,
            onSelect = { picked ->
                birthDate = picked.orEmpty()
                localError = null
            },
        )

        val err = localError ?: error
        if (!err.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = err, style = MaterialTheme.typography.bodySmall, color = colors.danger)
        }

        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = {
                val errMsg = validateProfileDraft(name, phone, email, location)
                if (errMsg != null) {
                    localError = errMsg
                } else {
                    val patch = buildProfilePatch(
                        existing = profile,
                        draft = ProfileDraft(
                            name = name,
                            phone = phone,
                            email = email,
                            location = location,
                            birthDate = birthDate,
                        ),
                    )
                    onSave(patch)
                }
            },
            enabled = !saving && !photoSaving,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (saving) "Saving…" else "Save details")
        }
    }
}

@Composable
internal fun SheetTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 4,
) {
    val colors = EverythingThemeTokens.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        keyboardOptions = keyboard,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.line,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.muted,
            focusedTextColor = colors.ink,
            unfocusedTextColor = colors.ink,
            cursorColor = colors.accent,
            focusedContainerColor = colors.sheet,
            unfocusedContainerColor = colors.sheet,
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .sheetTextInput(),
    )
}

private fun validateProfileDraft(
    name: String,
    phone: String,
    email: String,
    location: String,
): String? = when {
    name.trim().length > PROFILE_MAX_NAME_CHARS -> "Name is too long."
    phone.trim().length > PROFILE_MAX_PHONE_CHARS -> "Phone number is too long."
    email.trim().length > PROFILE_MAX_EMAIL_CHARS -> "Email is too long."
    location.trim().length > PROFILE_MAX_LOCATION_CHARS -> "Location is too long."
    else -> null
}
