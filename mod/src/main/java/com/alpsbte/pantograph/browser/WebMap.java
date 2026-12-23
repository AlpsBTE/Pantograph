package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.commands.CommandLibrary;
import com.alpsbte.pantograph.commands.WorldEditCommands;
import com.alpsbte.pantograph.commands.WorldEditOperation;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.location.PlayerLocator;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.MapActions;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.players.OtherPlayers;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.selection.SelectionOverlay;
import com.alpsbte.pantograph.selection.WorldEditSelection;
import com.alpsbte.pantograph.server.Selections;
import com.alpsbte.pantograph.server.ServerChannel;
import com.alpsbte.pantograph.tiles.GeoBounds;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.tiles.TileFetcher;
import com.alpsbte.pantograph.tiles.TileKey;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;

/**
 * The map in the browser: its page, and what the page shows and does. The page draws the map itself; everything about
 * the game (positions, the selection, why something can't be done, texts) comes from here, so it matches the in-game map.
 * Except for the page's files and the tiles, everything runs on the render thread.
 */
final class WebMap {

	/** A file of the page. */
	record PageFile(String resource, String contentType) {}

	private static final String ASSETS = "/assets/pantograph/";
	private static final Map<String, PageFile> PAGE = pageFiles();
	/** WorldEdit commands the page may run besides the saved ones. */
	private static final String UNDO = "//undo";
	private static final String REDO = "//redo";
	/** The game's texts the page uses, by their translation key without "pantograph.". */
	private static final List<String> TEXTS = List.of("map.title", "map.center", "map.zoom_in", "map.zoom_out", "sidebar.layer",
			"map.selection_type", "map.selection_clear", "map.selection_remove_point",
			"menu.teleport", "menu.pos1", "menu.pos2", "web.disconnected", "web.busy", "web.changed",
			"commands.panel", "commands.undo", "commands.redo", "commands.menu.header", "commands.menu.all",
			"commands.tab.run", "commands.tab.commands", "commands.tab.patterns", "commands.close", "commands.command_header",
			"commands.pattern_label", "commands.replace_label", "commands.with_label", "commands.thickness", "commands.thickness.tooltip",
			"commands.pattern_hint", "commands.mask_hint", "commands.search_hint", "commands.name_hint", "commands.command_hint",
			"commands.group.favorite_patterns", "commands.group.patterns", "commands.group.worldedit", "commands.group.blocks",
			"commands.group.favorite_commands", "commands.group.commands", "commands.run", "commands.run.tooltip", "commands.save_command",
			"commands.save_command.tooltip", "commands.save_pattern", "commands.saved_pattern", "commands.needs_pattern",
			"commands.new", "commands.new_command", "commands.edit_command", "commands.new_pattern", "commands.edit_pattern", "commands.name",
			"commands.editor_hint", "commands.command", "commands.favorite_toggle.command", "commands.favorite_toggle.pattern",
			"commands.save", "commands.cancel", "commands.delete", "commands.delete_confirm", "commands.back", "commands.click_to_edit",
			"commands.action.run", "commands.action.use", "commands.action.edit", "commands.action.delete", "commands.favorite",
			"commands.unfavorite", "commands.empty.commands", "commands.empty.patterns", "commands.empty.search", "commands.empty");
	private static final int MAX_TEXT_LENGTH = 512;

	/** Per layer id; guarded by itself. */
	private static final Map<String, TileFetcher> fetchers = new HashMap<>();

	private WebMap() {}

