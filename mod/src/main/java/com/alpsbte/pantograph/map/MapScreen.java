package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.browser.BrowserBridge;
import com.alpsbte.pantograph.commands.Blocks;
import com.alpsbte.pantograph.commands.CommandLibrary;
import com.alpsbte.pantograph.commands.CommandPanel;
import com.alpsbte.pantograph.commands.CommandText;
import com.alpsbte.pantograph.commands.WorldEditCommands;
import com.alpsbte.pantograph.location.PlayerLocator;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.selection.SelectionOverlay;
import com.alpsbte.pantograph.selection.SelectionSection;
import com.alpsbte.pantograph.selection.WorldEditSelection;
import com.alpsbte.pantograph.server.Selections;
import com.alpsbte.pantograph.server.ServerChannel;
import com.alpsbte.pantograph.map.sidebar.LayerSection;
import com.alpsbte.pantograph.map.sidebar.Sidebar;
import com.alpsbte.pantograph.map.sidebar.SidebarSection;
import com.alpsbte.pantograph.grid.GridOverlay;
import com.alpsbte.pantograph.grid.GridSection;
import com.alpsbte.pantograph.journeymap.JourneyMap;
import com.alpsbte.pantograph.journeymap.JourneyMapOverlay;
import com.alpsbte.pantograph.journeymap.JourneyMapSection;
import com.alpsbte.pantograph.minimap.MinimapSection;
import com.alpsbte.pantograph.players.OtherPlayers;
import com.alpsbte.pantograph.players.PlayersSection;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.mojang.blaze3d.platform.InputConstants;
import java.net.URI;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.InputQuirks;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2f;

/**
 * The full-screen map. Tiles are drawn one map pixel per screen pixel (not per GUI pixel), so they
 * stay sharp at every GUI scale. Map math runs in screen pixels; the GUI is drawn in GUI units.
 */
public final class MapScreen extends Screen {

	private static final int MARKER_SIZE = 20;

	private static final double SCROLL_ZOOM_STEP = 0.5;
	private static final double KEY_ZOOM_STEP = 1;
	/** SDL keycodes of the keypad's + and -. */
	private static final int SDLK_KP_PLUS = 0x40000057;
	private static final int SDLK_KP_MINUS = 0x40000056;

	private static final int BACKGROUND = 0xFFDDD8D0;
	private static final int PANEL = 0xA0000000;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int TEXT_DIM = 0xFFB0B0B0;
	private static final int PADDING = 4;
	private static final int BUTTON_SIZE = 20;
	private static final int BUTTON_GAP = 2;
	private static final int ICON_SIZE = 11;
	/** Between the groups of the WorldEdit toolbar (WorldEdit panel, selection, undo/redo). */
	private static final int GROUP_GAP = 6;
	/** Longest the scale bar gets, in GUI pixels (its label comes on top). */
	private static final int SCALE_BAR_MAX = 80;

	/** WorldEdit's {@code //sel}: its command node is called "/sel". */
	private static final String SEL = "/sel";
	/** WorldEdit's selection types, as {@code //sel} takes them. */
	private static final List<String> SELECTION_TYPES = List.of("cuboid", "extend", "poly", "ellipsoid", "sphere", "cyl", "convex");
	private static final long NOTICE_FADE_MILLIS = 500;
	private static final int NOTICE_ERROR = 0xD04040;
	private static final int NOTICE_ERROR_TEXT = 0xFF8080;

	/** Zoom kept between openings of the map. */
	private static double lastZoom = Double.NaN;

	/** Whether the sidebar is open, kept between openings of the map. */
	private static boolean sidebarOpen = false;

	private final MapView view;
	private Sidebar sidebar;
	/** Credit lines of the tile sources drawn this frame, bottom right. */
	private List<FormattedCharSequence> attributionLines = List.of();
	private int attributionWidth = 0;
	private boolean follow = true;
	private boolean dragging = false;
	private Optional<PlayerLocator.Fix> fix = Optional.empty();
	/** The open right-click menu, or null. */
	private MapContextMenu contextMenu = null;
	/** Why each toolbar button is disabled (null: it isn't), as last shown. */
	private final Map<SpriteIconButton, Component> toolbarReasons = new IdentityHashMap<>();
	/** The keyboard shortcut of each button that has one: pressing it presses the button; its tooltip names it. */
	private final Map<SpriteIconButton, Shortcut> shortcuts = new IdentityHashMap<>();

	/**
	 * A button's keyboard shortcut. Keys are matched by their character in the keyboard layout (SDL's keycode), not their
	 * position (the scancode): + and - sit on different keys in each layout, and Z is where Y is on a QWERTZ keyboard.
	 * Not in charTyped: 26.3 only sends characters while a text field takes text input.
	 *
	 * @param label as the tooltip names it
	 * @param keys  which key presses press the button; null if the screen handles its keys itself (Esc)
	 */
	private record Shortcut(Component label, Predicate<KeyEvent> keys) {}

