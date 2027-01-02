package com.fromsukong.everything.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactPhotoCache
import com.fromsukong.everything.money.contactInitials
import com.fromsukong.everything.money.decodeContactPhotoBitmap
import com.fromsukong.everything.ui.EverythingThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Loads a contact's cached photo bytes as a decoded bitmap, keyed by contact photo version. */
@Composable
fun rememberContactPhotoBitmap(
    contact: ContactDto,
    cache: ContactPhotoCache?,
    epoch: Long,
): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(
        initialValue = null,
        contact.id,
        contact.hasPhoto,
        contact.photoUpdatedAt,
        epoch,
        cache,
    ) {
        value = withContext(Dispatchers.IO) {
            val bytes = if (cache != null && contact.hasPhoto) {
                cache.read(contact.id, contact.photoUpdatedAt)
            } else {
                null
            }
            bytes?.let { decodeContactPhotoBitmap(it) }?.asImageBitmap()
        }
    }
    return bitmap
}

@Composable
fun ContactAvatar(
    contact: ContactDto,
    cache: ContactPhotoCache?,
    epoch: Long,
    size: Dp,
    modifier: Modifier = Modifier,
    initialsStyle: TextStyle? = null,
    initialsColor: Color? = null,
    backgroundColor: Color? = null,
) {
    val colors = EverythingThemeTokens.colors
    val bitmap = rememberContactPhotoBitmap(contact = contact, cache = cache, epoch = epoch)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(backgroundColor ?: colors.softFill)
            .border(1.dp, colors.line, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(CircleShape)
                    .testTag("contact_avatar_photo"),
            )
        } else {
            Text(
                text = contactInitials(contact.name),
                style = (initialsStyle ?: MaterialTheme.typography.titleMedium).copy(
                    fontWeight = FontWeight.SemiBold,
                ),
                color = initialsColor ?: colors.ink,
                maxLines = 1,
            )
        }
    }
}
