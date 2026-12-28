package com.alpsbte.pantograph.gametest;

import static com.alpsbte.pantograph.gametest.TestMouse.click;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.location.PlayerLocator;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.ExternalMap;
import com.alpsbte.pantograph.map.MapActions;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.tiles.LayerCategory;
import com.alpsbte.pantograph.tiles.LayerGroups;
import com.alpsbte.pantograph.tiles.LayerNames;
import com.alpsbte.pantograph.tiles.MapLayers;
import com.alpsbte.pantograph.tiles.TileKey;
import com.alpsbte.pantograph.tiles.TileSource;
import com.alpsbte.pantograph.tiles.TileTextures;
import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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

			TestLayers.show(context, MapLayers.OSM);
			// The minimap on the HUD (default: top left), once its tiles are in.
			TestLayers.waitForTiles(context);
			context.waitTicks(20);
			context.takeScreenshot("pantograph-minimap-default");

			// Cursor in the middle of the map, away from the buttons.
			context.getInput().setCursorPos(300, 300);
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
			context.waitForScreen(MapScreen.class);

			// All visible tiles loaded (downloaded or from the disk cache), and uploaded.
			TestLayers.waitForTiles(context);
			context.waitTicks(20);
			context.runOnClient(client -> {
				TileTextures tiles = TestLayers.tiles(MapLayers.OSM);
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

			context.clickScreenButton("pantograph.map.sidebar");
			context.waitTicks(5);
			int guiWidth = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth());
			int rowX = guiWidth - 4 - 170 + 60;
			context.takeScreenshot("pantograph-sidebar");
			this.checkLayers(context, singleplayer, scale, rowX);

			// Collapse the layer section by its header; the others are collapsed from the start.
			TestSidebar.toggle(context, scale, "layer");
			context.takeScreenshot("pantograph-sidebar-collapsed");
			TestSidebar.toggle(context, scale, "minimap");

			// Minimap settings: show 18, position 28,
			// size 18, zoom 18, rotate 18, coordinates 18, direction 18. Controls sit 6 from the right edge.
			int innerX = guiWidth - 4 - 170 + 1;
			int positionTop = TestSidebar.rowsTop(context, "minimap") + 18;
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
			// Only the layers expanded again (the sidebar remembers it), for the later tests.
			TestSidebar.toggle(context, scale, "minimap");
			TestSidebar.toggle(context, scale, "layer");
			context.clickScreenButton("pantograph.map.sidebar");
			context.waitTicks(2);

			// The changed minimap on the HUD: bottom right, turned with the player (facing south-west).
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
			context.waitForScreen(null);
			context.waitTicks(20);
			TestLayers.waitForTiles(context);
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
	 * The layer section and the menu that adds layers: two national orthophotos on the map at once, then reordering, hiding
	 * and removing layers with the mouse. Starts and ends with the sidebar open; only OpenStreetMap is on the map before.
	 */
	private void checkLayers(ClientGameTestContext context, TestSingleplayerContext singleplayer, double scale, int rowX) {
		// Below the toolbar (4 + 20 + 4), the sidebar's border (1) and the section's header (18): the button (16, with 3
		// around it), then the rows, 24 high each.
		int sectionTop = 4 + 20 + 4 + 1 + 18;
		int addY = sectionTop + 3 + 8;
		int firstRowY = sectionTop + 22 + 12;
		int removeX = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth()) - 4 - 1 - 7;

		click(context, scale, rowX, addY);
		context.takeScreenshot("pantograph-add-layer");
		int[] panel = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).layerPanel().bounds());
		click(context, scale, panel[0] + 60, panel[1] + 5 + 8);
		context.getInput().typeChars("basemap orthophoto");
		context.waitTicks(2);
		context.takeScreenshot("pantograph-add-layer-search");
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_RETURN));
		context.waitTicks(2);
		TestLayers.expect(context, MapLayers.BASEMAP_AT, MapLayers.OSM);
		// Again: it is on the map already, and Enter alone removes nothing.
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_RETURN));
		context.waitTicks(2);
		TestLayers.expect(context, MapLayers.BASEMAP_AT, MapLayers.OSM);

		// With the mouse: the categories in a line below the search field (All, Maps, Orthophotos, Satellite), then the list:
		// a title (15 high) for every place, and its layers (24 high).
		click(context, scale, rowX, addY);
		click(context, scale, rowX, addY);
		int listX = panel[0] + panel[2] - 60;
		int starX = panel[0] + panel[2] - 24;
		int listTop = panel[1] + 5 + 16 + 4 + 14 + 5;
		clickCategory(context, scale, panel, 2);
		// All of Austria's are listed, as this is Vienna; those of the countries further away are folded below them.
		int swissTop = listTop + LayerGroups.find(LayerGroups.around(VIENNA, MapLayers.BUILT_IN, List.of()), "", LayerCategory.ORTHOPHOTO, LayerNames.GAME)
				.stream().takeWhile(group -> !"CH".equals(group.country()))
				.mapToInt(group -> 15 + (group.kind().folded() ? 0 : 24 * group.layers().size())).sum();
		click(context, scale, listX, swissTop + 7);
		context.takeScreenshot("pantograph-add-layer-category");
		click(context, scale, listX, swissTop + 15 + 12);
		TestLayers.expect(context, MapLayers.SWISSTOPO, MapLayers.BASEMAP_AT, MapLayers.OSM);
		clickCategory(context, scale, panel, 3);
		click(context, scale, listX, listTop + 15 + 12);
		TestLayers.expect(context, MapLayers.SENTINEL_2, MapLayers.SWISSTOPO, MapLayers.BASEMAP_AT, MapLayers.OSM);
		// A second click takes it off the map again.
		click(context, scale, listX, listTop + 15 + 12);
		TestLayers.expect(context, MapLayers.SWISSTOPO, MapLayers.BASEMAP_AT, MapLayers.OSM);
		click(context, scale, listX, listTop + 15 + 12);
		TestLayers.expect(context, MapLayers.SENTINEL_2, MapLayers.SWISSTOPO, MapLayers.BASEMAP_AT, MapLayers.OSM);
		context.takeScreenshot("pantograph-add-layer-added");

		// Its star: in "All" it then comes first, under its own title; a click there takes it off the map.
		click(context, scale, starX, listTop + 15 + 12);
		clickCategory(context, scale, panel, 0);
		context.takeScreenshot("pantograph-add-layer-favorite");
		click(context, scale, listX, listTop + 15 + 12);
		TestLayers.expect(context, MapLayers.SWISSTOPO, MapLayers.BASEMAP_AT, MapLayers.OSM);
		click(context, scale, listX, listTop + 15 + 12);
		context.runOnClient(client -> {
			if (!Pantograph.config().favoriteLayers.equals(List.of(MapLayers.SENTINEL_2))) {
				throw new AssertionError("Favourites " + Pantograph.config().favoriteLayers);
			}
			Pantograph.setFavorite(Pantograph.layers().get(MapLayers.SENTINEL_2), false);
		});
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_ESCAPE));
		context.waitTicks(2);
		context.runOnClient(client -> {
			if (!(client.gui.screen() instanceof MapScreen screen) || screen.layerPanel().isOpen()) {
				throw new AssertionError("Esc should close the menu, and only that");
			}
		});

		// The satellite image from the top to below the orthophotos.
		press(context, scale, rowX, firstRowY);
		moveTo(context, scale, rowX, firstRowY + 40);
		context.waitTicks(2);
		context.takeScreenshot("pantograph-layer-dragged");
		moveTo(context, scale, rowX, firstRowY + 2 * 24 + 5);
		release(context);
		TestLayers.expect(context, MapLayers.SWISSTOPO, MapLayers.BASEMAP_AT, MapLayers.SENTINEL_2, MapLayers.OSM);
		// Called off with Esc: back where it was, and the map stays open.
		press(context, scale, rowX, firstRowY);
		moveTo(context, scale, rowX, firstRowY + 40);
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_ESCAPE));
		release(context);
		TestLayers.expect(context, MapLayers.SWISSTOPO, MapLayers.BASEMAP_AT, MapLayers.SENTINEL_2, MapLayers.OSM);

		// Over the border: Austria's and Switzerland's orthophoto at once, the satellite image in Germany and Italy.
		singleplayer.getServer().runCommand(tpCommand(new GeoPos(47.27, 9.6)));
		context.waitTicks(10);
		context.getInput().setCursorPos(300, 300);
		context.getInput().scroll(-14);
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layers-orthophotos");
		context.getInput().scroll(8);
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layers-orthophotos-border");

		// Hide Switzerland's, and show it again; then remove it.
		click(context, scale, rowX, firstRowY);
		TestLayers.expect(context, "(" + MapLayers.SWISSTOPO + ")", MapLayers.BASEMAP_AT, MapLayers.SENTINEL_2, MapLayers.OSM);
		TestLayers.waitForTiles(context);
		context.waitTicks(20);
		context.takeScreenshot("pantograph-layers-hidden");
		click(context, scale, rowX, firstRowY);
		TestLayers.expect(context, MapLayers.SWISSTOPO, MapLayers.BASEMAP_AT, MapLayers.SENTINEL_2, MapLayers.OSM);
		click(context, scale, removeX, firstRowY);
		TestLayers.expect(context, MapLayers.BASEMAP_AT, MapLayers.SENTINEL_2, MapLayers.OSM);

		// The national maps at the same border: Austria's is transparent outside Austria, Switzerland's white outside
		// Switzerland; both show OpenStreetMap there.
		TestLayers.show(context, MapLayers.BASEMAP_AT_MAP, MapLayers.OSM);
		context.getInput().setCursorPos(300, 300);
		context.getInput().scroll(-4);
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layer-map-austria");
		TestLayers.show(context, MapLayers.SWISSTOPO_MAP, MapLayers.OSM);
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layer-map-switzerland");
		// Bavaria, close up: inside swisstopo's rectangle but far from Switzerland, so plain white tiles.
		singleplayer.getServer().runCommand(tpCommand(new GeoPos(47.95, 11.30)));
		context.getInput().scroll(6);
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layer-map-switzerland-outside");

		// One layer made of the states' orthophotos: Mainz and Wiesbaden, on the two sides of the Rhine.
		TestLayers.show(context, MapLayers.GERMANY_PHOTO, MapLayers.OSM);
		singleplayer.getServer().runCommand(tpCommand(new GeoPos(50.0105, 8.2755)));
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layer-germany-photo");
		context.runOnClient(client -> {
			Set<String> loaded = TestLayers.loadedCredits(MapLayers.GERMANY_PHOTO);
			if (loaded.size() != 2 || !loaded.toString().contains("Hessische") || !loaded.toString().contains("LVermGeoRP")) {
				throw new AssertionError("Expected the tiles of the two states on screen: " + loaded);
			}
		});
		TestLayers.show(context, MapLayers.BASEMAP_DE_MAP, MapLayers.OSM);
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layer-germany-map");
		// Zoomed out to the whole country, all states are there.
		TestLayers.show(context, MapLayers.GERMANY_PHOTO, MapLayers.OSM);
		context.getInput().scroll(-16);
		singleplayer.getServer().runCommand(tpCommand(new GeoPos(51.1, 10.4)));
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layer-germany-photo-far");
		context.runOnClient(client -> {
			Set<String> loaded = TestLayers.loadedCredits(MapLayers.GERMANY_PHOTO);
			List<String> missing = Pantograph.layers().get(MapLayers.GERMANY_PHOTO).sources().stream()
					.filter(source -> source.minZoom() <= 6).map(TileSource::attribution).filter(credit -> !loaded.contains(credit)).toList();
			if (!missing.isEmpty()) {
				throw new AssertionError("Nothing of " + missing);
			}
		});
		context.getInput().scroll(16);

		// No layers at all.
		TestLayers.show(context);
		context.waitTicks(5);
		context.takeScreenshot("pantograph-layers-none");
		TestLayers.show(context, MapLayers.SWISSTOPO_MAP, MapLayers.OSM);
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
		TestLayers.waitForTiles(context);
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
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-grid-blocks");

		TestLayers.show(context, MapLayers.BASEMAP_AT);
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-grid-blocks-orthophoto");

		// The Grid section, with the layers collapsed to have room for it.
		context.clickScreenButton("pantograph.map.sidebar");
		// One frame first: the sidebar learns its place on screen when it is drawn.
		context.waitTicks(2);
		double scale = context.computeOnClient(client -> (double) client.getWindow().getGuiScale());
		TestSidebar.toggle(context, scale, "layer");
		TestSidebar.toggle(context, scale, "grid");
		context.takeScreenshot("pantograph-grid-sidebar");
		// Back to how they were: the later steps click the layer rows by position.
		TestSidebar.toggle(context, scale, "grid");
		TestSidebar.toggle(context, scale, "layer");
		context.clickScreenButton("pantograph.map.sidebar");

		context.runOnClient(client -> Pantograph.config().grid.show = false);
		TestLayers.show(context, MapLayers.OSM);
		context.getInput().setCursorPos(300, 300);
		for (int i = 0; i < 4; i++) {
			context.getInput().pressKey(TestKeys.KEYPAD_MINUS);
		}
		context.waitTicks(20);
	}

	/**
	 * Austria's orthophoto at the deepest zoom, in the countryside: basemap.at has no zoom 20 there and answers 404,
	 * so zoom 19 has to stand in, scaled up, instead of the satellite image below.
	 */
	private void checkOrthophotoMaxZoom(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		GeoPos countryside = new GeoPos(47.5, 14.5);
		singleplayer.getServer().runCommand(tpCommand(countryside));
		TestLayers.show(context, MapLayers.BASEMAP_AT, MapLayers.SENTINEL_2);
		context.getInput().setCursorPos(300, 300);
		context.getInput().scroll(40);
		context.waitTicks(20);
		TestLayers.waitForTiles(context);
		context.waitTicks(40);
		context.takeScreenshot("pantograph-layer-austria-max-zoom");
		context.runOnClient(client -> {
			TileTextures tiles = TestLayers.tiles(MapLayers.BASEMAP_AT);
			TileKey deepest = TileKey.at(countryside, tiles.source().maxZoom());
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

	private static void moveTo(ClientGameTestContext context, double scale, int x, int y) {
		context.getInput().setCursorPos(x * scale, y * scale);
		context.waitTick();
	}

	/** Holds the left mouse button there. */
	private static void press(ClientGameTestContext context, double scale, int x, int y) {
		moveTo(context, scale, x, y);
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTick();
	}

	private static void release(ClientGameTestContext context) {
		context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	/** One of the add-layer menu's categories, by its place in the line. */
	private static void clickCategory(ClientGameTestContext context, double scale, int[] panel, int index) {
		int left = context.computeOnClient(client -> java.util.stream.Stream.of("All", "Maps", "Orthophotos").limit(index)
				.mapToInt(title -> client.font.width(title) + 2 * 5 + 3).sum());
		click(context, scale, panel[0] + 5 + left + 8, panel[1] + 5 + 16 + 4 + 7);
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