	/** + and = (the + key of a US keyboard without Shift), and the keypad's +. */
	private static final Shortcut ZOOM_IN = new Shortcut(Component.literal("+"),
			event -> event.keycode() == '+' || event.keycode() == '=' || event.keycode() == SDLK_KP_PLUS);
	private static final Shortcut ZOOM_OUT = new Shortcut(Component.literal("-"),
			event -> event.keycode() == '-' || event.keycode() == SDLK_KP_MINUS);
	/** Backspace takes back a point like it takes back a character; not while typing in the command panel (it gets keys first). */
	private static final Shortcut REMOVE_POINT = new Shortcut(Component.literal("Backspace"),
			event -> event.key() == InputConstants.KEY_BACKSPACE && modifiers(event, false, false));
	private static final Shortcut CLEAR = new Shortcut(Component.literal("C"), event -> event.keycode() == 'c' && modifiers(event, false, false));
	private static final String CTRL = InputQuirks.REPLACE_CTRL_KEY_WITH_CMD_KEY ? "Cmd" : "Ctrl";
	private static final Shortcut UNDO_KEY = new Shortcut(Component.literal(CTRL + "+Z"),
			event -> event.keycode() == 'z' && modifiers(event, true, false));
	private static final Shortcut REDO_KEY = new Shortcut(Component.literal(CTRL + "+Shift+Z"),
			event -> event.keycode() == 'z' && modifiers(event, true, true));
	private SpriteIconButton selectionTypeButton;
	private SpriteIconButton selectionRemovePointButton;
	private SpriteIconButton selectionClearButton;
	private SpriteIconButton undoButton;
	private SpriteIconButton redoButton;
	private CommandPanel commandPanel;
	/** The selection marker under the mouse, found while drawing the map. */
	private WorldEditSelection.Marker hoveredMarker = null;

	public MapScreen(double defaultZoom, double maxZoom) {
		super(Component.translatable("pantograph.map.title"));
		this.view = new MapView(Double.isNaN(lastZoom) ? defaultZoom : lastZoom, 2, maxZoom);
	}

	@Override
	protected void init() {
		// New buttons: their state is set afresh.
		this.toolbarReasons.clear();
		this.shortcuts.clear();
		// Close in the top right corner. Esc closes any screen, the map key the map (see keyPressed).
		Component closeKeys = Pantograph.openMapKey().isUnbound() ? Component.literal("Esc")
				: Component.literal("Esc / ").append(Pantograph.openMapKey().getTranslatedKeyMessage());
		this.withKey(this.addRenderableWidget(this.iconButton("close", Component.translatable("pantograph.map.close"), this::onClose,
				this.topRightX(1), PADDING)), new Shortcut(closeKeys, null));
		// Sidebar toggle next to it.
		this.addRenderableWidget(this.iconButton("sidebar", Component.translatable("pantograph.map.sidebar"),
				() -> sidebarOpen = !sidebarOpen, this.topRightX(2), PADDING));
		// The map in the browser, e.g. for a second screen.
		SpriteIconButton webButton = this.addRenderableWidget(this.iconButton("web", Component.translatable("pantograph.map.web"),
				() -> {
					URI uri = BrowserBridge.mapUri();
					if (uri != null) {
						MapActions.browser.accept(uri);
					}
				}, this.topRightX(3), PADDING));
		this.updateButton(webButton, BrowserBridge.mapUri() == null ? Component.translatable("pantograph.web.unavailable") : null);

		// The WorldEdit toolbar, top left: the panel with WorldEdit's commands first, in the accent colour as the main
		// button; then the selection (change its type and clear it, both with WorldEdit's //sel, or take back its last
		// point); then undo/redo.
		// Created in the order they are shown, which is also the keyboard focus order; placed by layoutToolbar.
		this.commandPanel = new CommandPanel(this.font);
		AccentIconButton commandsButton = this.addRenderableWidget(new AccentIconButton(
				Component.translatable("pantograph.commands.panel"), icon("commands"), ICON_SIZE, BUTTON_SIZE, this.commandPanel::toggle));
		this.selectionTypeButton = this.addRenderableWidget(this.iconButton("selection_type",
				Component.translatable("pantograph.map.selection_type"), this::openSelectionTypeMenu, 0, 0));
		this.selectionClearButton = this.addRenderableWidget(this.iconButton("selection_clear",
				Component.translatable("pantograph.map.selection_clear"), this::clearSelection, 0, 0));
		this.withKey(this.selectionClearButton, CLEAR);
		this.selectionRemovePointButton = this.addRenderableWidget(this.iconButton("selection_remove_point",
				Component.translatable("pantograph.map.selection_remove_point"), this::removeLastPoint, 0, 0));
		this.withKey(this.selectionRemovePointButton, REMOVE_POINT);
		this.undoButton = this.addRenderableWidget(this.iconButton("undo", Component.translatable("pantograph.commands.undo"),
				() -> WorldEditCommands.run("//undo"), 0, 0));
		this.redoButton = this.addRenderableWidget(this.iconButton("redo", Component.translatable("pantograph.commands.redo"),
				() -> WorldEditCommands.run("//redo"), 0, 0));
		layoutToolbar(List.of(List.of(commandsButton),
				List.of(this.selectionTypeButton, this.selectionClearButton, this.selectionRemovePointButton),
				List.of(this.undoButton, this.redoButton)));
		this.withKey(this.undoButton, UNDO_KEY);
		this.withKey(this.redoButton, REDO_KEY);
		this.updateToolbar();

		List<SidebarSection> sections = new ArrayList<>();
		sections.add(new LayerSection(Pantograph.layers().all(), Pantograph::layer, Pantograph::selectLayer));
		if (JourneyMap.installed()) {
			// Imagery too: right under the layers it is drawn over.
			sections.add(JourneyMapSection.create());
		}
		sections.add(MinimapSection.create());
		sections.add(PlayersSection.create());
		sections.add(GridSection.create());
		sections.add(SelectionSection.create());
		this.sidebar = new Sidebar(this.font, sections);

		// Map controls in a column on the left, vertically centered.
		int x = PADDING;
		int top = (this.height - (3 * BUTTON_SIZE + 2 * BUTTON_GAP)) / 2;
		this.withKey(this.addRenderableWidget(this.iconButton("zoom_in", Component.translatable("pantograph.map.zoom_in"),
				() -> this.zoomCentered(KEY_ZOOM_STEP), x, top)), ZOOM_IN);
		this.withKey(this.addRenderableWidget(this.iconButton("zoom_out", Component.translatable("pantograph.map.zoom_out"),
				() -> this.zoomCentered(-KEY_ZOOM_STEP), x, top + BUTTON_SIZE + BUTTON_GAP)), ZOOM_OUT);
		this.addRenderableWidget(this.iconButton("center", Component.translatable("pantograph.map.center"),
				() -> this.follow = true, x, top + 2 * (BUTTON_SIZE + BUTTON_GAP)));
	}

