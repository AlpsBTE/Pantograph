package com.alpsbte.pantograph.journeymap;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;

/**
 * The optional JourneyMap integration: where JourneyMap keeps the map images of the world the player is in.
 *
 * <p>JourneyMap is not a compile dependency. Its folder logic (world names, server world ids, dimension names) is
 * called by reflection, so the images are found exactly where JourneyMap puts them; if a JourneyMap version
 * changes those methods, the integration reports itself as unsupported instead of failing. Render thread only.
 */
public final class JourneyMap {

	/** How the overlay can or can't show tiles right now. */
	public enum Status {
		/** JourneyMap isn't installed. */
		NOT_INSTALLED,
		/** This JourneyMap version doesn't have the methods used to find its folder. */
		UNSUPPORTED,
		/** Not in a world. */
		NO_WORLD,
		READY
	}

	private static final String MOD_ID = "journeymap";
	/** How often the folder is looked up again (the player may change dimension or world). */
	private static final long RESOLVE_INTERVAL_MILLIS = 2_000;
	/** How often it is asked to save its changes while a full map shows its tiles, in the game or the browser. */
	private static final long FLUSH_INTERVAL_MILLIS = 10_000;

	private static final boolean INSTALLED = FabricLoader.getInstance().isModLoaded(MOD_ID);
	private static Method getWorldDir;
	private static Method getDimensionPath;
	private static Object regionCache;
	private static Method flushToDisk;
	private static boolean looked = false;
	private static boolean unsupported = false;
	private static boolean warned = false;

	private static Path dimensionFolder;
	private static long resolvedAt = 0;
	private static long flushedAt = 0;

	private JourneyMap() {}

	public static boolean installed() {
		return INSTALLED;
	}

	public static Status status(Minecraft client) {
		if (!INSTALLED) {
			return Status.NOT_INSTALLED;
		}
		lookUp();
		if (unsupported) {
			return Status.UNSUPPORTED;
		}
		return client.level == null ? Status.NO_WORLD : Status.READY;
	}

	/**
	 * The folder with the region images of a map type in the current world and dimension, e.g.
	 * {@code journeymap/data/mp/<server>/<world>/overworld/day}; null if there is none (no world, not supported).
	 */
	public static Path folder(Minecraft client, PantographConfig.JourneyMap.MapType type) {
		if (status(client) != Status.READY) {
			dimensionFolder = null;
			return null;
		}
		long now = System.currentTimeMillis();
		if (now - resolvedAt > RESOLVE_INTERVAL_MILLIS) {
			resolvedAt = now;
			dimensionFolder = resolve(client);
		}
		return dimensionFolder == null ? null : dimensionFolder.resolve(type.folder());
	}

	/**
	 * Asks JourneyMap to write the regions it has changed to disk now instead of within the next minute, so the
	 * overlay is up to date. Only regions with unsaved changes are written, on JourneyMap's own thread.
	 */
	private static void flush() {
		if (!INSTALLED || unsupported || flushToDisk == null) {
			return;
		}
		try {
			flushToDisk.invoke(regionCache, true);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			warnOnce("Could not ask JourneyMap to save its map", e);
			flushToDisk = null;
		}
	}

	/** {@link #flush}, unless that was just done. @return whether it was asked now */
	public static boolean flushIfDue() {
		long now = System.currentTimeMillis();
		if (now - flushedAt <= FLUSH_INTERVAL_MILLIS) {
			return false;
		}
		flushedAt = now;
		flush();
		return true;
	}

	/** Forgets the folder, e.g. after a disconnect. */
	public static void reset() {
		dimensionFolder = null;
		resolvedAt = 0;
		flushedAt = 0;
	}

	private static Path resolve(Minecraft client) {
		try {
			File worldDir = (File) getWorldDir.invoke(null, client);
			if (worldDir == null || client.level == null) {
				return null;
			}
			return (Path) getDimensionPath.invoke(null, worldDir, client.level.dimension());
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			warnOnce("Could not find JourneyMap's folder for this world", e);
			return null;
		}
	}

	private static void lookUp() {
		if (looked) {
			return;
		}
		looked = true;
		try {
			Class<?> fileHandler = Class.forName("journeymap.client.io.FileHandler");
			getWorldDir = fileHandler.getMethod("getJMWorldDir", Minecraft.class);
			getDimensionPath = fileHandler.getMethod("getDimPath", File.class, ResourceKey.class);
		} catch (ReflectiveOperationException | LinkageError e) {
			unsupported = true;
			Pantograph.LOGGER.warn("This JourneyMap version is not supported, its tiles can't be shown on the map", e);
			return;
		}
		try {
			Class<?> cache = Class.forName("journeymap.client.model.region.RegionImageCache");
			regionCache = cache.getField("INSTANCE").get(null);
			flushToDisk = cache.getMethod("flushToDiskAsync", boolean.class);
		} catch (ReflectiveOperationException | LinkageError e) {
			// Optional: without it, the overlay is as fresh as JourneyMap's own saving (about once a minute).
			Pantograph.LOGGER.info("JourneyMap can't be asked to save its map early; its tiles may lag up to a minute behind");
		}
	}

	private static void warnOnce(String message, Throwable e) {
		if (!warned) {
			warned = true;
			Pantograph.LOGGER.warn(message, e);
		}
	}
}
