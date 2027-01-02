package com.fromsukong.everything.domain

data class ParsedChecklist(
    val title: String,
    val items: List<String>,
)

/**
 * Parses quick-capture checklist input such as `groceries: milk, eggs, bread`
 * or `groceries:` followed by newline-separated items.
 *
 * Matches a colon `:` that has:
 * - non-blank text before it,
 * - no digit immediately before it (so times like `10:00` or `10: 00` are untouched),
 * - whitespace immediately after it (so URLs like `https://example.com` are untouched),
 * - at least one comma or newline after it,
 * - at least one non-blank parsed item.
 */
fun parseChecklistDraft(rawInput: String): ParsedChecklist? {
    if (rawInput.isEmpty()) return null

    var index = 0
    while (index < rawInput.length) {
        if (rawInput[index] == ':' && isChecklistColon(rawInput, index)) {
            val title = rawInput.substring(0, index).trim()
            if (title.isEmpty()) return null
            val rest = rawInput.substring(index + 1)
            if (rest.none { it == ',' || it == '\n' || it == '\r' }) return null
            val items = splitChecklistItems(rest)
            if (items.isEmpty()) return null
            return ParsedChecklist(title = title, items = items)
        }
        index += 1
    }
    return null
}

/**
 * Splits pasted multi-line checklist text into individual trimmed non-blank item titles.
 */
fun splitPastedChecklistLines(rawInput: String): List<String> =
    rawInput
        .split('\r', '\n')
        .map(::cleanItemToken)
        .filter { it.isNotEmpty() }

private fun isChecklistColon(input: String, colonIndex: Int): Boolean {
    if (colonIndex <= 0 || colonIndex + 1 >= input.length) return false
    val prev = input[colonIndex - 1]
    val next = input[colonIndex + 1]
    return !prev.isDigit() && next.isWhitespace()
}

private fun splitChecklistItems(rawItems: String): List<String> =
    rawItems
        .split(',', '\r', '\n')
        .map(::cleanItemToken)
        .filter { it.isNotEmpty() }

private fun cleanItemToken(raw: String): String {
    var trimmed = raw.trim()
    when {
        trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
            trimmed = trimmed.substring(2).trim()
        }
    }
    return trimmed
}
