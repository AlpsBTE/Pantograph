package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.Pantograph;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;

/** The player's marker: an arrow pointing where they face, or a dot if that is unknown. */
public final class PlayerMarker {

	private static final Identifier ARROW = Identifier.fromNamespaceAndPath(Pantograph.MOD_ID, "textures/gui/player_arrow.png");
	private static final Identifier DOT = Identifier.fromNamespaceAndPath(Pantograph.MOD_ID, "textures/gui/player_dot.png");
	private static final int TEXTURE_SIZE = 64;

	private PlayerMarker() {}

	/**
	 * @param x, y     center in GUI units
	 * @param rotation degrees clockwise from screen-up the arrow points to, or NaN for the dot
	 * @param size     side length in GUI units
	 */
	public static void draw(GuiGraphicsExtractor graphics, float x, float y, double rotation, int size) {
		boolean arrow = !Double.isNaN(rotation);
		GpuTextureView texture = Minecraft.getInstance().getTextureManager().getTexture(arrow ? ARROW : DOT).getTextureView();
		GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		if (arrow) {
			// Screen y points down, so a positive angle turns clockwise.
			pose.rotate((float) Math.toRadians(rotation));
		}
		pose.scale((float) size / TEXTURE_SIZE);
		int half = TEXTURE_SIZE / 2;
		graphics.blit(texture, sampler, -half, -half, half, half, 0, 1, 0, 1);
		pose.popMatrix();
	}
}
