package com.alpsbte.pantograph.map.sidebar;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * One row of a {@link SettingsSection}: a label on the left and a control on the right. GUI units;
 * {@code x}/{@code y} is the row's top left corner.
 */
public abstract class SettingRow {

	protected static final int LEFT = 8;
	protected static final int RIGHT = 6;
	protected static final int TEXT = 0xFFE0E0E0;
	protected static final int CONTROL = 0xFF2A3038;
	protected static final int CONTROL_HOVER = 0xFF3A4350;
	protected static final int CONTROL_BORDER = 0xFF5A5F66;
	protected static final int ACCENT = 0xFF4A90E2;

	private final String type;
	private final Component label;

	/** @param type what the map in the browser calls this kind of row: its sidebar.js draws them */
	protected SettingRow(String type, Component label) {
		this.type = type;
		this.label = label;
	}

	/** The row for the map in the browser: {type, label, value}, or null while there is nothing to show. */
	public JsonObject describe() {
		JsonObject json = new JsonObject();
		json.addProperty("type", this.type);
		json.addProperty("label", this.label.getString());
		return json;
	}

	/** Changes the value from the map in the browser: see the rows for what {@code change} means. */
	public abstract void change(int change);

	public int height() {
		return 18;
	}

	public void extract(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
		graphics.text(font, this.label, x + LEFT, y + (this.height() - font.lineHeight) / 2 + 1, TEXT, false);
		this.extractControl(graphics, font, x, y, width, mouseX, mouseY);
	}

	protected abstract void extractControl(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY);

	public abstract void clicked(Font font, int x, int y, int width, double mouseX, double mouseY);

	protected static boolean inside(double mouseX, double mouseY, int left, int top, int right, int bottom) {
		return mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom;
	}

	protected static void box(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom, boolean hovered) {
		graphics.fill(left, top, right, bottom, CONTROL_BORDER);
		graphics.fill(left + 1, top + 1, right - 1, bottom - 1, hovered ? CONTROL_HOVER : CONTROL);
	}

	/** On/off: a checkbox on the right. The whole row is clickable. */
	public static final class Toggle extends SettingRow {
		private static final int SIZE = 11;

		private final BooleanSupplier value;
		private final Consumer<Boolean> setter;

		public Toggle(Component label, BooleanSupplier value, Consumer<Boolean> setter) {
			super("toggle", label);
			this.value = value;
			this.setter = setter;
		}

		@Override
		public JsonObject describe() {
			JsonObject json = super.describe();
			json.addProperty("value", this.value.getAsBoolean());
			return json;
		}

		/** 0: off, else on. */
		@Override
		public void change(int change) {
			this.setter.accept(change != 0);
		}

		@Override
		protected void extractControl(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
			int left = x + width - RIGHT - SIZE;
			int top = y + (this.height() - SIZE) / 2;
			box(graphics, left, top, left + SIZE, top + SIZE, inside(mouseX, mouseY, x, y, x + width, y + this.height()));
			if (this.value.getAsBoolean()) {
				graphics.fill(left + 3, top + 3, left + SIZE - 3, top + SIZE - 3, ACCENT);
			}
		}

		@Override
		public void clicked(Font font, int x, int y, int width, double mouseX, double mouseY) {
			this.change(this.value.getAsBoolean() ? 0 : 1);
		}
	}

	/** A value with − and + buttons on the right. */
	public static final class Stepper extends SettingRow {
		private static final int BUTTON = 11;
		private static final int VALUE_WIDTH = 34;

		private final Supplier<String> value;
		private final Runnable decrease;
		private final Runnable increase;

		public Stepper(Component label, Supplier<String> value, Runnable decrease, Runnable increase) {
			super("stepper", label);
			this.value = value;
			this.decrease = decrease;
			this.increase = increase;
		}

		@Override
		public JsonObject describe() {
			JsonObject json = super.describe();
			json.addProperty("value", this.value.get());
			return json;
		}

		/** Down if negative, else up. */
		@Override
		public void change(int change) {
			(change < 0 ? this.decrease : this.increase).run();
		}