	private static Map<String, PageFile> pageFiles() {
		Map<String, PageFile> files = new HashMap<>();
		files.put("/", new PageFile("web/index.html", "text/html; charset=utf-8"));
		files.put("/style.css", new PageFile("web/style.css", "text/css; charset=utf-8"));
		for (String script : List.of("main", "view", "tiles", "api", "panel", "commandtext")) {
			files.put("/" + script + ".js", new PageFile("web/" + script + ".js", "text/javascript; charset=utf-8"));
		}
		for (String icon : List.of("undo", "redo", "zoom_in", "zoom_out", "center", "sidebar", "commands", "selection_type", "selection_clear",
				"selection_remove_point")) {
			files.put("/icon/" + icon + ".png", new PageFile("textures/gui/sprites/icon/" + icon + ".png", "image/png"));
		}
		for (String marker : List.of("player_arrow", "player_dot")) {
			files.put("/icon/" + marker + ".png", new PageFile("textures/gui/" + marker + ".png", "image/png"));
		}
		return Map.copyOf(files);
	}

	/** The page's file at a path, or null. */
	static PageFile pageFile(String path) {
		return PAGE.get(path);
	}

	static byte[] read(PageFile file) throws IOException {
		try (InputStream in = WebMap.class.getResourceAsStream(ASSETS + file.resource())) {
			if (in == null) {
				throw new IOException("Missing " + file.resource());
			}
			return in.readAllBytes();
		}
	}

	// Tiles

	/** The tile at {@code <layer id>/<z>/<x>/<y>}; null if there is no such layer or tile. Blocks; not on the render thread. */
	static TileFetcher.Result tile(String path) throws InterruptedException {
		String[] parts = path.split("/");
		if (parts.length < 4) {
			return null;
		}
		int n = parts.length;
		TileKey key;
		try {
			key = new TileKey(Integer.parseInt(parts[n - 3]), Integer.parseInt(parts[n - 2]), Integer.parseInt(parts[n - 1]));
		} catch (NumberFormatException e) {
			return null;
		}
		// A custom layer's id may contain slashes.
		String id = String.join("/", List.of(parts).subList(0, n - 3));
		MapLayer layer = Pantograph.layers().get(id);
		if (!layer.id().equals(id) || key.z() < 0 || key.z() > layer.source().maxZoom()) {
			return null;
		}
		int perSide = TileKey.tilesPerSide(key.z());
		if (key.x() < 0 || key.y() < 0 || key.x() >= perSide || key.y() >= perSide || !layer.covers(key)) {
			return null;
		}
		TileFetcher fetcher;
		synchronized (fetchers) {
			fetcher = fetchers.computeIfAbsent(id, unused -> new TileFetcher(layer.source(), Pantograph.tileCache(layer.source()),
					Pantograph.config().downloads.maxConcurrentDownloads, Pantograph.userAgent()));
		}
		return fetcher.fetch(key);
	}

	/** Closes the connections to the tile servers; they are opened again when needed (with the current layers). */
	static void closeTiles() {
		synchronized (fetchers) {
			fetchers.values().forEach(TileFetcher::close);
			fetchers.clear();
		}
	}

	// What the page shows

	/** What stays the same while the game runs (until the config is reloaded): layers, zooms and texts. */
	static JsonObject info() {
		JsonObject json = new JsonObject();
		json.addProperty("version", Pantograph.version());
		json.addProperty("defaultZoom", Pantograph.config().map.defaultZoom);
		json.addProperty("maxZoom", Pantograph.config().map.maxZoom);
		json.addProperty("layer", Pantograph.layer().id());
		JsonArray layers = new JsonArray();
		for (MapLayer layer : Pantograph.layers().all()) {
			JsonObject entry = new JsonObject();
			entry.addProperty("id", layer.id());
			entry.addProperty("name", layer.name());
			entry.addProperty("description", layer.description());
			entry.addProperty("maxZoom", layer.source().maxZoom());
			entry.addProperty("attribution", layer.source().attribution());
			entry.addProperty("whiteIsNoData", layer.source().whiteIsNoData());
			entry.addProperty("whiteTileIsMissing", layer.source().whiteTileIsMissing());
			MapLayer fallback = Pantograph.layers().fallbackOf(layer);
			if (fallback != null) {
				entry.addProperty("fallback", fallback.id());
			}
			GeoBounds bounds = layer.bounds();
			if (bounds != null) {
				JsonArray box = new JsonArray();
				box.add(bounds.minLat());
				box.add(bounds.minLon());
				box.add(bounds.maxLat());
				box.add(bounds.maxLon());
				entry.add("bounds", box);
			}
			layers.add(entry);
		}
		json.add("layers", layers);
		JsonObject texts = new JsonObject();
		for (String key : TEXTS) {
			// As in the language file, with its %s.
			texts.addProperty(key, Language.getInstance().getOrDefault("pantograph." + key));
		}
		json.add("texts", texts);
		return json;
	}