	/** Places the WorldEdit toolbar's buttons in the top left, left to right: groups {@link #GROUP_GAP} apart. */
	private static void layoutToolbar(List<List<? extends AbstractWidget>> groups) {
		int x = PADDING;
		for (List<? extends AbstractWidget> group : groups) {
			for (AbstractWidget button : group) {
				button.setPosition(x, PADDING);
				x += BUTTON_SIZE + BUTTON_GAP;
			}
			x += GROUP_GAP - BUTTON_GAP;
		}
	}

	/** Whether exactly these modifiers are held, and not Alt (Ctrl is Cmd on macOS). */
	private static boolean modifiers(KeyEvent event, boolean ctrl, boolean shift) {
		return event.hasControlDownWithQuirk() == ctrl && event.hasShiftDown() == shift && !event.hasAltDown();
	}

	private static Identifier icon(String name) {
		return Identifier.fromNamespaceAndPath(Pantograph.MOD_ID, "icon/" + name);
	}

	/** Left edge of the n-th button from the right in the top row (1 = the close button). */
	private int topRightX(int n) {
		return this.width - PADDING - n * BUTTON_SIZE - (n - 1) * BUTTON_GAP;
	}

	@Override
	public void tick() {
		this.updateToolbar();
	}

	/** The toolbar's WorldEdit buttons work while the server offers the player their command; otherwise they say why not. */
	private void updateToolbar() {
		Component sel = this.selCommandUnavailableReason();
		this.updateButton(this.selectionTypeButton, sel);
		this.updateButton(this.selectionRemovePointButton, this.removePointUnavailableReason());
		this.updateButton(this.selectionClearButton, sel);
		this.updateButton(this.undoButton, WorldEditCommands.unavailableReason("//undo"));
		this.updateButton(this.redoButton, WorldEditCommands.unavailableReason("//redo"));
	}

	/** Enables the button or says why not, in its tooltip; only when that changed, as it is checked every tick. */
	private void updateButton(SpriteIconButton button, Component reason) {
		if (button == null || (this.toolbarReasons.containsKey(button) && Objects.equals(this.toolbarReasons.get(button), reason))) {
			return;
		}
		this.toolbarReasons.put(button, reason);
		button.active = reason == null;
		Component tooltip = this.nameWithKey(button);
		button.setTooltip(Tooltip.create(reason == null ? tooltip : tooltip.copy().append("\n").append(reason)));
	}

	/** Why WorldEdit's {@code //sel} can't be used, or null if it can. The server only sends commands the player may use. */
	private Component selCommandUnavailableReason() {
		ClientPacketListener connection = this.minecraft.getConnection();
		if (connection == null) {
			return Component.translatable("pantograph.menu.teleport.not_connected");
		}
		return connection.getCommands().getRoot().getChild(SEL) == null
				? Component.translatable("pantograph.map.selection_unavailable")
				: null;
	}

	/** Why the last point of the selection can't be removed, or null if it can. */
	private Component removePointUnavailableReason() {
		ServerChannel.ServerPlugin plugin = ServerChannel.serverPlugin();
		if (this.minecraft.getConnection() == null) {
			return Component.translatable("pantograph.menu.teleport.not_connected");
		}
		if (plugin == null || !plugin.canRemovePoints()) {
			return Component.translatable("pantograph.map.selection_remove_point.unsupported");
		}
		PantographConfig.Selection settings = Pantograph.config().selection;
		if (!settings.show && !settings.onMinimap) {
			// Without it we don't receive the selection, so we don't know its points.
			return Component.translatable("pantograph.map.selection_remove_point.hidden");
		}
		return WorldEditSelection.lastAdded() < 0 ? Component.translatable("pantograph.map.selection_remove_point.none") : null;
	}

	/** Asks the server to remove the point added last. */
	private void removeLastPoint() {
		int index = WorldEditSelection.lastAdded();
		if (index >= 0 && this.removePointUnavailableReason() == null) {
			Selections.remove(index, WorldEditSelection.current().points().get(index));
		}
	}

