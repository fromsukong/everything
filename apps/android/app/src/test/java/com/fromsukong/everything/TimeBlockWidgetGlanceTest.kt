package com.fromsukong.everything

import android.app.Application
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasTestTag
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.fromsukong.everything.widget.TimeBlockWidget
import com.fromsukong.everything.widget.TimeBlockWidgetContent
import com.fromsukong.everything.widget.TimeBlockWidgetItem
import com.fromsukong.everything.widget.TimeBlockWidgetRow
import com.fromsukong.everything.widget.TimeBlockWidgetState
import com.fromsukong.everything.widget.TimeBlockWidgetUpdater
import com.fromsukong.everything.widget.WidgetHeadline
import com.fromsukong.everything.widget.WidgetTestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TimeBlockWidgetGlanceTest {
    @Test
    fun rendersActiveHeadlineAndUpcomingRows() = runGlanceAppWidgetUnitTest {
        val state = TimeBlockWidgetState(
            headline = WidgetHeadline.Active(
                item = TimeBlockWidgetItem("now", "Deep writing", 0L, 3_600_000L, 0xFF3B6FE0.toInt()),
                untilLabel = "12:00",
            ),
            nextItems = listOf(
                TimeBlockWidgetRow("n1", "12:30", "Lunch", 0xFF2F9E6A.toInt()),
                TimeBlockWidgetRow("n2", "14:00", "Design review", 0xFFE0762B.toInt()),
                TimeBlockWidgetRow("n3", "15:30", "Reading", null),
            ),
            nextBoundaryEpochMs = 3_600_000L,
        )

        provideComposable {
            TimeBlockWidgetContent(state = state, maxNextRows = 2)
        }

        onNode(hasText("Deep writing \u00B7 until 12:00")).assertExists()
        onNode(hasText("12:30")).assertExists()
        onNode(hasText("Lunch")).assertExists()
        onNode(hasText("14:00")).assertExists()
        onNode(hasText("Design review")).assertExists()
        onNode(hasText("Reading")).assertDoesNotExist()
        onNode(hasContentDescription("New time block")).assertExists()
        onNode(hasTestTag(WidgetTestTags.ADD_BUTTON)).assertExists()
    }

    @Test
    fun rendersFreeUntilAndEmptyDayStates() = runGlanceAppWidgetUnitTest {
        val freeState = TimeBlockWidgetState(
            headline = WidgetHeadline.FreeUntil("13:30"),
            nextItems = listOf(TimeBlockWidgetRow("n1", "13:30", "Planning", null)),
            nextBoundaryEpochMs = 1_000L,
        )
        provideComposable {
            TimeBlockWidgetContent(state = freeState, maxNextRows = 4)
        }
        onNode(hasText("Free until 13:30")).assertExists()
        onNode(hasText("Planning")).assertExists()
    }

    @Test
    fun rendersEmptyDayWithNoRows() = runGlanceAppWidgetUnitTest {
        val emptyState = TimeBlockWidgetState(
            headline = WidgetHeadline.EmptyDay,
            nextItems = emptyList(),
            nextBoundaryEpochMs = 1_000L,
        )
        provideComposable {
            TimeBlockWidgetContent(state = emptyState, maxNextRows = 4)
        }
        onNode(hasText("Nothing planned")).assertExists()
        onNode(hasTestTag(WidgetTestTags.nextRow(0))).assertDoesNotExist()
        onNode(hasTestTag(WidgetTestTags.ADD_BUTTON)).assertExists()
    }

    @Test
    fun widgetIntentsAreDistinctAndTargetMainActivity() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val openIntent = TimeBlockWidget.openTimeIntent(context)
        val addIntent = TimeBlockWidget.newBlockIntent(context)

        assertEquals(MainActivity::class.java.name, openIntent.component?.className)
        assertEquals(MainActivity::class.java.name, addIntent.component?.className)
        assertEquals(TimeBlockWidget.ACTION_OPEN_TIME, openIntent.action)
        assertEquals(TimeBlockWidget.ACTION_NEW_TIME_BLOCK, addIntent.action)
        assertFalse(openIntent.filterEquals(addIntent))
    }

    @Test
    fun boundarySchedulerEnqueuesAndCancelsUniqueWork() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val wm = WorkManager.getInstance(context)

        TimeBlockWidgetUpdater.scheduleNextBoundary(context, nextBoundaryEpochMs = 120_000L, nowMs = 60_000L)
        val enqueued = wm.getWorkInfosForUniqueWork(TimeBlockWidgetUpdater.BOUNDARY_WORK_NAME).get()
        assertEquals(1, enqueued.size)
        assertEquals(WorkInfo.State.ENQUEUED, enqueued.first().state)

        TimeBlockWidgetUpdater.cancelBoundary(context)
        val cancelled = wm.getWorkInfosForUniqueWork(TimeBlockWidgetUpdater.BOUNDARY_WORK_NAME).get()
        assertTrue(cancelled.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun compactHeightShowsOnlyHeadline() = runGlanceAppWidgetUnitTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val state = TimeBlockWidgetState(
            headline = WidgetHeadline.FreeUntil("13:30"),
            nextItems = listOf(TimeBlockWidgetRow("n1", "13:30", "Planning", null)),
            nextBoundaryEpochMs = 1_000L,
        )
        provideComposable {
            TimeBlockWidgetContent(
                state = state,
                maxNextRows = 0,
                openTimeAction = actionStartActivity(TimeBlockWidget.openTimeIntent(context)),
                newBlockAction = actionStartActivity(TimeBlockWidget.newBlockIntent(context)),
            )
        }
        onNode(hasText("Free until 13:30")).assertExists()
        onNode(hasText("Planning")).assertDoesNotExist()
        onNode(hasTestTag(WidgetTestTags.ADD_BUTTON)).assertExists()
    }
}
