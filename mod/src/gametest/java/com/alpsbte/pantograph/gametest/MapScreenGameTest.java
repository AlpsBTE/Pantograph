package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.journeymap.JourneyMap;
import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.location.PlayerLocator;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.ExternalMap;
import com.alpsbte.pantograph.map.MapActions;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.map.MapView;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.tiles.MapLayers;
import com.alpsbte.pantograph.tiles.TileKey;
import com.alpsbte.pantograph.tiles.TileTextures;
import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import java.net.URI;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Stands the player on Stephansplatz, Vienna (where {@code /tpll 48.2082 16.3738} lands on a
 * TerraPlusMinus server), opens the map with the key, waits for the tiles, uses the controls and the
 * right-click menu's Teleport.
 */
public final class MapScreenGameTest implements FabricClientGameTest {

	private static final GeoPos VIENNA = new GeoPos(48.2082, 16.3738);

	@Override
	public void runTest(ClientGameTestContext context) {
		TestKeys.freeMapKey(context);
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			singleplayer.getConnection().waitForChunksRender();

			double[] xz;
			try {
				xz = context.computeOnClient(client -> ProjectionContext.projection().fromGeo(VIENNA));
			} catch (OutOfProjectionBoundsException e) {
				throw new AssertionError(e);
			}
			// Creative, so the player can't die while the map is open. Same height (on the flat ground),
			// facing south-west, so the arrow should point down-left on a north-up map.
			singleplayer.getServer().runCommand("gamemode creative @a");
			singleplayer.getServer().runCommand(String.format(Locale.ROOT, "tp @a %.2f ~ %.2f 45 0", xz[0], xz[1]));
			context.waitTicks(40);

			GeoPos located = context.computeOnClient(client ->
					PlayerLocator.locate(client.player, 1f).orElseThrow(() -> new AssertionError("player not on the map")).pos());
			assertNear("player position", VIENNA, located, 1e-4);

			// Standing still: the position must not depend on how far into the tick the frame is.
			context.runOnClient(client -> {
				GeoPos a = PlayerLocator.locate(client.player, 0f).orElseThrow().pos();
				GeoPos b = PlayerLocator.locate(client.player, 0.5f).orElseThrow().pos();
				GeoPos c = PlayerLocator.locate(client.player, 0.99f).orElseThrow().pos();
				if (!a.equals(b) || !a.equals(c)) {
					throw new AssertionError("Standing player jitters: " + a.format() + " / " + b.format() + " / " + c.format());
				}
			});

			// The minimap on the HUD (default: top left), once its tiles are in.
			context.waitFor(client -> {
				TileTextures tiles = Pantograph.tilesIfLoaded();
				return tiles != null && tiles.loadedCount() > 0 && tiles.queuedDownloads() == 0;
			}, 20 * 60);
			context.waitTicks(20);
			context.takeScreenshot("pantograph-minimap-default");

			// Cursor in the middle of the map, away from the buttons.
			context.getInput().setCursorPos(300, 300);
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
			context.waitForScreen(MapScreen.class);

			// All visible tiles loaded (downloaded or from the disk cache), and uploaded.
			context.waitFor(client -> {
				TileTextures tiles = Pantograph.tilesIfLoaded();
				return tiles != null && tiles.loadedCount() > 0 && tiles.queuedDownloads() == 0;
			}, 20 * 60);
			context.waitTicks(20);
			context.runOnClient(client -> {
				TileTextures tiles = Pantograph.tilesIfLoaded();
				Pantograph.LOGGER.info("Game test: {} tiles loaded, {} downloaded, {} from the disk cache",
						tiles.loadedCount(), tiles.downloads(), tiles.cacheHits());
			});
			context.takeScreenshot("pantograph-vienna");

			this.checkGrid(context, singleplayer, xz);

			context.getInput().scroll(-3);
			context.waitTicks(40);
			context.takeScreenshot("pantograph-vienna-zoomed-out");

			// Drag the map away from the player, then the center button centers it again.
			context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTick();
			context.getInput().moveCursor(-250, -150);
			context.waitTick();
			context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTicks(40);
			context.takeScreenshot("pantograph-dragged");
			context.clickScreenButton("pantograph.map.center");
			context.waitTicks(40);
			context.takeScreenshot("pantograph-recentered");

			// The zoom button on the left.
			context.clickScreenButton("pantograph.map.zoom_in");
			context.waitTicks(20);
			context.takeScreenshot("pantograph-zoom-button");

			// Right-click south-east of the player, then Teleport.
			double scale = context.computeOnClient(client -> (double) client.getWindow().getWidth() / client.getWindow().getGuiScaledWidth());
			int guiCenterX = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth() / 2);
			int guiCenterY = context.computeOnClient(client -> client.getWindow().getGuiScaledHeight() / 2);
			int clickX = guiCenterX + 60;
			int clickY = guiCenterY + 30;
			context.getInput().setCursorPos(clickX * scale, clickY * scale);
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
			context.waitTicks(5);
			context.takeScreenshot("pantograph-context-menu");
			// The menu opens upwards where it doesn't fit below the click.
			double[] teleportEntry = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).contextMenuEntry("pantograph.menu.teleport"));
			context.getInput().setCursorPos(teleportEntry[0] * scale, teleportEntry[1] * scale);
			context.waitTicks(2);
			context.takeScreenshot("pantograph-context-menu-hover");
			FakeTpll.lastTarget = null;
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitFor(client -> FakeTpll.lastTarget != null, 100);
			context.waitTicks(20);

			GeoPos target = FakeTpll.lastTarget;
			if (!(target.lat() < VIENNA.lat() && target.lon() > VIENNA.lon())) {
				throw new AssertionError("Teleport target " + target.format() + " is not south-east of " + VIENNA.format());
			}
			GeoPos arrived = context.computeOnClient(client -> PlayerLocator.locate(client.player, 1f).orElseThrow().pos());
			assertNear("position after teleport", target, arrived, 1e-5);
			Pantograph.LOGGER.info("Game test: teleported to {}", arrived.format());
			context.takeScreenshot("pantograph-teleported");

			// Right-click again, hover "Open in…", then Google Maps in its submenu.
			context.getInput().setCursorPos(clickX * scale, clickY * scale);
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
			context.waitTicks(3);
			GeoPos spot = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).contextMenuTarget());
			double[] openIn = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).contextMenuEntry("pantograph.menu.open_in"));
			context.getInput().setCursorPos(openIn[0] * scale, openIn[1] * scale);
			String googleMapsLabel = ExternalMap.GOOGLE_MAPS.translationKey();
			context.waitFor(client -> ((MapScreen) client.gui.screen()).contextMenuEntry(googleMapsLabel) != null, 20);
			double[] googleMaps = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).contextMenuEntry(googleMapsLabel));
			context.getInput().setCursorPos(googleMaps[0] * scale, googleMaps[1] * scale);
			context.waitTicks(2);
			context.takeScreenshot("pantograph-open-in");
			AtomicReference<URI> opened = new AtomicReference<>();
			context.runOnClient(client -> MapActions.browser = opened::set);
			try {
				context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
				context.waitFor(client -> opened.get() != null, 20);
			} finally {
				context.runOnClient(client -> MapActions.browser = Blaze3D::openUri);
			}
			String expected = ExternalMap.GOOGLE_MAPS.uri(spot).toString();
			if (!opened.get().toString().equals(expected)) {
				throw new AssertionError("Open in Google Maps opened " + opened.get() + ", expected " + expected);
			}
			if (context.computeOnClient(client -> ((MapScreen) client.gui.screen()).contextMenuTarget()) != null) {
				throw new AssertionError("The menu stayed open after opening a site");
			}
			Pantograph.LOGGER.info("Game test: opened {}", opened.get());

			// Sidebar: switch layers. Rows of the layer section: below the toggle row (4 + 20 + 4), the
			// sidebar border (1) and the section header (18), with 3 padding; 24 high each.
			context.clickScreenButton("pantograph.map.sidebar");
			context.waitTicks(5);
			int guiWidth = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth());
			int rowX = guiWidth - 4 - 170 + 60;
			int firstRowY = 4 + 20 + 4 + 1 + 18 + 3 + 12;
			context.takeScreenshot("pantograph-sidebar");

			// Rows: OpenStreetMap, Map Austria, Map Switzerland, Satellite, Orthophoto Austria, Orthophoto Switzerland.
			selectLayer(context, scale, rowX, firstRowY + 3 * 24, MapLayers.SENTINEL_2);
			context.takeScreenshot("pantograph-layer-satellite");

			selectLayer(context, scale, rowX, firstRowY + 4 * 24, MapLayers.BASEMAP_AT);
			context.takeScreenshot("pantograph-layer-austria");

			// Zoomed out over Austria's western border: orthophoto inside, Sentinel-2 around it.
			singleplayer.getServer().runCommand(tpCommand(new GeoPos(47.27, 9.6)));
			context.waitTicks(10);
			context.getInput().setCursorPos(300, 300);
			context.getInput().scroll(-14);
			context.waitTicks(20);
			context.waitFor(client -> Pantograph.tilesIfLoaded().queuedDownloads() == 0, 20 * 60);
			context.waitTicks(60);
			context.takeScreenshot("pantograph-layer-austria-border");

			// The national maps at the same border, a bit closer: Austria's is transparent outside
			// Austria, Switzerland's white outside Switzerland; both show OpenStreetMap there.
			context.getInput().scroll(4);
			selectLayer(context, scale, rowX, firstRowY + 24, MapLayers.BASEMAP_AT_MAP);
			context.waitTicks(40);
			context.takeScreenshot("pantograph-layer-map-austria");
			selectLayer(context, scale, rowX, firstRowY + 2 * 24, MapLayers.SWISSTOPO_MAP);
			context.waitTicks(40);
			context.takeScreenshot("pantograph-layer-map-switzerland");
			// Close up at the border: swisstopo sends plain white tiles for the Austrian side, OpenStreetMap shows there.
			// (Cursor back on the map: over the sidebar, scrolling scrolls the sidebar.)
			context.getInput().setCursorPos(300, 300);
			context.getInput().scroll(6);
			context.waitTicks(20);
			context.waitFor(client -> Pantograph.tilesIfLoaded().queuedDownloads() == 0, 20 * 60);
			context.waitTicks(60);
			context.takeScreenshot("pantograph-layer-map-switzerland-border");
			// Bavaria, inside swisstopo's rectangle but far from Switzerland: white tiles there, OpenStreetMap instead.
			singleplayer.getServer().runCommand(tpCommand(new GeoPos(47.95, 11.30)));
			context.waitTicks(20);
			context.waitFor(client -> Pantograph.tilesIfLoaded().queuedDownloads() == 0, 20 * 60);
			context.waitTicks(60);
			context.takeScreenshot("pantograph-layer-map-switzerland-outside");

			// Collapse the layer section by its header; the minimap section moves up.
			context.getInput().setCursorPos(rowX * scale, (4 + 20 + 4 + 1 + 9) * scale);
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTicks(2);
			context.takeScreenshot("pantograph-sidebar-collapsed");
			// With JourneyMap installed its section comes next: collapse it too.
			boolean journeyMap = JourneyMap.installed();
			int journeyMapHeaderY = 4 + 20 + 4 + 1 + 18 + 9;
			if (journeyMap) {
				click(context, scale, rowX, journeyMapHeaderY);
			}

			// Minimap settings. Rows start below both headers (+ 3 padding): show 18, position 28,
			// size 18, zoom 18, rotate 18, coordinates 18, direction 18. Controls sit 6 from the right edge.
			int innerX = guiWidth - 4 - 170 + 1;
			int rowsTop = 4 + 20 + 4 + 1 + 18 + (journeyMap ? 18 : 0) + 18 + 3;
			int positionTop = rowsTop + 18;
			int zoomTop = positionTop + 28 + 18;
			int rotateTop = zoomTop + 18;
			int coordinatesTop = rotateTop + 18;
			int directionTop = coordinatesTop + 18;
			int pickerLeft = innerX + 168 - 6 - 34;
			click(context, scale, pickerLeft + 26, positionTop + 3 + 17);
			int zoomMinusLeft = innerX + 168 - 6 - 11 - 34 - 11;
			click(context, scale, zoomMinusLeft + 5, zoomTop + 9);
			click(context, scale, zoomMinusLeft + 5, zoomTop + 9);
			click(context, scale, innerX + 40, rotateTop + 9);
			click(context, scale, innerX + 40, coordinatesTop + 9);
			click(context, scale, innerX + 40, directionTop + 9);
			context.takeScreenshot("pantograph-sidebar-minimap");
			context.runOnClient(client -> {
				var minimap = Pantograph.config().minimap;
				if (minimap.corner != com.alpsbte.pantograph.config.PantographConfig.Corner.BOTTOM_RIGHT
						|| minimap.zoom != 15 || !minimap.rotate || !minimap.showCoordinates || !minimap.showDirection) {
					throw new AssertionError("Minimap settings: corner " + minimap.corner + ", zoom " + minimap.zoom
							+ ", rotate " + minimap.rotate + ", coordinates " + minimap.showCoordinates
							+ ", direction " + minimap.showDirection);
				}
			});
			// Expand the sections again (the sidebar remembers it), for the later tests.
			if (journeyMap) {
				click(context, scale, rowX, journeyMapHeaderY);
			}
			click(context, scale, rowX, 4 + 20 + 4 + 1 + 9);
			context.clickScreenButton("pantograph.map.sidebar");
			context.waitTicks(2);

			// The changed minimap on the HUD: bottom right, turned with the player (facing south-west).
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
			context.waitForScreen(null);
			context.waitTicks(20);
			context.waitFor(client -> Pantograph.tilesIfLoaded().queuedDownloads() == 0, 20 * 60);
			context.waitTicks(40);
			context.takeScreenshot("pantograph-minimap-changed");
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
			context.waitForScreen(MapScreen.class);

			this.checkOrthophotoMaxZoom(context, singleplayer);

			// Close with the button, open and close with the key.
			context.clickScreenButton("pantograph.map.close");
			context.waitForScreen(null);
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
			context.waitForScreen(MapScreen.class);
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
			context.waitForScreen(null);
		}
	}

	/**
	 * The grid: the player stands exactly on a chunk corner, so the marker sits on a grid crossing.
	 * Chunks at zoom 18, blocks at zoom 20, on the map and on satellite imagery; then the sidebar section.
	 * Leaves the grid off and the zoom as it was.
	 */
	private void checkGrid(ClientGameTestContext context, TestSingleplayerContext singleplayer, double[] xz) {
		long cornerX = Math.floorDiv((long) xz[0], 16) * 16;
		long cornerZ = Math.floorDiv((long) xz[1], 16) * 16;
		singleplayer.getServer().runCommand(String.format(Locale.ROOT, "tp @a %d ~ %d", cornerX, cornerZ));
		context.waitTicks(20);
		context.runOnClient(client -> {
			var grid = Pantograph.config().grid;
			grid.show = true;
			grid.type = com.alpsbte.pantograph.config.PantographConfig.Grid.Type.CHUNKS;
			grid.onMinimap = true;
		});
		pressPlus(context, 2);
		context.waitFor(client -> Pantograph.tilesIfLoaded().queuedDownloads() == 0, 20 * 60);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-grid-chunks");
		// The minimap too (the map is closed for it: the minimap hides under the full map).
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
		context.waitForScreen(null);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-grid-minimap");
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
		context.waitForScreen(MapScreen.class);

		context.runOnClient(client -> Pantograph.config().grid.type = com.alpsbte.pantograph.config.PantographConfig.Grid.Type.BLOCKS);
		pressPlus(context, 2);
		context.waitFor(client -> Pantograph.tilesIfLoaded().queuedDownloads() == 0, 20 * 60);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-grid-blocks");

		String layer = context.computeOnClient(client -> Pantograph.layer().id());
		context.runOnClient(client -> Pantograph.selectLayer(Pantograph.layers().get(MapLayers.BASEMAP_AT)));
		context.waitFor(client -> Pantograph.tilesIfLoaded() != null && Pantograph.tilesIfLoaded().loadedCount() > 0
				&& Pantograph.tilesIfLoaded().queuedDownloads() == 0, 20 * 60);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-grid-blocks-orthophoto");

		// The Grid section, scrolled into view in the sidebar.
		context.clickScreenButton("pantograph.map.sidebar");
		// One frame first: the sidebar learns its place on screen when it is drawn.
		context.waitTicks(2);
		int guiWidth = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth());
		double scale = context.computeOnClient(client -> (double) client.getWindow().getGuiScale());
		context.getInput().setCursorPos((guiWidth - 90) * scale, 150 * scale);
		context.getInput().scroll(-30);
		context.waitTicks(5);
		context.takeScreenshot("pantograph-grid-sidebar");
		// Back to the top: the later steps click the layer rows by position.
		context.getInput().scroll(30);
		context.waitTicks(2);
		context.clickScreenButton("pantograph.map.sidebar");

		context.runOnClient(client -> {
			Pantograph.config().grid.show = false;
			Pantograph.selectLayer(Pantograph.layers().get(layer));
		});
		context.getInput().setCursorPos(300, 300);
		for (int i = 0; i < 4; i++) {
			context.getInput().pressKey(TestKeys.KEYPAD_MINUS);
		}
		context.waitTicks(20);
	}

	/**
	 * Austria's orthophoto at the deepest zoom, in the countryside: basemap.at has zoom 20 only in Vienna and
	 * answers 404 elsewhere, so zoom 19 has to stand in, scaled up, instead of the Sentinel-2 fallback.
	 */
	private void checkOrthophotoMaxZoom(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		GeoPos countryside = new GeoPos(47.5, 14.5);
		singleplayer.getServer().runCommand(tpCommand(countryside));
		context.runOnClient(client -> Pantograph.selectLayer(Pantograph.layers().get(MapLayers.BASEMAP_AT)));
		context.getInput().setCursorPos(300, 300);
		context.getInput().scroll(40);
		context.waitTicks(20);
		context.waitFor(client -> Pantograph.tilesIfLoaded().queuedDownloads() == 0, 20 * 60);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layer-austria-max-zoom");
		context.runOnClient(client -> {
			TileTextures tiles = Pantograph.tilesIfLoaded();
			int zoom = Pantograph.layer().source().maxZoom();
			int perSide = TileKey.tilesPerSide(zoom);
			TileKey deepest = new TileKey(zoom, (int) (MapView.mercatorX(countryside.lon()) * perSide),
					(int) (MapView.mercatorY(countryside.lat()) * perSide));
			boolean standIn = tiles.peek(deepest.ancestor(1)) != null;
			if (!tiles.isNotFound(deepest) || !standIn) {
				throw new AssertionError("Expected the deepest zoom to be missing and the one above to stand in at " + deepest
						+ ": not found " + tiles.isNotFound(deepest) + ", above loaded " + standIn);
			}
		});
	}

	private static void pressPlus(ClientGameTestContext context, int times) {
		for (int i = 0; i < times; i++) {
			context.getInput().pressKey(TestKeys.KEYPAD_PLUS);
		}
	}

	private static void click(ClientGameTestContext context, double scale, int x, int y) {
		context.getInput().setCursorPos(x * scale, y * scale);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	private static void selectLayer(ClientGameTestContext context, double scale, int x, int y, String expected) {
		context.getInput().setCursorPos(x * scale, y * scale);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
		String selected = context.computeOnClient(client -> Pantograph.layer().id());
		if (!selected.equals(expected)) {
			throw new AssertionError("Selected layer " + selected + ", expected " + expected);
		}
		context.waitFor(client -> {
			TileTextures tiles = Pantograph.tilesIfLoaded();
			return tiles != null && tiles.loadedCount() > 0 && tiles.queuedDownloads() == 0;
		}, 20 * 60);
		context.waitTicks(20);
	}

	private static String tpCommand(GeoPos pos) {
		try {
			double[] xz = new com.alpsbte.pantograph.projection.BteProjection(
					com.alpsbte.pantograph.projection.ProjectionSettings.DEFAULT).fromGeo(pos);
			return String.format(Locale.ROOT, "tp @a %.2f ~ %.2f", xz[0], xz[1]);
		} catch (OutOfProjectionBoundsException e) {
			throw new AssertionError(e);
		}
	}

	private static void assertNear(String what, GeoPos expected, GeoPos actual, double tolerance) {
		if (Math.abs(expected.lat() - actual.lat()) > tolerance || Math.abs(expected.lon() - actual.lon()) > tolerance) {
			throw new AssertionError(what + ": " + actual.format() + ", expected " + expected.format());
		}
	}
}
