package com.fromsukong.everything.widget

import android.content.Context
import android.content.Intent
import androidx.glance.GlanceId
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import com.fromsukong.everything.MainActivity

class TimeBlockWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val nowMs = System.currentTimeMillis()
        val state = TimeBlockWidgetDataLoader.load(context, nowMs)
        TimeBlockWidgetUpdater.scheduleNextBoundary(context, state.nextBoundaryEpochMs, nowMs)
        val openTimeAction = actionStartActivity(openTimeIntent(context))
        val newBlockAction = actionStartActivity(newBlockIntent(context))

        provideContent {
            val heightDp = LocalSize.current.height.value
            TimeBlockWidgetContent(
                state = state,
                maxNextRows = maxVisibleNextRows(heightDp),
                openTimeAction = openTimeAction,
                newBlockAction = newBlockAction,
            )
        }
    }

    companion object {
        const val ACTION_OPEN_TIME = "com.fromsukong.everything.ACTION_OPEN_TIME"
        const val ACTION_NEW_TIME_BLOCK = "com.fromsukong.everything.ACTION_NEW_TIME_BLOCK"

        fun openTimeIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_TIME
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            }

        fun newBlockIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_NEW_TIME_BLOCK
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
    }
}
