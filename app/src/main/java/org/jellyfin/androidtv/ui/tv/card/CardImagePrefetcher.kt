package org.jellyfin.androidtv.ui.tv.card

import android.content.Context
import coil3.ImageLoader
import coil3.decode.BlackholeDecoder
import coil3.request.CachePolicy
import coil3.request.Disposable
import coil3.request.ImageRequest

/**
 * Loads the covers of cards that are not built yet into Coil's disk cache only, like the leanback grid did for its
 * lines ahead (CardPresenter.prefetchImages): nothing is decoded and nothing takes memory, but once the card is built
 * its cover comes from the disk instead of the network.
 *
 * The request uses exactly the card's [CardModel.imageUrl]: the disk cache is keyed by the URL alone, and the URL
 * carries the size the card asks the server for, so the card finds the file. Requests still loading are cancelled
 * when the grid shows other entries (a new [generation]) or the selection turns round.
 *
 * Main thread only.
 */
class CardImagePrefetcher(
	private val context: Context,
	private val imageLoader: ImageLoader,
) {
	private val plan = CardImagePrefetchPlan()
	private val running = ArrayList<Disposable>()

	/** Loads the covers of [models] ahead; models without an image are skipped, covers already asked for too. */
	fun prefetch(models: List<CardModel>, generation: Int, forward: Boolean) {
		val step = plan.next(models.mapNotNull { it.imageUrl }, generation, forward)
		if (step.cancel) disposeRunning() else running.removeAll { it.isDisposed }
		for (url in step.load) running += imageLoader.enqueue(request(url))
	}

	/**
	 * Cancels everything still loading and forgets what was asked for. Call it whenever the grid shows other entries
	 * or the screen is left (LinePrefetch's onImageLineReset): a new [generation] alone only cancels once the next
	 * line is reported, and a grid that fits on the screen reports none.
	 */
	fun cancel() {
		disposeRunning()
		plan.clear()
	}

	private fun disposeRunning() {
		running.forEach { it.dispose() }
		running.clear()
	}

	private fun request(url: String) = ImageRequest.Builder(context)
		.data(url)
		.memoryCachePolicy(CachePolicy.DISABLED)
		.decoderFactory(BlackholeDecoder.Factory())
		.build()
}

/**
 * Which covers to request: each URL once per [generation] and direction, at most [remember] remembered. A new
 * generation or direction cancels what is still loading and starts afresh.
 */
internal class CardImagePrefetchPlan(private val remember: Int = MAX_REMEMBERED) {
	class Step(val cancel: Boolean, val load: List<String>)

	private var generation: Int? = null
	private var forward = true
	private val requested = LinkedHashSet<String>()

	fun next(urls: List<String>, generation: Int, forward: Boolean): Step {
		val started = this.generation != null
		val cancel = started && (generation != this.generation || forward != this.forward)
		if (!started || cancel) {
			requested.clear()
			this.generation = generation
			this.forward = forward
		}
		val load = urls.filter { requested.add(it) }
		while (requested.size > remember) requested.remove(requested.first())
		return Step(cancel, load)
	}

	fun clear() {
		generation = null
		forward = true
		requested.clear()
	}

	companion object {
		/** A few lines of the largest grids (smallest covers): enough to not ask twice while moving on. */
		const val MAX_REMEMBERED = 256
	}
}
