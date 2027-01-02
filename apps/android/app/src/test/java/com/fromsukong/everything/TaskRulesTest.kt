package com.fromsukong.everything

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.groupTasksForTab
import com.fromsukong.everything.domain.orderTasks
import com.fromsukong.everything.domain.partitionTasksForSpace
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskRulesTest {
    private val today = LocalDate.of(2027, 1, 1)

    private fun task(
        id: String,
        status: String = "todo",
        priority: Int = 3,
        dueDate: String? = null,
        externalSource: String? = null,
        createdAt: String = "2027-01-01T01:00:00Z",
        paraItemId: String? = null,
    ): TaskDto = TaskDto(
        id = id,
        title = id,
        status = status,
        priority = priority,
        dueDate = dueDate,
        externalSource = externalSource,
        createdAt = createdAt,
        paraItemId = paraItemId,
        updatedAt = createdAt,
    )

    @Test
    fun ordersOverdueThenTodayThenDoingThenOwnBeforeGithubThenPriorityThenNewest() {
        val tasks = listOf(
            task("done-task", status = "done", dueDate = "2026-12-30"),
            task("archived-task", status = "archived", dueDate = "2026-12-30"),
            task("gh-p1-today", priority = 1, dueDate = "2027-01-01", externalSource = "github"),
            task("own-p3-today-old", priority = 3, dueDate = "2027-01-01", createdAt = "2026-12-31T01:00:00Z"),
            task("own-p3-today-new", priority = 3, dueDate = "2027-01-01", createdAt = "2027-01-01T01:00:00Z"),
            task("own-p1-today", priority = 1, dueDate = "2027-01-01"),
            task("overdue-gh", priority = 1, dueDate = "2026-12-31", externalSource = "github"),
            task("overdue-own", priority = 4, dueDate = "2026-12-31"),
            task("doing-task", status = "doing", priority = 3),
            task("next-own-p2", status = "todo", priority = 2),
            task("next-gh-p1", status = "todo", priority = 1, externalSource = "github"),
        )

        val ordered = orderTasks(tasks, today, BangkokZone).map { it.id }
        assertEquals(
            listOf(
                "overdue-own",
                "overdue-gh",
                "own-p1-today",
                "own-p3-today-new",
                "own-p3-today-old",
                "gh-p1-today",
                "doing-task",
                "next-own-p2",
                "next-gh-p1",
            ),
            ordered,
        )
    }

    @Test
    fun respectsBangkokDayEdgeForTimestampDueDates() {
        // 2026-12-31T16:59:00Z is 2026-12-31 23:59 +07:00 (overdue on 2027-01-01)
        // 2026-12-31T17:01:00Z is 2027-01-01 00:01 +07:00 (due today on 2027-01-01)
        val overdueAtEdge = task("overdue-edge", dueDate = "2026-12-31T16:59:00Z")
        val todayAtEdge = task("today-edge", dueDate = "2026-12-31T17:01:00Z")

        val groups = groupTasksForTab(listOf(todayAtEdge, overdueAtEdge), today, BangkokZone)
        assertEquals(listOf("Overdue", "Today"), groups.map { it.title })
        assertEquals(listOf("overdue-edge"), groups[0].tasks.map { it.id })
        assertEquals(listOf("today-edge"), groups[1].tasks.map { it.id })
    }

    @Test
    fun groupsTasksAndFiltersBySpace() {
        val tasks = listOf(
            task("t-overdue", dueDate = "2026-12-30", paraItemId = "p-a"),
            task("t-today", dueDate = "2027-01-01", paraItemId = "p-a"),
            task("t-doing", status = "doing", paraItemId = "p-b"),
            task("t-next", status = "todo", dueDate = "2027-01-05", paraItemId = "p-a"),
            task("t-inbox", status = "inbox", paraItemId = "p-a"),
        )
        val para = listOf(
            ParaItemDto(id = "p-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
            ParaItemDto(id = "p-b", title = "Project B", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        )
        val filtered = partitionTasksForSpace(tasks, SpaceSelection.Project("p-a"), para).ownTasks
        val groups = groupTasksForTab(filtered, today, BangkokZone)
        assertEquals(listOf("Overdue", "Today", "Next", "Inbox"), groups.map { it.title })
        assertEquals(listOf("t-inbox"), groups.last().tasks.map { it.id })
    }
}