	/** Runs {@code //sel} without a type: WorldEdit clears the selection. */
	private void clearSelection() {
		ClientPacketListener connection = this.minecraft.getConnection();
		if (connection != null && this.selCommandUnavailableReason() == null) {
			WorldEditSelection.cancelMove();
			connection.sendCommand(SEL);
			Selections.info(Component.translatable("pantograph.map.selection_cleared"));
		}
	}

	/** A menu of WorldEdit's selection types under the button; picking one runs {@code //sel <type>}. */
	private void openSelectionTypeMenu() {
		List<MapContextMenu.Entry> entries = new ArrayList<>();
		for (String type : SELECTION_TYPES) {
			Component name = Component.translatable("pantograph.selection.type." + type);
			entries.add(new MapContextMenu.Entry(name, null, () -> {
				ClientPacketListener connection = this.minecraft.getConnection();
				if (connection != null) {
					WorldEditSelection.cancelMove();
					connection.sendCommand(SEL + " " + type);
					Selections.info(Component.translatable("pantograph.map.selection_type_set", name));
				}
			}));
		}
		// Under the button.
		this.contextMenu = new MapContextMenu(this.font, Component.translatable("pantograph.map.selection_type"), entries,
				this.selectionTypeButton.getX(), PADDING + BUTTON_SIZE + BUTTON_GAP, this.width, this.height);
		this.contextMenu.anchoredTo(this.selectionTypeButton);
	}

	/** Adds the button's keyboard shortcut to its tooltip, in grey brackets after its name. */
	private void withKey(SpriteIconButton button, Shortcut shortcut) {
		this.shortcuts.put(button, shortcut);
		button.setTooltip(Tooltip.create(this.nameWithKey(button)));
	}

	/** The button's name, then its keyboard shortcut if it has one, as "Name (key)" with the key part in grey. */
	private Component nameWithKey(SpriteIconButton button) {
		Shortcut shortcut = this.shortcuts.get(button);
		return shortcut == null ? button.getMessage() : button.getMessage().copy().append(
				Component.literal(" (").append(shortcut.label()).append(")").withStyle(ChatFormatting.GRAY));
	}

	/** A square button showing {@code textures/gui/sprites/icon/<icon>.png}, with its name as tooltip. */
	private SpriteIconButton iconButton(String icon, Component name, Runnable action, int x, int y) {
		SpriteIconButton button = SpriteIconButton.builder(name, b -> action.run(), true)
				.size(BUTTON_SIZE, BUTTON_SIZE)
				.sprite(icon(icon), ICON_SIZE, ICON_SIZE)
				.withTootip()
				.build();
		button.setPosition(x, y);
		return button;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void removed() {
		lastZoom = this.view.zoom();
	}

	/**
	 * Where the open right-click menu's entry with this label is (a translation key, or the text of an entry without
	 * one), in its submenu too, in GUI units ({x, y}); null if none. For the game tests.
	 */
	public double[] contextMenuEntry(String label) {
		return this.contextMenu == null ? null : this.contextMenu.entryCenter(label);
	}

	/** The spot the open right-click menu is for, or null. For the game test. */
	public GeoPos contextMenuTarget() {
		return this.contextMenu == null ? null : this.contextMenu.target();
	}

	public CommandPanel commandPanel() {
		return this.commandPanel;
	}

	/** Where a real-world position is on this screen, in GUI units: {x, y}. */
	public double[] guiPositionOf(GeoPos pos) {
		double ratio = this.pixelRatio();
		double[] xy = this.view.toScreen(pos);
		return new double[] {xy[0] / ratio, xy[1] / ratio};
	}

	/** Screen pixels per GUI unit. */
	private double pixelRatio() {
		return this.width == 0 ? 1 : (double) this.minecraft.getWindow().getWidth() / this.width;
	}

	// Rendering

	/** The map replaces the menu background, so widgets and text land on top of it. */
	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		double ratio = this.pixelRatio();
		this.view.setViewport(this.width * ratio, this.height * ratio);

		// The float passed to screens is the frame time (DeltaTracker.getGameTimeDeltaTicks), not the
		// partial tick, so it can't be used to interpolate the player's position.
		float tickProgress = this.minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		this.fix = this.minecraft.player == null ? Optional.empty() : PlayerLocator.locate(this.minecraft.player, tickProgress);
		if (this.follow) {
			this.fix.ifPresent(f -> this.view.setCenter(f.pos()));
		}

		graphics.fill(0, 0, this.width, this.height, BACKGROUND);

		MapLayer layer = Pantograph.layer();
		MapLayer fallback = Pantograph.layers().fallbackOf(layer);
		TileRenderer.Shown shown = TileRenderer.drawLayer(graphics, ratio, this.view, 0, 0, layer, fallback);
		if (Pantograph.config().journeyMap.show) {
			JourneyMapOverlay.draw(graphics, this.view, new Matrix3x2f().scale((float) (1 / ratio)),
					new double[] {0, 0, this.view.width(), this.view.height()}, Pantograph.config().journeyMap, true);
		}
		if (Pantograph.config().grid.show) {
			// View pixels to GUI units: just the scale.
			GridOverlay.draw(graphics, this.view, new Matrix3x2f().scale((float) (1 / ratio)), this.minecraft.getWindow().getGuiScale(),
					new double[] {0, 0, this.view.width(), this.view.height()}, Pantograph.config().grid);
		}
		this.hoveredMarker = null;
		if (Pantograph.config().selection.show) {
			int guiScale = this.minecraft.getWindow().getGuiScale();
			boolean hoverable = this.contextMenu == null && !this.overPanel(mouseX, mouseY);
			this.hoveredMarker = SelectionOverlay.draw(graphics, this.view, new Matrix3x2f().scale((float) (1 / ratio)),
					guiScale, new float[] {0, 0, this.width, this.height}, Pantograph.config().selection, true,
					Math.max(2, guiScale), hoverable ? mouseX : Double.NaN, hoverable ? mouseY : Double.NaN);
		}
		this.layoutAttribution(String.join(" | ", shown.credits(layer, fallback, false)));
	}

