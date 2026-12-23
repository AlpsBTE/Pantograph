package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.commands.CommandLibrary;
import com.alpsbte.pantograph.commands.WorldEditCommands;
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
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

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
			"commands.undo", "commands.redo", "commands.menu.header", "menu.teleport", "menu.pos1", "menu.pos2",
			"web.disconnected", "web.busy");

	/** Per layer id; guarded by itself. */
	private static final Map<String, TileFetcher> fetchers = new HashMap<>();

	private WebMap() {}

	private static Map<String, PageFile> pageFiles() {
		Map<String, PageFile> files = new HashMap<>();
		files.put("/", new PageFile("web/index.html", "text/html; charset=utf-8"));
		files.put("/style.css", new PageFile("web/style.css", "text/css; charset=utf-8"));
		for (String script : List.of("main", "view", "tiles", "api")) {
			files.put("/" + script + ".js", new PageFile("web/" + script + ".js", "text/javascript; charset=utf-8"));
		}
		for (String icon : List.of("undo", "redo", "zoom_in", "zoom_out", "center", "sidebar")) {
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
			texts.addProperty(key, Component.translatable("pantograph." + key).getString());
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

	/** Whether the page may run a command: one the player saved, undo or redo. */
	static boolean mayRun(String command) {
		return command.equals(UNDO) || command.equals(REDO)
				|| Pantograph.library().commands.stream().anyMatch(saved -> command.equals(saved.command));
	}
}
