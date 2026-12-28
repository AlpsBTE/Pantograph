package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.tiles.LayerCategory;
import com.alpsbte.pantograph.tiles.LayerGroups;
import com.alpsbte.pantograph.tiles.LayerNames;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.ui.ItemList;
import com.alpsbte.pantograph.ui.Ui;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The menu that adds layers to the map, beside the sidebar: a search, buttons for the categories, and every dataset there
 * is, by place. What has imagery where the player is comes first; other countries follow, the nearest first, folded up. It
 * stays open, so several can be added. While its search field is focused, it takes every key. GUI units.
 */
public final class LayerPanel {

	public static final int PREFERRED_WIDTH = 280;
	public static final int PREFERRED_HEIGHT = 270;

	private static final int PADDING = 5;
	private static final int FIELD_HEIGHT = 16;
	private static final int CHIP_HEIGHT = 14;
	private static final int CHIP_GAP = 3;
	private static final int CHIP_PADDING = 5;
	private static final int CHIPS_TOP = PADDING + FIELD_HEIGHT + 4;

	/** A button that lists just one category, or all (null). */
	private record Chip(LayerCategory category, Component title, int left, int top, int width) {}

	private final Font font;
	private final Surroundings surroundings;
	private final LayerPainter painter;
	private final EditBox search;
	private final ItemList list = new ItemList();
	private boolean open = false;
	/** The only one listed, or null for all. */
	private LayerCategory category = null;
	/** Countries of the folded groups that were opened. */
	private final Set<String> unfolded = new HashSet<>();
	/** What the rows in the list were made from. */
	private List<Object> listed = null;
	private int x;
	private int y;
	private int width;
	private int height;

	LayerPanel(Font font, Surroundings surroundings, LayerPainter painter) {
		this.font = font;
		this.surroundings = surroundings;
		this.painter = painter;
		this.search = new EditBox(font, 0, 0, 100, FIELD_HEIGHT, Component.empty());
		this.search.setHint(Component.translatable("pantograph.layers.search_hint").withStyle(ChatFormatting.DARK_GRAY));
		this.list.setEmptyText(Component.translatable("pantograph.commands.empty.search"));
	}

	public boolean isOpen() {
		return this.open;
	}

	public void open() {
		this.open = true;
		this.search.setValue("");
		this.category = null;
		this.unfolded.clear();
	}

	public void close() {
		this.open = false;
		this.search.setFocused(false);
	}

	public void setBounds(int x, int y, int width, int height) {
		this.x = x;
		this.y = y;
		this.width = width;
		this.height = height;
	}

	/** Where it is: {x, y, width, height}. */
	public int[] bounds() {
		return new int[] {this.x, this.y, this.width, this.height};
	}

	public boolean contains(double mouseX, double mouseY) {
		return this.open && Ui.inside(mouseX, mouseY, this.x, this.y, this.width, this.height);
	}

	public void extract(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		List<Chip> chips = this.chips();
		int listTop = chips.getLast().top() + CHIP_HEIGHT + PADDING;
		graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, Ui.BACKGROUND);
		graphics.outline(this.x, this.y, this.width, this.height, Ui.BORDER);
		graphics.fill(this.x + 1, this.y + 1, this.x + this.width - 1, listTop - 1, Ui.HEADER);
		graphics.fill(this.x + 1, listTop - 1, this.x + this.width - 1, listTop, Ui.SEPARATOR);

		this.search.setPosition(this.x + PADDING, this.y + PADDING);
		this.search.setWidth(this.closeLeft() - 2 - this.search.getX());
		this.search.extractRenderState(graphics, mouseX, mouseY, partialTick);
		Component closeTooltip = Ui.closeButton(graphics, this.closeLeft(), this.y + PADDING, FIELD_HEIGHT, mouseX, mouseY);
		if (closeTooltip != null) {
			Ui.tooltip(graphics, this.font, closeTooltip, mouseX, mouseY);
		}

		for (Chip chip : chips) {
			boolean selected = chip.category() == this.category;
			boolean hovered = Ui.inside(mouseX, mouseY, chip.left(), chip.top(), chip.width(), CHIP_HEIGHT);
			Ui.box(graphics, chip.left(), chip.top(), chip.width(), CHIP_HEIGHT, selected ? Ui.ACCENT : Ui.BORDER,
					selected ? Ui.SELECTED : hovered ? Ui.CONTROL_HOVER : Ui.CONTROL);
			graphics.text(this.font, chip.title(), chip.left() + CHIP_PADDING, chip.top() + (CHIP_HEIGHT - this.font.lineHeight) / 2 + 1,
					selected || hovered ? Ui.TEXT : Ui.TEXT_SOFT, false);
		}