	/** Wraps the credit into lines that fit between the scale bar and the right edge. */
	private void layoutAttribution(String credit) {
		if (credit.isBlank()) {
			this.attributionLines = List.of();
			this.attributionWidth = 0;
			return;
		}
		// Room left of it: the widest the scale bar's panel gets.
		int scalePanel = SCALE_BAR_MAX + this.font.width("5000 km") + 3 * PADDING;
		int maxWidth = Math.max(60, this.width - scalePanel - 4 * PADDING);
		this.attributionLines = this.font.split(Component.literal(credit), maxWidth);
		this.attributionWidth = 0;
		for (FormattedCharSequence line : this.attributionLines) {
			this.attributionWidth = Math.max(this.attributionWidth, this.font.width(line));
		}
	}

	/** Height of the credit block bottom right, including its background margin. */
	private int attributionHeight() {
		return this.attributionLines.isEmpty() ? 0 : this.attributionLines.size() * this.font.lineHeight + 3;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		double ratio = this.pixelRatio();
		OtherPlayers.Entry hoveredPlayer = this.drawPlayers(graphics, mouseX, mouseY, ratio);
		this.drawMarker(graphics, ratio);
		this.drawHud(graphics, ratio);
		if (this.contextMenu != null && this.contextMenu.target() != null) {
			this.drawPin(graphics, this.contextMenu.target(), ratio);
		}
		// While the context menu is open, widgets underneath shouldn't look hovered.
		boolean menuOpen = this.contextMenu != null;
		int uiMouseX = menuOpen ? -1 : mouseX;
		int uiMouseY = menuOpen ? -1 : mouseY;
		super.extractRenderState(graphics, uiMouseX, uiMouseY, partialTick);

		// New strata: the command bar, the sidebar, the panel and the menu, text included, go over everything before them.
		this.layoutCommandPanel();
		if (sidebarOpen) {
			int top = PADDING + BUTTON_SIZE + 2 * BUTTON_GAP;
			int bottom = this.height - PADDING - this.attributionHeight() - 2 * BUTTON_GAP;
			this.sidebar.setBounds(this.width - PADDING - Sidebar.WIDTH, top, Sidebar.WIDTH, bottom - top);
			graphics.nextStratum();
			this.sidebar.extract(graphics, uiMouseX, uiMouseY);
		}
		if (CommandPanel.isOpen()) {
			graphics.nextStratum();
			this.commandPanel.extract(graphics, uiMouseX, uiMouseY, partialTick);
		}
		Selections.Notice notice = Selections.notice();
		if (notice != null) {
			graphics.nextStratum();
			this.drawNotice(graphics, notice);
		}
		if (menuOpen) {
			graphics.nextStratum();
			this.contextMenu.extract(graphics, mouseX, mouseY);
		} else if (this.overPanel(mouseX, mouseY)) {
			// Their own tooltips.
		} else if (hoveredPlayer != null) {
			graphics.setTooltipForNextFrame(this.font, playerTooltip(hoveredPlayer), java.util.Optional.empty(), mouseX, mouseY);
		} else if (this.hoveredMarker != null) {
			graphics.setTooltipForNextFrame(this.font, SelectionOverlay.tooltip(this.hoveredMarker), java.util.Optional.empty(), mouseX, mouseY);
		}
	}

	/**
	 * The WorldEdit panel drops down under the toolbar: clear of the zoom buttons on the left, the sidebar on the
	 * right and the scale bar and credits at the bottom.
	 */
	private void layoutCommandPanel() {
		int left = 2 * PADDING + BUTTON_SIZE;
		int right = sidebarOpen ? this.width - PADDING - Sidebar.WIDTH - 2 * BUTTON_GAP : this.width - PADDING;
		int bottomRow = Math.max(this.font.lineHeight + 2 * PADDING, this.attributionHeight());
		int top = PADDING + BUTTON_SIZE + 2 * BUTTON_GAP;
		int bottom = this.height - PADDING - bottomRow - 2 * BUTTON_GAP;
		this.commandPanel.setBounds(left, top, Math.min(CommandPanel.PREFERRED_WIDTH, right - left),
				Math.min(CommandPanel.PREFERRED_HEIGHT, bottom - top));
	}

	/** Whether the mouse is over the sidebar or the WorldEdit panel (not the map). */
	private boolean overPanel(double mouseX, double mouseY) {
		return (sidebarOpen && this.sidebar.contains(mouseX, mouseY))
				|| (this.commandPanel != null && this.commandPanel.contains(mouseX, mouseY));
	}

