package com.alpsbte.pantograph.commands;

import java.util.List;
import java.util.Objects;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * A scrollable list of rows under group headers: an optional favourite star, an icon, a title, a dimmer
 * detail and small action buttons on the right. Rebuilt by its owner every frame; clicks are matched against
 * what was drawn last. GUI units.
 */
final class ItemList {

	static final int ROW_HEIGHT = 18;
	static final int HEADER_HEIGHT = 13;
	private static final int ACTION_WIDTH = 13;
	private static final int SCROLL_STEP = ROW_HEIGHT * 2;

	/** A small button on the right of a row. */
	record Action(String[] glyph, Component tooltip, int color, int hoverColor, Runnable run) {}

	static final class Row {
		final Component header;
		String title = "";
		int titleColor = Ui.TEXT;
		String detail = "";
		ItemStack icon = ItemStack.EMPTY;
		/** null: no star; else whether it's a favourite. */
		Boolean star = null;
		Runnable onStar = null;
		List<Action> actions = List.of();
		/** Run when the row (not one of its buttons) is clicked, or with Tab/Enter while highlighted. */
		Runnable onClick = null;
		Component tooltip = null;
		/** Shown in place of the tooltip; the row can't be clicked. */
		Component disabledReason = null;
		boolean selected = false;

		private Row(Component header) {
			this.header = header;
		}

		static Row header(Component title) {
			return new Row(title);
		}

		static Row item(String title, String detail, ItemStack icon, Runnable onClick) {
			Row row = new Row(null);
			row.title = title;
			row.detail = detail == null ? "" : detail;
			row.icon = icon == null ? ItemStack.EMPTY : icon;
			row.onClick = onClick;
			return row;
		}

		boolean selectable() {
			return this.header == null && this.onClick != null && this.disabledReason == null;
		}

		int height() {
			return this.header != null ? HEADER_HEIGHT : ROW_HEIGHT;
		}
	}

	private List<Row> rows = List.of();
	private int totalHeight = 0;
	private Object contentKey = null;
	private double scroll = 0;
	private int highlighted = -1;
	private int x;
	private int y;
	private int width;
	private int height;
	private Component emptyText = Component.empty();

	/**
	 * The rows to show. A different key (e.g. a new search) scrolls back to the top and forgets the highlight.
	 */
	void setRows(List<Row> rows, Object key) {
		if (!Objects.equals(key, this.contentKey)) {
			this.contentKey = key;
			this.scroll = 0;
			this.highlighted = -1;
		}
		this.rows = rows;
		int total = 0;
		for (Row row : rows) {
			total += row.height();
		}
		this.totalHeight = total;
		if (this.highlighted >= rows.size()) {
			this.highlighted = -1;
		}
	}

	void setEmptyText(Component text) {
		this.emptyText = text;
	}

	boolean contains(double mouseX, double mouseY) {
		return Ui.inside(mouseX, mouseY, this.x, this.y, this.width, this.height);
	}

	void extract(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int height, int mouseX, int mouseY) {
		this.x = x;
		this.y = y;
		this.width = width;
		this.height = Math.max(0, height);
		this.scroll = Math.clamp(this.scroll, 0, this.maxScroll());
		if (this.height <= 0) {
			return;
		}
		if (this.rows.isEmpty()) {
			graphics.textWithWordWrap(font, this.emptyText, x + 6, y + 6, width - 12, Ui.TEXT_DIM, false);
			return;
		}
		boolean mouseInside = this.contains(mouseX, mouseY);
		boolean scrollbar = this.maxScroll() > 0;
		int rowWidth = width - (scrollbar ? 4 : 0);
		graphics.enableScissor(x, y, x + width, y + this.height);
		int top = y - (int) this.scroll;
		Component tooltip = null;
		for (int i = 0; i < this.rows.size(); i++) {
			Row row = this.rows.get(i);
			int rowHeight = row.height();
			if (top + rowHeight > y && top < y + this.height) {
				boolean hovered = mouseInside && mouseY >= top && mouseY < top + rowHeight;
				Component rowTooltip = this.extractRow(graphics, font, row, i == this.highlighted, x, top, rowWidth, hovered ? mouseX : -1, mouseY);
				if (hovered && rowTooltip != null) {
					tooltip = rowTooltip;
				}
			}
			top += rowHeight;
		}
		graphics.disableScissor();

		if (scrollbar) {
			int total = this.totalHeight();
			int thumb = Math.max(10, this.height * this.height / total);
			int thumbTop = y + (int) ((this.height - thumb) * (this.scroll / this.maxScroll()));
			graphics.fill(x + width - 3, thumbTop, x + width - 1, thumbTop + thumb, Ui.BORDER);
		}
		if (tooltip != null) {
			Ui.tooltip(graphics, font, tooltip, mouseX, mouseY);
		}
	}