	/** What changes while playing: the player, the others, the selection and the notice. */
	static JsonObject state() {
		Minecraft minecraft = Minecraft.getInstance();
		JsonObject json = new JsonObject();
		float tickProgress = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		Optional<PlayerLocator.Fix> fix = minecraft.player == null ? Optional.empty() : PlayerLocator.locate(minecraft.player, tickProgress);
		if (fix.isPresent()) {
			JsonObject player = position(fix.get().pos());
			if (!Double.isNaN(fix.get().heading())) {
				player.addProperty("heading", fix.get().heading());
			}
			json.add("player", player);
		} else {
			json.addProperty("unavailable", MapScreen.unavailableMessage(minecraft.player != null).getString());
		}

		JsonArray players = new JsonArray();
		if (Pantograph.config().players.show) {
			for (OtherPlayers.Entry other : OtherPlayers.current(minecraft, tickProgress)) {
				JsonObject entry = position(other.pos());
				entry.addProperty("id", other.id().toString());
				entry.addProperty("name", other.name());
				players.add(entry);
			}
		}
		json.add("players", players);

		WorldEditSelection.Placed placed = Pantograph.config().selection.show ? WorldEditSelection.placed() : null;
		if (placed != null) {
			json.add("selection", selection(placed));
		}

		Selections.Notice notice = Selections.notice();
		if (notice != null) {
			JsonObject entry = new JsonObject();
			entry.addProperty("text", notice.text().getString());
			entry.addProperty("error", notice.error());
			json.add("notice", entry);
		}
		json.add("undo", availability(WorldEditCommands.unavailableReason(UNDO)));
		json.add("redo", availability(WorldEditCommands.unavailableReason(REDO)));
		json.add("selectionType", availability(MapActions.selectionTypeUnavailableReason(minecraft)));
		json.add("removePoint", availability(MapActions.removePointUnavailableReason(minecraft)));
		json.addProperty("shape", WorldEditSelection.current().shape().name());
		json.addProperty("panel", panelRevision(minecraft));
		return json;
	}

	private static JsonObject selection(WorldEditSelection.Placed placed) {
		PantographConfig.Selection settings = Pantograph.config().selection;
		JsonObject json = new JsonObject();
		json.addProperty("color", String.format("#%06x", settings.color.rgb() & 0xFFFFFF));
		json.addProperty("fill", settings.fill);
		json.addProperty("otherWorld", placed.inOtherWorld());
		json.addProperty("closed", placed.closed());
		ServerChannel.ServerPlugin plugin = ServerChannel.serverPlugin();
		json.addProperty("movable", plugin != null && plugin.canMovePoints());
		JsonArray outline = new JsonArray();
		placed.outline().forEach(pos -> outline.add(position(pos)));
		json.add("outline", outline);
		JsonArray markers = new JsonArray();
		for (WorldEditSelection.Marker marker : placed.markers()) {
			JsonObject entry = position(marker.pos());
			entry.addProperty("index", marker.index());
			entry.addProperty("primary", marker.point().primary());
			entry.addProperty("x", marker.point().x());
			entry.addProperty("z", marker.point().z());
			entry.addProperty("tooltip", String.join("\n", SelectionOverlay.tooltip(marker).stream().map(Component::getString).toList()));
			markers.add(entry);
		}
		json.add("markers", markers);
		return json;
	}

	private static JsonObject position(GeoPos pos) {
		JsonObject json = new JsonObject();
		json.addProperty("lat", pos.lat());
		json.addProperty("lon", pos.lon());
		return json;
	}

