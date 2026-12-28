package com.alpsbte.pantograph.map.sidebar;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.map.LayerPainter;
import com.alpsbte.pantograph.map.Surroundings;
import com.alpsbte.pantograph.tiles.LayerStack;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.ui.Ui;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * The layers on the map, topmost first, as in an image editor: clicking one shows or hides it, dragging it changes the
 * order, and its cross removes it. Those with nothing to show on screen are dimmed. The button above them opens the
 * menu that adds layers.
 */
public final class LayerSection extends SidebarSection {

	static final String ID = "layer";

	private static final int PADDING = 3;
	private static final int BUTTON_HEIGHT = 16;
	private static final int BUTTON_MARGIN = 6;
	private static final int ROWS_TOP = PADDING + BUTTON_HEIGHT + PADDING;
	private static final int ROW_HEIGHT = LayerPainter.ROW_HEIGHT;
	private static final int GRIP_LEFT = 4;
	private static final int EYE_LEFT = 10;
	private static final int LAYER_LEFT = 24;
	/** Width of the cross's column, on the right. */
	private static final int REMOVE_WIDTH = 14;
	/** How far the mouse has to move for a click to become a drag. */
	private static final int DRAG_THRESHOLD = 3;

	private static final int ROW_HOVER = 0x30FFFFFF;
	private static final int TEXT_OFF = 0xFF80858C;

	private static final String[] GRIP_GLYPH = {"#.#", "...", "#.#", "...", "#.#", "...", "#.#"};

	private final Runnable onAdd;
	private final BooleanSupplier adding;
	private final Surroundings surroundings;
	private final LayerPainter painter;

	/** The layer the mouse button is held on, or null. */
	private MapLayer pressed = null;
	/** Where in its row it is held. */
	private double pressedAt;
	/** Where its row is dragged to, down from the first row's place; NaN while it isn't. */
	private double draggedTo = Double.NaN;

	/**
	 * @param onAdd  opens or closes the menu that adds layers
	 * @param adding whether that is open
	 */
	public LayerSection(Runnable onAdd, BooleanSupplier adding, Surroundings surroundings, LayerPainter painter) {
		super(ID, Component.translatable("pantograph.sidebar.layer"));
		this.onAdd = onAdd;
		this.adding = adding;
		this.surroundings = surroundings;
		this.painter = painter;
	}

	@Override
	public int contentHeight(Font font, int width) {
		// Without layers, a line saying so.
		return ROWS_TOP + Math.max(1, Pantograph.layerStack().entries().size()) * ROW_HEIGHT + PADDING;
	}

	@Override
	public void extractContent(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
		int buttonWidth = width - 2 * BUTTON_MARGIN;
		boolean buttonHovered = Ui.inside(mouseX, mouseY, x + BUTTON_MARGIN, y + PADDING, buttonWidth, BUTTON_HEIGHT);
		Component label = Component.translatable("pantograph.layers.add");
		Ui.button(graphics, font, Component.empty(), x + BUTTON_MARGIN, y + PADDING, buttonWidth, BUTTON_HEIGHT, buttonHovered, true,
				this.adding.getAsBoolean());
		int labelLeft = x + (width - font.width(label) - 11) / 2;
		Ui.glyph(graphics, Ui.PLUS_GLYPH, labelLeft, y + PADDING + (BUTTON_HEIGHT - 7) / 2, Ui.TEXT);
		graphics.text(font, label, labelLeft + 11, y + PADDING + (BUTTON_HEIGHT - font.lineHeight) / 2 + 1, Ui.TEXT, false);

		List<LayerStack.Entry> entries = Pantograph.layerStack().entries();
		int rowsTop = y + ROWS_TOP;
		if (entries.isEmpty()) {
			graphics.centeredText(font, Component.translatable("pantograph.layers.empty"), x + width / 2,
					rowsTop + (ROW_HEIGHT - font.lineHeight) / 2, Sidebar.TEXT_DIM);
			return;
		}
		// The others make room where a dragged one would go.
		int dropAt = this.dragging() ? this.dropIndex() : -1;
		LayerStack.Entry dragged = null;
		int place = 0;
		for (LayerStack.Entry entry : entries) {
			if (this.dragging() && entry.layer().equals(this.pressed)) {
				dragged = entry;
				continue;
			}
			if (place == dropAt) {
				place++;
			}
			this.extractRow(graphics, font, entry, x, rowsTop + place * ROW_HEIGHT, width, false, this.dragging() ? -1 : mouseX, mouseY);
			place++;
		}
		if (dragged != null) {
			int top = rowsTop + (int) Math.round(this.draggedTo);
			graphics.fill(x, top, x + width, top + ROW_HEIGHT, Ui.SELECTED);
			this.extractRow(graphics, font, dragged, x, top, width, true, -1, -1);
		}
	}

