package com.alpsbte.pantograph.journeymap;

import com.alpsbte.pantograph.Pantograph;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * JourneyMap's region images as textures, render thread only. The folder is listed every few seconds (on a
 * background thread) to know which regions exist and when JourneyMap last wrote them; images are read and scaled
 * down to the size they are drawn at in the background, and uploaded a few per frame. A region written again is
 * read again, its old texture shown until the new one is in. The least recently drawn textures are freed once
 * they take more than {@link #MAX_BYTES}.
 */
public final class JourneyMapTiles {

	/** Pixel memory for region textures: 64 full-size regions, or many more scaled-down ones. */
	private static final long MAX_BYTES = 64L << 20;
	private static final int UPLOADS_PER_FRAME = 4;
	private static final long SCAN_INTERVAL_MILLIS = 4_000;
	/** A request not drawn for this long is dropped before it is read (the view moved on). */
	private static final long WANTED_NANOS = 1_500_000_000L;

	/** What to draw for a region: a texture and the size it was made at. */
	public record Texture(Identifier id, int size, RegionTexture texture) {}

	private record SlotKey(long region, int size) {}

	private record Scan(int generation, Map<Long, Long> regions) {}

	private static final class Slot {
		RegionTexture texture;
		Identifier id;
		/** Write time of the file the texture was made from. */
		long loadedFrom = Long.MIN_VALUE;
		/** Write time being read now, or MIN_VALUE if nothing is being read. */
		long loading = Long.MIN_VALUE;
		volatile long wantedAt;
		long lastFrame;
		long bytes;
	}

	private sealed interface Delivery {
		int generation();

		SlotKey key();

		record Image(int generation, SlotKey key, NativeImage image, long modified) implements Delivery {}

		/** Not read (no longer wanted) or unreadable (being written): asked for again if still needed. */
		record Skipped(int generation, SlotKey key) implements Delivery {}
	}

	private static final AtomicInteger TEXTURE_IDS = new AtomicInteger();

	private final ExecutorService workers = Executors.newFixedThreadPool(2, runnable -> {
		Thread thread = new Thread(runnable, "Pantograph JourneyMap tiles");
		thread.setDaemon(true);
		return thread;
	});
	private final Map<SlotKey, Slot> slots = new LinkedHashMap<>(64, 0.75f, true);
	private final ConcurrentLinkedQueue<Delivery> inbox = new ConcurrentLinkedQueue<>();
	private final ConcurrentLinkedQueue<Scan> scans = new ConcurrentLinkedQueue<>();
	private Path folder;
	private int generation = 0;
	private Map<Long, Long> regions = Map.of();
	private boolean scanned = false;
	private boolean scanning = false;
	private long scanAt = 0;
	private long frame = 0;
	private long bytes = 0;

	/**
	 * Call once per frame before drawing, with the folder to show. A different folder (another world, dimension
	 * or map type) drops everything of the old one.
	 */
	public void beginFrame(Path folder) {
		this.frame++;
		if (!Objects.equals(folder, this.folder)) {
			this.clear();
			this.folder = folder;
			this.generation++;
		}
		Scan scan;
		while ((scan = this.scans.poll()) != null) {
			if (scan.generation() == this.generation) {
				this.regions = scan.regions();
				this.scanned = true;
				this.scanning = false;
			}
		}
		long now = System.currentTimeMillis();
		if (this.folder != null && !this.scanning && now >= this.scanAt) {
			this.scanning = true;
			this.scanAt = now + SCAN_INTERVAL_MILLIS;
			Path scanFolder = this.folder;
			int scanGeneration = this.generation;
			this.workers.execute(() -> this.scans.add(new Scan(scanGeneration, RegionFiles.scan(scanFolder))));
		}
		int uploads = 0;
		Delivery delivery;
		while (uploads < UPLOADS_PER_FRAME && (delivery = this.inbox.poll()) != null) {
			if (this.accept(delivery)) {
				uploads++;
			}
		}
		this.evict();
	}

	/** The regions JourneyMap has saved, with their write times (milliseconds). */
	public Map<Long, Long> regions() {
		return this.regions;
	}

	/** Whether the folder has been listed at least once. */
	public boolean scanned() {
		return this.scanned;
	}

	/** Asks for the folder to be listed again soon, e.g. after asking JourneyMap to save. */
	public void rescanSoon(long delayMillis) {
		this.scanAt = Math.min(this.scanAt, System.currentTimeMillis() + delayMillis);
	}

	/**
	 * The texture to draw a region with, wanted at {@code size} pixels: that size if loaded (read again in the
	 * background if JourneyMap has written the region since), else the nearest loaded size as a stand-in while it
	 * loads, else null. Call only for regions on screen.
	 */
	public Texture get(long region, int size) {
		Long modified = this.regions.get(region);
		if (modified == null) {
			return null;
		}
		SlotKey key = new SlotKey(region, size);
		Slot slot = this.slots.get(key);
		if (slot == null) {
			slot = new Slot();
			this.slots.put(key, slot);
		}
		slot.lastFrame = this.frame;
		slot.wantedAt = System.nanoTime();
		if (slot.loadedFrom < modified && slot.loading == Long.MIN_VALUE) {
			this.load(key, slot, modified);
		}
		if (slot.texture != null) {
			return new Texture(slot.id, size, slot.texture);
		}
		// A stand-in: the nearest size that is loaded, larger ones first (sharper).
		for (int step = 1; step <= 6; step++) {
			for (int other : new int[] {size << step, size >> step}) {
				if (other < RegionFiles.MIN_TEXTURE_SIZE || other > RegionFiles.REGION_SIZE) {
					continue;
				}
				Slot stand = this.slots.get(new SlotKey(region, other));
				if (stand != null && stand.texture != null) {
					stand.lastFrame = this.frame;
					return new Texture(stand.id, other, stand.texture);
				}
			}
		}
		return null;
	}

	/** Textures loaded right now. */
	public int loadedCount() {
		int count = 0;
		for (Slot slot : this.slots.values()) {
			if (slot.texture != null) {
				count++;
			}
		}
		return count;
	}

	/** Frees every texture. */
	public void clear() {
		for (Slot slot : this.slots.values()) {
			this.free(slot);
		}
		this.slots.clear();
		this.bytes = 0;
		this.regions = Map.of();
		this.scanned = false;
		this.scanning = false;
		this.scanAt = 0;
		Delivery delivery;
		while ((delivery = this.inbox.poll()) != null) {
			if (delivery instanceof Delivery.Image image) {
				image.image().close();
			}
		}
		this.scans.clear();
	}

	/** Frees everything and stops the background threads. */
	public void close() {
		this.clear();
		this.folder = null;
		this.workers.shutdownNow();
	}

	private void load(SlotKey key, Slot slot, long modified) {
		slot.loading = modified;
		Path file = this.folder.resolve(RegionFiles.fileName(RegionFiles.regionX(key.region()), RegionFiles.regionZ(key.region())));
		int requestGeneration = this.generation;
		this.workers.execute(() -> {
			if (System.nanoTime() - slot.wantedAt > WANTED_NANOS) {
				this.inbox.add(new Delivery.Skipped(requestGeneration, key));
				return;
			}
			NativeImage image = read(file, key.size());
			this.inbox.add(image == null ? new Delivery.Skipped(requestGeneration, key)
					: new Delivery.Image(requestGeneration, key, image, modified));
		});
	}

	/** Reads a region image and scales it to {@code size}; null if it can't be read (e.g. being written). */
	private static NativeImage read(Path file, int size) {
		NativeImage full;
		try {
			full = NativeImage.read(Files.readAllBytes(file));
		} catch (IOException | RuntimeException e) {
			return null;
		}
		if (full.getWidth() != RegionFiles.REGION_SIZE || full.getHeight() != RegionFiles.REGION_SIZE) {
			full.close();
			return null;
		}
		if (size == RegionFiles.REGION_SIZE) {
			return full;
		}
		int[] pixels = new int[RegionFiles.REGION_SIZE * RegionFiles.REGION_SIZE];
		for (int y = 0; y < RegionFiles.REGION_SIZE; y++) {
			for (int x = 0; x < RegionFiles.REGION_SIZE; x++) {
				pixels[y * RegionFiles.REGION_SIZE + x] = full.getPixel(x, y);
			}
		}
		full.close();
		int[] small = RegionFiles.downscale(pixels, RegionFiles.REGION_SIZE, RegionFiles.REGION_SIZE / size);
		NativeImage image = new NativeImage(size, size, false);
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				image.setPixel(x, y, small[y * size + x]);
			}
		}
		return image;
	}

	/** @return whether a texture was uploaded */
	private boolean accept(Delivery delivery) {
		Slot slot = delivery.generation() == this.generation ? this.slots.get(delivery.key()) : null;
		switch (delivery) {
			case Delivery.Image image -> {
				if (slot == null) {
					image.image().close();
					return false;
				}
				slot.loading = Long.MIN_VALUE;
				RegionTexture texture;
				try {
					texture = new RegionTexture(image.key(), image.image());
				} catch (RuntimeException e) {
					image.image().close();
					Pantograph.LOGGER.warn("Could not upload JourneyMap region {}", image.key(), e);
					slot.loadedFrom = image.modified();
					return false;
				}
				this.free(slot);
				slot.texture = texture;
				slot.id = Identifier.fromNamespaceAndPath(Pantograph.MOD_ID, "journeymap/" + TEXTURE_IDS.incrementAndGet());
				Minecraft.getInstance().getTextureManager().register(slot.id, texture);
				slot.loadedFrom = image.modified();
				slot.bytes = 4L * image.key().size() * image.key().size();
				this.bytes += slot.bytes;
				return true;
			}
			case Delivery.Skipped skipped -> {
				if (slot != null) {
					slot.loading = Long.MIN_VALUE;
					if (slot.texture == null) {
						// Nothing to show for it: forget it, so it is asked for afresh when it is on screen again.
						this.slots.remove(skipped.key());
					}
				}
				return false;
			}
		}
	}

	/** Frees the least recently drawn textures beyond the memory budget; never ones drawn this or the last frame. */
	private void evict() {
		if (this.bytes <= MAX_BYTES) {
			return;
		}
		Iterator<Map.Entry<SlotKey, Slot>> it = this.slots.entrySet().iterator();
		while (this.bytes > MAX_BYTES && it.hasNext()) {
			Map.Entry<SlotKey, Slot> entry = it.next();
			Slot slot = entry.getValue();
			if (slot.lastFrame >= this.frame - 1) {
				break;
			}
			if (slot.loading != Long.MIN_VALUE) {
				continue;
			}
			this.free(slot);
			it.remove();
		}
	}

	private void free(Slot slot) {
		if (slot.texture != null) {
			Minecraft.getInstance().getTextureManager().release(slot.id);
			slot.texture = null;
			slot.id = null;
			this.bytes -= slot.bytes;
			slot.bytes = 0;
		}
	}

	/** A region's texture; the filter is chosen per frame (sharp blocks when zoomed in, smooth when scaled down). */
	public static final class RegionTexture extends DynamicTexture {

		private FilterMode filter;

		RegionTexture(Object name, NativeImage image) {
			super(() -> "pantograph journeymap " + name, image);
			this.setFilter(FilterMode.NEAREST);
		}

		public void setFilter(FilterMode filter) {
			if (filter != this.filter) {
				this.filter = filter;
				this.sampler = RenderSystem.getSamplerCache().getClampToEdge(filter);
			}
		}
	}
}