	private static JsonObject availability(Component unavailableReason) {
		JsonObject json = new JsonObject();
		json.addProperty("enabled", unavailableReason == null);
		if (unavailableReason != null) {
			json.addProperty("reason", unavailableReason.getString());
		}
		return json;
	}

	// Moving a point of the selection

	/** The selection as it would be with a point moved, while it is dragged: {selection}, or null if the selection changed. */
	static JsonObject previewMove(int index, int fromX, int fromZ, GeoPos target) {
		int[] block = MapActions.blockAt(target);
		WorldEditSelection.Placed placed = block == null ? null : WorldEditSelection.preview(index, fromX, fromZ, block[0], block[1]);
		if (placed == null) {
			return null;
		}
		JsonObject json = new JsonObject();
		json.add("selection", selection(placed));
		return json;
	}

	/** Asks the server to move a point; its answer comes as a notice, as in the game. Null if the selection changed. */
	static Selections.Notice move(int index, int fromX, int fromZ, GeoPos target) {
		int[] block = MapActions.blockAt(target);
		Message.SelectionPoint point = WorldEditSelection.point(index, fromX, fromZ);
		// Not while a point is being dragged in the game.
		if (block == null || point == null || WorldEditSelection.dragging()) {
			return null;
		}
		WorldEditSelection.startDrag(new WorldEditSelection.Marker(index, point, target));
		if (!WorldEditSelection.dragTo(block[0], block[1])) {
			return null;
		}
		Selections.move(index, point, block[0], block[1]);
		return Selections.notice();
	}

	// WorldEdit commands

	/** The favourite commands, as in the map's right-click menu. */
	static JsonObject commands() {
		JsonArray list = new JsonArray();
		for (CommandLibrary.Command command : Pantograph.library().favoriteCommands()) {
			JsonObject entry = availability(WorldEditCommands.unavailableReason(command.command));
			entry.addProperty("name", command.displayName());
			entry.addProperty("command", command.command);
			list.add(entry);
		}
		JsonObject json = new JsonObject();
		json.add("commands", list);
		return json;
	}

	/** Whether the page may run a command: WorldEdit's, which start with two slashes, and any the player saved. */
	static boolean mayRun(String command) {
		return isWorldEdit(command) || Pantograph.library().commands.stream().anyMatch(saved -> command.equals(saved.command.strip()));
	}

	private static boolean isWorldEdit(String command) {
		return command.startsWith("//");
	}

	/** Whether a text can be typed in chat: the server disconnects players who send other characters. */
	static boolean typeable(String text) {
		return text.length() <= MAX_TEXT_LENGTH && text.codePoints().allMatch(StringUtil::isAllowedChatCharacter);
	}

	/** Changes when {@link #panel} would: with the library, and the commands the server offers. */
	private static String panelRevision(Minecraft minecraft) {
		int library = 1;
		for (List<? extends CommandLibrary.Item> items : List.of(Pantograph.library().commands, Pantograph.library().patterns)) {
			for (CommandLibrary.Item item : items) {
				library = 31 * library + Objects.hash(item.name(), item.text(), item.favorite());
			}
			library = 31 * library + items.size();
		}
		ClientPacketListener connection = minecraft.getConnection();
		return library + "/" + (connection == null ? 0 : System.identityHashCode(connection.getCommands()));
	}

