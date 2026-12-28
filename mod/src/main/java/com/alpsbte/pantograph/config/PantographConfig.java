package com.alpsbte.pantograph.config;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.tiles.LayerCategory;
import com.alpsbte.pantograph.tiles.MapLayers;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code config/pantograph.json}. Read once at startup; missing keys get their defaults and the file
 * is written back, so new options show up in existing files.
 */
public final class PantographConfig {

	/** The layers on the map, topmost first (see MapLayers for the built-in ones). */
	public List<Layer> layers = new ArrayList<>(List.of(new Layer(MapLayers.OSM, true)));
	/** Ids of the layers listed first in the menu that adds them. */
	public List<String> favoriteLayers = new ArrayList<>();
	public Downloads downloads = new Downloads();
	public MapSettings map = new MapSettings();
	public Minimap minimap = new Minimap();
	public Players players = new Players();
	public Grid grid = new Grid();
	public Selection selection = new Selection();
	public Command command = new Command();
	public JourneyMap journeyMap = new JourneyMap();
	public Browser browser = new Browser();
	public Projection projection = new Projection();
	/** Extra layers to choose from. A custom layer with a built-in id replaces the built-in one. */
	public List<CustomLayer> customLayers = new ArrayList<>();

	public static final class Downloads {
		/** Parallel downloads per tile server. The OSM tile policy asks for at most 2. */
		public int maxConcurrentDownloads = 2;
	}

	/** A layer on the map. */
	public static final class Layer {
		public String id;
		public boolean visible = true;

		public Layer() {}

		public Layer(String id, boolean visible) {
			this.id = id;
			this.visible = visible;
		}
	}

	public static final class CustomLayer {
		public String id;
		/** What the dataset is called, e.g. "swisstopo SWISSIMAGE"; the countries and category are shown with it. */
		public String name;
		/** What else to say about it, e.g. its resolution. */
		public String description;
		public LayerCategory category;
		/** Where it is, as ISO 3166 codes like "AT". The menu that adds layers lists it there; without any, under "Custom". */
		public List<String> countries;
		/** The part of the country it is limited to, if it is, e.g. "Bavaria". Set the bounds too. */
		public String area;
		/** Short credit for the minimap; the full attribution if not set. */
		public String shortAttribution;
		/** Tile URL with {z}, {x} and {y}, or a WMS's GetMap URL with {bbox}. Raster tiles, 256 px, Web Mercator. */
		public String url;
		public int maxZoom = 19;
		/** Shown on the map at all times. Set it to what the tile server requires. */
		public String attribution = "";
		/** Optional coverage, [minLat, minLon, maxLat, maxLon]. No tiles are requested outside it. */
		public double[] bounds;
		/** Whether near-white pixels mean "no imagery" and let the layers below show through. */
		public boolean whiteIsNoData;
		/** Whether a completely white tile means "no tile here" (white inside a tile stays). */
		public boolean whiteTileIsMissing;
	}

	/** Screen corner the minimap sits in. */
	public enum Corner {
		TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT;

		public boolean top() {
			return this == TOP_LEFT || this == TOP_RIGHT;
		}

		public boolean left() {
			return this == TOP_LEFT || this == BOTTOM_LEFT;
		}
	}

	public static final class Minimap {
		public static final int MIN_SIZE = 64;
		public static final int MAX_SIZE = 256;
		public static final double MIN_ZOOM = 8;

		public boolean enabled = true;
		public Corner corner = Corner.TOP_LEFT;
		/** Side length in GUI pixels. */
		public int size = 112;
		public double zoom = 16;
		/** Turn the map so the direction you face is up, instead of north. */
		public boolean rotate = false;
		/** Show your coordinates next to the minimap. */
		public boolean showCoordinates = false;
		/**
		 * Show the real-world direction you face below the minimap. Minecraft's north isn't true north
		 * in the BTE projection, and the difference changes from region to region.
		 */
		public boolean showDirection = false;
	}

	/** The WorldEdit selection on the map (sent by the server plugin). */
	public static final class Selection {
		public enum Color {
			ORANGE(0xFF9A1F),
			RED(0xFF3B3B),
			YELLOW(0xFFE030),
			GREEN(0x40E040),
			CYAN(0x30E0FF),
			MAGENTA(0xFF50F0),
			WHITE(0xFFFFFF);

			private final int rgb;

			Color(int rgb) {
				this.rgb = rgb;
			}

			public int rgb() {
				return this.rgb;
			}
		}

		public boolean show = true;
		public Color color = Color.ORANGE;
		/** Tint the selected area, not only outline it. */
		public boolean fill = true;
		public boolean onMinimap = true;
	}

