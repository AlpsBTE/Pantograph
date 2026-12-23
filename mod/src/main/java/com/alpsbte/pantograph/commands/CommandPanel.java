package com.alpsbte.pantograph.commands;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.selection.WorldEditSelection;
import com.alpsbte.pantograph.server.Selections;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The WorldEdit panel, dropping down from the map's toolbar, with three tabs:
 * <ul>
 * <li><b>Run</b>: pick a command (set, replace, line, ...) and a pattern (favourite and saved patterns, WorldEdit's
 * completions, all blocks), then run it or save it;</li>
 * <li><b>Commands</b>: the saved commands; favourites are also in the map's right-click menu;</li>
 * <li><b>Patterns</b>: the saved patterns, offered first when picking one.</li>
 * </ul>
 * Saved items are renamed, changed and deleted in an editor inside the panel. Its text fields take every key
 * while focused, so typing doesn't move the map. GUI units.
 */
public final class CommandPanel {

	public enum Tab {
		RUN, COMMANDS, PATTERNS;

		Component title() {
			return Component.translatable("pantograph.commands.tab." + this.name().toLowerCase(java.util.Locale.ROOT));
		}
	}

	private enum Kind { COMMAND, PATTERN }

	/** An item being edited, or a new one ({@code item} null). Saving or leaving it goes back to {@code returnTo}. */
	private record Editor(Kind kind, CommandLibrary.Item item, Tab returnTo) {}

	/** A clickable area of the last frame. */
	private record Hit(int left, int top, int width, int height, Runnable action) {}

	public static final int PREFERRED_WIDTH = 420;
	public static final int PREFERRED_HEIGHT = 250;

	private static final int TAB_HEIGHT = 20;
	private static final int PADDING = 6;
	private static final int FIELD_HEIGHT = 16;
	private static final int LEFT_COLUMN = 84;
	private static final int OPERATION_HEIGHT = 15;
	private static final int FOOTER = 26;
	private static final int BUTTON_HEIGHT = 16;
	private static final int MIN_LABEL_WIDTH = 50;
	/** The labels in front of the text fields. */
	private static final List<String> FIELD_LABELS = List.of("pattern_label", "replace_label", "with_label", "thickness", "name", "command");
	private static final long DELETE_CONFIRM_MILLIS = 3_000;

	// Kept between openings of the map.
	private static boolean open = false;
	private static Tab tab = Tab.RUN;
	private static WorldEditOperation operation = WorldEditOperation.SET;
	/** The last block rows of the suggestions, and what they were built for. */
	private List<ItemList.Row> blockRows = List.of();
	private List<Object> blockRowsKey;
	private static String patternText = "";
	private static String maskText = "";
	private static int thickness = 0;
	private static String commandSearch = "";
	private static String patternSearch = "";

	private final Font font;
	/** Width of the column of field labels: the widest one in the current language. */
	private final int labelWidth;
	private final EditBox patternField;
	private final EditBox maskField;
	private final EditBox searchField;
	private final EditBox nameField;
	private final EditBox textField;
	private final ItemList list = new ItemList();
	private final ServerCompletions completions = new ServerCompletions();

	private Editor editor = null;
	private boolean editorFavorite = false;
	private EditBox focused = null;
	/** The text field the suggestion list fills: the last focused one that takes a pattern or command. */
	private EditBox completing;
	/** The item whose delete button was clicked once, until when a second click deletes it. */
	private CommandLibrary.Item deleteArmed = null;
	private long deleteArmedUntil = 0;

	private int x;
	private int y;
	private int width;
	private int height;
	private final List<Hit> hits = new ArrayList<>();
	private final List<EditBox> visibleFields = new ArrayList<>();
	private Component tooltip = null;

	public CommandPanel(Font font) {
		this.font = font;
		this.labelWidth = FIELD_LABELS.stream().mapToInt(label -> font.width(Component.translatable("pantograph.commands." + label)) + 4)
				.reduce(MIN_LABEL_WIDTH, Math::max);
		this.patternField = this.field("pantograph.commands.pattern_hint", patternText, value -> patternText = value);
		this.maskField = this.field("pantograph.commands.mask_hint", maskText, value -> maskText = value);
		this.searchField = this.field("pantograph.commands.search_hint", "", value -> {
			if (tab == Tab.PATTERNS) {
				patternSearch = value;
			} else {
				commandSearch = value;
			}
		});
		this.nameField = this.field("pantograph.commands.name_hint", "", value -> {});
		this.textField = this.field("", "", value -> {});
		this.completing = this.patternField;
		this.syncSearchField();
	}

	private EditBox field(String hintKey, String value, java.util.function.Consumer<String> responder) {
		EditBox box = new EditBox(this.font, 0, 0, 100, FIELD_HEIGHT, Component.empty());
		box.setMaxLength(512);
		box.setValue(value);
		box.setResponder(responder);
		if (!hintKey.isEmpty()) {
			box.setHint(Component.translatable(hintKey).withStyle(ChatFormatting.DARK_GRAY));
		}
		return box;
	}

	// Opening and closing

	public static boolean isOpen() {
		return open;
	}

	public void toggle() {
		if (open) {
			this.close();
		} else {
			this.open(tab);
		}
	}

	public void open(Tab which) {
		open = true;
		this.editor = null;
		this.switchTab(which);
	}

	public void close() {
		open = false;
		this.editor = null;
		this.focus(null);
	}

	private void switchTab(Tab which) {
		tab = which;
		this.editor = null;
		this.syncSearchField();
		this.focus(which == Tab.RUN ? this.runTarget() : null);
	}

	private void syncSearchField() {
		String value = tab == Tab.PATTERNS ? patternSearch : commandSearch;
		if (!this.searchField.getValue().equals(value)) {
			this.searchField.setValue(value);
		}
	}