	private void extractRow(GuiGraphicsExtractor graphics, Font font, LayerStack.Entry entry, int x, int top, int width, boolean dragged,
			int mouseX, int mouseY) {
		boolean visible = entry.visible();
		boolean shows = this.surroundings.shows(entry.layer());
		boolean hovered = Ui.inside(mouseX, mouseY, x, top, width, ROW_HEIGHT);
		boolean removeHovered = hovered && onRemove(x, width, mouseX);
		if (hovered) {
			graphics.fill(x, top, x + width, top + ROW_HEIGHT, ROW_HOVER);
		}
		int glyphTop = top + (ROW_HEIGHT - 7) / 2;
		Ui.glyph(graphics, GRIP_GLYPH, x + GRIP_LEFT, glyphTop, dragged ? Ui.TEXT : hovered ? Ui.TEXT_DIM : Ui.TEXT_DISABLED);
		Ui.glyph(graphics, visible ? Ui.EYE_GLYPH : Ui.EYE_CLOSED_GLYPH, x + EYE_LEFT, glyphTop, visible ? Ui.TEXT_SOFT : TEXT_OFF);
		Ui.glyphCentered(graphics, Ui.DELETE_GLYPH, x + width - REMOVE_WIDTH, top, REMOVE_WIDTH, ROW_HEIGHT,
				removeHovered ? Ui.DANGER : hovered ? Ui.TEXT_DIM : Ui.TEXT_DISABLED);
		boolean on = visible && shows;
		Component hidden = this.painter.draw(graphics, font, entry.layer(), false, x + LAYER_LEFT, top, width - LAYER_LEFT - REMOVE_WIDTH,
				on ? Ui.TEXT : TEXT_OFF, on ? Sidebar.TEXT_DIM : Ui.TEXT_DISABLED);
		if (hovered) {
			Component tooltip = removeHovered ? Component.translatable("pantograph.layers.remove")
					: mouseX < x + EYE_LEFT ? Component.translatable("pantograph.layers.drag")
					: mouseX < x + LAYER_LEFT ? Component.translatable(visible ? "pantograph.layers.hide" : "pantograph.layers.show")
					// Also why it is dimmed though it isn't hidden.
					: Ui.withHint(hidden, shows ? null : Component.translatable("pantograph.layers.nothing_here"));
			if (tooltip != null) {
				Ui.tooltip(graphics, font, tooltip, mouseX, mouseY);
			}
		}
	}

	private static boolean onRemove(int x, int width, double mouseX) {
		return mouseX >= x + width - REMOVE_WIDTH;
	}

	@Override
	public void contentClicked(Font font, int x, int y, int width, double mouseX, double mouseY, int button) {
		if (button != InputConstants.MOUSE_BUTTON_LEFT) {
			return;
		}
		if (Ui.inside(mouseX, mouseY, x + BUTTON_MARGIN, y + PADDING, width - 2 * BUTTON_MARGIN, BUTTON_HEIGHT)) {
			this.onAdd.run();
			return;
		}
		List<LayerStack.Entry> entries = Pantograph.layerStack().entries();
		int index = (int) Math.floor((mouseY - y - ROWS_TOP) / ROW_HEIGHT);
		if (index < 0 || index >= entries.size()) {
			return;
		}
		MapLayer layer = entries.get(index).layer();
		if (onRemove(x, width, mouseX)) {
			Pantograph.layerStack().remove(layer);
		} else {
			this.pressed = layer;
			this.pressedAt = mouseY - y - ROWS_TOP - index * ROW_HEIGHT;
		}
	}

	@Override
	public void contentDragged(int y, double mouseY) {
		int index = this.pressedIndex();
		if (index < 0) {
			return;
		}
		double top = mouseY - y - ROWS_TOP - this.pressedAt;
		if (this.dragging() || Math.abs(top - index * ROW_HEIGHT) >= DRAG_THRESHOLD) {
			this.draggedTo = Math.clamp(top, 0, (Pantograph.layerStack().entries().size() - 1) * ROW_HEIGHT);
		}
	}

	@Override
	public void contentReleased(boolean cancelled) {
		int index = this.pressedIndex();
		if (index >= 0 && !cancelled) {
			if (this.dragging()) {
				Pantograph.layerStack().move(this.pressed, this.dropIndex());
			} else {
				Pantograph.layerStack().setVisible(this.pressed, !Pantograph.layerStack().entries().get(index).visible());
			}
		}
		this.pressed = null;
		this.draggedTo = Double.NaN;
	}

	private boolean dragging() {
		return !Double.isNaN(this.draggedTo);
	}

	private int dropIndex() {
		return (int) Math.round(this.draggedTo / ROW_HEIGHT);
	}

	/** Where the pressed layer is in the stack, or -1. */
	private int pressedIndex() {
		return this.pressed == null ? -1 : Pantograph.layerStack().indexOf(this.pressed);
	}
}