	/** The commands run from the map, from the map in the browser and from the browser extension. */
	public static final class Command {
		/** Add them to the chat's history, so arrow up in chat brings them back like typed ones. */
		public boolean addToChatHistory = false;
	}

	public static final class Grid {
		public static final int MIN_OPACITY = 10;
		public static final int MAX_OPACITY = 100;
		public static final int MAX_LINE_WIDTH = 3;

		public enum Type {
			/** Chunk lines (every 16 blocks). */
			CHUNKS,
			/** Block lines, chunk lines stronger. */
			BLOCKS
		}

		public enum Color {
			/** A light line with dark edges: visible on maps and imagery. */
			CONTRAST(0xFFFFFF),
			WHITE(0xFFFFFF),
			BLACK(0x000000),
			RED(0xE03030),
			YELLOW(0xFFD820),
			CYAN(0x20D8FF);

			private final int rgb;

			Color(int rgb) {
				this.rgb = rgb;
			}

			public int rgb() {
				return this.rgb;
			}
		}

		public boolean show = false;
		public Type type = Type.CHUNKS;
		public Color color = Color.CONTRAST;
		/** Percent. */
		public int opacity = 60;
		/** Screen pixels. */
		public int lineWidth = 1;
		public boolean onMinimap = false;
	}

	/** JourneyMap's map drawn over the map layers (only with JourneyMap installed). */
	public static final class JourneyMap {
		public static final int MIN_OPACITY = 10;
		public static final int MAX_OPACITY = 100;

		/** JourneyMap's map types that it saves as images, with their folder names. */
		public enum MapType {
			DAY,
			NIGHT,
			TOPO,
			BIOME;

			/** JourneyMap's folder of this map type: its name in lower case. */
			public String folder() {
				return this.name().toLowerCase(Locale.ROOT);
			}
		}

		public boolean show = false;
		public MapType type = MapType.DAY;
		/** Percent. */
		public int opacity = 80;
		public boolean onMinimap = false;
	}

	/** The local bridge the browser extension talks to. */
	public static final class Browser {
		public static final int DEFAULT_PORT = 47480;

		/** Listen for the browser extension on the loopback address. */
		public boolean enabled = true;
		/** Must match the port set in the extension's options. */
		public int port = DEFAULT_PORT;
	}

	public static final class Players {
		public static final int MIN_HEAD_SIZE = 8;
		public static final int MAX_HEAD_SIZE = 24;

		public enum NamePosition {
			BELOW,
			ABOVE
		}

		/** Show the other players on the map (and ask the server for their positions). */
		public boolean show = true;
		/** Their names below (or above) their heads on the full map. */
		public boolean showNames = true;
		/** Where the names are, relative to the heads. */
		public NamePosition namePosition = NamePosition.BELOW;
		/** Names as in the player list (tab), with the server's rank prefix and colours, instead of the plain account name. */
		public boolean displayNames = false;
		/** Also on the minimap (smaller, without names). */
		public boolean onMinimap = true;
		/** Head size on the full map in GUI pixels; rounded to whole screen pixels per skin pixel. */
		public int headSize = 12;
	}

	public static final class MapSettings {
		/** Zoom the map opens at. */
		public double defaultZoom = 16;
		/** Deepest zoom, past the tile server's maxZoom (tiles get scaled up). */
		public double maxZoom = 21;
		/** Tile textures kept in memory per tile source (256 KiB of RAM and of video memory each). */
		public int maxLoadedTiles = 256;
	}

	public static final class Projection {
		/**
		 * Offset used on every server, if set. Mirrors TerraPlusMinus' terrain_offset.x / terrain_offset.z.
		 * Takes precedence over {@link #servers}.
		 */
		public Offset override = null;
		/** Offset per server address, as typed in the server list (e.g. "play.example.net"). */
		public Map<String, Offset> servers = new LinkedHashMap<>();
	}

	public static final class Offset {
		public double x;
		public double z;

		public Offset() {}

		public Offset(double x, double z) {
			this.x = x;
			this.z = z;
		}
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();

	public static PantographConfig load(Path file) {
		PantographConfig config = null;
		if (Files.isRegularFile(file)) {
			try (Reader reader = Files.newBufferedReader(file)) {
				JsonElement json = JsonParser.parseReader(reader);
				config = GSON.fromJson(json, PantographConfig.class);
				if (config != null && !json.getAsJsonObject().has("layers")) {
					config.layers = layersOf(json.getAsJsonObject());
				}
			} catch (IOException | JsonParseException e) {
				Pantograph.LOGGER.error("Could not read {}, using defaults (the file is left untouched)", file, e);
				PantographConfig defaults = new PantographConfig();
				defaults.sanitize();
				return defaults;
			}
		}
		if (config == null) {
			config = new PantographConfig();
		}
		config.sanitize();
		config.save(file);
		return config;
	}