	/** Whether a text field takes the keyboard. */
	public boolean typing() {
		return open && this.focused != null;
	}

	private void focus(EditBox box) {
		if (this.focused != null && this.focused != box) {
			this.focused.setFocused(false);
		}
		this.focused = box;
		if (box != null) {
			box.setFocused(true);
			if (box == this.patternField || box == this.maskField || box == this.textField) {
				this.completing = box;
			}
		}
	}

	// Layout and drawing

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
		return open && Ui.inside(mouseX, mouseY, this.x, this.y, this.width, this.height);
	}

	public void extract(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (!open || this.height < 80) {
			return;
		}
		this.hits.clear();
		this.visibleFields.clear();
		this.tooltip = null;
		if (this.deleteArmed != null && System.currentTimeMillis() > this.deleteArmedUntil) {
			this.deleteArmed = null;
		}

		graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, Ui.BACKGROUND);
		graphics.outline(this.x, this.y, this.width, this.height, Ui.BORDER);
		this.extractTabs(graphics, mouseX, mouseY);

		int bodyTop = this.y + TAB_HEIGHT;
		if (this.editor != null) {
			this.extractEditor(graphics, bodyTop, mouseX, mouseY);
		} else if (tab == Tab.RUN) {
			this.extractRun(graphics, bodyTop, mouseX, mouseY);
		} else {
			this.extractSaved(graphics, bodyTop, mouseX, mouseY);
		}

		for (EditBox box : this.visibleFields) {
			box.extractRenderState(graphics, mouseX, mouseY, partialTick);
		}
		if (this.tooltip != null) {
			Ui.tooltip(graphics, this.font, this.tooltip, mouseX, mouseY);
		}
	}

	private void extractTabs(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		graphics.fill(this.x + 1, this.y + 1, this.x + this.width - 1, this.y + TAB_HEIGHT, Ui.HEADER);
		graphics.fill(this.x + 1, this.y + TAB_HEIGHT - 1, this.x + this.width - 1, this.y + TAB_HEIGHT, Ui.SEPARATOR);
		int left = this.x + 1;
		for (Tab each : Tab.values()) {
			Component title = each.title();
			int tabWidth = this.font.width(title) + 16;
			boolean active = each == tab;
			boolean hovered = Ui.inside(mouseX, mouseY, left, this.y + 1, tabWidth, TAB_HEIGHT - 1);
			if (active) {
				graphics.fill(left, this.y + 1, left + tabWidth, this.y + TAB_HEIGHT, Ui.BACKGROUND);
				graphics.fill(left, this.y + TAB_HEIGHT - 2, left + tabWidth, this.y + TAB_HEIGHT, Ui.ACCENT);
			} else if (hovered) {
				graphics.fill(left, this.y + 1, left + tabWidth, this.y + TAB_HEIGHT - 1, Ui.HOVER);
			}
			graphics.text(this.font, title, left + 8, this.y + (TAB_HEIGHT - this.font.lineHeight) / 2 + 1,
					active ? Ui.TEXT : Ui.TEXT_DIM, false);
			this.hits.add(new Hit(left, this.y + 1, tabWidth, TAB_HEIGHT - 1, () -> this.switchTab(each)));
			left += tabWidth;
		}
		// Close, top right.
		int size = TAB_HEIGHT - 2;
		int closeLeft = this.x + this.width - 1 - size;
		boolean hovered = Ui.inside(mouseX, mouseY, closeLeft, this.y + 1, size, size);
		if (hovered) {
			graphics.fill(closeLeft, this.y + 1, closeLeft + size, this.y + 1 + size, Ui.HOVER);
			this.tooltip = Component.translatable("pantograph.commands.close").append(Component.literal(" (Esc)").withStyle(ChatFormatting.GRAY));
		}
		Ui.glyphCentered(graphics, Ui.DELETE_GLYPH, closeLeft, this.y + 1, size, size, hovered ? Ui.TEXT : Ui.TEXT_DIM);
		this.hits.add(new Hit(closeLeft, this.y + 1, size, size, this::close));
	}

	// Run tab

	private void extractRun(GuiGraphicsExtractor graphics, int bodyTop, int mouseX, int mouseY) {
		int footerTop = this.y + this.height - FOOTER;

		// Left: the commands. Where the panel is low, without the header and in tighter rows.
		int count = WorldEditOperation.values().length;
		boolean header = footerTop - bodyTop - 16 >= count * OPERATION_HEIGHT;
		int top = header ? bodyTop + 16 : bodyTop + 2;
		int rowHeight = Math.clamp((footerTop - top - 2) / count, this.font.lineHeight + 2, OPERATION_HEIGHT);
		if (header) {
			graphics.text(this.font, Component.translatable("pantograph.commands.command_header"), this.x + PADDING, bodyTop + 5, Ui.TEXT_DIM, false);
		}
		for (WorldEditOperation each : WorldEditOperation.values()) {
			Component reason = WorldEditCommands.unavailableReason("/" + each.node());
			boolean selected = each == operation;
			boolean hovered = Ui.inside(mouseX, mouseY, this.x + 1, top, LEFT_COLUMN - 1, rowHeight);
			if (selected) {
				graphics.fill(this.x + 1, top, this.x + LEFT_COLUMN, top + rowHeight, Ui.SELECTED);
			} else if (hovered) {
				graphics.fill(this.x + 1, top, this.x + LEFT_COLUMN, top + rowHeight, Ui.HOVER);
			}
			graphics.text(this.font, Component.translatable(each.translationKey()), this.x + PADDING + 2,
					top + (rowHeight - this.font.lineHeight) / 2 + 1, reason != null ? Ui.TEXT_DISABLED : Ui.TEXT, false);
			if (hovered) {
				// The command's syntax (first line) in white, the description under it in grey.
				String[] lines = Component.translatable(each.translationKey() + ".tooltip").getString().split("\n", 2);
				Component description = lines.length < 2 ? Component.literal(lines[0]) : Component.literal(lines[0] + "\n")
						.append(Component.literal(lines[1]).withStyle(ChatFormatting.GRAY));
				this.tooltip = reason == null ? description : description.copy().append("\n").append(reason.copy().withStyle(ChatFormatting.RED));
			}
			this.hits.add(new Hit(this.x + 1, top, LEFT_COLUMN - 1, rowHeight, () -> this.selectOperation(each)));
			top += rowHeight;
		}
		// Below them: a warning if the selection doesn't suit the command; in the tooltip of Run if there's no room.
		Component hint = this.selectionHint();
		int hintHeight = hint == null ? 0 : this.font.split(hint, LEFT_COLUMN - PADDING - 4).size() * this.font.lineHeight;
		if (hint != null && top + 6 + hintHeight <= footerTop) {
			graphics.textWithWordWrap(this.font, hint, this.x + PADDING, top + 6, LEFT_COLUMN - PADDING - 4, Ui.WARNING, false);
		}
		graphics.fill(this.x + LEFT_COLUMN, bodyTop, this.x + LEFT_COLUMN + 1, footerTop, Ui.SEPARATOR);

		// Right: the pattern (and mask, thickness), and the list to pick from.
		int left = this.x + LEFT_COLUMN + 1 + PADDING;
		int right = this.x + this.width - PADDING;
		int rowTop = bodyTop + PADDING;
		if (operation.hasMask()) {
			this.label(graphics, "pantograph.commands.replace_label", left, rowTop);
			this.placeField(this.maskField, left + this.labelWidth, rowTop, right - left - this.labelWidth - 20);
			rowTop += FIELD_HEIGHT + 4;
		}
		this.label(graphics, operation.hasMask() ? "pantograph.commands.with_label" : "pantograph.commands.pattern_label", left, rowTop);
		this.placeField(this.patternField, left + this.labelWidth, rowTop, right - left - this.labelWidth - 20);
		this.extractSavePatternStar(graphics, right - 16, rowTop, mouseX, mouseY);
		rowTop += FIELD_HEIGHT + 4;
		if (operation.hasThickness()) {
			this.label(graphics, "pantograph.commands.thickness", left, rowTop);
			this.extractStepper(graphics, left + this.labelWidth, rowTop + 2, mouseX, mouseY);
			rowTop += FIELD_HEIGHT + 2;
		}

		EditBox target = this.runTarget();
		String prefix = target == this.maskField ? "//replace " : "//set ";
		this.list.setRows(this.suggestionRows(target, prefix, true, false), target);
		this.list.setEmptyText(Component.translatable("pantograph.commands.empty.search"));
		this.list.extract(graphics, this.font, left - PADDING, rowTop + 2, right - left + PADDING * 2 - 1, footerTop - rowTop - 3, mouseX, mouseY);

		// Footer: the command as it will be sent, Save and Run.
		graphics.fill(this.x + 1, footerTop, this.x + this.width - 1, footerTop + 1, Ui.SEPARATOR);
		String command = this.composedCommand();
		Component runLabel = Component.translatable("pantograph.commands.run");
		Component saveLabel = Component.translatable("pantograph.commands.save_command");
		int buttonTop = footerTop + (FOOTER - BUTTON_HEIGHT) / 2;
		int runWidth = Math.max(50, Ui.buttonWidth(this.font, runLabel));
		int runLeft = this.x + this.width - PADDING - runWidth;
		int saveWidth = Ui.buttonWidth(this.font, saveLabel);
		int saveLeft = runLeft - 4 - saveWidth;
		Component reason = this.runReason();
		this.button(graphics, saveLabel, saveLeft, buttonTop, saveWidth, patternText.isBlank()
				? Component.translatable("pantograph.commands.needs_pattern") : null,
				Component.translatable("pantograph.commands.save_command.tooltip"), false, mouseX, mouseY, this::saveComposed);
		Component runTooltip = Component.translatable("pantograph.commands.run.tooltip", command);
		if (hint != null) {
			runTooltip = runTooltip.copy().append("\n").append(hint.copy().withStyle(ChatFormatting.YELLOW));
		}
		this.button(graphics, runLabel, runLeft, buttonTop, runWidth, reason, runTooltip, true, mouseX, mouseY, this::runComposed);
		graphics.text(this.font, Ui.fit(this.font, command, saveLeft - this.x - 2 * PADDING), this.x + PADDING,
				footerTop + (FOOTER - this.font.lineHeight) / 2 + 1, patternText.isBlank() ? Ui.TEXT_DIM : Ui.TEXT_SOFT, false);
	}

	private void selectOperation(WorldEditOperation each) {
		operation = each;
		if (!each.hasMask() && this.completing == this.maskField) {
			this.completing = this.patternField;
		}
		this.focus(this.completing);
	}

	/** Why the selection may not suit the command (e.g. {@code //line} on a poly selection), or null. */
	private Component selectionHint() {
		Message.Shape needed = operation.requiredShape();
		Message.Shape shape = WorldEditSelection.current().shape();
		if (needed == null || shape == Message.Shape.NONE || shape == Message.Shape.UNKNOWN || shape == needed) {
			return null;
		}
		return Component.translatable("pantograph.commands.needs_shape." + needed.name().toLowerCase(java.util.Locale.ROOT));
	}

	/** A star after the pattern field: saves the pattern; filled if it already is saved (then edits it). */
	private void extractSavePatternStar(GuiGraphicsExtractor graphics, int left, int top, int mouseX, int mouseY) {
		CommandLibrary.Pattern saved = this.savedPattern(patternText);
		boolean hovered = Ui.inside(mouseX, mouseY, left, top, 16, FIELD_HEIGHT);
		boolean enabled = !patternText.isBlank();
		Ui.box(graphics, left, top, 16, FIELD_HEIGHT, hovered && enabled ? Ui.CONTROL_HOVER : Ui.CONTROL);
		int color = saved != null ? (saved.favorite ? Ui.STAR : Ui.TEXT_SOFT) : enabled ? (hovered ? Ui.STAR_OFF_HOVER : Ui.TEXT_DIM) : Ui.TEXT_DISABLED;
		Ui.glyphCentered(graphics, Ui.STAR_GLYPH, left, top, 16, FIELD_HEIGHT, color);
		if (hovered) {
			this.tooltip = saved != null
					? Component.translatable("pantograph.commands.saved_pattern", saved.displayName())
					: Component.translatable("pantograph.commands.save_pattern");
		}
		if (enabled) {
			this.hits.add(new Hit(left, top, 16, FIELD_HEIGHT, () -> {
				if (saved != null) {
					this.openEditor(Kind.PATTERN, saved, saved.name, saved.pattern, saved.favorite, Tab.RUN);
				} else {
					this.openEditor(Kind.PATTERN, null, "", patternText.strip(), false, Tab.RUN);
				}
			}));
		}
	}

	/** − value + for the thickness of a line or curve. */
	private void extractStepper(GuiGraphicsExtractor graphics, int left, int top, int mouseX, int mouseY) {
		int size = 12;
		int valueWidth = 24;
		boolean minusHovered = Ui.inside(mouseX, mouseY, left, top, size, size);
		boolean plusHovered = Ui.inside(mouseX, mouseY, left + size + valueWidth, top, size, size);
		Ui.box(graphics, left, top, size, size, minusHovered ? Ui.CONTROL_HOVER : Ui.CONTROL);
		Ui.box(graphics, left + size + valueWidth, top, size, size, plusHovered ? Ui.CONTROL_HOVER : Ui.CONTROL);
		graphics.fill(left + 3, top + size / 2, left + size - 3, top + size / 2 + 1, Ui.TEXT);
		int plusLeft = left + size + valueWidth;
		graphics.fill(plusLeft + 3, top + size / 2, plusLeft + size - 3, top + size / 2 + 1, Ui.TEXT);
		graphics.fill(plusLeft + size / 2, top + 3, plusLeft + size / 2 + 1, top + size - 3, Ui.TEXT);
		graphics.centeredText(this.font, String.valueOf(thickness), left + size + valueWidth / 2, top + 2, Ui.TEXT);
		this.hits.add(new Hit(left, top, size, size, () -> thickness = Math.max(0, thickness - 1)));
		this.hits.add(new Hit(plusLeft, top, size, size, () -> thickness = Math.min(WorldEditOperation.MAX_THICKNESS, thickness + 1)));
		if (Ui.inside(mouseX, mouseY, left, top, 2 * size + valueWidth, size)) {
			this.tooltip = Component.translatable("pantograph.commands.thickness.tooltip");
		}
	}

	private String composedCommand() {
		return operation.command(maskText, patternText, thickness);
	}

	/** Why the composed command can't run, or null if it can. */
	private Component runReason() {
		if (patternText.isBlank()) {
			return Component.translatable("pantograph.commands.needs_pattern");
		}
		return WorldEditCommands.unavailableReason(this.composedCommand());
	}

	private void runComposed() {
		if (this.runReason() == null) {
			WorldEditCommands.run(this.composedCommand());
		}
	}

	/** Opens the editor for a new command made of the composed one, named after the command and the pattern. */
	private void saveComposed() {
		if (patternText.isBlank()) {
			return;
		}
		CommandLibrary.Pattern saved = this.savedPattern(patternText);
		String patternName = saved != null && !saved.name.isBlank() ? saved.name.strip() : CommandText.abbreviate(patternText.strip(), 32);
		String name = Component.translatable(operation.translationKey()).getString() + " " + patternName;
		this.openEditor(Kind.COMMAND, null, name, this.composedCommand(), false, Tab.RUN);
	}

	private CommandLibrary.Pattern savedPattern(String pattern) {
		String text = pattern.strip();
		for (CommandLibrary.Pattern each : Pantograph.library().patterns) {
			if (each.pattern.strip().equals(text)) {
				return each;
			}
		}
		return null;
	}

	/**
	 * What to pick for a text field: saved patterns (favourites first), WorldEdit's own completions, then the
	 * blocks. Saved patterns replace the whole pattern; a block replaces the element at the cursor; a
	 * completion what it completes.
	 *
	 * @param prefix       what the field's text follows in the command line WorldEdit completes, e.g. "//set "
	 * @param commandField the field holds a whole command (saved patterns and blocks only after its first word)
	 */
	private List<ItemList.Row> suggestionRows(EditBox field, String prefix, boolean includeSaved, boolean commandField) {
		String text = field.getValue();
		int cursor = Math.min(field.getCursorPosition(), text.length());
		String line = prefix + text;
		int lineCursor = prefix.length() + cursor;
		this.completions.request(line, lineCursor);

		boolean inPattern = !commandField || text.lastIndexOf(' ', Math.max(0, cursor - 1)) >= 0;
		int elementStart = CommandText.elementStart(text, cursor);
		String element = text.substring(elementStart, cursor);
		int wordStart = CommandText.wordStart(text, cursor);
		String word = text.substring(wordStart, cursor);

		List<ItemList.Row> rows = new ArrayList<>();
		if (includeSaved && inPattern) {
			String search = commandField ? word : text.strip();
			List<CommandLibrary.Pattern> matching = Pantograph.library().patterns.stream()
					.filter(p -> CommandLibrary.matches(p, search) || search.equals(p.pattern.strip())).toList();
			boolean favoritesHeader = false;
			boolean othersHeader = false;
			for (CommandLibrary.Pattern pattern : CommandLibrary.favoritesFirst(matching)) {
				if (pattern.favorite && !favoritesHeader) {
					rows.add(ItemList.Row.header(Component.translatable("pantograph.commands.group.favorite_patterns")));
					favoritesHeader = true;
				} else if (!pattern.favorite && !othersHeader) {
					rows.add(ItemList.Row.header(Component.translatable("pantograph.commands.group.patterns")));
					othersHeader = true;
				}
				ItemList.Row row = ItemList.Row.item(pattern.displayName(), pattern.name.isBlank() ? "" : pattern.pattern,
						Blocks.iconOfPattern(pattern.pattern), () -> {
							if (commandField) {
								this.replaceInField(field, wordStart, CommandText.elementEnd(text, wordStart, true), pattern.pattern.strip());
							} else {
								field.setValue(pattern.pattern.strip());
								field.moveCursorToEnd(false);
								this.focus(field);
							}
						});
				row.star = pattern.favorite;
				row.onStar = () -> this.toggleFavorite(pattern);
				row.tooltip = Component.literal(pattern.pattern);
				row.selected = !commandField && pattern.pattern.strip().equals(text.strip());
				rows.add(row);
			}
		}

		// FAWE completes a whole word ("50%stone,50%gra" to "50%stone,50%granite"): shown and compared by the element
		// being typed. Plain blocks are left to the block list below, which has them all.
		int lineElementStart = prefix.length() + elementStart;
		List<ServerCompletions.Completion> fromServer = new ArrayList<>();
		List<String> shownAs = new ArrayList<>();
		for (ServerCompletions.Completion completion : this.completions.completionsFor(line, lineCursor)) {
			String shown = completion.text();
			if (completion.start() <= lineElementStart) {
				String before = line.substring(completion.start(), lineElementStart);
				if (shown.startsWith(before) && shown.length() > before.length()) {
					shown = shown.substring(before.length());
				}
			}
			if (!(inPattern && Blocks.isPlainBlock(shown))) {
				fromServer.add(completion);
				shownAs.add(shown);
			}
		}
		if (!fromServer.isEmpty()) {
			rows.add(ItemList.Row.header(Component.translatable("pantograph.commands.group.worldedit")));
			for (int i = 0; i < fromServer.size(); i++) {
				ServerCompletions.Completion completion = fromServer.get(i);
				ItemList.Row row = ItemList.Row.item(shownAs.get(i), "", Blocks.iconOfPattern(shownAs.get(i)), () -> {
					int start = completion.start() - prefix.length();
					if (start >= 0) {
						this.replaceInField(field, start, cursor, completion.text());
					}
				});
				rows.add(row);
			}
		}

		if (inPattern) {
			rows.addAll(this.blockRows(field, text, elementStart, element, commandField));
		}
		return rows;
	}

	/**
	 * The blocks matching the element being typed, under their header. Up to every block in the game (about 1,100),
	 * so kept until the field, its text or the cursor's element changes, rather than built every frame.
	 */
	private List<ItemList.Row> blockRows(EditBox field, String text, int elementStart, String element, boolean commandField) {
		List<Object> key = List.of(field, text, elementStart, element, commandField);
		if (key.equals(this.blockRowsKey)) {
			return this.blockRows;
		}
		List<ItemList.Row> rows = new ArrayList<>();
		List<Blocks.Entry> blocks = Blocks.matching(element);
		if (!blocks.isEmpty()) {
			rows.add(ItemList.Row.header(Component.translatable("pantograph.commands.group.blocks")));
			int elementEnd = CommandText.elementEnd(text, elementStart, false);
			for (Blocks.Entry block : blocks) {
				ItemList.Row row = ItemList.Row.item(block.id(), "", block.icon(),
						() -> this.replaceInField(field, elementStart, elementEnd, block.id()));
				row.selected = !commandField && block.id().equals(text.strip());
				rows.add(row);
			}
		}
		this.blockRowsKey = key;
		this.blockRows = rows;
		return rows;
	}

	private void replaceInField(EditBox field, int start, int end, String insert) {
		String value = field.getValue();
		field.setValue(CommandText.replace(value, start, end, insert));
		int cursor = Math.min(field.getValue().length(), start + insert.length());
		field.moveCursorTo(cursor, false);
		this.focus(field);
	}

	// Commands and Patterns tabs

	private void extractSaved(GuiGraphicsExtractor graphics, int bodyTop, int mouseX, int mouseY) {
		boolean commands = tab == Tab.COMMANDS;
		Component newLabel = Component.translatable("pantograph.commands.new");
		int newWidth = Ui.buttonWidth(this.font, newLabel) + 10;
		int rowTop = bodyTop + PADDING;
		int newLeft = this.x + this.width - PADDING - newWidth;
		this.placeField(this.searchField, this.x + PADDING, rowTop, newLeft - 4 - this.x - PADDING);
		boolean newHovered = Ui.inside(mouseX, mouseY, newLeft, rowTop, newWidth, FIELD_HEIGHT);
		Ui.button(graphics, this.font, Component.empty(), newLeft, rowTop, newWidth, FIELD_HEIGHT, newHovered, true, true);
		Ui.glyph(graphics, Ui.PLUS_GLYPH, newLeft + 5, rowTop + (FIELD_HEIGHT - 7) / 2, Ui.TEXT);
		graphics.text(this.font, newLabel, newLeft + 15, rowTop + (FIELD_HEIGHT - this.font.lineHeight) / 2 + 1, Ui.TEXT, false);
		this.hits.add(new Hit(newLeft, rowTop, newWidth, FIELD_HEIGHT, () -> {
			String text = commands ? "//" : "";
			this.openEditor(commands ? Kind.COMMAND : Kind.PATTERN, null, "", text, false, tab);
		}));

		String search = commands ? commandSearch : patternSearch;
		List<? extends CommandLibrary.Item> items = commands ? Pantograph.library().commands : Pantograph.library().patterns;
		List<ItemList.Row> rows = new ArrayList<>();
		boolean favoritesHeader = false;
		boolean othersHeader = false;
		for (CommandLibrary.Item item : CommandLibrary.favoritesFirst(new ArrayList<>(items))) {
			if (!CommandLibrary.matches(item, search)) {
				continue;
			}
			if (item.favorite() && !favoritesHeader) {
				rows.add(ItemList.Row.header(Component.translatable(commands
						? "pantograph.commands.group.favorite_commands" : "pantograph.commands.group.favorite_patterns")));
				favoritesHeader = true;
			} else if (!item.favorite() && !othersHeader) {
				rows.add(ItemList.Row.header(Component.translatable(commands
						? "pantograph.commands.group.commands" : "pantograph.commands.group.patterns")));
				othersHeader = true;
			}
			rows.add(this.savedRow(item, commands));
		}
		this.list.setRows(rows, tab.name() + "\n" + search);
		this.list.setEmptyText(Component.translatable(items.isEmpty()
				? (commands ? "pantograph.commands.empty.commands" : "pantograph.commands.empty.patterns")
				: "pantograph.commands.empty.search"));
		int listTop = rowTop + FIELD_HEIGHT + 4;
		this.list.extract(graphics, this.font, this.x + 1, listTop, this.width - 2, this.y + this.height - 1 - listTop, mouseX, mouseY);
	}

	private ItemList.Row savedRow(CommandLibrary.Item item, boolean command) {
		String pattern = command ? CommandText.patternOf(item.text()) : item.text();
		Component reason = command ? WorldEditCommands.unavailableReason(item.text()) : null;
		ItemList.Row row = ItemList.Row.item(item.displayName(), item.name() == null || item.name().isBlank() ? "" : item.text(),
				Blocks.iconOfPattern(pattern), () -> this.openEditor(item));
		row.star = item.favorite();
		row.onStar = () -> this.toggleFavorite(item);
		Component tooltip = Component.literal(item.text());
		row.tooltip = tooltip.copy().append("\n").append(Component.translatable("pantograph.commands.click_to_edit").withStyle(ChatFormatting.GRAY));
		List<ItemList.Action> actions = new ArrayList<>();
		if (command) {
			actions.add(new ItemList.Action(Ui.RUN_GLYPH,
					reason != null ? reason : Component.translatable("pantograph.commands.action.run"),
					reason != null ? Ui.TEXT_DISABLED : 0xFF70D070, reason != null ? Ui.TEXT_DISABLED : 0xFF90FF90,
					() -> WorldEditCommands.run(item.text())));
		} else {
			actions.add(new ItemList.Action(Ui.RUN_GLYPH, Component.translatable("pantograph.commands.action.use"), 0xFF70D070, 0xFF90FF90,
					() -> {
						this.patternField.setValue(item.text().strip());
						this.completing = this.patternField;
						this.switchTab(Tab.RUN);
					}));
		}
		actions.add(new ItemList.Action(Ui.EDIT_GLYPH, Component.translatable("pantograph.commands.action.edit"), Ui.TEXT_DIM, Ui.TEXT,
				() -> this.openEditor(item)));
		boolean armed = this.deleteArmed == item;
		actions.add(new ItemList.Action(Ui.DELETE_GLYPH,
				Component.translatable(armed ? "pantograph.commands.delete_confirm" : "pantograph.commands.action.delete"),
				armed ? Ui.DANGER : Ui.TEXT_DIM, Ui.DANGER, () -> this.deleteClicked(item)));
		row.actions = actions;
		return row;
	}

	private void deleteClicked(CommandLibrary.Item item) {
		if (this.deleteArmed == item && System.currentTimeMillis() <= this.deleteArmedUntil) {
			this.delete(item);
		} else {
			this.deleteArmed = item;
			this.deleteArmedUntil = System.currentTimeMillis() + DELETE_CONFIRM_MILLIS;
		}
	}

	private void delete(CommandLibrary.Item item) {
		Pantograph.library().commands.remove(item);
		Pantograph.library().patterns.remove(item);
		Pantograph.saveLibrary();
		this.deleteArmed = null;
		Selections.message(Component.translatable("pantograph.commands.deleted", item.displayName()), false);
	}

	private void toggleFavorite(CommandLibrary.Item item) {
		item.setFavorite(!item.favorite());
		Pantograph.saveLibrary();
	}

	// Editor

	private void openEditor(CommandLibrary.Item item) {
		Kind kind = item instanceof CommandLibrary.Command ? Kind.COMMAND : Kind.PATTERN;
		this.openEditor(kind, item, item.name(), item.text(), item.favorite(), tab);
	}

	private void openEditor(Kind kind, CommandLibrary.Item item, String name, String text, boolean favorite, Tab returnTo) {
		open = true;
		tab = kind == Kind.COMMAND ? Tab.COMMANDS : Tab.PATTERNS;
		this.syncSearchField();
		this.editor = new Editor(kind, item, returnTo);
		this.nameField.setValue(Objects.requireNonNullElse(name, ""));
		this.textField.setValue(Objects.requireNonNullElse(text, ""));
		this.textField.setHint(Component.translatable(kind == Kind.COMMAND ? "pantograph.commands.command_hint" : "pantograph.commands.pattern_hint")
				.withStyle(ChatFormatting.DARK_GRAY));
		// Show both from their start.
		this.nameField.moveCursorToStart(false);
		this.textField.moveCursorToStart(false);
		this.editorFavorite = favorite;
		this.completing = this.textField;
		// A new command saved from Run: name it. Otherwise: change the text.
		this.focus(item == null && !isBlankCommand(text) ? this.nameField : this.textField);
	}

	private void closeEditor() {
		Tab returnTo = this.editor == null ? tab : this.editor.returnTo();
		this.editor = null;
		this.switchTab(returnTo);
	}

	private void extractEditor(GuiGraphicsExtractor graphics, int bodyTop, int mouseX, int mouseY) {
		boolean command = this.editor.kind() == Kind.COMMAND;
		int left = this.x + PADDING;
		int right = this.x + this.width - PADDING;

		// Title with a back arrow.
		int rowTop = bodyTop + 4;
		boolean backHovered = Ui.inside(mouseX, mouseY, left - 2, rowTop, 14, 14);
		if (backHovered) {
			graphics.fill(left - 2, rowTop, left + 12, rowTop + 14, Ui.HOVER);
			this.tooltip = Component.translatable("pantograph.commands.back").append(Component.literal(" (Esc)").withStyle(ChatFormatting.GRAY));
		}
		Ui.glyphCentered(graphics, Ui.BACK_GLYPH, left - 2, rowTop, 14, 14, backHovered ? Ui.TEXT : Ui.TEXT_DIM);
		this.hits.add(new Hit(left - 2, rowTop, 14, 14, this::closeEditor));
		String titleKey = "pantograph.commands." + (this.editor.item() == null ? "new_" : "edit_") + (command ? "command" : "pattern");
		graphics.text(this.font, Component.translatable(titleKey), left + 16, rowTop + 4, Ui.TEXT, false);
		rowTop += 18;

		this.label(graphics, "pantograph.commands.name", left, rowTop);
		this.placeField(this.nameField, left + this.labelWidth, rowTop, right - left - this.labelWidth);
		rowTop += FIELD_HEIGHT + 4;
		this.label(graphics, command ? "pantograph.commands.command" : "pantograph.commands.pattern_label", left, rowTop);
		this.placeField(this.textField, left + this.labelWidth, rowTop, right - left - this.labelWidth);
		rowTop += FIELD_HEIGHT + 4;

		// Favourite toggle.
		Component favoriteLabel = Component.translatable(command ? "pantograph.commands.favorite_toggle.command" : "pantograph.commands.favorite_toggle.pattern");
		int toggleWidth = 14 + this.font.width(favoriteLabel);
		boolean toggleHovered = Ui.inside(mouseX, mouseY, left + this.labelWidth - 2, rowTop, toggleWidth + 4, 12);
		Ui.glyph(graphics, Ui.STAR_GLYPH, left + this.labelWidth, rowTop + 2, this.editorFavorite ? Ui.STAR : toggleHovered ? Ui.STAR_OFF_HOVER : Ui.STAR_OFF);
		graphics.text(this.font, favoriteLabel, left + this.labelWidth + 12, rowTop + 2, toggleHovered ? Ui.TEXT : Ui.TEXT_SOFT, false);
		this.hits.add(new Hit(left + this.labelWidth - 2, rowTop, toggleWidth + 4, 12, () -> this.editorFavorite = !this.editorFavorite));
		rowTop += 14;

		int footerTop = this.y + this.height - FOOTER;
		String prefix = command ? "" : "//set ";
		this.list.setRows(this.suggestionRows(this.textField, prefix, command, command), "editor");
		this.list.setEmptyText(Component.translatable("pantograph.commands.editor_hint"));
		this.list.extract(graphics, this.font, this.x + 1, rowTop + 2, this.width - 2, footerTop - rowTop - 3, mouseX, mouseY);

		// Footer: Delete on the left; Run (commands), Cancel and Save on the right.
		graphics.fill(this.x + 1, footerTop, this.x + this.width - 1, footerTop + 1, Ui.SEPARATOR);
		int buttonTop = footerTop + (FOOTER - BUTTON_HEIGHT) / 2;
		Component save = Component.translatable("pantograph.commands.save");
		Component cancel = Component.translatable("pantograph.commands.cancel");
		int saveWidth = Math.max(50, Ui.buttonWidth(this.font, save));
		int saveLeft = right - saveWidth;
		int cancelWidth = Ui.buttonWidth(this.font, cancel);
		int cancelLeft = saveLeft - 4 - cancelWidth;
		boolean blank = isBlankCommand(this.textField.getValue());
		this.button(graphics, save, saveLeft, buttonTop, saveWidth,
				blank ? Component.translatable(command ? "pantograph.commands.empty" : "pantograph.commands.needs_pattern") : null,
				null, true, mouseX, mouseY, this::saveEditor);
		this.button(graphics, cancel, cancelLeft, buttonTop, cancelWidth, null, null, false, mouseX, mouseY, this::closeEditor);
		if (command) {
			Component run = Component.translatable("pantograph.commands.run");
			int runWidth = Ui.buttonWidth(this.font, run);
			Component reason = blank ? Component.translatable("pantograph.commands.empty") : WorldEditCommands.unavailableReason(this.textField.getValue());
			this.button(graphics, run, cancelLeft - 4 - runWidth, buttonTop, runWidth, reason,
					Component.translatable("pantograph.commands.run.tooltip", this.textField.getValue().strip()), false, mouseX, mouseY,
					() -> WorldEditCommands.run(this.textField.getValue()));
		}
		if (this.editor.item() != null) {
			Component delete = Component.translatable("pantograph.commands.delete");
			int deleteWidth = Ui.buttonWidth(this.font, delete);
			boolean armed = this.deleteArmed == this.editor.item();
			boolean hovered = Ui.inside(mouseX, mouseY, left, buttonTop, deleteWidth, BUTTON_HEIGHT);
			Ui.box(graphics, left, buttonTop, deleteWidth, BUTTON_HEIGHT, armed ? 0xFF7A2020 : hovered ? Ui.CONTROL_HOVER : Ui.CONTROL);
			graphics.centeredText(this.font, delete, left + deleteWidth / 2, buttonTop + (BUTTON_HEIGHT - this.font.lineHeight) / 2 + 1,
					hovered || armed ? Ui.DANGER : Ui.TEXT);
			if (hovered && armed) {
				this.tooltip = Component.translatable("pantograph.commands.delete_confirm");
			}
			CommandLibrary.Item item = this.editor.item();
			this.hits.add(new Hit(left, buttonTop, deleteWidth, BUTTON_HEIGHT, () -> {
				boolean wasArmed = this.deleteArmed == item;
				this.deleteClicked(item);
				if (wasArmed) {
					this.closeEditor();
				}
			}));
		}
	}

	/** The Run tab's field being completed: the mask while it is, for an operation that has one; else the pattern. */
	private EditBox runTarget() {
		return operation.hasMask() && this.completing == this.maskField ? this.maskField : this.patternField;
	}

	/** Whether a command is nothing yet: empty, or just the slashes. */
	private static boolean isBlankCommand(String text) {
		String stripped = text.strip();
		return stripped.isEmpty() || stripped.equals("//");
	}

	private void saveEditor() {
		String text = this.textField.getValue().strip();
		if (isBlankCommand(text)) {
			return;
		}
		CommandLibrary.Item item = this.editor.item();
		if (item == null) {
			item = this.editor.kind() == Kind.COMMAND ? new CommandLibrary.Command() : new CommandLibrary.Pattern();
			if (item instanceof CommandLibrary.Command command) {
				Pantograph.library().commands.add(command);
			} else {
				Pantograph.library().patterns.add((CommandLibrary.Pattern) item);
			}
		}
		item.setName(this.nameField.getValue().strip());
		item.setText(text);
		item.setFavorite(this.editorFavorite);
		Pantograph.saveLibrary();
		Selections.message(Component.translatable("pantograph.commands.saved", item.displayName()), false);
		this.closeEditor();
	}

	// Small parts

	private void label(GuiGraphicsExtractor graphics, String key, int left, int top) {
		graphics.text(this.font, Component.translatable(key), left, top + (FIELD_HEIGHT - this.font.lineHeight) / 2 + 1, Ui.TEXT_SOFT, false);
	}

	private void placeField(EditBox box, int left, int top, int width) {
		box.setX(left);
		box.setY(top);
		box.setWidth(Math.max(20, width));
		this.visibleFields.add(box);
	}

	private void button(GuiGraphicsExtractor graphics, Component label, int left, int top, int width, Component disabledReason,
			Component tooltip, boolean primary, int mouseX, int mouseY, Runnable action) {
		boolean hovered = Ui.inside(mouseX, mouseY, left, top, width, BUTTON_HEIGHT);
		boolean enabled = disabledReason == null;
		Ui.button(graphics, this.font, label, left, top, width, BUTTON_HEIGHT, hovered, enabled, primary);
		if (hovered) {
			Component text = enabled ? tooltip : disabledReason;
			if (text != null) {
				this.tooltip = text;
			}
		}
		if (enabled) {
			this.hits.add(new Hit(left, top, width, BUTTON_HEIGHT, action));
		}
	}

	// Input

	/** @return whether the click was inside the panel (it is then used up) */
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (!this.contains(event.x(), event.y())) {
			// Clicking the map leaves the text field (the panel stays open).
			this.focus(null);
			return false;
		}
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			return true;
		}
		for (EditBox box : this.visibleFields) {
			if (Ui.inside(event.x(), event.y(), box.getX(), box.getY(), box.getWidth(), box.getHeight())) {
				this.focus(box);
				box.mouseClicked(event, doubleClick);
				return true;
			}
		}
		if (this.list.contains(event.x(), event.y())) {
			this.list.mouseClicked(event.x(), event.y());
			return true;
		}
		for (Hit hit : List.copyOf(this.hits)) {
			if (Ui.inside(event.x(), event.y(), hit.left(), hit.top(), hit.width(), hit.height())) {
				hit.action().run();
				return true;
			}
		}
		return true;
	}

	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (this.focused != null && this.contains(event.x(), event.y())) {
			return this.focused.mouseDragged(event, dx, dy);
		}
		return false;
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
		if (!open) {
			return false;
		}
		int key = event.key();
		if (key == InputConstants.KEY_ESCAPE) {
			if (this.editor != null) {
				this.closeEditor();
			} else {
				this.close();
			}
			return true;
		}
		if (this.focused == null) {
			return false;
		}
		switch (key) {
			case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
				if (this.editor != null) {
					this.saveEditor();
				} else if (tab == Tab.RUN) {
					this.runComposed();
				} else {
					this.list.pickHighlighted();
				}
				return true;
			}
			case InputConstants.KEY_TAB -> {
				this.list.pickHighlighted();
				return true;
			}
			case InputConstants.KEY_UP -> {
				this.list.moveHighlight(-1);
				return true;
			}
			case InputConstants.KEY_DOWN -> {
				this.list.moveHighlight(1);
				return true;
			}
			default -> {
				this.focused.keyPressed(event);
				// Everything else is typing, not map controls.
				return true;
			}
		}
	}

	public boolean charTyped(CharacterEvent event) {
		if (this.typing()) {
			this.focused.charTyped(event);
			return true;
		}
		return false;
	}
}
