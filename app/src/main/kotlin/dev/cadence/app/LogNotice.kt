package dev.cadence.app

/**
 * What the app says when the log on the device cannot be read.
 *
 * One copy, because two screens carry it: Today, which is where a person finds out their history is
 * empty, and the fallback Today that a missing protocol falls back to. The condition is the store's,
 * not a moment that has passed (#236): the log is still unreadable on the next launch, so the words
 * are the same words then.
 */
internal const val LOG_UNREADABLE_TITLE = "Your history cannot be read"

internal const val LOG_UNREADABLE_TEXT =
    "The log on this device could not be read, so no past session can be shown, and a session you " +
        "finish now cannot be saved over it: writing over it would keep only the records that read " +
        "and lose the rest. Nothing has been deleted - the log is still there, unchanged."
