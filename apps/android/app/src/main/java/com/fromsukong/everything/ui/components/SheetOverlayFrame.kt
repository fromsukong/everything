package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.EverythingThemeTokens

private class SheetTextInputTracker {
    var pointerDownOnTextInput = false
}

private val LocalSheetTextInputTracker = staticCompositionLocalOf<SheetTextInputTracker?> { null }

/**
 * Marks a text input inside a [SheetOverlayFrame] so taps on it keep its focus.
 * Used when the frame clears focus on taps outside text inputs.
 */
@Composable
fun Modifier.sheetTextInput(): Modifier {
    val tracker = LocalSheetTextInputTracker.current ?: return this
    return pointerInput(tracker) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (event.changes.any { it.changedToDownIgnoreConsumed() }) {
                    tracker.pointerDownOnTextInput = true
                }
            }
        }
    }
}

@Composable
fun SheetOverlayFrame(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    clearFocusOnNonTextTap: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val textInputTracker = remember { SheetTextInputTracker() }

    val dismissSheet: () -> Unit = {
        focusManager.clearFocus()
        keyboardController?.hide()
        onDismiss()
    }

    if (clearFocusOnNonTextTap) {
        LaunchedEffect(Unit) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(onClick = dismissSheet)
            .statusBarsPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(colors.sheet)
                .clickable(enabled = false, onClick = {})
                .then(
                    if (clearFocusOnNonTextTap) {
                        Modifier.pointerInput(textInputTracker) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    if (event.changes.any { it.changedToDownIgnoreConsumed() }) {
                                        val onTextInput = textInputTracker.pointerDownOnTextInput
                                        textInputTracker.pointerDownOnTextInput = false
                                        if (!onTextInput) {
                                            focusManager.clearFocus()
                                            keyboardController?.hide()
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            SheetGrabHandle()
            if (clearFocusOnNonTextTap) {
                CompositionLocalProvider(LocalSheetTextInputTracker provides textInputTracker) {
                    content()
                }
            } else {
                content()
            }
        }
    }
}
