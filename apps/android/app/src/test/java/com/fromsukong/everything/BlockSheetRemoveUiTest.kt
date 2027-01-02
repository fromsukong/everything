package com.fromsukong.everything

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.BlocksListResponse
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.RemoveBlockOutboxPayload
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.SkipBlockOutboxPayload
import com.fromsukong.everything.domain.BlockDateRange
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.applyPendingOutboxToBlocks
import com.fromsukong.everything.domain.mergeBlocksWithOutbox
import com.fromsukong.everything.reminders.ReminderScheduler
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.SNAPSHOT_BLOCKS_KEY
import com.fromsukong.everything.ui.blockWindowRange
import com.fromsukong.everything.ui.components.BlockSheetContent
import com.fromsukong.everything.ui.removeBlockViaOutbox
import com.fromsukong.everything.widget.buildWidgetItems
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class BlockSheetRemoveUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val repeatDate = LocalDate.of(2027, 1, 4)

    private fun repeatingBlock(): PlanBlockDto = PlanBlockDto(
        id = "blk-repeat",
        title = "Morning standup",
        startIso = "2027-01-04T09:00:00+07:00",
        endIso = "2027-01-04T10:00:00+07:00",
        repeat = "weekdays",
        date = "2027-01-04",
        rev = 1,
        seriesStartIso = "2027-01-04T09:00:00+07:00",
    )

    private fun oneOffBlock(): PlanBlockDto = PlanBlockDto(
        id = "blk-once",
        title = "One-off focus",
        startIso = "2027-01-04T09:00:00+07:00",
        endIso = "2027-01-04T10:00:00+07:00",
        repeat = null,
        date = "2027-01-04",
        rev = 0,
        seriesStartIso = "2027-01-04T09:00:00+07:00",
    )

    private fun draftFor(block: PlanBlockDto): BlockDraft = BlockDraft(
        title = block.title,
        paraItemId = null,
        date = repeatDate,
        startTime = LocalTime.of(9, 0),
        durationMinutes = 60,
        repeat = block.repeat,
    )

    private fun setBlockSheet(
        block: PlanBlockDto,
        onRemove: (BlockEditScope) -> Unit,
    ) {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                BlockSheetContent(
                    sheet = BlockSheetState(
                        existing = block,
                        initialDraft = draftFor(block),
                    ),
                    openTasks = emptyList(),
                    paraChoices = emptyList(),
                    today = repeatDate,
                    onSave = { _, _ -> },
                    onRemove = onRemove,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun repeatingRemoveShowsDialogAndCancelClosesWithoutRemoving() {
        var removed: BlockEditScope? = null
        setBlockSheet(repeatingBlock()) { removed = it }

        composeRule.onNodeWithText("Remove").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Remove repeating block?").assertIsDisplayed()
        composeRule.onNodeWithText("Choose which days to remove.").assertIsDisplayed()
        composeRule.onNodeWithText("Only this day").assertIsDisplayed()
        composeRule.onNodeWithText("All days").assertIsDisplayed()

        composeRule.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Remove repeating block?").assertDoesNotExist()
        composeRule.onNodeWithText("Choose which days to remove.").assertDoesNotExist()
        composeRule.onNodeWithText("Only this day").assertDoesNotExist()
        composeRule.onNodeWithText("All days").assertDoesNotExist()
        assertNull(removed)
    }

    @Test
    fun repeatingRemoveOnlyThisDayCallsRemoveWithThisDayScope() {
        var removed: BlockEditScope? = null
        setBlockSheet(repeatingBlock()) { removed = it }

        composeRule.onNodeWithText("Remove").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Remove repeating block?").assertIsDisplayed()
        composeRule.onNodeWithText("Only this day").performClick()
        composeRule.waitForIdle()

        assertEquals(BlockEditScope.THIS_DAY, removed)
        composeRule.onNodeWithText("Remove repeating block?").assertDoesNotExist()
    }

    @Test
    fun repeatingRemoveAllDaysCallsRemoveWithEveryTimeScope() {
        var removed: BlockEditScope? = null
        setBlockSheet(repeatingBlock()) { removed = it }

        composeRule.onNodeWithText("Remove").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Remove repeating block?").assertIsDisplayed()
        composeRule.onNodeWithText("All days").performClick()
        composeRule.waitForIdle()

        assertEquals(BlockEditScope.EVERY_TIME, removed)
        composeRule.onNodeWithText("Remove repeating block?").assertDoesNotExist()
    }

    @Test
    fun nonRepeatingRemoveCallsCallbackDirectlyWithoutDialog() {
        var removed: BlockEditScope? = null
        setBlockSheet(oneOffBlock()) { removed = it }

        composeRule.onNodeWithText("Remove").performClick()
        composeRule.waitForIdle()

        assertEquals(BlockEditScope.THIS_DAY, removed)
        composeRule.onNodeWithText("Remove repeating block?").assertDoesNotExist()
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BlockRemoveSeriesOutboxTest {
    private lateinit var context: Context
    private lateinit var db: EverythingDatabase

    private val nowMs = ZonedDateTime.of(2027, 1, 2, 10, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
    private val today = LocalDate.of(2027, 1, 2)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EverythingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun occurrence(date: String): PlanBlockDto = PlanBlockDto(
        id = "blk-repeat",
        title = "Morning standup",
        startIso = "${date}T09:00:00+07:00",
        endIso = "${date}T10:00:00+07:00",
        repeat = "daily",
        date = date,
        rev = 1,
        seriesStartIso = "2027-01-04T09:00:00+07:00",
    )

    private suspend fun seedBlocks(dao: OutboxDao): List<PlanBlockDto> {
        val blocks = listOf(
            occurrence("2027-01-04"),
            occurrence("2027-01-05"),
            occurrence("2027-01-06"),
        )
        dao.upsertSnapshot(
            SnapshotEntity(
                key = SNAPSHOT_BLOCKS_KEY,
                payloadJson = EverythingJson.encodeToString(BlocksListResponse(blocks)),
                fetchedAtMs = nowMs,
            ),
        )
        return blocks
    }

    @Test
    fun removeAllDaysEnqueuesSeriesRemovalAndClearsOverlayCacheRemindersAndWidget() = runTest {
        val dao = db.outboxDao()
        val blocks = seedBlocks(dao)

        removeBlockViaOutbox(
            dao = dao,
            context = context,
            isConfigured = false,
            existing = blocks.first(),
            scope = BlockEditScope.EVERY_TIME,
        )

        val rows = dao.listAll()
        assertEquals(1, rows.size)
        assertEquals(OutboxKind.REMOVE_BLOCK, rows.single().kind)
        assertEquals(
            RemoveBlockOutboxPayload("blk-repeat"),
            EverythingJson.decodeFromString<RemoveBlockOutboxPayload>(rows.single().payloadJson),
        )

        val pending = dao.observePendingRows().first()
        val (from, to) = blockWindowRange(today)
        val overlay = applyPendingOutboxToBlocks(blocks, pending, from, to)
        assertTrue(overlay.isEmpty())

        val merged = mergeBlocksWithOutbox(
            cachedBlocks = blocks,
            cachedRange = BlockDateRange(from, to),
            extraRanges = emptyMap(),
            pendingOutbox = pending,
        )
        assertTrue(merged.isEmpty())

        val loaded = ReminderScheduler.loadCurrentBlocks(context, nowMs, dao)
        assertTrue(loaded.isEmpty())

        for (date in listOf(LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 5), LocalDate.of(2027, 1, 6))) {
            val items = buildWidgetItems(
                blocks = loaded,
                events = emptyList(),
                calendars = emptyList(),
                day = date,
            )
            assertTrue("Expected no widget items on $date", items.isEmpty())
        }
    }

    @Test
    fun removeOnlyThisDaySkipsSelectedOccurrenceAndKeepsOtherLayersForOtherDays() = runTest {
        val dao = db.outboxDao()
        val blocks = seedBlocks(dao)

        removeBlockViaOutbox(
            dao = dao,
            context = context,
            isConfigured = false,
            existing = blocks.first(),
            scope = BlockEditScope.THIS_DAY,
        )

        val rows = dao.listAll()
        assertEquals(1, rows.size)
        assertEquals(OutboxKind.SKIP_BLOCK, rows.single().kind)
        assertEquals(
            SkipBlockOutboxPayload("blk-repeat", "2027-01-04"),
            EverythingJson.decodeFromString<SkipBlockOutboxPayload>(rows.single().payloadJson),
        )

        val pending = dao.observePendingRows().first()
        val (from, to) = blockWindowRange(today)
        val expectedDates = listOf("2027-01-05", "2027-01-06")

        val overlay = applyPendingOutboxToBlocks(blocks, pending, from, to)
        assertEquals(expectedDates, overlay.map { it.date })

        val merged = mergeBlocksWithOutbox(
            cachedBlocks = blocks,
            cachedRange = BlockDateRange(from, to),
            extraRanges = emptyMap(),
            pendingOutbox = pending,
        )
        assertEquals(expectedDates, merged.map { it.date })

        val loaded = ReminderScheduler.loadCurrentBlocks(context, nowMs, dao)
        assertEquals(expectedDates, loaded.map { it.date })

        val removedDayItems = buildWidgetItems(
            blocks = loaded,
            events = emptyList(),
            calendars = emptyList(),
            day = LocalDate.of(2027, 1, 4),
        )
        assertTrue(removedDayItems.isEmpty())

        for (date in listOf(LocalDate.of(2027, 1, 5), LocalDate.of(2027, 1, 6))) {
            val items = buildWidgetItems(
                blocks = loaded,
                events = emptyList(),
                calendars = emptyList(),
                day = date,
            )
            assertEquals(listOf("Morning standup"), items.map { it.title })
        }
    }
}
