package com.alpsbte.pantograph.map.sidebar;

import com.alpsbte.pantograph.tiles.MapLayer;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Picks the map layer: one radio-button row per layer, with its source as a second line. */
public final class LayerSection extends SidebarSection {

	private static final int ROW_HEIGHT = 24;
	private static final int PADDING = 3;
	private static final int TEXT_LEFT = 18;

	private static final int HOVER = 0x30FFFFFF;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int TEXT_UNSELECTED = 0xFFD0D0D0;
	private static final int TEXT_DIM = 0xFF8A8F96;
	private static final int RADIO = 0xFFB0B5BC;
	private static final int RADIO_SELECTED = 0xFF4A90E2;

	private final List<MapLayer> layers;
	private final Supplier<MapLayer> selected;
	private final Consumer<MapLayer> onSelect;

	public LayerSection(List<MapLayer> layers, Supplier<MapLayer> selected, Consumer<MapLayer> onSelect) {
		super("layer", Component.translatable("pantograph.sidebar.layer"));
		this.layers = layers;
		this.selected = selected;
		this.onSelect = onSelect;
	}

	@Override
	public int contentHeight(Font font, int width) {
		return this.layers.size() * ROW_HEIGHT + 2 * PADDING;
	}

	@Override
	public void extractContent(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
		MapLayer current = this.selected.get();
		int textWidth = width - TEXT_LEFT - 4;
		for (int i = 0; i < this.layers.size(); i++) {
			MapLayer layer = this.layers.get(i);
			int top = y + PADDING + i * ROW_HEIGHT;
			boolean isSelected = layer.id().equals(current.id());
			if (mouseX >= x && mouseX < x + width && mouseY >= top && mouseY < top + ROW_HEIGHT) {
				graphics.fill(x, top, x + width, top + ROW_HEIGHT, HOVER);
			}
			drawRadio(graphics, x + 6, top + 4, isSelected);
			graphics.text(font, fit(font, layer.name(), textWidth), x + TEXT_LEFT, top + 3, isSelected ? TEXT : TEXT_UNSELECTED, false);
			if (!layer.description().isEmpty()) {
				graphics.text(font, fit(font, layer.description(), textWidth), x + TEXT_LEFT, top + 3 + font.lineHeight + 1, TEXT_DIM, false);
			}
		}
	}

	@Override
	public void contentClicked(Font font, int x, int y, int width, double mouseX, double mouseY, int button) {
		int index = (int) Math.floor((mouseY - y - PADDING) / ROW_HEIGHT);
		if (index >= 0 && index < this.layers.size()) {
			this.onSelect.accept(this.layers.get(index));
		}
	}

	/** A 7×7 round radio button, filled when selected. */
	private static void drawRadio(GuiGraphicsExtractor graphics, int x, int y, boolean selected) {
		int color = selected ? RADIO_SELECTED : RADIO;
		graphics.fill(x + 2, y, x + 5, y + 1, color);
		graphics.fill(x + 2, y + 6, x + 5, y + 7, color);
		graphics.fill(x, y + 2, x + 1, y + 5, color);
		graphics.fill(x + 6, y + 2, x + 7, y + 5, color);
		graphics.fill(x + 1, y + 1, x + 2, y + 2, color);
		graphics.fill(x + 5, y + 1, x + 6, y + 2, color);
		graphics.fill(x + 1, y + 5, x + 2, y + 6, color);
		graphics.fill(x + 5, y + 5, x + 6, y + 6, color);
		if (selected) {
			graphics.fill(x + 2, y + 2, x + 5, y + 5, color);
		}
	}

	/** The text, cut with "…" if it is wider than {@code width}. */
	private static String fit(Font font, String text, int width) {
		if (font.width(text) <= width) {
			return text;
		}
		return font.plainSubstrByWidth(text, width - font.width("…")) + "…";
	}
}
