package com.fromsukong.everything.domain

import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto

fun isActiveProject(item: ParaItemDto): Boolean =
    item.type.equals("project", ignoreCase = true) &&
        item.status.equals("active", ignoreCase = true)

fun isActiveProjectOrArea(item: ParaItemDto): Boolean =
    item.status.equals("active", ignoreCase = true) &&
        (item.type.equals("project", ignoreCase = true) || item.type.equals("area", ignoreCase = true))

fun activeProjectsOf(paraItems: List<ParaItemDto>): List<ParaItemDto> =
    paraItems.filter(::isActiveProject)

fun activeProjectIdsOf(paraItems: List<ParaItemDto>): Set<String> =
    activeProjectsOf(paraItems).mapTo(LinkedHashSet()) { it.id }

fun activeProjectsAndAreasOf(paraItems: List<ParaItemDto>): List<ParaItemDto> =
    paraItems.filter(::isActiveProjectOrArea)

/** Returns the display name of the task's area or project for trailing row labels. */
fun taskParaLabel(
    task: TaskDto,
    paraItems: List<ParaItemDto>,
    hideParaId: String? = null,
): String? {
    val paraId = task.paraItemId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (hideParaId != null && hideParaId == paraId) return null
    return paraItems.firstOrNull { it.id == paraId }?.title?.takeIf { it.isNotBlank() }
}
