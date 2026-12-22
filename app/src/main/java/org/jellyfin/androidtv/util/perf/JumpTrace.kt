package org.jellyfin.androidtv.util.perf

import java.io.PrintWriter
import java.util.Locale

/**
 * The times of the latest jump of the letter bar, to measure it on a real TV in the release build:
 *
 *   adb shell dumpsys activity dev.hiarni.ephyro/org.jellyfin.androidtv.ui.browsing.MainActivity ephyro-dev jumptrace
 *
 * Only a small ring buffer in memory, nothing is logged. Without a jump nothing is written but the time of the last OK
 * on the letter bar ([keyDown]) and the state of the letter index ([index]). All times use System.nanoTime, the same
 * monotonic clock as the uptime of key events.
 */
object JumpTrace {
	/** What happened during a jump; [a] and [b] say more, by kind. */
	enum class Event {
		/** OK pressed on the letter bar (the key event's own time). */
		KEY,

		/** The letter bar called the jump; a = jump id. */
		PICK,

		/** Waiting for the letter index that is still loading, raced against a count; a = jump id. */
		INDEX_WAIT,

		/** The count on the server starts. */
		COUNT_START,

		/** The count on the server answered; a = count, -1 when it failed. */
		COUNT_END,

		/** The place of the letter is known; a = index, b = [Source]. */
		TARGET,

		/** A request of the jump starts; a = start, b = limit. */
		REQUEST_START,

		/** A request of the jump answered; a = start, b = items, -1 when it failed. */
		REQUEST_END,

		/** The place in the loaded pages differed from the letter index; a = index before, b = index after. */
		CORRECTED,

		/** The pages are in the grid and the jump is handed to the screen; a = index. */
		TARGET_SET,

		/** The screen focused the target card; a = index, b = 1 when the grid had the card, 0 when it gave up. */
		FOCUS_SET,

		/** The jump ended without going there (failed, dropped or another query); a = jump id. */
		DROPPED,
	}

	/** Where the place of a letter came from (b of [Event.TARGET]). */
	enum class Source { START, LETTER_INDEX, COUNT }

	private const val SIZE = 64
	private const val KEY_WINDOW_NS = 3_000_000_000L
	private const val NS_PER_MS = 1_000_000L

	private val times = LongArray(SIZE)
	private val kinds = IntArray(SIZE)
	private val firsts = IntArray(SIZE)
	private val seconds = IntArray(SIZE)
	private var written = 0
	private var letter: String? = null
	private var keyDownAt = 0L

	private var indexSize = -1
	private var indexLoadedAt = 0L
	private var indexDuration = 0L

	/** OK went down on the letter bar at [uptimeMillis] (KeyEvent.eventTime): only the time is kept. */
	@Synchronized
	fun keyDown(uptimeMillis: Long) {
		keyDownAt = uptimeMillis * NS_PER_MS
	}

	/** A new jump to [letter] starts: the buffer starts anew, with the key press when it came just before. */
	@Synchronized
	fun begin(letter: String, id: Int) {
		written = 0
		this.letter = letter
		val now = System.nanoTime()
		if (keyDownAt != 0L && now - keyDownAt in 0..KEY_WINDOW_NS) put(keyDownAt, Event.KEY, 0, 0)
		put(now, Event.PICK, id, 0)
	}

	/** Something happened in the running jump. */
	@Synchronized
	fun mark(event: Event, a: Int = 0, b: Int = 0) {
		if (letter == null) return
		put(System.nanoTime(), event, a, b)
	}

	/** The letter index of the open library: [size] titles, loaded from [startedAt] (System.nanoTime) until now. */
	@Synchronized
	fun index(size: Int, startedAt: Long) {
		val now = System.nanoTime()
		indexSize = size
		indexLoadedAt = now
		indexDuration = now - startedAt
	}

	/** The open library has no letter index (yet): a new query, or it could not be loaded. */
	@Synchronized
	fun noIndex() {
		indexSize = -1
	}

	// The ring keeps the latest SIZE events of a jump; a jump has far fewer
	private fun put(time: Long, event: Event, a: Int, b: Int) {
		val slot = written % SIZE
		times[slot] = time
		kinds[slot] = event.ordinal
		firsts[slot] = a
		seconds[slot] = b
		written++
	}

	/** Prints the latest jump, milliseconds from its first event. */
	@Synchronized
	fun print(writer: PrintWriter) {
		val now = System.nanoTime()
		if (indexSize >= 0) {
			writer.println(
				"letter index: $indexSize titles, loaded in ${indexDuration / NS_PER_MS} ms, " +
					"${(now - indexLoadedAt) / NS_PER_MS} ms ago"
			)
		} else {
			writer.println("letter index: none")
		}
		val letter = letter
		if (letter == null || written == 0) {
			writer.println("no jump yet")
			return
		}
		val first = (written - SIZE).coerceAtLeast(0)
		val origin = times[first % SIZE]
		writer.println("jump to \"$letter\" (${written - first} events, ms from the first)")
		for (index in first until written) {
			val slot = index % SIZE
			val millis = (times[slot] - origin) / NS_PER_MS.toDouble()
			writer.println(String.format(Locale.ROOT, "%9.1f  %s", millis, describe(slot)))
		}
	}

	private fun describe(slot: Int): String {
		val a = firsts[slot]
		val b = seconds[slot]
		return when (Event.entries[kinds[slot]]) {
			Event.KEY -> "key down"
			Event.PICK -> "letter picked (jump $a)"
			Event.INDEX_WAIT -> "letter index still loading, count races it"
			Event.COUNT_START -> "count started"
			Event.COUNT_END -> if (a < 0) "count failed" else "count answered: $a"
			Event.TARGET -> "target $a (${Source.entries.getOrNull(b)?.name?.lowercase() ?: "?"})"
			Event.REQUEST_START -> "request $a+$b started"
			Event.REQUEST_END -> if (b < 0) "request $a failed" else "request $a answered: $b items"
			Event.CORRECTED -> "target corrected from $a to $b"
			Event.TARGET_SET -> "target $a set, pages in the grid"
			Event.FOCUS_SET -> if (b == 1) "focus set on $a" else "grid gave up on $a"
			Event.DROPPED -> "jump $a dropped"
		}
	}
}
