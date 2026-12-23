package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.projection.GeoPos;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;

/**
 * The right-click menu of the map: a header with the clicked coordinates and a list of actions, optionally in
 * sections. Positioned at the click, moved inside the screen if it would stick out. An entry can open a submenu
 * beside it, on hover or click. GUI units throughout.
 */
final class MapContextMenu {

	/**
	 * @param label          text of the entry
	 * @param disabledReason null if the entry can be used, else why not (shown as tooltip)
	 * @param action         run when clicked; null for a section header or a submenu
	 * @param icon           shown before the label (the entry is then taller); empty for none
	 * @param tooltip        shown while hovered, if usable; null for none
	 * @param submenu        entries of the submenu this entry opens; null for none
	 */
	record Entry(Component label, Component disabledReason, Runnable action, ItemStack icon, Component tooltip,
			List<Entry> submenu) {

		Entry(Component label, Component disabledReason, Runnable action) {
			this(label, disabledReason, action, ItemStack.EMPTY, null);
		}

		Entry(Component label, Component disabledReason, Runnable action, ItemStack icon, Component tooltip) {
			this(label, disabledReason, action, icon, tooltip, null);
		}

		/** A section header: a line and a dim title, not clickable. */
		static Entry header(Component title) {
			return new Entry(title, null, null, ItemStack.EMPTY, null);
		}

		/** An entry that opens a submenu beside it. */
		static Entry submenu(Component label, List<Entry> entries) {
			return new Entry(label, null, null, ItemStack.EMPTY, null, entries);
		}

		boolean header() {
			return this.action == null && this.submenu == null;
		}

		boolean enabled() {
			return this.disabledReason == null && !this.header();
		}

		int height() {
			return this.icon.isEmpty() ? ENTRY_HEIGHT : ICON_ENTRY_HEIGHT;
		}
	}

	private static final int PADDING = 4;
	private static final int ENTRY_HEIGHT = 14;
	private static final int ICON_ENTRY_HEIGHT = 18;
	private static final int ICON_WIDTH = 19;
	/** Room for the arrow of an entry with a submenu, after its label. */
	private static final int ARROW_WIDTH = 10;
	/**
	 * How long the mouse has to rest on another entry before an open submenu closes, so it can cross the entries
	 * below on its way to the submenu.
	 */
	private static final long SUBMENU_CLOSE_DELAY_MS = 250;
	private static final int BACKGROUND = 0xF0101418;
	private static final int BORDER = 0xFF5A5F66;
	private static final int SEPARATOR = 0xFF33373C;
	private static final int HOVER = 0xFF2F5F9E;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int TEXT_DIM = 0xFFA0A0A0;
	private static final int TEXT_DISABLED = 0xFF606060;

	private final Font font;
	private final GeoPos target;
	/** Null for a submenu, which has none. */
	private final Component header;
	private final List<Entry> entries;
	private final boolean icons;
	private final int screenWidth;
	private final int screenHeight;
	private final int width;
	private final int height;
	/** The button that opened it, if any: a click on it closes the menu instead of opening it again. */
	private AbstractWidget anchor = null;
	private int x;
	private int y;

	private MapContextMenu submenu;
	private Entry submenuEntry;
	/** Another entry the mouse rests on while a submenu is open, and since when. */
	private Entry pendingEntry;
	private long pendingSince;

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
		this.icons = entries.stream().anyMatch(entry -> !entry.icon().isEmpty());
		this.screenWidth = screenWidth;
		this.screenHeight = screenHeight;

		int contentWidth = header == null ? 0 : font.width(header);
		int entriesHeight = 0;
		for (Entry entry : entries) {
			int indent = this.icons && !entry.header() ? ICON_WIDTH : 0;
			int arrow = entry.submenu() != null ? ARROW_WIDTH : 0;
			contentWidth = Math.max(contentWidth, indent + font.width(entry.label()) + arrow);
			entriesHeight += entry.height();
		}
		this.width = contentWidth + 2 * PADDING;
		this.height = this.headerHeight() + entriesHeight + 1;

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

	/** Whether the point is on the menu or on its open submenu. */
	/** Marks the button that opened the menu. @return this menu */
	MapContextMenu anchoredTo(AbstractWidget button) {
		this.anchor = button;
		return this;
	}

	/** Whether the point is on the button that opened the menu. */
	boolean onAnchor(double mouseX, double mouseY) {
		return this.anchor != null && this.anchor.isMouseOver(mouseX, mouseY);
	}

	boolean contains(double mouseX, double mouseY) {
		return this.containsOwn(mouseX, mouseY) || (this.submenu != null && this.submenu.contains(mouseX, mouseY));
	}

	/**
	 * A left click: opens the clicked entry's submenu, or answers the clicked entry's action, which the caller runs
	 * after closing the menu. Null if there is nothing to run.
	 */
	Runnable click(double mouseX, double mouseY) {
		if (this.submenu != null && this.submenu.contains(mouseX, mouseY)) {
			return this.submenu.click(mouseX, mouseY);
		}
		Entry entry = this.entryAt(mouseX, mouseY);
		if (entry == null || !entry.enabled()) {
			return null;
		}
		if (entry.submenu() != null) {
			this.openSubmenu(entry);
			return null;
		}
		return entry.action();
	}

	/**
	 * The middle of the entry labelled with a translation key (or a literal text), in GUI units ({x, y}); in this menu
	 * or its open submenu. Null if there is none.
	 */
	double[] entryCenter(String label) {
		for (Entry entry : this.entries) {
			boolean matches = entry.label().getContents() instanceof TranslatableContents translatable
					? translatable.getKey().equals(label)
					: entry.label().getString().equals(label);
			if (matches) {
				return new double[] {this.x + this.width / 2.0, this.entryTop(entry) + entry.height() / 2.0};
			}
		}
		return this.submenu == null ? null : this.submenu.entryCenter(label);
	}