	/**
	 * The right-click menu's commands: the favourites, each with its pattern's block, and one to open the panel
	 * with all of them. They run on the selection, wherever the menu was opened.
	 */
	private List<MapContextMenu.Entry> commandEntries() {
		List<MapContextMenu.Entry> entries = new ArrayList<>();
		entries.add(MapContextMenu.Entry.header(Component.translatable("pantograph.commands.menu.header")));
		for (CommandLibrary.Command command : Pantograph.library().favoriteCommands()) {
			entries.add(new MapContextMenu.Entry(Component.literal(command.displayName()),
					WorldEditCommands.unavailableReason(command.command), () -> WorldEditCommands.run(command.command),
					Blocks.iconOfPattern(CommandText.patternOf(command.command)), Component.literal(command.command)));
		}
		entries.add(new MapContextMenu.Entry(Component.translatable("pantograph.commands.menu.all"), null,
				() -> this.commandPanel.open(CommandPanel.Tab.COMMANDS)));
		return entries;
	}

	/**
	 * The other players' heads (and names).
	 *
	 * @return the player under the mouse, or null
	 */
	private OtherPlayers.Entry drawPlayers(GuiGraphicsExtractor graphics, int mouseX, int mouseY, double ratio) {
		PantographConfig.Players settings = Pantograph.config().players;
		if (!settings.show) {
			return null;
		}
		int guiScale = this.minecraft.getWindow().getGuiScale();
		float tickProgress = this.minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		OtherPlayers.Entry hovered = null;
		for (OtherPlayers.Entry player : OtherPlayers.current(this.minecraft, tickProgress)) {
			double[] xy = this.view.toScreen(player.pos());
			float x = (float) (xy[0] / ratio);
			float y = (float) (xy[1] / ratio);
			if (x < -50 || y < -50 || x > this.width + 50 || y > this.height + 50) {
				continue;
			}
			float side = PlayerHeads.draw(graphics, PlayerHeads.skinOf(player.id()), x, y, settings.headSize, guiScale);
			if (settings.showNames) {
				Component name = settings.displayNames ? PlayerHeads.displayNameOf(player.id(), player.name()) : Component.literal(player.name());
				PlayerHeads.drawName(graphics, this.font, name, x, y, side, settings.namePosition == PantographConfig.Players.NamePosition.ABOVE);
			}
			if (Math.abs(mouseX - x) <= side / 2 && Math.abs(mouseY - y) <= side / 2) {
				hovered = player;
			}
		}
		return hovered;
	}

	private static List<Component> playerTooltip(OtherPlayers.Entry player) {
		List<Component> lines = new ArrayList<>();
		lines.add(Component.literal(player.name()));
		lines.add(Component.translatable("pantograph.players.elevation", String.format(Locale.ROOT, "%.0f", player.elevation()))
				.withStyle(ChatFormatting.GRAY));
		if (OtherPlayers.inOtherWorld(player)) {
			lines.add(Component.translatable("pantograph.players.world", player.world()).withStyle(ChatFormatting.GRAY));
		}
		return lines;
	}

	/** The answer to the last selection request, top centre, fading out at the end. */
	private void drawNotice(GuiGraphicsExtractor graphics, Selections.Notice notice) {
		long left = notice.until() - System.currentTimeMillis();
		float alpha = Math.clamp(left / (float) NOTICE_FADE_MILLIS, 0f, 1f);
		if (alpha <= 0.02f) {
			return;
		}
		int textWidth = this.font.width(notice.text());
		// Centred, but clear of the buttons on both sides of the top row; below them if it doesn't fit between them.
		int leftEdge = this.redoButton.getRight() + 2 * PADDING;
		int right = this.topRightX(3) - 2 * PADDING;
		int x = Math.clamp((this.width - textWidth) / 2, leftEdge, Math.max(leftEdge, right - textWidth));
		int y = PADDING + (BUTTON_SIZE - this.font.lineHeight) / 2 + 1;
		if (x + textWidth > right) {
			x = Math.max(2 * PADDING, (this.width - textWidth) / 2);
			y += BUTTON_SIZE + BUTTON_GAP + PADDING;
			if (CommandPanel.isOpen()) {
				// Not over the panel under the toolbar: below it.
				int[] panel = this.commandPanel.bounds();
				y = panel[1] + panel[3] + PADDING + 3;
			}
		}
		int background = (int) (alpha * 0xC0) << 24;
		graphics.fill(x - PADDING, y - 3, x + textWidth + PADDING, y + this.font.lineHeight + 1, background);
		if (notice.error()) {
			graphics.fill(x - PADDING, y + this.font.lineHeight + 1, x + textWidth + PADDING, y + this.font.lineHeight + 2,
					(int) (alpha * 0xFF) << 24 | NOTICE_ERROR);
		}
		int color = (Math.max(4, (int) (alpha * 0xFF)) << 24) | (notice.error() ? NOTICE_ERROR_TEXT : 0xFFFFFF);
		graphics.text(this.font, notice.text(), x, y, color, false);
	}

