package com.fromsukong.everything.money

private val GENERIC_PAYEES = setOf("deposit", "withdrawal", "card")

/** Mirrors the server: names shared by rows with no payee of their own, which take no payee rule. */
fun isGenericPayee(name: String): Boolean = name.trim().lowercase() in GENERIC_PAYEES
