package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.Pantograph;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.renderer.texture.DynamicTexture;

/**
 * Tile textures on the GPU, render thread only. Missing tiles are requested from the
 * {@link TileDownloader}; decoded images arrive through a queue and are uploaded a few per frame.
 * The least recently drawn tiles are freed once more than {@code maxLoaded} are loaded.
 */
public final class TileTextures implements AutoCloseable {

	/** Uploads per frame, so a burst of cached tiles doesn't stall a frame. */
	private static final int UPLOADS_PER_FRAME = 12;
	/** Wait before asking again for a tile that failed with a retryable error. */
	private static final long RETRY_NANOS = 15_000_000_000L;
	private static final long IDLE_NANOS = 60_000_000_000L;

	private enum State {
		LOADING,
		LOADED,
		/** The server has no such tile, or it failed to load. */
		MISSING
	}

	private static final class Slot {
		State state = State.LOADING;
		DynamicTexture texture;
		boolean transparent;
		/** Why it is missing, if it is. */
		TileDownloader.Failure failure;
		long lastFrame;
		long retryAt;
	}

	private final TileDownloader downloader;
	private final int maxLoaded;
	private final Map<TileKey, Slot> slots = new LinkedHashMap<>(256, 0.75f, true);
	private final ConcurrentLinkedQueue<TileDownloader.Delivery> inbox = new ConcurrentLinkedQueue<>();
	private long frame = 0;
	private long frameAt = System.nanoTime();
	private int loaded = 0;

	public TileTextures(TileSource source, TileDiskCache cache, int connections, String userAgent, int maxLoaded) {
		this.maxLoaded = maxLoaded;
		this.downloader = new TileDownloader(source, cache, connections, userAgent, this.inbox::add);
	}

	public TileSource source() {
		return this.downloader.source();
	}

	/** Call once per frame before drawing: uploads arrived tiles and frees old ones. */
	public void beginFrame() {
		this.frame++;
		this.frameAt = System.nanoTime();
		int uploads = 0;
		TileDownloader.Delivery delivery;
		while (uploads < UPLOADS_PER_FRAME && (delivery = this.inbox.poll()) != null) {
			if (this.accept(delivery)) {
				uploads++;
			}
		}
		this.evict();
	}

	public boolean isIdle() {
		return System.nanoTime() - this.frameAt > IDLE_NANOS;
	}

	/**
	 * The texture of a tile, or null while it isn't loaded. Requests the tile if needed, so call it
	 * only for tiles that are on screen.
	 */
	public GpuTextureView get(TileKey key) {
		Slot slot = this.slots.get(key);
		long now = System.nanoTime();
		if (slot == null) {
			slot = new Slot();
			this.slots.put(key, slot);
			this.downloader.load(key);
		} else if (slot.state == State.LOADING) {
			this.downloader.touch(key);
		} else if (slot.state == State.MISSING && slot.retryAt != 0 && now - slot.retryAt > 0) {
			slot.state = State.LOADING;
			slot.retryAt = 0;
			this.downloader.load(key);
		}
		slot.lastFrame = this.frame;
		return slot.state == State.LOADED ? slot.texture.getTextureView() : null;
	}

	/** The texture of a tile if it is already loaded, without requesting it. */
	public GpuTextureView peek(TileKey key) {
		Slot slot = this.slots.get(key);
		if (slot == null || slot.state != State.LOADED) {
			return null;
		}
		slot.lastFrame = this.frame;
		return slot.texture.getTextureView();
	}

	/** Whether a requested tile is still to come. */
	public boolean isLoading(TileKey key) {
		Slot slot = this.slots.get(key);
		return slot != null && slot.state == State.LOADING;
	}

	/** Whether a loaded tile has transparent (no data) pixels. */
	public boolean isTransparent(TileKey key) {
		Slot slot = this.slots.get(key);
		return slot != null && slot.state == State.LOADED && slot.transparent;
	}

	/**
	 * Whether the server has no such tile (unlike one that failed to load, or a blank tile that marks
	 * "no map here"). Often the server just doesn't go this deep here, and a tile further up has the area.
	 */
	public boolean isNotFound(TileKey key) {
		Slot slot = this.slots.get(key);
		return slot != null && slot.state == State.MISSING && slot.failure == TileDownloader.Failure.NOT_FOUND;
	}

	public int loadedCount() {
		return this.loaded;
	}

	public int queuedDownloads() {
		return this.downloader.queuedDownloads();
	}

	public int downloads() {
		return this.downloader.downloads();
	}

	public int cacheHits() {
		return this.downloader.cacheHits();
	}

	/** Frees every texture and stops the downloader. */
	@Override
	public void close() {
		this.downloader.close();
		for (Slot slot : this.slots.values()) {
			if (slot.texture != null) {
				slot.texture.close();
			}
		}
		this.slots.clear();
		this.loaded = 0;
		TileDownloader.Delivery delivery;
		while ((delivery = this.inbox.poll()) != null) {
			if (delivery instanceof TileDownloader.Delivery.Image image) {
				image.image().close();
			}
		}
	}

	/** @return whether a texture was uploaded */
	private boolean accept(TileDownloader.Delivery delivery) {
		Slot slot = this.slots.get(delivery.key());
		switch (delivery) {
			case TileDownloader.Delivery.Image image -> {
				if (slot == null) {
					// Evicted while loading.
					image.image().close();
					return false;
				}
				DynamicTexture texture;
				try {
					texture = new DynamicTexture(() -> "pantograph tile " + image.key(), image.image());
				} catch (RuntimeException e) {
					image.image().close();
					Pantograph.LOGGER.warn("Could not upload tile {}", image.key(), e);
					slot.state = State.MISSING;
					slot.failure = TileDownloader.Failure.UNUSABLE;
					return false;
				}
				if (slot.texture != null) {
					// A revalidated tile replaces the stale one.
					slot.texture.close();
				} else {
					this.loaded++;
				}
				slot.texture = texture;
				slot.transparent = image.transparent();
				slot.state = State.LOADED;
				return true;
			}
			case TileDownloader.Delivery.Failed failed -> {
				if (slot != null && slot.state == State.LOADING) {
					slot.state = State.MISSING;
					slot.failure = failed.failure();
					slot.retryAt = failed.failure() == TileDownloader.Failure.TEMPORARY ? System.nanoTime() + RETRY_NANOS : 0;
				}
				return false;
			}
			case TileDownloader.Delivery.Dropped dropped -> {
				if (slot != null && slot.state == State.LOADING) {
					// Requested again from scratch if it comes back on screen.
					this.slots.remove(dropped.key());
				}
				return false;
			}
		}
	}

	/** Frees the least recently drawn tiles beyond {@code maxLoaded}; never ones drawn this frame. */
	private void evict() {
		if (this.slots.size() <= this.maxLoaded) {
			return;
		}
		Iterator<Map.Entry<TileKey, Slot>> it = this.slots.entrySet().iterator();
		while (this.slots.size() > this.maxLoaded && it.hasNext()) {
			Slot slot = it.next().getValue();
			if (slot.lastFrame >= this.frame - 1) {
				// Access order: everything after this was used at least as recently.
				break;
			}
			if (slot.texture != null) {
				slot.texture.close();
				this.loaded--;
			}
			it.remove();
		}
	}
}
