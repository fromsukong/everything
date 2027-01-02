package com.fromsukong.everything.domain

import com.fromsukong.everything.data.TaskDto
import java.util.Locale

/** Title of the grocery task the app creates when there is none. */
const val GROCERY_TASK_TITLE = "Groceries"

/** Most live items the server keeps on one task. */
const val MAX_TASK_ITEMS = 200

/** Longest item title the server accepts. */
private const val MAX_ITEM_LENGTH = 200

/** An open task with one of these titles is the grocery list. */
private val GroceryTaskTitles = setOf(
    "groceries",
    "grocery",
    "grocery list",
    "ของชำ",
    "รายการของชำ",
    "ซื้อของ",
    "รายการซื้อของ",
)

/** Words that mark a checklist such as "Weekly groceries" as the grocery list. */
private val GroceryWords = listOf("grocer", "ของชำ", "ซื้อของ")

// Android compiles these with ICU, so every literal bracket stays escaped.
private val InvisibleMarks = Regex("[\u200B\u200E\u200F\u2060\u2066\u2067\u2068\u2069\uFEFF]")
private val WideSpaces = Regex("[\u00A0\u2007\u202F\u3000]")
private val Whitespace = Regex("\\s+")

private const val WEEKDAY = """(?:(?:mon|tue|wed|thu|fri|sat|sun)[a-z]*\.?|(?:จ|อ|พ|พฤ|ศ|ส|อา)\.?)"""
private val DateHeader = Regex(
    """^(?:$WEEKDAY,?\s*)?(?:\d{4}[./\-]\d{1,2}[./\-]\d{1,2}|\d{1,2}[./\-]\d{1,2}[./\-]\d{2,4}),?\s*(?:\(?$WEEKDAY\)?)?$""",
    RegexOption.IGNORE_CASE,
)
private val ChatExportHeader = Regex("""^(?:\[LINE\]|(?:saved on|บันทึกเมื่อ|บันทึกวันที่)\s*:).*""", RegexOption.IGNORE_CASE)
private val MediaPlaceholder = Regex(
    """^\[(?:sticker|photo|video|file|voice message|สติกเกอร์|รูป|รูปภาพ|วิดีโอ|ไฟล์)\]$""",
    RegexOption.IGNORE_CASE,
)

/** `10:01`, `10:01 AM`, `10:01 น.`, `[10:01]` or `[1/2, 10:01]` at the start of a copied chat line. */
private val ChatTime = Regex(
    """^(?:\[[^\]]*\d{1,2}:\d{2}[^\]]*\]|\d{1,2}:\d{2}(?::\d{2})?(?:\s*(?:[ap]\.?m\.?|น\.))?(?=\s|$))\s*""",
    RegexOption.IGNORE_CASE,
)
private val NameColon = Regex("""^[^:：]{1,40}[:：]\s+""")

/** A label in front of a comma list, such as `Mom: milk, eggs` or `ของที่ต้องซื้อ: นม, ไข่`. */
private val InlineLabel = Regex("""^[^:：,，、]{0,39}[^:：,，、\d][:：]\s+(?=.*[,，、])""")

/** Bullets, numbering and checkboxes. A number needs `.` or `)` and no digit after, so `1.5 L` stays. */
private val ListMarker = Regex(
    """^(?:[\-*•·‣◦▪●○–—]+|\(?\p{Nd}{1,3}[.)](?!\p{Nd})|\p{Nd}\uFE0F?\u20E3|\[[ xX✓✔]?\]|[☐☑☒□■▢⬜✅✔✓]\uFE0F?)\s*""",
)

/** A comma, except the one inside a number such as `1,000`. */
private val ItemSeparator = Regex("""[,，、](?!\p{Nd})|(?<!\p{Nd})[,，、]""")

/**
 * Turns a shared message into grocery items, one per entry. Removes what a chat copy adds (dates,
 * times, sender names) and list markers. Commas split items only when the message is one line.
 */
