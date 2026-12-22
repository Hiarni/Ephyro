package org.jellyfin.androidtv.util.perf

import java.io.PrintWriter
import java.util.Locale

/**
 * The times of the latest jump of the letter bar, to measure it on a real TV in the release build:
 *
 *   adb shell dumpsys activity dev.hiarni.ephyro/org.jellyfin.androidtv.ui.browsing.MainActivity ephyro-dev jumptrace
 *
 * Only small ring buffers in memory, nothing is logged. Without a jump nothing is written to its buffer but the time of
 * the last OK on the letter bar ([keyDown]) and the state of the letter index ([index]). Besides the jump it keeps how
 * the open library loads ([load]: the first page, the background loading of the whole library) and the requests for
 * the media details of the header ([details]), in milliseconds from the start of the query ([query]). All times use
 * System.nanoTime, the same monotonic clock as the uptime of key events.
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

		/** The jump waits for a load that runs already (the next page, or an earlier jump); a = items loaded. */
		WAIT_RUNNING,

		/** That load is over; a = items loaded now. */
		WAIT_DONE,

		/** The next page on its way ends before the target: dropped, the jump asks for its items; a = items loaded. */
		DROP_RUNNING,

		/**
		 * The place in the loaded pages differed from the letter index; a = index before, b = index after, -1 when it lies
		 * beyond them and the server counts it.
		 */
		CORRECTED,

		/** The pages are in the grid and the jump is handed to the screen; a = index. */
		TARGET_SET,

		/** The screen focused the target card; a = index, b = 1 when the grid had the card, 0 when it gave up. */
		FOCUS_SET,

		/** The jump ended without going there (failed, dropped or another query); a = jump id. */
		DROPPED,

		/** The jump uses a request of the background loading instead of asking itself; a = start, b = limit. */
		BORROW,

		/** That request answered; a = start, b = items, -1 when it failed and the jump asks itself. */
		BORROW_DONE,
	}

	/** What happened while the open library loads, apart from a jump; [a] and [b] say more, by kind. */
	enum class LoadEvent {
		/** The first page of the query starts; a = limit. */
		FIRST_PAGE_START,

		/** It answered; a = items, -1 when it failed. */
		FIRST_PAGE_END,

		/** A request of the background loading starts; a = start, b = limit. */
		BACKGROUND_START,

		/** It answered; a = start, b = items, -1 when it failed. */
		BACKGROUND_END,

		/** Every title is there; a = titles. */
		BACKGROUND_DONE,

		/** The background loading stops at its limit; a = titles loaded, b = titles of the query. */
		BACKGROUND_LIMIT,

		/** The background loading gave up after a failed request (silently, the grid loads as before); a = titles loaded. */
		BACKGROUND_FAILED,

		/** The header asks for the media details of the selected title; a = its index in the grid. */
		DETAILS_START,

		/** That request ended; a = index, b = [DetailsResult]. */
		DETAILS_END,
	}

	/** How a request for media details ended (b of [LoadEvent.DETAILS_END]). */
	enum class DetailsResult { FOUND, NONE, FAILED, CANCELLED }

	/** Where the place of a letter came from (b of [Event.TARGET]). */
	enum class Source { START, LETTER_INDEX, COUNT }

	private const val SIZE = 64
	private const val LOAD_SIZE = 48
	private const val DETAILS_SIZE = 24
	private const val KEY_WINDOW_NS = 3_000_000_000L
	private const val NS_PER_MS = 1_000_000L

	private val times = LongArray(SIZE)
	private val kinds = IntArray(SIZE)
	private val firsts = IntArray(SIZE)
	private val seconds = IntArray(SIZE)
	private var written = 0
	private var letter: String? = null
	private var jump = 0
	private var keyDownAt = 0L

	private var indexSize = -1
	private var indexLoadedAt = 0L
	private var indexDuration = 0L

	private val loads = Ring(LOAD_SIZE)
	private val details = Ring(DETAILS_SIZE)
	private var queryId = 0
	private var queryAt = 0L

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
		jump = id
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

	/** The id of the latest jump ([begin]), 0 before the first: what belongs to it marks with [markFor]. */
	@Synchronized
	fun current(): Int = jump

	/**
	 * Something happened in jump [id]: only kept while it is the latest, so the late end of a jump that a newer one
	 * replaced (its requests, its drop) does not show among the steps of the newer one.
	 */
	@Synchronized
	fun markFor(id: Int, event: Event, a: Int = 0, b: Int = 0) {
		if (id == jump) mark(event, a, b)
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

	/**
	 * A new query of a library grid starts loading: its load and details buffers start anew. Returns its id, which what
	 * belongs to it marks with ([load], [details]), so the late end of an older query stays out.
	 */
	@Synchronized
	fun query(): Int {
		loads.clear()
		details.clear()
		queryAt = System.nanoTime()
		return ++queryId
	}

	/** Something happened while query [id] loads (the first page, the background loading), kept while it is the latest. */
	@Synchronized
	fun load(id: Int, event: LoadEvent, a: Int = 0, b: Int = 0) {
		if (id == queryId && id != 0) loads.put(System.nanoTime(), event.ordinal, a, b)
	}

	/** A request for the media details of the header of query [id] started or ended ([LoadEvent.DETAILS_START], _END). */
	@Synchronized
	fun details(id: Int, event: LoadEvent, a: Int = 0, b: Int = 0) {
		if (id == queryId && id != 0) details.put(System.nanoTime(), event.ordinal, a, b)
	}

	/** The id of the latest query ([query]), 0 before the first. */
	@Synchronized
	fun currentQuery(): Int = queryId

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
		} else {
			val first = (written - SIZE).coerceAtLeast(0)
			val origin = times[first % SIZE]
			writer.println("jump to \"$letter\" (${written - first} events, ms from the first)")
			for (index in first until written) {
				val slot = index % SIZE
				val millis = (times[slot] - origin) / NS_PER_MS.toDouble()
				writer.println(String.format(Locale.ROOT, "%9.1f  %s", millis, describe(slot)))
			}
		}
		if (queryId == 0) return
		writer.println()
		writer.println("$LOAD_TITLE (ms from the start of the query)")
		printRing(writer, loads)
		writer.println()
		writer.println("$DETAILS_TITLE (ms from the start of the query)")
		printRing(writer, details)
	}

	/** First line of the load section in [print], after the jump. */
	const val LOAD_TITLE = "library loading"

	/** First line of the details section in [print]. */
	const val DETAILS_TITLE = "header details"

	private fun printRing(writer: PrintWriter, ring: Ring) {
		if (ring.size == 0) {
			writer.println("     none")
			return
		}
		for (index in ring.indices) {
			val millis = (ring.time(index) - queryAt) / NS_PER_MS.toDouble()
			writer.println(String.format(Locale.ROOT, "%9.1f  %s", millis, describeLoad(ring, index)))
		}
	}

	private fun describeLoad(ring: Ring, index: Int): String {
		val a = ring.a(index)
		val b = ring.b(index)
		return when (LoadEvent.entries[ring.kind(index)]) {
			LoadEvent.FIRST_PAGE_START -> "first page 0+$a started"
			LoadEvent.FIRST_PAGE_END ->
				(if (a < 0) "first page failed" else "first page answered: $a items") +
					took(ring, index, LoadEvent.FIRST_PAGE_START) { true }
			LoadEvent.BACKGROUND_START -> "background request $a+$b started"
			LoadEvent.BACKGROUND_END ->
				(if (b < 0) "background request $a failed" else "background request $a answered: $b items") +
					took(ring, index, LoadEvent.BACKGROUND_START) { it == a }
			LoadEvent.BACKGROUND_DONE -> "background loading done, all $a titles there"
			LoadEvent.BACKGROUND_LIMIT -> "background loading stops at its limit: $a of $b titles"
			LoadEvent.BACKGROUND_FAILED -> "background loading gave up after a failed request ($a titles there)"
			LoadEvent.DETAILS_START -> "details of card $a started"
			LoadEvent.DETAILS_END -> {
				val result = when (DetailsResult.entries.getOrNull(b)) {
					DetailsResult.FOUND -> "answered with media details"
					DetailsResult.NONE -> "answered without media details"
					DetailsResult.FAILED -> "failed"
					DetailsResult.CANCELLED -> "cancelled (focus moved on)"
					null -> "?"
				}
				"details of card $a $result" + took(ring, index, LoadEvent.DETAILS_START) { it == a }
			}
		}
	}

	// " (N ms)": the time since the latest [start] event before [index] whose a fits
	private fun took(ring: Ring, index: Int, start: LoadEvent, fits: (Int) -> Boolean): String {
		for (before in index - 1 downTo ring.indices.first) {
			if (ring.kind(before) == start.ordinal && fits(ring.a(before))) {
				return " (${(ring.time(index) - ring.time(before)) / NS_PER_MS} ms)"
			}
		}
		return ""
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
			Event.WAIT_RUNNING -> "waiting for a load that runs already ($a items loaded)"
			Event.WAIT_DONE -> "that load is over ($a items loaded)"
			Event.DROP_RUNNING -> "next page on its way dropped, the jump asks for its items ($a items loaded)"
			Event.CORRECTED -> if (b < 0) "target $a lies before the letter, counting" else "target corrected from $a to $b"
			Event.TARGET_SET -> "target $a set, pages in the grid"
			Event.FOCUS_SET -> if (b == 1) "focus set on $a" else "grid gave up on $a"
			Event.DROPPED -> "jump $a dropped"
			Event.BORROW -> "uses background request $a+$b"
			Event.BORROW_DONE ->
				if (b < 0) "background request $a failed, the jump asks itself" else "background request $a answered: $b items"
		}
	}

	/** The latest events of one kind of log, oldest first. */
	private class Ring(private val capacity: Int) {
		private val times = LongArray(capacity)
		private val kinds = IntArray(capacity)
		private val firsts = IntArray(capacity)
		private val seconds = IntArray(capacity)
		private var written = 0

		val size: Int get() = minOf(written, capacity)

		/** Positions of the kept events, oldest first, for [time], [kind], [a] and [b]. */
		val indices: IntRange get() = (written - size) until written

		fun put(time: Long, kind: Int, a: Int, b: Int) {
			val slot = written % capacity
			times[slot] = time
			kinds[slot] = kind
			firsts[slot] = a
			seconds[slot] = b
			written++
		}

		fun clear() {
			written = 0
		}

		fun time(index: Int) = times[index % capacity]
		fun kind(index: Int) = kinds[index % capacity]
		fun a(index: Int) = firsts[index % capacity]
		fun b(index: Int) = seconds[index % capacity]
	}
}
