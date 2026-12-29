package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.commands.CommandLibrary;
import com.alpsbte.pantograph.commands.WorldEditCommands;
import com.alpsbte.pantograph.commands.WorldEditOperation;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.grid.GridGeometry;
import com.alpsbte.pantograph.journeymap.JourneyMap;
import com.alpsbte.pantograph.journeymap.JourneyMapOverlay;
import com.alpsbte.pantograph.location.PlayerLocator;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.MapActions;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.map.PlayerHeads;
import com.alpsbte.pantograph.map.Surroundings;
import com.alpsbte.pantograph.map.sidebar.SettingRow;
import com.alpsbte.pantograph.map.sidebar.SettingsSection;
import com.alpsbte.pantograph.players.OtherPlayers;
import com.alpsbte.pantograph.projection.BteProjection;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.selection.SelectionOverlay;
import com.alpsbte.pantograph.selection.WorldEditSelection;
import com.alpsbte.pantograph.server.Selections;
import com.alpsbte.pantograph.server.ServerChannel;
import com.alpsbte.pantograph.tiles.GeoBounds;
import com.alpsbte.pantograph.tiles.LayerCategory;
import com.alpsbte.pantograph.tiles.LayerGroups;
import com.alpsbte.pantograph.tiles.LayerLabel;
import com.alpsbte.pantograph.tiles.LayerNames;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.tiles.TileDownloader;
import com.alpsbte.pantograph.tiles.TileFetcher;
import com.alpsbte.pantograph.tiles.TileKey;
import com.alpsbte.pantograph.tiles.TileSource;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.util.StringDecomposer;
import net.minecraft.util.StringUtil;

/**
 * The map in the browser: its page, and what the page shows and does. The page draws the map itself; everything about
 * the game (positions, the selection, why something can't be done, texts) comes from here, so it matches the in-game map.
 * Except for the page's files, the tiles and what is near, everything runs on the render thread.
 */
final class WebMap {

	/** Where a file's bytes come from. */
	interface Source {
		byte[] read() throws IOException;
	}

	/** A file of the page. */
	record PageFile(String name, String contentType, Source source) {}

