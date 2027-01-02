package com.fromsukong.everything.data

/**
 * Tri-state patch field matching server PUT semantics:
 * - [Absent]: omit the JSON key so the server keeps the stored value.
 * - [Clear]: send an explicit clear value (`""` for text, `null` for numbers/lists).
 * - [Value]: send the replacement value.
 */
sealed interface TriState<out T> {
    data object Absent : TriState<Nothing>
    data object Clear : TriState<Nothing>
    data class Value<out T>(val value: T) : TriState<T>
}