	/**
	 * The layers of a config from 1.0.0, where one was selected ("layer") and another shown where that one had no imagery:
	 * a fixed one for the built-in layers, the "fallback" of a custom one.
	 */
	private static List<Layer> layersOf(JsonObject old) {
		String selected = string(old, "layer");
		if (selected == null) {
			return new PantographConfig().layers;
		}
		String fallback = switch (selected) {
			case MapLayers.BASEMAP_AT_MAP, MapLayers.SWISSTOPO_MAP -> MapLayers.OSM;
			case MapLayers.BASEMAP_AT, MapLayers.SWISSTOPO -> MapLayers.SENTINEL_2;
			default -> null;
		};
		if (old.get("customLayers") instanceof JsonArray customLayers) {
			for (JsonElement custom : customLayers) {
				if (custom instanceof JsonObject layer && selected.equals(string(layer, "id"))) {
					fallback = string(layer, "fallback");
				}
			}
		}
		List<Layer> layers = new ArrayList<>(List.of(new Layer(selected, true)));
		if (fallback != null) {
			layers.add(new Layer(fallback, true));
		}
		return layers;
	}

	private static String string(JsonObject json, String key) {
		return json.get(key) instanceof JsonPrimitive value ? value.getAsString() : null;
	}

	public void save(Path file) {
		try {
			Files.createDirectories(file.getParent());
			try (Writer writer = Files.newBufferedWriter(file)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			Pantograph.LOGGER.warn("Could not write {}", file, e);
		}
	}

	/** Fills in sections that are missing from the file and clamps values to sane ranges. */
	private void sanitize() {
		if (this.layers == null) this.layers = new PantographConfig().layers;
		// Each only once.
		Set<String> ids = new HashSet<>();
		this.layers.removeIf(layer -> layer == null || layer.id == null || !ids.add(layer.id));
		if (this.favoriteLayers == null) this.favoriteLayers = new ArrayList<>();
		this.favoriteLayers.removeIf(java.util.Objects::isNull);
		if (this.downloads == null) this.downloads = new Downloads();
		if (this.customLayers == null) this.customLayers = new ArrayList<>();
		if (this.map == null) this.map = new MapSettings();
		if (this.projection == null) this.projection = new Projection();
		if (this.projection.servers == null) this.projection.servers = new LinkedHashMap<>();

		this.downloads.maxConcurrentDownloads = Math.clamp(this.downloads.maxConcurrentDownloads, 1, 8);
		this.customLayers.removeIf(java.util.Objects::isNull);

		this.map.maxZoom = Math.clamp(this.map.maxZoom, 2, 24);
		this.map.defaultZoom = Math.clamp(this.map.defaultZoom, 0, this.map.maxZoom);
		this.map.maxLoadedTiles = Math.clamp(this.map.maxLoadedTiles, 64, 4096);

		if (this.grid == null) this.grid = new Grid();
		if (this.grid.type == null) this.grid.type = Grid.Type.CHUNKS;
		if (this.grid.color == null) this.grid.color = Grid.Color.CONTRAST;
		this.grid.opacity = Math.clamp(this.grid.opacity, Grid.MIN_OPACITY, Grid.MAX_OPACITY);
		this.grid.lineWidth = Math.clamp(this.grid.lineWidth, 1, Grid.MAX_LINE_WIDTH);

		if (this.journeyMap == null) this.journeyMap = new JourneyMap();
		if (this.journeyMap.type == null) this.journeyMap.type = JourneyMap.MapType.DAY;
		this.journeyMap.opacity = Math.clamp(this.journeyMap.opacity, JourneyMap.MIN_OPACITY, JourneyMap.MAX_OPACITY);

		if (this.command == null) this.command = new Command();

		if (this.browser == null) this.browser = new Browser();
		if (this.browser.port < 1024 || this.browser.port > 65535) this.browser.port = Browser.DEFAULT_PORT;

		if (this.players == null) this.players = new Players();
		if (this.players.namePosition == null) this.players.namePosition = Players.NamePosition.BELOW;
		this.players.headSize = Math.clamp(this.players.headSize, Players.MIN_HEAD_SIZE, Players.MAX_HEAD_SIZE);

		if (this.minimap == null) this.minimap = new Minimap();
		if (this.minimap.corner == null) this.minimap.corner = Corner.TOP_LEFT;
		this.minimap.size = Math.clamp(this.minimap.size, Minimap.MIN_SIZE, Minimap.MAX_SIZE);
		this.minimap.zoom = Math.clamp(this.minimap.zoom, Minimap.MIN_ZOOM, this.map.maxZoom);
	}
}
