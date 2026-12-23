package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.journeymap.JourneyMap;
import com.alpsbte.pantograph.journeymap.JourneyMapOverlay;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.tiles.MapLayers;
import com.alpsbte.pantograph.tiles.TileTextures;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.Locale;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * JourneyMap's map over the map layer, with the real JourneyMap. Skipped unless JourneyMap is loaded: set
 * {@code PANTOGRAPH_GAMETEST_JOURNEYMAP} to a JourneyMap jar for this Minecraft version to run it. Stands the
 * player in Vienna until JourneyMap has mapped the chunks around, turns the overlay on in the sidebar and waits
 * for JourneyMap's regions on the map.
 */
public final class JourneyMapGameTest implements FabricClientGameTest {

	private static final GeoPos VIENNA = new GeoPos(48.2082, 16.3738);

	@Override
	public void runTest(ClientGameTestContext context) {
		TestKeys.freeMapKey(context);
		if (!JourneyMap.installed()) {
			Pantograph.LOGGER.info("Game test: JourneyMap is not loaded, skipping its test (set PANTOGRAPH_GAMETEST_JOURNEYMAP to a JourneyMap jar)");
			return;
		}
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			singleplayer.getConnection().waitForChunksRender();
			double[] xz;
			try {
				xz = context.computeOnClient(client -> ProjectionContext.projection().fromGeo(VIENNA));
			} catch (OutOfProjectionBoundsException e) {
				throw new AssertionError(e);
			}
			singleplayer.getServer().runCommand("gamemode creative @a");
			singleplayer.getServer().runCommand(String.format(Locale.ROOT, "tp @a %.2f ~ %.2f 45 0", xz[0], xz[1]));
			singleplayer.getConnection().waitForChunksRender();
			context.runOnClient(client -> {
				Pantograph.selectLayer(Pantograph.layers().get(MapLayers.OSM));
				Pantograph.config().journeyMap.show = false;
				Pantograph.config().journeyMap.opacity = 80;
				Pantograph.config().journeyMap.type = com.alpsbte.pantograph.config.PantographConfig.JourneyMap.MapType.DAY;
			});
			// JourneyMap maps the chunks around the player as they load.
			context.waitTicks(100);

			context.getInput().setCursorPos(300, 300);
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
			context.waitForScreen(MapScreen.class);
			context.waitFor(client -> {
				TileTextures tiles = Pantograph.tilesIfLoaded();
				return tiles != null && tiles.loadedCount() > 0 && tiles.queuedDownloads() == 0;
			}, 20 * 60);

			// The JourneyMap section, right under the layers. The test window is small: collapse the layers first,
			// then the section's first row is its toggle.
			context.clickScreenButton("pantograph.map.sidebar");
			context.waitTicks(5);
			double scale = context.computeOnClient(client -> (double) client.getWindow().getWidth() / client.getWindow().getGuiScaledWidth());
			int guiWidth = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth());
			int rowX = guiWidth - 4 - 170 + 60;
			int layerHeaderY = 4 + 20 + 4 + 1 + 9;
			context.getInput().setCursorPos(rowX * scale, layerHeaderY * scale);
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTicks(2);
			int toggleY = 4 + 20 + 4 + 1 + 18 + 18 + 3 + 9;
			context.getInput().setCursorPos(rowX * scale, toggleY * scale);
			context.waitTicks(2);
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTicks(2);
			if (!context.computeOnClient(client -> Pantograph.config().journeyMap.show)) {
				throw new AssertionError("The JourneyMap toggle in the sidebar did not turn the overlay on");
			}
			if (context.computeOnClient(client -> JourneyMap.status(client)) != JourneyMap.Status.READY) {
				throw new AssertionError("JourneyMap integration not ready: " + context.computeOnClient(client -> JourneyMap.status(client)));
			}

			// Opening the map asked JourneyMap to save; the folder is listed again, the regions read and uploaded.
			context.waitFor(client -> JourneyMapOverlay.drawnRegions() > 0, 20 * 30);
			context.waitTicks(20);
			context.runOnClient(client -> Pantograph.LOGGER.info("Game test: {} JourneyMap regions drawn; {}",
					JourneyMapOverlay.drawnRegions(), JourneyMapOverlay.status().getString()));
			context.takeScreenshot("pantograph-journeymap");
			// The layers expanded again (the sidebar remembers it).
			context.getInput().setCursorPos(rowX * scale, layerHeaderY * scale);
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTicks(2);

			// Lower opacity, and the sidebar closed for a clean view.
			context.runOnClient(client -> Pantograph.config().journeyMap.opacity = 40);
			context.clickScreenButton("pantograph.map.sidebar");
			context.waitTicks(5);
			context.takeScreenshot("pantograph-journeymap-40");

			// Close up with the chunk grid: JourneyMap maps whole chunks, so the edge of its map is on grid lines.
			context.runOnClient(client -> {
				Pantograph.config().journeyMap.opacity = 80;
				Pantograph.config().grid.show = true;
				Pantograph.config().grid.type = com.alpsbte.pantograph.config.PantographConfig.Grid.Type.CHUNKS;
			});
			for (int i = 0; i < 3; i++) {
				context.clickScreenButton("pantograph.map.zoom_in");
			}
			context.waitTicks(40);
			context.takeScreenshot("pantograph-journeymap-grid");
			context.runOnClient(client -> Pantograph.config().grid.show = false);

			context.runOnClient(client -> {
				Pantograph.config().journeyMap.show = false;
				Pantograph.config().journeyMap.opacity = 80;
				Pantograph.saveConfig();
			});
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_ESCAPE));
			context.waitForScreen(null);
		}
	}
}
