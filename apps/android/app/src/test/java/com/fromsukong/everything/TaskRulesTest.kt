package com.fromsukong.everything

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TaskItemDto
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.buildTaskSecondLine
import com.fromsukong.everything.domain.groupTasksForTab
import com.fromsukong.everything.domain.orderTasks
import com.fromsukong.everything.domain.partitionTasksForSpace
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskRulesTest {
    // 2027-01-01 is Friday
    private val today = LocalDate.of(2027, 1, 1)

    private fun task(
        id: String,
        status: String = "todo",
        priority: Int = 3,
        plannedDate: String? = null,
        plannedTime: String? = null,
        dueDate: String? = null,
        repeat: String? = null,
        items: List<TaskItemDto> = emptyList(),
        externalSource: String? = null,
        createdAt: String = "2027-01-01T01:00:00Z",
        paraItemId: String? = null,
    ): TaskDto = TaskDto(
        id = id,
        title = id,
        status = status,
        priority = priority,
        plannedDate = plannedDate,
        plannedTime = plannedTime,
        dueDate = dueDate,
        repeat = repeat,
        items = items,
        externalSource = externalSource,
        createdAt = createdAt,
        paraItemId = paraItemId,
        updatedAt = createdAt,
    )

    @Test
    fun groupsByPlannedDateFallingBackToDueDate() {
        val tasks = listOf(
            task("done-task", status = "done", plannedDate = "2026-12-30"),
            task("archived-task", status = "archived", dueDate = "2026-12-30"),
            task("overdue-plan", plannedDate = "2026-12-31"),
            task("overdue-due-fallback", dueDate = "2026-12-30"),
            task("today-plan-overrides-later-due", plannedDate = "2027-01-01", dueDate = "2027-01-10"),
            task("today-due-fallback", dueDate = "2027-01-01"),
            task("tomorrow-plan", plannedDate = "2027-01-02"),
            task("later-plan", plannedDate = "2027-01-05"),
            task("later-due-fallback", dueDate = "2027-01-08"),
            task("no-date-task"),
        )

        val groups = groupTasksForTab(tasks, today, BangkokZone)
        assertEquals(
            listOf("Overdue", "Today", "Tomorrow", "Later", "No date"),
            groups.map { it.title },
        )
        assertTrue(groups[0].isOverdue)
        assertEquals(listOf("overdue-due-fallback", "overdue-plan"), groups[0].tasks.map { it.id })
        assertEquals(
            listOf("today-due-fallback", "today-plan-overrides-later-due"),
            groups[1].tasks.map { it.id },
        )
        assertEquals(listOf("tomorrow-plan"), groups[2].tasks.map { it.id })
        assertEquals(listOf("later-plan", "later-due-fallback"), groups[3].tasks.map { it.id })
        assertEquals(listOf("no-date-task"), groups[4].tasks.map { it.id })
    }

    @Test
    fun ordersOwnBeforeGithubAndByTimeThenPriority() {
        val tasks = listOf(
            task("gh-today", priority = 1, plannedDate = "2027-01-01", externalSource = "github"),
            task("own-late", priority = 1, plannedDate = "2027-01-01", plannedTime = "18:00"),
            task("own-early-p3", priority = 3, plannedDate = "2027-01-01", plannedTime = "09:00"),
            task("own-early-p1", priority = 1, plannedDate = "2027-01-01", plannedTime = "09:00"),
            task("own-no-time", priority = 1, plannedDate = "2027-01-01"),
        )

        val ordered = orderTasks(tasks, today, BangkokZone).map { it.id }
        assertEquals(
            listOf("own-early-p1", "own-early-p3", "own-late", "own-no-time", "gh-today"),
            ordered,
        )
    }

    @Test
    fun respectsBangkokDayEdgeForTimestampDates() {
        // 2026-12-31T16:59:00Z is 2026-12-31 23:59 +07:00 (overdue on 2027-01-01)
        // 2026-12-31T17:01:00Z is 2027-01-01 00:01 +07:00 (today on 2027-01-01)
        val overdueAtEdge = task("overdue-edge", dueDate = "2026-12-31T16:59:00Z")
        val todayAtEdge = task("today-edge", plannedDate = "2026-12-31T17:01:00Z")

        val groups = groupTasksForTab(listOf(todayAtEdge, overdueAtEdge), today, BangkokZone)
        assertEquals(listOf("Overdue", "Today"), groups.map { it.title })
        assertEquals(listOf("overdue-edge"), groups[0].tasks.map { it.id })
        assertEquals(listOf("today-edge"), groups[1].tasks.map { it.id })
    }

    @Test
    fun buildsSecondLineOnlyWhenSomethingToSay() {
        assertNull(buildTaskSecondLine(task("plain"), today, BangkokZone))

        val full = task(
            "full",
            plannedDate = "2027-01-01",
            dueDate = "2027-01-06", // Wed
            items = listOf(
                TaskItemDto("i1", "One", 0, done = true),
                TaskItemDto("i2", "Two", 1, done = false),
                TaskItemDto("i3", "Three", 2, done = true),
            ),
            repeat = "monthly",
        )
        val line = buildTaskSecondLine(full, today, BangkokZone)!!
        assertEquals("deadline Wed · 2 of 3 · repeats monthly", line.text)
        assertFalse(line.isWarn)

        val pastDeadline = task("past", dueDate = "2026-12-31")
        val warnLine = buildTaskSecondLine(pastDeadline, today, BangkokZone)!!
        assertEquals("deadline yesterday", warnLine.text)
        assertTrue(warnLine.isWarn)
    }

    @Test
    fun keepsGithubIssuesSeparatedBySpace() {
        val tasks = listOf(
            task("t-own", dueDate = "2026-12-30", paraItemId = "p-a"),
            task("t-gh", paraItemId = "p-a", externalSource = "github"),
            task("t-other", plannedDate = "2027-01-02", paraItemId = "p-b"),
        )
        val para = listOf(
            ParaItemDto(id = "p-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
            ParaItemDto(id = "p-b", title = "Project B", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        )
        val partA = partitionTasksForSpace(tasks, SpaceSelection.Project("p-a"), para)
        assertEquals(listOf("t-own"), partA.ownTasks.map { it.id })
        assertEquals(listOf("t-gh"), partA.githubIssues.map { it.id })

        val partAll = partitionTasksForSpace(tasks, SpaceSelection.All, para)
        assertEquals(listOf("t-own", "t-other"), partAll.ownTasks.map { it.id })
        assertTrue(partAll.githubIssues.isEmpty())
    }
}
