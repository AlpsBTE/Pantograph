package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.commands.Blocks;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;

/**
 * Every block's item icon in one image, for the map in the browser: drawn by the game as in its inventories (so with
 * the player's resource packs), once, when the page first asks.
 */
final class BlockIcons {

	/** Side of an icon in pixels. */
	private static final int SIZE = 32;
	/** Icons drawn per frame, so the game doesn't stall. */
	private static final int PER_FRAME = 64;
	private static final long READ_TIMEOUT_MILLIS = 5_000;

	/**
	 * @param index {size, blocks: [[id, x, y] or, without an icon, [id]]}, alphabetically
	 * @param png   null if there are no icons
	 */
	record Sheet(JsonObject index, byte[] png) {}

	private static Sheet sheet = null;

	private BlockIcons() {}

	/** Draws the icons if that hasn't been done. Blocks for a few frames; not on the render thread. */
	static synchronized Sheet get() {
		if (sheet == null) {
			List<Blocks.Entry> blocks = BrowserBridge.onGame(Blocks::all);
			try {
				sheet = draw(blocks);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return index(blocks, new int[blocks.size()][], null);
			} catch (Exception e) {
				// The names alone do too; tried again when next asked for.
				Pantograph.LOGGER.warn("Browser map: could not draw the block icons", e);
				return index(blocks, new int[blocks.size()][], null);
			}
		}
		return sheet;
	}

	/** Draws them again when next asked for. */
	static synchronized void clear() {
		sheet = null;
	}

	private static Sheet draw(List<Blocks.Entry> blocks) throws Exception {
		int[][] places = new int[blocks.size()][];
		GuiItemAtlas atlas = BrowserBridge.onGame(() -> new GuiItemAtlas(Minecraft.getInstance().gameRenderer.featureRenderDispatcher(),
				GuiItemAtlas.computeTextureSizeFor(SIZE, blocks.size()), SIZE));
		try {
			GpuTexture[] texture = new GpuTexture[1];
			for (int from = 0; from < blocks.size(); from += PER_FRAME) {
				int first = from;
				BrowserBridge.onGame(() -> {
					for (int i = first; i < Math.min(first + PER_FRAME, blocks.size()); i++) {
						if (!blocks.get(i).icon().isEmpty()) {
							places[i] = drawIcon(atlas, blocks.get(i), texture);
						}
					}
					return null;
				});
			}
			if (texture[0] == null) {
				return index(blocks, places, null);
			}
			CompletableFuture<BufferedImage> image = new CompletableFuture<>();
			BrowserBridge.onGame(() -> {
				read(texture[0], image);
				return null;
			});
			ByteArrayOutputStream png = new ByteArrayOutputStream();
			ImageIO.write(image.get(READ_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS), "png", png);
			return index(blocks, places, png.toByteArray());
		} finally {
			BrowserBridge.onGame(() -> {
				atlas.close();
				return null;
			});
		}
	}

	/** @return where it is in the image: {x, y}, or null if there is no room */
	private static int[] drawIcon(GuiItemAtlas atlas, Blocks.Entry block, GpuTexture[] texture) {
		Minecraft minecraft = Minecraft.getInstance();
		TrackingItemStackRenderState state = new TrackingItemStackRenderState();
		minecraft.getItemModelResolver().updateForTopItem(state, block.icon(), ItemDisplayContext.GUI, minecraft.level, null, 0);
		GuiItemAtlas.SlotView slot = atlas.getOrUpdate(state);
		if (slot == null) {
			return null;
		}
		texture[0] = slot.textureView().texture();
		// v counts from the bottom, the image's rows from the top.
		return new int[] {Math.round(slot.u0() * atlas.textureSize()), Math.round((1 - slot.v0()) * atlas.textureSize())};
	}

	/** Copies the texture to memory, as Minecraft does for screenshots, but with its transparency. */
	private static void read(GpuTexture texture, CompletableFuture<BufferedImage> result) {
		int width = texture.getWidth(0);
		int height = texture.getHeight(0);
		if (texture.getFormat() != GpuFormat.RGBA8_UNORM) {
			throw new IllegalStateException("Unexpected format " + texture.getFormat());
		}
		GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Pantograph block icons",
				GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, 4L * width * height);
		RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture, buffer, 0, () -> {
			try (buffer; GpuBufferSlice.MappedView view = buffer.map(true, false)) {
				BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
				for (int y = 0; y < height; y++) {
					for (int x = 0; x < width; x++) {
						image.setRGB(x, height - 1 - y, argb(view.data().getInt(4 * (y * width + x))));
					}
				}
				result.complete(image);
			} catch (RuntimeException e) {
				result.completeExceptionally(e);
			}
		}, 0);
	}

	/** From the texture's ABGR, whose colours are already multiplied by the alpha. */
	private static int argb(int abgr) {
		int alpha = abgr >>> 24;
		if (alpha == 0) {
			return 0;
		}
		int red = Math.min(255, (abgr & 0xFF) * 255 / alpha);
		int green = Math.min(255, (abgr >> 8 & 0xFF) * 255 / alpha);
		int blue = Math.min(255, (abgr >> 16 & 0xFF) * 255 / alpha);
		return alpha << 24 | red << 16 | green << 8 | blue;
	}

	private static Sheet index(List<Blocks.Entry> blocks, int[][] places, byte[] png) {
		JsonArray list = new JsonArray();
		for (int i = 0; i < blocks.size(); i++) {
			JsonArray entry = new JsonArray();
			entry.add(blocks.get(i).id());
			if (png != null && places[i] != null) {
				entry.add(places[i][0]);
				entry.add(places[i][1]);
			}
			list.add(entry);
		}
		JsonObject json = new JsonObject();
		json.addProperty("size", SIZE);
		json.add("blocks", list);
		return new Sheet(json, png);
	}
}