		this.updateRows();
		this.list.extract(graphics, this.font, this.x + 1, listTop, this.width - 2, this.y + this.height - 1 - listTop, mouseX, mouseY);
	}

	/** Finds the layers to list again when something about them has changed. In another country, the list starts at the top again. */
	private void updateRows() {
		List<LayerGroups.Group> groups = this.surroundings.groups();
		String search = this.search.getValue();
		List<Object> listed = Arrays.asList(groups, search, this.category, Set.copyOf(this.unfolded), Pantograph.layerStack().entries());
		if (!listed.equals(this.listed)) {
			this.listed = listed;
			String here = groups.stream().filter(LayerGroups.Group::isHere).map(LayerGroups.Group::country).findFirst().orElse("");
			this.list.setRows(this.rows(LayerGroups.find(groups, search, this.category, LayerNames.GAME)), Arrays.asList(search, this.category, here));
		}
	}

	/** "All", then every category that has layers; in several lines if they don't fit in one. */
	private List<Chip> chips() {
		List<LayerCategory> categories = new ArrayList<>(Pantograph.layers().categories());
		categories.addFirst(null);
		List<Chip> chips = new ArrayList<>();
		int left = this.x + PADDING;
		int top = this.y + CHIPS_TOP;
		for (LayerCategory each : categories) {
			Component title = Component.translatable("pantograph.layers.category." + (each == null ? "all" : each.key()));
			int width = this.font.width(title) + 2 * CHIP_PADDING;
			if (left + width > this.x + this.width - PADDING && !chips.isEmpty()) {
				left = this.x + PADDING;
				top += CHIP_HEIGHT + CHIP_GAP;
			}
			chips.add(new Chip(each, title, left, top, width));
			left += width + CHIP_GAP;
		}
		return chips;
	}

	private int closeLeft() {
		return this.x + this.width - 2 - FIELD_HEIGHT;
	}

	private boolean onClose(double mouseX, double mouseY) {
		return Ui.inside(mouseX, mouseY, this.closeLeft(), this.y + PADDING, FIELD_HEIGHT, FIELD_HEIGHT);
	}

	/** The groups' titles, and the layers of those that are open: in a search, all are. */
	private List<ItemList.Row> rows(List<LayerGroups.Group> groups) {
		List<ItemList.Row> rows = new ArrayList<>();
		for (LayerGroups.Group group : groups) {
			Component title = Component.literal(group.title(LayerNames.GAME));
			boolean folds = group.kind().folded() && this.search.getValue().isBlank();
			boolean open = !folds || this.unfolded.contains(group.country());
			if (folds) {
				rows.add(ItemList.Row.section(title, Component.literal(Integer.toString(group.layers().size())), Ui.TEXT_DISABLED, open, () -> {
					if (!this.unfolded.remove(group.country())) {
						this.unfolded.add(group.country());
					}
				}));
			} else {
				String away = group.away(LayerNames.GAME);
				rows.add(ItemList.Row.section(title, Component.literal(away), group.isHere() ? Ui.ACCENT : Ui.TEXT_DIM, null, null));
			}
			if (group.layers().isEmpty()) {
				rows.add(ItemList.Row.note(Component.translatable("pantograph.layers.none_here").getString()));
			}
			if (open) {
				group.layers().forEach(layer -> rows.add(this.row(layer, group.saysPlace())));
			}
		}
		return rows;
	}

	private ItemList.Row row(MapLayer layer, boolean underPlace) {
		boolean added = Pantograph.layerStack().contains(layer);
		ItemList.Row row = ItemList.Row.tall(LayerPainter.ROW_HEIGHT, (graphics, font, x, top, width) ->
				this.painter.draw(graphics, font, layer, underPlace, x, top, width, Ui.TEXT, Ui.TEXT_DIM), () -> {
			if (added) {
				Pantograph.layerStack().remove(layer);
			} else {
				Pantograph.layerStack().add(layer);
			}
		});
		boolean favorite = Pantograph.isFavorite(layer);
		row.star = favorite;
		row.onStar = () -> Pantograph.setFavorite(layer, !favorite);
		row.glyph = added ? Ui.CHECK_GLYPH : Ui.PLUS_GLYPH;
		row.glyphColor = added ? Ui.ACCENT : Ui.TEXT_SOFT;
		row.tooltip = added ? Component.translatable("pantograph.layers.remove") : null;
		row.onlyIfHighlighted = added;
		return row;
	}

	// Input

	/** @return whether the click was inside the panel (it is then used up) */
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		boolean inside = this.contains(event.x(), event.y());
		if (!inside) {
			// Clicking the map leaves the text field (the panel stays open).
			this.search.setFocused(false);
			return false;
		}
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			return true;
		}
		if (this.search.isMouseOver(event.x(), event.y())) {
			this.search.setFocused(true);
			this.search.mouseClicked(event, doubleClick);
		} else if (this.onClose(event.x(), event.y())) {
			this.close();
		} else if (!this.list.mouseClicked(event.x(), event.y())) {
			for (Chip chip : this.chips()) {
				if (Ui.inside(event.x(), event.y(), chip.left(), chip.top(), chip.width(), CHIP_HEIGHT)) {
					this.category = chip.category();
				}
			}
		}
		return true;
	}

	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return this.contains(event.x(), event.y()) && this.search.mouseDragged(event, dx, dy);
	}

	public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
		if (!this.contains(mouseX, mouseY)) {
			return false;
		}
		this.list.mouseScrolled(mouseX, mouseY, scrollY);
		return true;
	}

	/** @return whether the panel used the key */
	public boolean keyPressed(KeyEvent event) {
		if (!this.open) {
			return false;
		}
		if (event.key() == InputConstants.KEY_ESCAPE) {
			this.close();
			return true;
		}
		if (!this.search.isFocused()) {
			return false;
		}
		switch (event.key()) {
			case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER, InputConstants.KEY_TAB -> this.list.pickHighlighted();
			case InputConstants.KEY_UP -> this.list.moveHighlight(-1);
			case InputConstants.KEY_DOWN -> this.list.moveHighlight(1);
			default -> this.search.keyPressed(event);
		}
		// Everything is typing, not map controls.
		return true;
	}

	public boolean charTyped(CharacterEvent event) {
		return this.open && this.search.isFocused() && this.search.charTyped(event);
	}
}
