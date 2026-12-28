package com.alpsbte.pantograph;

import com.alpsbte.pantograph.browser.BrowserBridge;
import com.alpsbte.pantograph.browser.StreetViewSync;
import com.alpsbte.pantograph.command.PantographCommand;
import com.alpsbte.pantograph.commands.CommandLibrary;
import com.alpsbte.pantograph.commands.WorldEditCommands;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.journeymap.JourneyMapOverlay;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.minimap.Minimap;
import com.alpsbte.pantograph.server.ServerChannel;
import com.alpsbte.pantograph.tiles.Countries;
import com.alpsbte.pantograph.tiles.LayerStack;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.tiles.MapLayers;
import com.alpsbte.pantograph.tiles.TileDiskCache;
import com.alpsbte.pantograph.tiles.TileSource;
import com.alpsbte.pantograph.tiles.TileTextures;
import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Entry point: config, the map key, connection events and {@code /pantograph}. */
public final class Pantograph implements ClientModInitializer {

	public static final String MOD_ID = "pantograph";
	public static final Logger LOGGER = LoggerFactory.getLogger("Pantograph");

	private static final String VERSION = versionOf(MOD_ID);
	private static final String SOURCES_URL = "https://github.com/AlpsBTE/Pantograph";

	private static KeyMapping openMapKey;
	private static KeyMapping toggleMinimapKey;
	private static PantographConfig config;
	private static CommandLibrary library;
	private static MapLayers layers;
	private static LayerStack layerStack;
	/**
	 * Tile textures per source, created when it is first drawn. Only those of layers that are shown are
	 * kept; all are closed on disconnect and config reload.
	 */
	private static final Map<TileSource, TileTextures> tiles = new HashMap<>();

	@Override
	public void onInitializeClient() {
		loadConfig();

		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		openMapKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.pantograph.open_map", InputConstants.Type.KEYBOARD, InputConstants.KEY_N, category));
		toggleMinimapKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.pantograph.toggle_minimap", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openMapKey.consumeClick()) {
				if (client.player != null && client.gui.screen() == null) {
					openMap(client);
				}
			}
			while (toggleMinimapKey.consumeClick()) {
				config.minimap.enabled = !config.minimap.enabled;
				saveConfig();
			}
			StreetViewSync.tick(client);
		});

		// Projection defaults per connection, and the server plugin's settings when it has one.
		ServerChannel.register();
		// WorldEdit's answers to commands run from the map.
		WorldEditCommands.register();
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> client.execute(() -> {
			ProjectionContext.reset();
			closeTiles();
			JourneyMapOverlay.reset();
		}));
		// Street View sync eases the camera every frame.
		LevelRenderEvents.END_MAIN.register(context -> StreetViewSync.frame(Minecraft.getInstance()));
		// The browser map's font and icons are drawn from the resource packs.
		ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(Identifier.fromNamespaceAndPath(MOD_ID, "browser_map"),
				(ResourceManagerReloadListener) manager -> BrowserBridge.resourcesReloaded());
		// The browser extension's way in; started once the game runs, so requests find a render thread.
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> BrowserBridge.configure(config.browser));
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			BrowserBridge.stop();
			closeTiles();
			JourneyMapOverlay.close();
		});

		// Under the chat, so chat messages stay readable over the minimap.
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Minimap.ID, new Minimap());

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> PantographCommand.register(dispatcher));

		LOGGER.info("Pantograph {} loaded, map layers {}", VERSION, layerStack.visible().stream().map(MapLayer::id).toList());
	}

	public static KeyMapping openMapKey() {
		return openMapKey;
	}

	public static PantographConfig config() {
		return config;
	}

	public static String version() {
		return VERSION;
	}

	public static void saveConfig() {
		config.save(configFile());
	}

	/** The saved WorldEdit patterns and commands. */
	public static CommandLibrary library() {
		return library;
	}

	public static void saveLibrary() {
		library.save(libraryFile());
	}

	/** The layers there are to choose from. */
	public static MapLayers layers() {
		return layers;
	}

	/** The layers on the map. Every change is saved right away. */
	public static LayerStack layerStack() {
		return layerStack;
	}

	public static boolean isFavorite(MapLayer layer) {
		return config.favoriteLayers.contains(layer.id());
	}

	/** Favourites are also listed at the top of the menu that adds layers. */
	public static void setFavorite(MapLayer layer, boolean favorite) {
		if (favorite != isFavorite(layer)) {
			if (favorite) {
				config.favoriteLayers.add(layer.id());
			} else {
				config.favoriteLayers.removeIf(layer.id()::equals);
			}
			saveConfig();
		}
	}

	/** Saves the layers on the map, and frees the textures of those no longer shown. */
	private static void layersChanged() {
		config.layers = layerStack.toConfig();
		saveConfig();
		closeTiles(textures -> layerStack.visible().stream().noneMatch(layer -> layer.sources().contains(textures.source())));
	}

	/** The tile textures of the layers drawn in this session. */
	public static Collection<TileTextures> loadedTiles() {
		return tiles.values();
	}

	/** The tile textures of a source, created on first use. */
	public static TileTextures tiles(TileSource source) {
		return tiles.computeIfAbsent(source, unused -> new TileTextures(source, tileCache(source),
				config.downloads.maxConcurrentDownloads, userAgent(), config.map.maxLoadedTiles));
	}

	/** Frees the textures of the sources that left the screen a while ago. */
	public static void closeIdleTiles() {
		closeTiles(TileTextures::isIdle);
	}

	/** The tiles of a source on disk; the in-game map and the one in the browser share them. */
	public static TileDiskCache tileCache(TileSource source) {
		return new TileDiskCache(FabricLoader.getInstance().getGameDir().resolve("cache").resolve(MOD_ID).resolve("tiles").resolve(source.id()));
	}

	public static void openMap(Minecraft client) {
		client.gui.setScreen(new MapScreen(config.map.defaultZoom, config.map.maxZoom));
	}

	/** Reads the config file again and re-resolves the projection for the current server. */
	public static void reloadConfig(Minecraft client) {
		loadConfig();
		closeTiles();
		BrowserBridge.closeTiles();
		BrowserBridge.configure(config.browser);
		if (client.getConnection() != null) {
			ProjectionContext.resolve(client, config);
		}
	}

	private static void loadConfig() {
		config = PantographConfig.load(configFile());
		layers = MapLayers.from(config);
		Countries.preload(layers.countries());
		layerStack = LayerStack.from(config, layers, Pantograph::layersChanged);
		library = CommandLibrary.load(libraryFile());
	}

	private static void closeTiles() {
		closeTiles(textures -> true);
	}

	private static void closeTiles(Predicate<TileTextures> which) {
		tiles.values().removeIf(textures -> {
			boolean close = which.test(textures);
			if (close) {
				textures.close();
			}
			return close;
		});
	}

	/** Identifies the application, as the OSM tile usage policy requires. */
	public static String userAgent() {
		return "Pantograph/" + VERSION + " (+" + SOURCES_URL + ") Minecraft/" + versionOf("minecraft");
	}

	private static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve(MOD_ID + ".json");
	}

	private static Path libraryFile() {
		return FabricLoader.getInstance().getConfigDir().resolve(MOD_ID + "-worldedit.json");
	}

	private static String versionOf(String modId) {
		return FabricLoader.getInstance().getModContainer(modId)
				.map(container -> container.getMetadata().getVersion().getFriendlyString())
				.orElse("unknown");
	}
}