	private static final String ASSETS = "/assets/pantograph/";
	private static final Map<String, PageFile> PAGE = pageFiles();
	/** WorldEdit commands the page may run besides the saved ones. */
	private static final String UNDO = "//undo";
	private static final String REDO = "//redo";
	/** The game's texts the page uses, by their translation key without "pantograph.". */
	private static final List<String> TEXTS = List.of("map.title", "map.center", "map.zoom_in", "map.zoom_out", "sidebar.layer",
			"layers.add", "layers.search_hint", "layers.show", "layers.hide", "layers.remove", "layers.drag", "layers.empty",
			"layers.category.all", "layers.none_here", "layers.nothing_here",
			"map.selection_type", "map.selection_clear", "map.selection_remove_point",
			"menu.teleport", "menu.pos1", "menu.pos2", "menu.open_in", "map.sidebar", "web.disconnected", "web.busy", "web.changed",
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

	/** Guarded by itself. */
	private static final Map<TileSource, TileFetcher> fetchers = new HashMap<>();

	private WebMap() {}

	private static Map<String, PageFile> pageFiles() {
		Map<String, PageFile> files = new HashMap<>();
		add(files, "/", "text/html; charset=utf-8", () -> asset("web/index.html"));
		add(files, "/style.css", "text/css; charset=utf-8", () -> asset("web/style.css"));
		for (String script : List.of("main", "view", "tiles", "api", "dom", "panel", "commandtext", "sidebar", "layers", "glyphs", "overlays", "tooltip",
				"text")) {
			add(files, "/" + script + ".js", "text/javascript; charset=utf-8", () -> asset("web/" + script + ".js"));
		}
		for (String icon : List.of("undo", "redo", "zoom_in", "zoom_out", "center", "sidebar", "commands", "selection_type", "selection_clear",
				"selection_remove_point")) {
			addIcon(files, icon, () -> asset("textures/gui/sprites/icon/" + icon + ".png"));
		}
		for (String marker : List.of("player_arrow", "player_dot")) {
			addIcon(files, marker, () -> asset("textures/gui/" + marker + ".png"));
		}
		for (String button : List.of("button", "button_highlighted", "button_disabled")) {
			addIcon(files, button, () -> GameTextures.read("textures/gui/sprites/widget/" + button + ".png"));
		}
		for (String part : List.of("background", "frame")) {
			addIcon(files, "tooltip_" + part, () -> GameTextures.read("textures/gui/sprites/tooltip/" + part + ".png"));
		}
		addIcon(files, "logo", () -> asset("web/logo.png"));
		add(files, "/font.ttf", "font/ttf", GameTextures::font);
		return Map.copyOf(files);
	}

	private static void add(Map<String, PageFile> files, String path, String contentType, Source source) {
		files.put(path, new PageFile(path, contentType, source));
	}

	private static void addIcon(Map<String, PageFile> files, String name, Source source) {
		add(files, "/icon/" + name + ".png", "image/png", source);
	}

	/** The page's file at a path, or null. */
	static PageFile pageFile(String path) {
		return PAGE.get(path);
	}

	/** A file of the mod's assets. */
	private static byte[] asset(String path) throws IOException {
		try (InputStream in = WebMap.class.getResourceAsStream(ASSETS + path)) {
			if (in == null) {
				throw new IOException("Missing " + path);
			}
			return in.readAllBytes();
		}
	}

	// Tiles

	/**
	 * The tile at {@code <layer id>/<number of its source>/<z>/<x>/<y>}, see-through where the source has no imagery; null if there is no
	 * such layer, source or tile, or it isn't wanted anymore.
	 * Blocks; not on the render thread.
	 */
	static TileFetcher.Result tile(String path, BooleanSupplier wanted) throws InterruptedException {
		String[] parts = path.split("/");
		if (parts.length < 5) {
			return null;
		}
		int n = parts.length;
		int number;
		TileKey key;
		try {
			number = Integer.parseInt(parts[n - 4]);
			key = new TileKey(Integer.parseInt(parts[n - 3]), Integer.parseInt(parts[n - 2]), Integer.parseInt(parts[n - 1]));
		} catch (NumberFormatException e) {
			return null;
		}
		// A custom layer's id may contain slashes.
		String id = String.join("/", List.of(parts).subList(0, n - 4));
		MapLayer layer = Pantograph.layers().get(id);
		if (layer == null || number < 0 || number >= layer.sources().size()) {
			return null;
		}
		TileSource source = layer.sources().get(number);
		if (key.z() < 0 || key.z() > source.maxZoom()) {
			return null;
		}
		int perSide = TileKey.tilesPerSide(key.z());
		if (key.x() < 0 || key.y() < 0 || key.x() >= perSide || key.y() >= perSide) {
			return null;
		}
		if (!source.covers(key)) {
			// Not "not found": there is no point in looking further up.
			return new TileFetcher.Result(null, TileDownloader.Failure.UNUSABLE);
		}
		TileFetcher fetcher;
		synchronized (fetchers) {
			fetcher = fetchers.computeIfAbsent(source, unused -> new TileFetcher(source, Pantograph.tileCache(source),
					Pantograph.config().downloads.maxConcurrentDownloads, Pantograph.userAgent()));
		}
		TileFetcher.Result result = fetcher.fetch(key, wanted);
		boolean asServed = !source.whiteIsNoData() && !source.whiteTileIsMissing()
				&& (source.outline() == null || source.outline().contains(key));
		return asServed || result == null || result.data() == null ? result : withoutNoData(result.data(), key, source);
	}

	/** A tile as the page gets it: a PNG if any of it had to be made see-through. */
	private static TileFetcher.Result withoutNoData(byte[] data, TileKey key, TileSource source) {
		try {
			BufferedImage tile = ImageIO.read(new ByteArrayInputStream(data));
			if (tile != null) {
				int width = tile.getWidth();
				int height = tile.getHeight();
				BufferedImage cut = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
				cut.setRGB(0, 0, width, height, tile.getRGB(0, 0, width, height, null, 0, width), 0, width);
				boolean[] erased = {false};
				if (TileDownloader.eraseNoData(source, key, width, height, cut::getRGB, (x, y) -> {
					cut.setRGB(x, y, 0);
					erased[0] = true;
				})) {
					return new TileFetcher.Result(erased[0] ? GameTextures.png(cut) : data, null);
				}
			}
		} catch (IOException e) {
			Pantograph.LOGGER.debug("Could not cut tile {}", key, e);
		}
		return new TileFetcher.Result(null, TileDownloader.Failure.UNUSABLE);
	}

	/** Forgets the tile servers; the current layers' are asked again when needed. */
	static void closeTiles() {
		synchronized (fetchers) {
			fetchers.clear();
		}
	}

	// What the page shows

	/**
	 * What stays the same while the game runs (until the config is reloaded): the layers there are, zooms and texts. Also
	 * the layers on the game's map, for a page that has none of its own yet.
	 */
	static JsonObject info() {
		JsonObject json = new JsonObject();
		json.addProperty("revision", infoRevision());
		json.addProperty("version", Pantograph.version());
		json.addProperty("defaultZoom", Pantograph.config().map.defaultZoom);
		json.addProperty("maxZoom", Pantograph.config().map.maxZoom);
		json.add("stack", BrowserBridge.GSON.toJsonTree(Pantograph.layerStack().toConfig()));
		JsonArray categories = new JsonArray();
		for (LayerCategory category : Pantograph.layers().categories()) {
			JsonObject entry = new JsonObject();
			entry.addProperty("id", category.name());
			entry.addProperty("title", LayerNames.GAME.category(category));
			categories.add(entry);
		}
		json.add("categories", categories);
		// What the layers of a country are found by.
		JsonObject places = new JsonObject();
		for (String country : Pantograph.layers().countries()) {
			places.addProperty(country, LayerGroups.placeText(List.of(country), LayerNames.GAME));
		}
		json.add("places", places);
		JsonArray layers = new JsonArray();
		for (MapLayer layer : Pantograph.layers().all()) {
			JsonObject entry = new JsonObject();
			entry.addProperty("id", layer.id());
			entry.add("label", BrowserBridge.GSON.toJsonTree(LayerLabel.of(layer, false, LayerNames.GAME)));
			entry.add("labelUnderPlace", BrowserBridge.GSON.toJsonTree(LayerLabel.of(layer, true, LayerNames.GAME)));
			entry.addProperty("search", LayerGroups.searchText(layer, LayerNames.GAME));
			entry.add("countries", BrowserBridge.GSON.toJsonTree(layer.place().countries()));
			entry.addProperty("category", layer.category().name());
			JsonArray sources = new JsonArray();
			for (TileSource source : layer.sources()) {
				sources.add(source(layer, source));
			}
			entry.add("sources", sources);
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

	private static JsonObject source(MapLayer layer, TileSource source) {
		JsonObject json = new JsonObject();
		json.addProperty("id", layer.id() + "/" + layer.sources().indexOf(source));
		json.addProperty("pictureZoom", layer.pictureZoom(source));
		json.addProperty("minZoom", source.minZoom());
		json.addProperty("lastZoom", source.lastZoom());
		json.addProperty("maxZoom", source.maxZoom());
		json.addProperty("attribution", source.attribution());
		json.addProperty("shortAttribution", source.shortAttribution());
		GeoBounds bounds = source.bounds();
		if (bounds != null) {
			JsonArray box = new JsonArray();
			box.add(bounds.minLat());
			box.add(bounds.minLon());
			box.add(bounds.maxLat());
			box.add(bounds.maxLon());
			json.add("bounds", box);
		}
		return json;
	}

	/**
	 * What {@link Surroundings} are for the game's own map: all layers by place, those with imagery at the player's place
	 * (with the numbers of the sources that may have it) and those with some on screen. Asked for often while the map or the player
	 * moves, so the render thread only says which layers there are.
	 */
	static JsonObject layersNear(GeoPos place, GeoBounds area) {
		record Layers(List<MapLayer> all, List<String> favorites) {}

		Layers layers = BrowserBridge.onGame(() -> new Layers(Pantograph.layers().all(), List.copyOf(Pantograph.config().favoriteLayers)));
		JsonArray groups = new JsonArray();
		for (LayerGroups.Group group : LayerGroups.around(place, layers.all(), layers.favorites())) {
			JsonObject entry = new JsonObject();
			entry.addProperty("title", group.title(LayerNames.GAME));
			entry.addProperty("away", group.away(LayerNames.GAME));
			entry.addProperty("here", group.isHere());
			entry.addProperty("folded", group.kind().folded());
			entry.addProperty("saysPlace", group.saysPlace());
			entry.addProperty("country", group.country());
			entry.add("layers", ids(group.layers().stream()));
			groups.add(entry);
		}
		JsonObject json = new JsonObject();
		json.add("groups", groups);
		JsonObject covering = new JsonObject();
		for (MapLayer layer : layers.all()) {
			List<Integer> sources = layer.sourcesAt(place).stream().map(layer.sources()::indexOf).toList();
			if (!sources.isEmpty()) {
				covering.add(layer.id(), BrowserBridge.GSON.toJsonTree(sources));
			}
		}
		json.add("covering", covering);
		json.add("showing", ids(layers.all().stream().filter(layer -> layer.touches(area))));
		return json;
	}

	private static JsonElement ids(Stream<MapLayer> layers) {
		return BrowserBridge.GSON.toJsonTree(layers.map(MapLayer::id).toList());
	}

	/** Changes when {@link #info} may have: with the config, and the language. */
	private static int infoRevision() {
		return Objects.hash(System.identityHashCode(Pantograph.layers()), System.identityHashCode(Language.getInstance()));
	}

	/**
	 * What changes while playing: the player, the others, the selection and the notice.
	 *
	 * @param center where the page looks, or null
	 */
	static JsonObject state(GeoPos center) {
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
		PantographConfig.Players playerSettings = Pantograph.config().players;
		if (playerSettings.show) {
			for (OtherPlayers.Entry other : OtherPlayers.current(minecraft, tickProgress)) {
				JsonObject entry = position(other.pos());
				entry.addProperty("id", other.id().toString());
				entry.addProperty("skin", GameTextures.skinKey(other.id()));
				if (playerSettings.showNames) {
					entry.add("name", runs(PlayerHeads.nameOf(other, playerSettings)));
				}
				entry.addProperty("tooltip", lines(MapScreen.playerTooltip(other)));
				players.add(entry);
			}
		}
		json.add("players", players);
		json.addProperty("fonts", GameTextures.fontRevision());
		json.addProperty("headSize", playerSettings.headSize);
		json.addProperty("namesAbove", playerSettings.namePosition == PantographConfig.Players.NamePosition.ABOVE);

		if (center != null && ProjectionContext.available()) {
			json.add("blocks", blocksAround(center));
		}
		PantographConfig.Grid grid = Pantograph.config().grid;
		if (grid.show) {
			JsonObject entry = new JsonObject();
			entry.addProperty("blocks", grid.type == PantographConfig.Grid.Type.BLOCKS);
			entry.addProperty("contrast", grid.color == PantographConfig.Grid.Color.CONTRAST);
			entry.addProperty("color", color(grid.color.rgb()));
			entry.addProperty("opacity", grid.opacity / 100.0);
			entry.addProperty("lineWidth", grid.lineWidth);
			json.add("grid", entry);
		}
		if (Pantograph.config().journeyMap.show && JourneyMap.installed()) {
			JsonObject entry = new JsonObject();
			entry.addProperty("opacity", Pantograph.config().journeyMap.opacity / 100.0);
			json.add("journeyMap", entry);
		}
		json.addProperty("settings", settings().get("revision").getAsInt());

		WorldEditSelection.Placed placed = Pantograph.config().selection.show ? WorldEditSelection.placed() : null;
		if (placed != null) {
			json.add("selection", selection(placed));
		}

		Selections.Notice notice = Selections.notice();
		if (notice != null) {
			JsonObject entry = new JsonObject();
			entry.add("runs", runs(notice.text()));
			entry.addProperty("error", notice.error());
			json.add("notice", entry);
		}
		json.add("undo", availability(WorldEditCommands.unavailableReason(UNDO)));
		json.add("redo", availability(WorldEditCommands.unavailableReason(REDO)));
		json.add("selectionType", availability(MapActions.selectionTypeUnavailableReason(minecraft)));
		json.add("removePoint", availability(MapActions.removePointUnavailableReason(minecraft)));
		json.addProperty("shape", WorldEditSelection.current().shape().name());
		json.addProperty("panel", panelRevision(minecraft));
		json.addProperty("info", infoRevision());
		json.add("favoriteLayers", BrowserBridge.GSON.toJsonTree(Pantograph.config().favoriteLayers));
		return json;
	}

	/**
	 * A text as [[text, colour or null, style]], with the old formatting codes (§) applied as the game does. The style is
	 * left out if there is none: {font, bold, italic, underlined, strikethrough, obfuscated}.
	 */
	static JsonArray runs(Component text) {
		JsonArray runs = new JsonArray();
		StringBuilder part = new StringBuilder();
		Style[] current = {Style.EMPTY};
		StringDecomposer.iterateFormatted(text, Style.EMPTY, (position, style, character) -> {
			if (!(style.getFont() instanceof FontDescription.Resource)) {
				return true; // an item's or a player's picture, not a character
			}
			if (!style.equals(current[0])) {
				addRun(runs, part, current[0]);
				current[0] = style;
			}
			part.appendCodePoint(character);
			return true;
		});
		addRun(runs, part, current[0]);
		return runs;
	}

	private static void addRun(JsonArray runs, StringBuilder part, Style style) {
		if (part.isEmpty()) {
			return;
		}
		JsonArray run = new JsonArray();
		run.add(part.toString());
		run.add(style.getColor() == null ? null : color(style.getColor().getValue()));
		JsonObject looks = new JsonObject();
		if (style.getFont() instanceof FontDescription.Resource font && !font.equals(FontDescription.DEFAULT)) {
			looks.addProperty("font", font.id().toString());
		}
		addFlag(looks, "bold", style.isBold());
		addFlag(looks, "italic", style.isItalic());
		addFlag(looks, "underlined", style.isUnderlined());
		addFlag(looks, "strikethrough", style.isStrikethrough());
		addFlag(looks, "obfuscated", style.isObfuscated());
		if (!looks.isEmpty()) {
			run.add(looks);
		}
		runs.add(run);
		part.setLength(0);
	}

	private static void addFlag(JsonObject json, String name, boolean value) {
		if (value) {
			json.addProperty(name, true);
		}
	}

	private static String lines(List<Component> text) {
		return String.join("\n", text.stream().map(StringDecomposer::getPlainText).toList());
	}

	private static String color(int rgb) {
		return String.format(Locale.ROOT, "#%06x", rgb & 0xFFFFFF);
	}

	/**
	 * Where Minecraft's blocks are around a spot, as {@link GridGeometry} has it: a chunk corner {x, z} and the positions
	 * of it, of the next one along X and of the next one along Z. Null outside the projection.
	 */
	private static JsonObject blocksAround(GeoPos center) {
		BteProjection projection = ProjectionContext.projection();
		try {
			double[] block = projection.fromGeo(center);
			long x = GridGeometry.chunkCorner(block[0]);
			long z = GridGeometry.chunkCorner(block[1]);
			GeoPos[] corners = projection.corners(x, z, GridGeometry.CHUNK);
			JsonObject json = new JsonObject();
			json.addProperty("x", x);
			json.addProperty("z", z);
			json.add("origin", position(corners[0]));
			json.add("alongX", position(corners[1]));
			json.add("alongZ", position(corners[2]));
			return json;
		} catch (OutOfProjectionBoundsException e) {
			return null;
		}
	}

	// The sidebar's settings: the game's own, so changing them here changes them there

	/** The JourneyMap status is about what this page has found, not the game's own map. */
	private static List<SettingsSection> sections() {
		return MapScreen.settings(() -> JourneyMapOverlay.status(WebJourneyMap.count()));
	}

	/** The sections with their rows, and a revision that changes with them. */
	static JsonObject settings() {
		JsonArray sections = new JsonArray();
		for (SettingsSection section : sections()) {
			JsonObject entry = new JsonObject();
			entry.addProperty("id", section.id());
			entry.addProperty("title", section.title().getString());
			JsonArray rows = new JsonArray();
			for (SettingRow row : section.rows()) {
				rows.add(row.describe());
			}
			entry.add("rows", rows);
			sections.add(entry);
		}
		JsonObject json = new JsonObject();
		json.add("sections", sections);
		json.addProperty("revision", sections.hashCode());
		return json;
	}

	/** Changes a setting, as {@link SettingRow#change}. @return the settings then, or null if there is no such row */
	static JsonObject changeSetting(String sectionId, int row, int change) {
		for (SettingsSection section : sections()) {
			if (section.id().equals(sectionId) && row >= 0 && row < section.rows().size()) {
				section.rows().get(row).change(change);
				JsonObject json = settings();
				json.addProperty("ok", true);
				return json;
			}
		}
		return null;
	}

	private static JsonObject selection(WorldEditSelection.Placed placed) {
		PantographConfig.Selection settings = Pantograph.config().selection;
		JsonObject json = new JsonObject();
		json.addProperty("color", color(settings.color.rgb()));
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
			entry.addProperty("tooltip", lines(SelectionOverlay.tooltip(marker)));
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
		if (block[0] == fromX && block[1] == fromZ) {
			// Just a click. The server would still put the point on the ground, wherever it was.
			return new Selections.Notice(Component.empty(), false, 0, 0);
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

	/** Whether a command can be run from the page, and if not, why. */
	static JsonObject check(String command) {
		return availability(mayRun(command) ? WorldEditCommands.unavailableReason(command) : Component.translatable("pantograph.web.only_worldedit"));
	}

	private static boolean isWorldEdit(String command) {
		return command.startsWith("//");
	}

	/** Whether a text can be typed in chat: the server disconnects players who send other characters. */
	static boolean typeable(String text) {
		return text.length() <= MAX_TEXT_LENGTH && text.codePoints().allMatch(StringUtil::isAllowedChatCharacter);
	}

	/** Changes when {@link #panel} would: with the library, the commands the server offers, and the language. */
	private static String panelRevision(Minecraft minecraft) {
		int library = 1;
		for (List<? extends CommandLibrary.Item> items : List.of(Pantograph.library().commands, Pantograph.library().patterns)) {
			for (CommandLibrary.Item item : items) {
				library = 31 * library + Objects.hash(item.name(), item.text(), item.favorite());
			}
			library = 31 * library + items.size();
		}
		ClientPacketListener connection = minecraft.getConnection();
		return library + "/" + (connection == null ? 0 : System.identityHashCode(connection.getCommands()))
				+ "/" + System.identityHashCode(Language.getInstance());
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

	/** @return whether there is such a layer */
	static boolean setFavoriteLayer(String id, boolean favorite) {
		MapLayer layer = Pantograph.layers().get(id);
		if (layer == null) {
			return false;
		}
		Pantograph.setFavorite(layer, favorite);
		return true;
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