		@Override
		protected void extractControl(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
			int top = y + (this.height() - BUTTON) / 2;
			int plusLeft = x + width - RIGHT - BUTTON;
			int minusLeft = plusLeft - VALUE_WIDTH - BUTTON;
			box(graphics, minusLeft, top, minusLeft + BUTTON, top + BUTTON, inside(mouseX, mouseY, minusLeft, top, minusLeft + BUTTON, top + BUTTON));
			box(graphics, plusLeft, top, plusLeft + BUTTON, top + BUTTON, inside(mouseX, mouseY, plusLeft, top, plusLeft + BUTTON, top + BUTTON));
			int mid = top + BUTTON / 2;
			graphics.fill(minusLeft + 3, mid, minusLeft + BUTTON - 3, mid + 1, TEXT);
			graphics.fill(plusLeft + 3, mid, plusLeft + BUTTON - 3, mid + 1, TEXT);
			graphics.fill(plusLeft + BUTTON / 2, top + 3, plusLeft + BUTTON / 2 + 1, top + BUTTON - 3, TEXT);
			graphics.centeredText(font, this.value.get(), minusLeft + BUTTON + VALUE_WIDTH / 2, y + (this.height() - font.lineHeight) / 2 + 1, TEXT);
		}

		@Override
		public void clicked(Font font, int x, int y, int width, double mouseX, double mouseY) {
			int plusLeft = x + width - RIGHT - BUTTON;
			int minusLeft = plusLeft - VALUE_WIDTH - BUTTON;
			if (mouseX >= plusLeft && mouseX < plusLeft + BUTTON) {
				this.change(1);
			} else if (mouseX >= minusLeft && mouseX < minusLeft + BUTTON) {
				this.change(-1);
			}
		}
	}

	/** One of a few values, with ‹ and › buttons on the right to go through them. */
	public static final class Choice<T> extends SettingRow {
		private static final int BUTTON = 11;
		private static final int VALUE_WIDTH = 58;

		private final T[] values;
		private final java.util.function.Function<T, Component> names;
		private final Supplier<T> value;
		private final Consumer<T> setter;

		public Choice(Component label, T[] values, java.util.function.Function<T, Component> names, Supplier<T> value, Consumer<T> setter) {
			super("choice", label);
			this.values = values;
			this.names = names;
			this.value = value;
			this.setter = setter;
		}

		@Override
		public JsonObject describe() {
			JsonObject json = super.describe();
			json.addProperty("value", this.names.apply(this.value.get()).getString());
			return json;
		}

		/** How many values further, or back. */
		@Override
		public void change(int change) {
			int index = java.util.Arrays.asList(this.values).indexOf(this.value.get());
			this.setter.accept(this.values[Math.floorMod(index + change, this.values.length)]);
		}

		@Override
		protected void extractControl(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
			int top = y + (this.height() - BUTTON) / 2;
			int nextLeft = x + width - RIGHT - BUTTON;
			int previousLeft = nextLeft - VALUE_WIDTH - BUTTON;
			box(graphics, previousLeft, top, previousLeft + BUTTON, top + BUTTON,
					inside(mouseX, mouseY, previousLeft, top, previousLeft + BUTTON, top + BUTTON));
			box(graphics, nextLeft, top, nextLeft + BUTTON, top + BUTTON, inside(mouseX, mouseY, nextLeft, top, nextLeft + BUTTON, top + BUTTON));
			int mid = top + BUTTON / 2;
			for (int i = 0; i < 3; i++) {
				// ‹ and ›: small triangles
				graphics.fill(previousLeft + 4 + i, mid - i, previousLeft + 5 + i, mid + i + 1, TEXT);
				graphics.fill(nextLeft + 6 - i, mid - i, nextLeft + 7 - i, mid + i + 1, TEXT);
			}
			graphics.centeredText(font, this.names.apply(this.value.get()), previousLeft + BUTTON + VALUE_WIDTH / 2,
					y + (this.height() - font.lineHeight) / 2 + 1, TEXT);
		}

		@Override
		public void clicked(Font font, int x, int y, int width, double mouseX, double mouseY) {
			int nextLeft = x + width - RIGHT - BUTTON;
			int previousLeft = nextLeft - VALUE_WIDTH - BUTTON;
			if (mouseX >= nextLeft && mouseX < nextLeft + BUTTON) {
				this.change(1);
			} else if (mouseX >= previousLeft && mouseX < previousLeft + BUTTON) {
				this.change(-1);
			}
		}
	}

	/** A dim line of text, e.g. a status; wrapped to the sidebar's width. Not clickable; no row while the text is null. */
	public static final class Info extends SettingRow {
		/** Text width: the sidebar's content width minus the row margins. */
		private static final int WIDTH = Sidebar.WIDTH - 2 - LEFT - RIGHT;

		private final Supplier<Component> text;
		/** The text last wrapped, and its lines: the sidebar asks for the height several times a frame. */
		private Component wrapped = null;
		private List<FormattedCharSequence> lines = List.of();

		public Info(Supplier<Component> text) {
			super("info", Component.empty());
			this.text = text;
		}