fun parseSharedGroceryText(raw: String): List<String> {
    val lines = raw.lines()
        .map { it.replace(InvisibleMarks, "").replace(WideSpaces, " ").trim() }
        .filterNot(::isChatNoise)
    val cleaned = stripChatPrefixes(lines)
        .filterNot(::isChatNoise)
        .map(::stripListMarkers)
        .filterNot { it.isEmpty() || it.endsWith(':') || it.endsWith('：') }
    val items = cleaned.singleOrNull()
        ?.let { line -> line.replaceFirst(InlineLabel, "").split(ItemSeparator) }
        ?: cleaned
    return items
        .map { stripListMarkers(it).trimEnd(',', '，', '、', ' ') }
        .filter { it.isNotEmpty() }
        .map { it.take(MAX_ITEM_LENGTH) }
}

private fun isChatNoise(line: String): Boolean =
    line.isEmpty() ||
        DateHeader.matches(line) ||
        ChatExportHeader.matches(line) ||
        MediaPlaceholder.matches(line)

/**
 * Drops the time and sender in front of copied chat lines. A sender written as `Name:` or as a
 * first word is only recognised next to a time or when it repeats, so plain items are left alone.
 */
private fun stripChatPrefixes(lines: List<String>): List<String> {
    val split = lines.map { line ->
        val time = ChatTime.find(line)
        if (time == null) false to line else true to line.substring(time.range.last + 1)
    }
    val colonNames = split.mapNotNull { (_, text) -> NameColon.find(text)?.value?.trim() }
        .groupingBy { it }
        .eachCount()
    val firstWords = split.filter { (timed, _) -> timed }
        .groupingBy { (_, text) -> text.substringBefore(' ') }
        .eachCount()
    return split.map { (timed, text) ->
        val colon = NameColon.find(text)
        when {
            // A LINE chat export separates time, sender and message with tabs.
            timed && '\t' in text -> text.substringAfter('\t')
            colon != null && (timed || (colonNames[colon.value.trim()] ?: 0) > 1) ->
                text.substring(colon.range.last + 1)
            timed && ' ' in text && (firstWords[text.substringBefore(' ')] ?: 0) > 1 -> text.substringAfter(' ')
            else -> text
        }.trim()
    }
}

private fun stripListMarkers(line: String): String {
    var rest = line.trim()
    while (true) {
        val marker = ListMarker.find(rest) ?: return rest
        rest = rest.substring(marker.range.last + 1).trim()
    }
}

private fun matchKey(text: String): String =
    text.replace(InvisibleMarks, "").trim().replace(Whitespace, " ").lowercase(Locale.ROOT)

/**
 * The open task that holds the grocery list: one with a grocery title first, otherwise a checklist
 * whose title mentions groceries. Among equals a Personal one wins, then the newest.
 */
fun findGroceryTask(tasks: List<TaskDto>): TaskDto? {
    val open = tasks
        .filter { !isTaskClosed(it) && !isTaskGitHubSynced(it) }
        .sortedWith(compareBy<TaskDto> { it.paraItemId != null }.thenByDescending { it.createdAt.orEmpty() })
    return open.firstOrNull { matchKey(it.title) in GroceryTaskTitles }
        ?: open.firstOrNull { task ->
            !task.items.isNullOrEmpty() && GroceryWords.any { it in matchKey(task.title) }
        }
}

data class GroceryPlan(
    /** Null when the grocery task has to be created. */
    val target: TaskDto?,
    val newItems: List<String>,
    /** Entries left out because they are already waiting to be bought. */
    val skipped: Int,
) {
    val listTitle: String get() = target?.title ?: GROCERY_TASK_TITLE
    val overflows: Boolean get() = (target?.items?.size ?: 0) + newItems.size > MAX_TASK_ITEMS
}

/** Decides what saving [lines] writes. A ticked item on the list is bought again, so it is re-added. */
fun planGroceryAdd(tasks: List<TaskDto>, lines: List<String>): GroceryPlan {
    val target = findGroceryTask(tasks)
    val seen = target?.items.orEmpty().filterNot { it.done }.mapTo(HashSet()) { matchKey(it.title) }
    val entries = lines.map { it.trim().take(MAX_ITEM_LENGTH) }.filter { matchKey(it).isNotEmpty() }
    val newItems = entries.filter { seen.add(matchKey(it)) }
    return GroceryPlan(target = target, newItems = newItems, skipped = entries.size - newItems.size)
}