	/** A small crosshair where the context menu was opened. */
	private void drawPin(GuiGraphicsExtractor graphics, GeoPos target, double ratio) {
		double[] xy = this.view.toScreen(target);
		int x = (int) Math.round(xy[0] / ratio);
		int y = (int) Math.round(xy[1] / ratio);
		graphics.fill(x - 5, y - 1, x + 6, y + 2, 0xFF000000);
		graphics.fill(x - 1, y - 5, x + 2, y + 6, 0xFF000000);
		graphics.fill(x - 4, y, x + 5, y + 1, 0xFFFFFFFF);
		graphics.fill(x, y - 4, x + 1, y + 5, 0xFFFFFFFF);
	}

	private void drawMarker(GuiGraphicsExtractor graphics, double ratio) {
		if (this.fix.isEmpty()) {
			return;
		}
		double[] xy = this.view.toScreen(this.fix.get().pos());
		// The map is north-up, so the arrow turns by the true heading.
		PlayerMarker.draw(graphics, (float) (xy[0] / ratio), (float) (xy[1] / ratio), this.fix.get().heading(), MARKER_SIZE);
	}

	private void drawHud(GuiGraphicsExtractor graphics, double ratio) {
		int bottom = this.height - PADDING;

		// Bottom left: the scale bar, its background fitted to the bar and its label.
		ScaleBar scale = this.scaleBar(ratio);
		int labelWidth = this.font.width(scale.label());
		int panelTop = bottom - this.font.lineHeight - 2 * PADDING;
		graphics.fill(PADDING, panelTop, PADDING + scale.length() + labelWidth + 3 * PADDING, bottom, PANEL);
		int x = 2 * PADDING;
		int y = panelTop + PADDING;
		int barY = y + this.font.lineHeight - 2;
		graphics.fill(x, barY, x + scale.length(), barY + 1, TEXT);
		graphics.fill(x, barY - 3, x + 1, barY + 1, TEXT);
		graphics.fill(x + scale.length() - 1, barY - 3, x + scale.length(), barY + 1, TEXT);
		graphics.text(this.font, scale.label(), x + scale.length() + PADDING, y, TEXT_DIM, false);

		// Bottom right: the credit of the tile sources on screen, always visible.
		if (!this.attributionLines.isEmpty()) {
			int top = bottom - this.attributionLines.size() * this.font.lineHeight;
			int left = this.width - PADDING - this.attributionWidth;
			graphics.fill(left - 2, top - 2, this.width - PADDING + 2, bottom + 1, PANEL);
			for (int i = 0; i < this.attributionLines.size(); i++) {
				FormattedCharSequence text = this.attributionLines.get(i);
				graphics.text(this.font, text, this.width - PADDING - this.font.width(text), top + i * this.font.lineHeight, TEXT_DIM, false);
			}
		}
	}

	/** @param length in GUI pixels */
	private record ScaleBar(int length, String label) {}

	/** A bar of a round length (1, 2 or 5 × 10ⁿ m), at most {@link #SCALE_BAR_MAX} GUI pixels long. */
	private ScaleBar scaleBar(double ratio) {
		double metersPerGuiPixel = this.view.metersPerPixel() * ratio;
		double maxMeters = metersPerGuiPixel * SCALE_BAR_MAX;
		double meters = Math.pow(10, Math.floor(Math.log10(maxMeters)));
		if (meters * 5 <= maxMeters) {
			meters *= 5;
		} else if (meters * 2 <= maxMeters) {
			meters *= 2;
		}
		String label = meters >= 1000 ? String.format(Locale.ROOT, "%.0f km", meters / 1000) : String.format(Locale.ROOT, "%.0f m", meters);
		return new ScaleBar((int) Math.round(meters / metersPerGuiPixel), label);
	}

	/** Why there is no position to show. */
	public static Component unavailableMessage(boolean inWorld) {
		if (!inWorld) {
			return Component.translatable("pantograph.map.no_player");
		}
		return ProjectionContext.available()
				? Component.translatable("pantograph.map.outside")
				: Component.translatable("pantograph.map.no_terra_world");
	}

