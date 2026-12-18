package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.projection.GeoPos;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * The right-click menu of the map: a header with the clicked coordinates and a list of actions.
 * Positioned at the click, moved inside the screen if it would stick out. GUI units throughout.
 */
final class MapContextMenu {

	/**
	 * @param label          text of the entry
	 * @param disabledReason null if the entry can be used, else why not (shown as tooltip)
	 * @param action         run when clicked
	 */
	record Entry(Component label, Component disabledReason, Runnable action) {

		boolean enabled() {
			return this.disabledReason == null;
		}
	}

	private static final int PADDING = 4;
	private static final int ENTRY_HEIGHT = 14;
	private static final int BACKGROUND = 0xF0101418;
	private static final int BORDER = 0xFF5A5F66;
	private static final int SEPARATOR = 0xFF33373C;
	private static final int HOVER = 0xFF2F5F9E;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int TEXT_DIM = 0xFFA0A0A0;
	private static final int TEXT_DISABLED = 0xFF606060;

	private final Font font;
	private final GeoPos target;
	private final Component header;
	private final List<Entry> entries;
	private final int x;
	private final int y;
	private final int width;
	private final int height;

	/** A menu for a spot on the map, with its coordinates as header. */
	MapContextMenu(Font font, GeoPos target, List<Entry> entries, int clickX, int clickY, int screenWidth, int screenHeight) {
		this(font, target, Component.literal(String.format(Locale.ROOT, "%.6f, %.6f", target.lat(), target.lon())), entries,
				clickX, clickY, screenWidth, screenHeight);
	}

	/** A menu with a header, e.g. under a button. */
	MapContextMenu(Font font, Component header, List<Entry> entries, int x, int y, int screenWidth, int screenHeight) {
		this(font, null, header, entries, x, y, screenWidth, screenHeight);
	}

	private MapContextMenu(Font font, GeoPos target, Component header, List<Entry> entries, int clickX, int clickY,
			int screenWidth, int screenHeight) {
		this.font = font;
		this.target = target;
		this.header = header;
		this.entries = entries;

		int contentWidth = font.width(this.header);
		for (Entry entry : entries) {
			contentWidth = Math.max(contentWidth, font.width(entry.label()));
		}
		this.width = contentWidth + 2 * PADDING;
		this.height = this.headerHeight() + entries.size() * ENTRY_HEIGHT + 1;

		// Open to the bottom right of the click, flipped if it would leave the screen.
		int left = clickX + this.width > screenWidth ? clickX - this.width : clickX;
		int top = clickY + this.height > screenHeight ? clickY - this.height : clickY;
		this.x = Math.max(0, left);
		this.y = Math.max(0, top);
	}

	/** The spot the menu is for, or null for a menu that isn't about a spot. */
	GeoPos target() {
		return this.target;
	}

	boolean contains(double mouseX, double mouseY) {
		return mouseX >= this.x && mouseX < this.x + this.width && mouseY >= this.y && mouseY < this.y + this.height;
	}

	/** The entry under the mouse, or null. */
	Entry entryAt(double mouseX, double mouseY) {
		if (!this.contains(mouseX, mouseY)) {
			return null;
		}
		int index = (int) Math.floor((mouseY - this.y - this.headerHeight()) / ENTRY_HEIGHT);
		return index >= 0 && index < this.entries.size() ? this.entries.get(index) : null;
	}

	void extract(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, BACKGROUND);
		graphics.outline(this.x, this.y, this.width, this.height, BORDER);

		graphics.text(this.font, this.header, this.x + PADDING, this.y + PADDING, TEXT_DIM, false);
		int separatorY = this.y + this.headerHeight() - 1;
		graphics.fill(this.x + 1, separatorY, this.x + this.width - 1, separatorY + 1, SEPARATOR);

		Entry hovered = this.entryAt(mouseX, mouseY);
		for (int i = 0; i < this.entries.size(); i++) {
			Entry entry = this.entries.get(i);
			int top = this.y + this.headerHeight() + i * ENTRY_HEIGHT;
			if (entry == hovered && entry.enabled()) {
				graphics.fill(this.x + 1, top, this.x + this.width - 1, top + ENTRY_HEIGHT, HOVER);
			}
			int textY = top + (ENTRY_HEIGHT - this.font.lineHeight) / 2 + 1;
			graphics.text(this.font, entry.label(), this.x + PADDING, textY, entry.enabled() ? TEXT : TEXT_DISABLED, false);
		}

		if (hovered != null && !hovered.enabled()) {
			graphics.setTooltipForNextFrame(this.font, hovered.disabledReason(), mouseX, mouseY);
		}
	}

	private int headerHeight() {
		return this.font.lineHeight + 2 * PADDING;
	}
}
