package app.dinle.ui.reader

/**
 * The reader's three ways of being with a book. LISTEN is the audiobook stage (cover, speaker, transport), SYNC the
 * text with the sentence heard highlighted and a docked player, READ the text alone with no audio controls.
 *
 * A mode is UI state only: it never reloads an engine, flushes the replay ring or moves a persisted position. The
 * only audio command a switch ever sends is the same `pause()` the dock's button sends, on the way into READ.
 */
enum class ReaderMode { LISTEN, SYNC, READ }

/**
 * The mode a reader visit opens in. While this book plays, the text follows the voice (SYNC), unless the visit
 * before was on the LISTEN stage. Paused, the mode last used for this book is kept. Silent, the reader opens calm,
 * in READ. [last] is null before any mode was chosen for this book in this process.
 */
fun entryMode(last: ReaderMode?, active: Boolean, paused: Boolean): ReaderMode = when {
    active -> if (last == ReaderMode.LISTEN) ReaderMode.LISTEN else ReaderMode.SYNC
    paused -> last ?: ReaderMode.READ
    else -> ReaderMode.READ
}

/** What a mode switch asks of the reader. [pause]: pause playback. [anchorOnHeard]: land the text on the sentence heard. */
data class ModeTransition(val pause: Boolean, val anchorOnHeard: Boolean) {
    companion object {
        val NONE: ModeTransition = ModeTransition(pause = false, anchorOnHeard = false)
    }
}

/**
 * The six switches. [active]: this book is playing. [heard]: a sentence of this book was heard (playing or paused).
 * [follow]: the text is following the voice (a drag or jump while listening turns it off).
 *
 * - Into READ: pause if playing. From LISTEN the text lands on the sentence heard (the stage hid the text, so there
 *   is no other place the user chose). From SYNC it lands there only while following; a reader who scrolled away
 *   keeps their place.
 * - LISTEN → SYNC: land on the sentence heard unless the text is already following a playing voice there.
 * - Into LISTEN, and READ → SYNC: nothing. A switch never starts audio; Play does.
 */
fun modeTransition(from: ReaderMode, to: ReaderMode, active: Boolean, heard: Boolean, follow: Boolean): ModeTransition = when {
    from == to -> ModeTransition.NONE
    to == ReaderMode.READ -> ModeTransition(
        pause = active,
        anchorOnHeard = heard && (from == ReaderMode.LISTEN || follow),
    )
    from == ReaderMode.LISTEN && to == ReaderMode.SYNC -> ModeTransition(pause = false, anchorOnHeard = heard && !(active && follow))
    else -> ModeTransition.NONE
}

/**
 * Audio started from outside the reader's own controls (notification, headset, "Listen from here") while in READ:
 * the reader moves to SYNC once, so audio never plays with nothing on screen to show it. Only a rising edge of
 * [isActive] counts, so switching back to READ (which pauses) can never loop.
 */
fun externalStartMode(mode: ReaderMode, wasActive: Boolean, isActive: Boolean): ReaderMode? =
    if (mode == ReaderMode.READ && !wasActive && isActive) ReaderMode.SYNC else null

/**
 * Whether the reader's chrome (top bar, bottom bar) shows. LISTEN always shows it. READ toggles it with a tap in both
 * page modes. SYNC keeps the v1.4 rule: the list always shows it, pages toggle it with the middle tap.
 */
fun readerChromeVisible(mode: ReaderMode, horizontal: Boolean, hidden: Boolean): Boolean = when (mode) {
    ReaderMode.LISTEN -> true
    ReaderMode.READ -> !hidden
    ReaderMode.SYNC -> !horizontal || !hidden
}