		@Override
		public JsonObject describe() {
			Component text = this.text.get();
			if (text == null) {
				return null;
			}
			JsonObject json = super.describe();
			json.addProperty("value", text.getString());
			return json;
		}

		@Override
		public void change(int change) {}

		/** The text's lines, wrapped again only when the text changed; null while there is no text. */
		private List<FormattedCharSequence> lines(Font font) {
			Component text = this.text.get();
			if (text == null) {
				return null;
			}
			if (!text.equals(this.wrapped)) {
				this.wrapped = text;
				this.lines = font.split(text, WIDTH);
			}
			return this.lines;
		}

		@Override
		public int height() {
			Font font = Minecraft.getInstance().font;
			List<FormattedCharSequence> lines = this.lines(font);
			return lines == null ? 0 : lines.size() * font.lineHeight + 4;
		}

		@Override
		public void extract(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
			List<FormattedCharSequence> lines = this.lines(font);
			if (lines == null) {
				return;
			}
			int top = y + 2;
			for (FormattedCharSequence line : lines) {
				graphics.text(font, line, x + LEFT, top, Sidebar.TEXT_DIM, false);
				top += font.lineHeight;
			}
		}

		@Override
		protected void extractControl(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {}

		@Override
		public void clicked(Font font, int x, int y, int width, double mouseX, double mouseY) {}
	}

	/** Picks one of the four screen corners: a small screen with a clickable square in each corner. */
	public static final class CornerPicker<T> extends SettingRow {
		private static final int SCREEN_WIDTH = 34;
		private static final int SCREEN_HEIGHT = 22;
		private static final int CORNER = 9;

		/** In the order top left, top right, bottom left, bottom right. */
		private final T[] corners;
		private final Supplier<T> value;
		private final Consumer<T> setter;

		public CornerPicker(Component label, T[] corners, Supplier<T> value, Consumer<T> setter) {
			super("corners", label);
			this.corners = corners;
			this.value = value;
			this.setter = setter;
		}

		@Override
		public JsonObject describe() {
			JsonObject json = super.describe();
			json.addProperty("value", java.util.Arrays.asList(this.corners).indexOf(this.value.get()));
			return json;
		}

		/** Which corner, as in {@link #corners}. */
		@Override
		public void change(int change) {
			this.setter.accept(this.corners[Math.floorMod(change, this.corners.length)]);
		}

		@Override
		public int height() {
			return SCREEN_HEIGHT + 6;
		}

		@Override
		protected void extractControl(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
			int left = x + width - RIGHT - SCREEN_WIDTH;
			int top = y + 3;
			graphics.fill(left, top, left + SCREEN_WIDTH, top + SCREEN_HEIGHT, CONTROL_BORDER);
			graphics.fill(left + 1, top + 1, left + SCREEN_WIDTH - 1, top + SCREEN_HEIGHT - 1, CONTROL);
			for (int i = 0; i < 4; i++) {
				int[] r = this.cornerRect(left, top, i);
				boolean selected = this.corners[i].equals(this.value.get());
				boolean hovered = inside(mouseX, mouseY, r[0], r[1], r[2], r[3]);
				graphics.fill(r[0], r[1], r[2], r[3], selected ? ACCENT : hovered ? CONTROL_HOVER + 0x00202020 : CONTROL_BORDER);
			}
		}

		@Override
		public void clicked(Font font, int x, int y, int width, double mouseX, double mouseY) {
			int left = x + width - RIGHT - SCREEN_WIDTH;
			int top = y + 3;
			for (int i = 0; i < 4; i++) {
				int[] r = this.cornerRect(left, top, i);
				// Generous hit areas: each quarter of the little screen.
				int qLeft = i % 2 == 0 ? left : left + SCREEN_WIDTH / 2;
				int qTop = i < 2 ? top : top + SCREEN_HEIGHT / 2;
				if (inside(mouseX, mouseY, qLeft, qTop, qLeft + SCREEN_WIDTH / 2, qTop + SCREEN_HEIGHT / 2)
						|| inside(mouseX, mouseY, r[0], r[1], r[2], r[3])) {
					this.change(i);
					return;
				}
			}
		}

		private int[] cornerRect(int left, int top, int index) {
			int cx = index % 2 == 0 ? left + 3 : left + SCREEN_WIDTH - 3 - CORNER;
			int cy = index < 2 ? top + 3 : top + SCREEN_HEIGHT - 3 - CORNER + 2;
			int h = CORNER - 2;
			return new int[] {cx, cy, cx + CORNER, cy + h};
		}
	}
}
