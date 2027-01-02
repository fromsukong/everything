package com.fromsukong.everything.domain

import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto

sealed interface SpaceSelection {
    data object Personal : SpaceSelection
    data class Project(val projectId: String) : SpaceSelection
    data object All : SpaceSelection

    val storageKey: String
        get() = when (this) {
            Personal -> STORAGE_PERSONAL
            is Project -> projectId
            All -> STORAGE_ALL
        }

    val projectIdOrNull: String?
        get() = (this as? Project)?.projectId

    companion object {
        const val STORAGE_PERSONAL = "__personal__"
        const val STORAGE_ALL = "__all__"
    }
}

data class SpaceTaskLists(
    val ownTasks: List<TaskDto>,
    val githubIssues: List<TaskDto>,
)

fun isActiveProject(item: ParaItemDto): Boolean =
    item.type.equals("project", ignoreCase = true) &&
        item.status.equals("active", ignoreCase = true)

fun activeProjectsOf(paraItems: List<ParaItemDto>): List<ParaItemDto> =
    paraItems.filter(::isActiveProject)

fun activeProjectIdsOf(paraItems: List<ParaItemDto>): Set<String> =
    activeProjectsOf(paraItems).mapTo(LinkedHashSet()) { it.id }

/**
 * Decodes the raw preference string stored on the device.
 * Legacy missing/blank values ("no space", which previously meant All) upgrade to [SpaceSelection.Personal].
 */
fun decodeStoredSpace(rawId: String?): SpaceSelection {
    val trimmed = rawId?.trim()?.takeIf { it.isNotEmpty() } ?: return SpaceSelection.Personal
    return when (trimmed) {
        SpaceSelection.STORAGE_PERSONAL -> SpaceSelection.Personal
        SpaceSelection.STORAGE_ALL -> SpaceSelection.All
        else -> SpaceSelection.Project(trimmed)
    }
}

/**
 * Reconciles a stored [SpaceSelection] against loaded [paraItems]:
 * - [SpaceSelection.Personal] and [SpaceSelection.All] stay as-is.
 * - If [paraItems] has not loaded yet (empty), keep a stored [SpaceSelection.Project] so cold start
 *   does not clobber a valid project before the snapshot arrives.
 * - Once [paraItems] is loaded, an active project stays; an area id or missing/inactive project
 *   becomes [SpaceSelection.Personal].
 */
fun resolveStoredSpace(
    stored: SpaceSelection,
    paraItems: List<ParaItemDto>,
): SpaceSelection {
    if (stored !is SpaceSelection.Project) return stored
    if (paraItems.isEmpty()) return stored
    val item = paraItems.firstOrNull { it.id == stored.projectId } ?: return SpaceSelection.Personal
    return if (isActiveProject(item)) stored else SpaceSelection.Personal
}

/**
 * Partitions tasks for the current [space]:
 * - GitHub issues (`externalSource == "github"`) appear only in their own project space,
 *   never in Personal, never in All, and never in another project.
 * - Personal combines tasks with no `paraItemId`, or whose PARA item is an area, or unknown locally.
 * - A project space holds tasks of that project only.
 * - All holds every non-GitHub task.
 */
fun partitionTasksForSpace(
    tasks: List<TaskDto>,
    space: SpaceSelection,
    paraItems: List<ParaItemDto>,
): SpaceTaskLists {
    val paraById = paraItems.associateBy { it.id }
    val own = mutableListOf<TaskDto>()
    val github = mutableListOf<TaskDto>()

    tasks.forEach { task ->
        val paraId = task.paraItemId?.trim()?.takeIf { it.isNotEmpty() }
        val isGithub = isTaskGitHubSynced(task)
        when (space) {
            SpaceSelection.Personal -> {
                if (isGithub) return@forEach
                val belongsToPersonal = paraId == null ||
                    paraById[paraId]?.let { it.type.equals("area", ignoreCase = true) } != false
                if (belongsToPersonal) own.add(task)
            }
            is SpaceSelection.Project -> {
                if (paraId == space.projectId) {
                    if (isGithub) github.add(task) else own.add(task)
                }
            }
            SpaceSelection.All -> {
                if (!isGithub) own.add(task)
            }
        }
    }

    return SpaceTaskLists(ownTasks = own, githubIssues = github)
}

/**
 * Returns the display name of the task's area or project for the trailing row label.
 * Omitted when viewing that project's own space.
 */
fun taskSpaceLabel(
    task: TaskDto,
    paraItems: List<ParaItemDto>,
    currentSpace: SpaceSelection,
): String? {
    val paraId = task.paraItemId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (currentSpace is SpaceSelection.Project && currentSpace.projectId == paraId) return null
    return paraItems.firstOrNull { it.id == paraId }?.title?.takeIf { it.isNotBlank() }
}

fun spaceDisplayLabel(
    space: SpaceSelection,
    paraItems: List<ParaItemDto>,
): String = when (space) {
    SpaceSelection.Personal -> "Personal"
    SpaceSelection.All -> "All"
    is SpaceSelection.Project -> activeProjectsOf(paraItems)
        .firstOrNull { it.id == space.projectId }?.title ?: "Personal"
}