	// Input

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.contextMenu != null && event.key() == InputConstants.KEY_ESCAPE) {
			this.contextMenu = null;
			return true;
		}
		if (WorldEditSelection.dragging() && event.key() == InputConstants.KEY_ESCAPE) {
			WorldEditSelection.cancelMove();
			return true;
		}
		// The panel first: while typing in it, keys are text, not map controls.
		if (this.commandPanel.keyPressed(event)) {
			return true;
		}
		if (Pantograph.openMapKey().matches(event)) {
			this.onClose();
			return true;
		}
		// A button's shortcut does what a click would, only while the button can be used.
		for (Map.Entry<SpriteIconButton, Shortcut> entry : this.shortcuts.entrySet()) {
			Predicate<KeyEvent> keys = entry.getValue().keys();
			if (keys != null && keys.test(event)) {
				if (entry.getKey().active) {
					this.contextMenu = null;
					entry.getKey().onPress(event);
				}
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		return this.commandPanel.charTyped(event) || super.charTyped(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (this.contextMenu != null) {
			MapContextMenu menu = this.contextMenu;
			if (menu.contains(event.x(), event.y())) {
				Runnable action = event.button() == InputConstants.MOUSE_BUTTON_LEFT ? menu.click(event.x(), event.y()) : null;
				if (action != null) {
					this.contextMenu = null;
					action.run();
				}
				return true;
			}
			// A click elsewhere closes the menu and then does what it would have done anyway, except on the button
			// that opened it, which would open it again: that button toggles it.
			this.contextMenu = null;
			if (menu.onAnchor(event.x(), event.y())) {
				return true;
			}
		}
		// The panel lies over the map and the buttons.
		if (this.commandPanel.mouseClicked(event, doubleClick)) {
			return true;
		}
		boolean onButton = super.mouseClicked(event, doubleClick);
		// Clicking focuses a button, which would keep it outlined: only the keyboard (Tab) should leave a focus behind.
		this.setFocused(null);
		if (onButton) {
			return true;
		}
		if (sidebarOpen && this.sidebar.mouseClicked(event.x(), event.y(), event.button())) {
			return true;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
			this.openContextMenu(event.x(), event.y());
			return true;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			// On a selection point: drag the point, not the map.
			if (this.hoveredMarker != null && this.canMovePoints()) {
				WorldEditSelection.startDrag(this.hoveredMarker);
				return true;
			}
			if (doubleClick) {
				this.zoomAt(event.x(), event.y(), KEY_ZOOM_STEP);
			}
			this.dragging = true;
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		WorldEditSelection.Move move = WorldEditSelection.drag();
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && move != null) {
			if (move.moved()) {
				Selections.move(move.index(), move.from(), move.toX(), move.toZ());
			} else {
				WorldEditSelection.cancelMove(); // just a click
			}
			return true;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && this.dragging) {
			this.dragging = false;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (!this.dragging && this.commandPanel.mouseDragged(event, dx, dy)) {
			return true;
		}
		if (WorldEditSelection.dragging()) {
			int[] block = MapActions.blockAt(this.view.fromScreen(event.x() * this.pixelRatio(), event.y() * this.pixelRatio()));
			if (block != null) {
				WorldEditSelection.dragTo(block[0], block[1]);
			}
			return true;
		}
		if (this.dragging) {
			this.contextMenu = null;
			double ratio = this.pixelRatio();
			this.view.pan(dx * ratio, dy * ratio);
			this.follow = false;
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (sidebarOpen && this.contextMenu == null && this.sidebar.mouseScrolled(mouseX, mouseY, scrollY)) {
			return true;
		}
		if (this.contextMenu == null && this.commandPanel.mouseScrolled(mouseX, mouseY, scrollY)) {
			return true;
		}
		if (scrollY != 0) {
			this.contextMenu = null;
			this.zoomAt(mouseX, mouseY, scrollY * SCROLL_ZOOM_STEP);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	private void openContextMenu(double guiX, double guiY) {
		double ratio = this.pixelRatio();
		GeoPos target = this.view.fromScreen(guiX * ratio, guiY * ratio);
		MapContextMenu.Entry teleport = new MapContextMenu.Entry(
				Component.translatable("pantograph.menu.teleport"), MapActions.teleportUnavailableReason(this.minecraft, target), () -> this.teleport(target));
		int[] block = MapActions.blockAt(target);
		Component selectReason = MapActions.selectUnavailableReason(this.minecraft, block);
		MapContextMenu.Entry pos1 = new MapContextMenu.Entry(Component.translatable("pantograph.menu.pos1"), selectReason,
				() -> Selections.request(Message.SelectPosition.PRIMARY, block[0], block[1]));
		MapContextMenu.Entry pos2 = new MapContextMenu.Entry(Component.translatable("pantograph.menu.pos2"), selectReason,
				() -> Selections.request(Message.SelectPosition.SECONDARY, block[0], block[1]));
		List<MapContextMenu.Entry> sites = new ArrayList<>();
		for (ExternalMap site : ExternalMap.values()) {
			sites.add(new MapContextMenu.Entry(Component.translatable(site.translationKey()), null, () -> MapActions.openIn(site, target)));
		}
		MapContextMenu.Entry openIn = MapContextMenu.Entry.submenu(Component.translatable("pantograph.menu.open_in"), sites);
		List<MapContextMenu.Entry> entries = new ArrayList<>(List.of(teleport, pos1, pos2, openIn));
		entries.addAll(this.commandEntries());
		this.contextMenu = new MapContextMenu(this.font, target, entries, (int) guiX, (int) guiY,
				this.width, this.height);
	}

	/** Whether selection points can be dragged: the server's plugin can move them. */
	private boolean canMovePoints() {
		ServerChannel.ServerPlugin plugin = ServerChannel.serverPlugin();
		return plugin != null && plugin.canMovePoints() && this.minecraft.getConnection() != null;
	}

	/** Runs {@code /tpll <lat> <lon>}, as if typed in chat, and follows the player again to see them arrive. */
	private void teleport(GeoPos target) {
		if (MapActions.teleport(this.minecraft, target)) {
			this.follow = true;
		}
	}

	/** Zoom at a GUI position; while following the player, zoom on the player instead. */
	private void zoomAt(double guiX, double guiY, double delta) {
		if (this.follow) {
			this.zoomCentered(delta);
			return;
		}
		double ratio = this.pixelRatio();
		this.view.zoomAround(guiX * ratio, guiY * ratio, delta);
	}

	private void zoomCentered(double delta) {
		this.view.zoomAround(this.view.width() / 2, this.view.height() / 2, delta);
	}
}