	/** What the WorldEdit panel offers: its commands, the selection types, and the saved commands and patterns. */
	static JsonObject panel() {
		JsonObject json = new JsonObject();
		json.addProperty("revision", panelRevision(Minecraft.getInstance()));
		json.addProperty("maxThickness", WorldEditOperation.MAX_THICKNESS);
		JsonArray operations = new JsonArray();
		for (WorldEditOperation operation : WorldEditOperation.values()) {
			JsonObject entry = availability(WorldEditCommands.unavailableReason("/" + operation.node()));
			entry.addProperty("command", "/" + operation.node());
			entry.addProperty("name", Component.translatable(operation.translationKey()).getString());
			entry.addProperty("tooltip", Component.translatable(operation.translationKey() + ".tooltip").getString());
			entry.addProperty("mask", operation.hasMask());
			entry.addProperty("thickness", operation.hasThickness());
			Message.Shape shape = operation.requiredShape();
			if (shape != null) {
				entry.addProperty("shape", shape.name());
				entry.addProperty("shapeHint", Component.translatable("pantograph.commands.needs_shape." + shape.name().toLowerCase(Locale.ROOT)).getString());
			}
			operations.add(entry);
		}
		json.add("operations", operations);
		JsonArray types = new JsonArray();
		for (String type : MapActions.SELECTION_TYPES) {
			JsonObject entry = new JsonObject();
			entry.addProperty("id", type);
			entry.addProperty("name", MapActions.selectionTypeName(type).getString());
			types.add(entry);
		}
		json.add("selectionTypes", types);
		json.add("commands", items(Pantograph.library().commands, true));
		json.add("patterns", items(Pantograph.library().patterns, false));
		return json;
	}

	private static JsonArray items(List<? extends CommandLibrary.Item> items, boolean commands) {
		JsonArray list = new JsonArray();
		for (CommandLibrary.Item item : items) {
			JsonObject entry = availability(commands ? WorldEditCommands.unavailableReason(item.text()) : null);
			entry.addProperty("name", Objects.requireNonNullElse(item.name(), ""));
			entry.addProperty("text", item.text());
			entry.addProperty("favorite", item.favorite());
			list.add(entry);
		}
		return list;
	}

	// The library. Items have no id, so the page names them by what they are; equal ones are interchangeable.

	private static List<? extends CommandLibrary.Item> library(boolean commands) {
		return commands ? Pantograph.library().commands : Pantograph.library().patterns;
	}

	private static CommandLibrary.Item find(boolean commands, String name, String text) {
		return library(commands).stream()
				.filter(item -> text.equals(item.text()) && name.equals(Objects.requireNonNullElse(item.name(), ""))).findFirst().orElse(null);
	}

	/** @return whether the item was there */
	static boolean setFavorite(boolean command, String name, String text, boolean favorite) {
		CommandLibrary.Item item = find(command, name, text);
		if (item == null) {
			return false;
		}
		item.setFavorite(favorite);
		Pantograph.saveLibrary();
		return true;
	}

	/** @return whether the item was there */
	static boolean delete(boolean command, String name, String text) {
		CommandLibrary.Item item = find(command, name, text);
		if (item == null) {
			return false;
		}
		library(command).remove(item);
		Pantograph.saveLibrary();
		Selections.message(Component.translatable("pantograph.commands.deleted", item.displayName()), false);
		return true;
	}

	/**
	 * Changes a saved item, or adds one ({@code oldText} null).
	 *
	 * @return the answer for the player, or null if the item isn't there anymore
	 */
	static Selections.Notice save(boolean command, String oldName, String oldText, String name, String text, boolean favorite) {
		// Saved commands may be run from the browser, so what isn't WorldEdit's is only taken over from the game.
		if (command && !isWorldEdit(text) && !text.equals(oldText)) {
			return new Selections.Notice(Component.translatable("pantograph.web.only_worldedit"), true, 0, 0);
		}
		CommandLibrary.Item item;
		if (oldText != null) {
			item = find(command, oldName, oldText);
			if (item == null) {
				return null;
			}
		} else if (command) {
			CommandLibrary.Command added = new CommandLibrary.Command();
			Pantograph.library().commands.add(added);
			item = added;
		} else {
			CommandLibrary.Pattern added = new CommandLibrary.Pattern();
			Pantograph.library().patterns.add(added);
			item = added;
		}
		item.setName(name);
		item.setText(text);
		item.setFavorite(favorite);
		Pantograph.saveLibrary();
		Component saved = Component.translatable("pantograph.commands.saved", item.displayName());
		Selections.message(saved, false);
		return new Selections.Notice(saved, false, 0, 0);
	}
}