	void extract(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		this.hover(mouseX, mouseY);

		graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, BACKGROUND);
		graphics.outline(this.x, this.y, this.width, this.height, BORDER);

		if (this.header != null) {
			graphics.text(this.font, this.header, this.x + PADDING, this.y + PADDING, TEXT_DIM, false);
			int separatorY = this.y + this.headerHeight() - 1;
			graphics.fill(this.x + 1, separatorY, this.x + this.width - 1, separatorY + 1, SEPARATOR);
		}

		boolean overSubmenu = this.submenu != null && this.submenu.contains(mouseX, mouseY);
		Entry hovered = overSubmenu ? null : this.entryAt(mouseX, mouseY);
		int top = this.y + this.headerHeight();
		for (Entry entry : this.entries) {
			int entryHeight = entry.height();
			int textY = top + (entryHeight - this.font.lineHeight) / 2 + 1;
			if (entry.header()) {
				graphics.fill(this.x + 1, top, this.x + this.width - 1, top + 1, SEPARATOR);
				graphics.text(this.font, entry.label(), this.x + PADDING, textY, TEXT_DIM, false);
				top += entryHeight;
				continue;
			}
			if ((entry == hovered || entry == this.submenuEntry) && entry.enabled()) {
				graphics.fill(this.x + 1, top, this.x + this.width - 1, top + entryHeight, HOVER);
			}
			int left = this.x + PADDING;
			if (this.icons) {
				if (!entry.icon().isEmpty()) {
					graphics.item(entry.icon(), left, top + (entryHeight - 16) / 2);
				}
				left += ICON_WIDTH;
			}
			int color = entry.enabled() ? TEXT : TEXT_DISABLED;
			graphics.text(this.font, entry.label(), left, textY, color, false);
			if (entry.submenu() != null) {
				this.arrow(graphics, this.x + this.width - PADDING - 3, top + entryHeight / 2, color);
			}
			top += entryHeight;
		}

		if (hovered != null) {
			Component tooltip = hovered.enabled() ? hovered.tooltip() : hovered.disabledReason();
			if (tooltip != null) {
				graphics.setTooltipForNextFrame(this.font, this.font.split(tooltip, 240), mouseX, mouseY);
			}
		}

		if (this.submenu != null) {
			this.submenu.extract(graphics, mouseX, mouseY);
		}
	}

	/**
	 * Opens the submenu of the entry under the mouse, and closes an open one once the mouse has rested on another
	 * entry for a moment. Leaving the menu keeps the submenu open.
	 */
	private void hover(double mouseX, double mouseY) {
		if (this.submenu != null && this.submenu.contains(mouseX, mouseY)) {
			this.pendingEntry = null;
			return;
		}
		Entry entry = this.entryAt(mouseX, mouseY);
		if (entry == null || entry == this.submenuEntry) {
			this.pendingEntry = null;
			return;
		}
		boolean opens = entry.enabled() && entry.submenu() != null;
		if (this.submenu == null) {
			if (opens) {
				this.openSubmenu(entry);
			}
			return;
		}
		long now = System.currentTimeMillis();
		if (entry != this.pendingEntry) {
			this.pendingEntry = entry;
			this.pendingSince = now;
		} else if (now - this.pendingSince >= SUBMENU_CLOSE_DELAY_MS) {
			if (opens) {
				this.openSubmenu(entry);
			} else {
				this.closeSubmenu();
			}
		}
	}

	/** Opens the entry's submenu to the right of this menu, or to the left where there is no room, its first entry level with the entry. */
	private void openSubmenu(Entry entry) {
		MapContextMenu menu = new MapContextMenu(this.font, null, null, entry.submenu(), 0, 0, this.screenWidth, this.screenHeight);
		int right = this.x + this.width - 1;
		menu.x = right + menu.width <= this.screenWidth ? right : Math.max(0, this.x - menu.width + 1);
		// Header-less, the submenu's entries start below its 1 pixel border.
		menu.y = Math.max(0, Math.min(this.entryTop(entry) - 1, this.screenHeight - menu.height));
		this.submenu = menu;
		this.submenuEntry = entry;
		this.pendingEntry = null;
	}

	private void closeSubmenu() {
		this.submenu = null;
		this.submenuEntry = null;
		this.pendingEntry = null;
	}

	private boolean containsOwn(double mouseX, double mouseY) {
		return mouseX >= this.x && mouseX < this.x + this.width && mouseY >= this.y && mouseY < this.y + this.height;
	}

	/** This menu's entry under the mouse (a header too), or null. */
	private Entry entryAt(double mouseX, double mouseY) {
		if (!this.containsOwn(mouseX, mouseY)) {
			return null;
		}
		int top = this.y + this.headerHeight();
		for (Entry entry : this.entries) {
			if (mouseY >= top && mouseY < top + entry.height()) {
				return entry;
			}
			top += entry.height();
		}
		return null;
	}

	private int entryTop(Entry target) {
		int top = this.y + this.headerHeight();
		for (Entry entry : this.entries) {
			if (entry == target) {
				break;
			}
			top += entry.height();
		}
		return top;
	}

	/** A small triangle pointing right, 3 wide and 5 high, its tip's row at {@code centerY}. */
	private void arrow(GuiGraphicsExtractor graphics, int left, int centerY, int color) {
		for (int i = 0; i < 3; i++) {
			graphics.fill(left + i, centerY - 2 + i, left + i + 1, centerY + 3 - i, color);
		}
	}

	/** The header and the separator below it, or the top border alone for a submenu. */
	private int headerHeight() {
		return this.header == null ? 1 : this.font.lineHeight + 2 * PADDING;
	}
}
