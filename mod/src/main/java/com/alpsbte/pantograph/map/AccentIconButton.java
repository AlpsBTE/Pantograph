package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.commands.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

/**
 * An icon button in the accent blue, for the most important button of a row. Shaded like Minecraft's
 * button sprite, so it sits well among them: a black outline (white when hovered or focused), a light
 * top row and left column, a dark right column and two dark bottom rows, the corners between them in
 * the body colour. The edge colours are the accent with the sprite's light and dark steps.
 */
final class AccentIconButton extends Button {

	/** The colours of one state; the edges from the body as in the sprite (grey 0x6F, light edge 0xAA, dark 0x56). */
	private record Palette(int outline, int body, int light, int dark) {

		Palette(int outline, int body) {
			this(outline, body, ARGB.srgbLerp(0.41f, body, 0xFFFFFFFF), ARGB.scaleRGB(body, 0.775f));
		}
	}

	private static final Palette NORMAL = new Palette(0xFF000000, Ui.ACCENT);
	private static final Palette HOVERED = new Palette(0xFFFFFFFF, Ui.ACCENT_HOVER);

	private final Identifier icon;
	private final int iconSize;

	AccentIconButton(Component name, Identifier icon, int iconSize, int size, Runnable action) {
		super(0, 0, size, size, name, button -> action.run(), DEFAULT_NARRATION);
		this.icon = icon;
		this.iconSize = iconSize;
		this.setTooltip(Tooltip.create(name));
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tickProgress) {
		int left = this.getX();
		int top = this.getY();
		int right = left + this.getWidth();
		int bottom = top + this.getHeight();
		Palette colors = this.isHoveredOrFocused() ? HOVERED : NORMAL;
		graphics.fill(left, top, right, bottom, colors.outline());
		graphics.fill(left + 1, top + 1, right - 1, bottom - 1, colors.body());
		graphics.fill(left + 1, top + 1, right - 2, top + 2, colors.light());
		graphics.fill(left + 1, top + 2, left + 2, bottom - 3, colors.light());
		graphics.fill(right - 2, top + 2, right - 1, bottom - 1, colors.dark());
		graphics.fill(left + 2, bottom - 3, right - 2, bottom - 1, colors.dark());
		// Centered like Minecraft's icon buttons (half the width less half the icon), so it lines up with theirs.
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, this.icon, left + this.getWidth() / 2 - this.iconSize / 2,
				top + this.getHeight() / 2 - this.iconSize / 2, this.iconSize, this.iconSize);
	}
}
