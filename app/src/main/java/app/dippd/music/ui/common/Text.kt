package app.dippd.music.ui.common

import app.dippd.rockbox.sdk.ui.friendlyMessage

fun plural(count: Int, one: String, many: String = one + "s"): String = if (count == 1) "1 $one" else "$count $many"

fun Throwable.shortMessage(fallback: String): String =
    friendlyMessage().takeUnless { it == GENERIC_MESSAGE } ?: fallback

fun withoutName(summary: String, name: String): String =
    summary.split(" · ").filter { it.isNotBlank() && !it.equals(name, ignoreCase = true) }.joinToString(" · ")

private const val GENERIC_MESSAGE = "Something went wrong"