	/** @return the tooltip for the mouse position, if over this row */
	private Component extractRow(GuiGraphicsExtractor graphics, Font font, Row row, boolean highlighted, int x, int top, int width,
			int mouseX, int mouseY) {
		boolean hovered = mouseX >= 0;
		if (row.header != null) {
			graphics.text(font, row.header, x + 5, top + 4, Ui.TEXT_DIM, false);
			graphics.fill(x + 5 + font.width(row.header) + 4, top + 8, x + width - 5, top + 9, Ui.SEPARATOR);
			return null;
		}
		boolean enabled = row.disabledReason == null;
		if (row.selected) {
			graphics.fill(x, top, x + width, top + ROW_HEIGHT, Ui.SELECTED);
		} else if ((hovered && (row.onClick != null || !row.actions.isEmpty())) || highlighted) {
			graphics.fill(x, top, x + width, top + ROW_HEIGHT, Ui.HOVER);
		}
		Component tooltip = enabled ? row.tooltip : row.disabledReason;

		int left = x + 4;
		if (row.star != null) {
			boolean starHovered = hovered && row.onStar != null && mouseX >= left - 2 && mouseX < left + 9;
			int color = row.star ? Ui.STAR : starHovered ? Ui.STAR_OFF_HOVER : Ui.STAR_OFF;
			Ui.glyph(graphics, Ui.STAR_GLYPH, left, top + 5, color);
			if (starHovered) {
				tooltip = Component.translatable(row.star ? "pantograph.commands.unfavorite" : "pantograph.commands.favorite");
			}
			left += 11;
		}
		if (!row.icon.isEmpty()) {
			graphics.item(row.icon, left, top + 1);
		}
		left += 19;

		// Actions from the right.
		int right = x + width - 3;
		for (int i = row.actions.size() - 1; i >= 0; i--) {
			Action action = row.actions.get(i);
			int actionLeft = right - ACTION_WIDTH;
			boolean actionHovered = hovered && mouseX >= actionLeft && mouseX < right;
			if (actionHovered) {
				graphics.fill(actionLeft, top + 2, right, top + ROW_HEIGHT - 2, Ui.CONTROL_HOVER);
				tooltip = action.tooltip();
			}
			Ui.glyphCentered(graphics, action.glyph(), actionLeft, top, ACTION_WIDTH, ROW_HEIGHT,
					actionHovered ? action.hoverColor() : action.color());
			right = actionLeft;
		}

		int textY = top + (ROW_HEIGHT - font.lineHeight) / 2 + 1;
		int textRoom = right - 4 - left;
		String title = Ui.fit(font, row.title, row.detail.isEmpty() ? textRoom : Math.max(textRoom / 2, Math.min(font.width(row.title), textRoom - 40)));
		graphics.text(font, title, left, textY, enabled ? row.titleColor : Ui.TEXT_DISABLED, false);
		if (!row.detail.isEmpty()) {
			int detailLeft = left + font.width(title) + 6;
			int detailRoom = right - 4 - detailLeft;
			if (detailRoom > 12) {
				graphics.text(font, Ui.fit(font, row.detail, detailRoom), detailLeft, textY, enabled ? Ui.TEXT_DIM : Ui.TEXT_DISABLED, false);
			}
		}
		return tooltip;
	}

	/** @return whether the click was inside the list (it is then used up) */
	boolean mouseClicked(double mouseX, double mouseY) {
		if (!this.contains(mouseX, mouseY)) {
			return false;
		}
		int top = this.y - (int) this.scroll;
		boolean scrollbar = this.maxScroll() > 0;
		int rowWidth = this.width - (scrollbar ? 4 : 0);
		for (Row row : this.rows) {
			int rowHeight = row.height();
			if (mouseY >= top && mouseY < top + rowHeight) {
				if (row.header != null) {
					return true;
				}
				int right = this.x + rowWidth - 3;
				for (int i = row.actions.size() - 1; i >= 0; i--) {
					if (mouseX >= right - ACTION_WIDTH && mouseX < right) {
						row.actions.get(i).run().run();
						return true;
					}
					right -= ACTION_WIDTH;
				}
				int starLeft = this.x + 4;
				if (row.star != null && row.onStar != null && mouseX >= starLeft - 2 && mouseX < starLeft + 9) {
					row.onStar.run();
					return true;
				}
				if (row.selectable()) {
					row.onClick.run();
				}
				return true;
			}
			top += rowHeight;
		}
		return true;
	}

	boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
		if (!this.contains(mouseX, mouseY)) {
			return false;
		}
		this.scroll = Math.clamp(this.scroll - scrollY * SCROLL_STEP, 0, this.maxScroll());
		return true;
	}

	/** Moves the keyboard highlight to the next (+1) or previous (−1) row that can be picked. */
	void moveHighlight(int direction) {
		int index = this.highlighted;
		for (int step = 0; step < this.rows.size(); step++) {
			index += direction;
			if (index < 0 || index >= this.rows.size()) {
				return;
			}
			if (this.rows.get(index).selectable()) {
				this.highlighted = index;
				this.scrollTo(index);
				return;
			}
		}
	}

	/**
	 * Picks the highlighted row, or the first that can be picked.
	 *
	 * @return whether there was one
	 */
	boolean pickHighlighted() {
		if (this.highlighted >= 0 && this.highlighted < this.rows.size() && this.rows.get(this.highlighted).selectable()) {
			this.rows.get(this.highlighted).onClick.run();
			return true;
		}
		for (Row row : this.rows) {
			if (row.selectable()) {
				row.onClick.run();
				return true;
			}
		}
		return false;
	}

	private void scrollTo(int index) {
		int top = 0;
		for (int i = 0; i < index; i++) {
			top += this.rows.get(i).height();
		}
		int rowHeight = this.rows.get(index).height();
		if (top < this.scroll) {
			// Show the group header above the first row too.
			this.scroll = index > 0 && this.rows.get(index - 1).header != null ? top - HEADER_HEIGHT : top;
		} else if (top + rowHeight > this.scroll + this.height) {
			this.scroll = top + rowHeight - this.height;
		}
		this.scroll = Math.clamp(this.scroll, 0, this.maxScroll());
	}

	/** The height of all rows, worked out once per {@link #setRows} rather than several times a frame. */
	private int totalHeight() {
		return this.totalHeight;
	}

	private double maxScroll() {
		return Math.max(0, this.totalHeight() - this.height);
	}
}
