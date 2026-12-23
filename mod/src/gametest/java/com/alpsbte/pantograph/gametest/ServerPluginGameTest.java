package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.map.PlayerHeads;
import com.alpsbte.pantograph.players.OtherPlayers;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.selection.WorldEditSelection;
import com.alpsbte.pantograph.server.Selections;
import com.alpsbte.pantograph.server.ServerChannel;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/**
 * End-to-end test against a real network with the Pantograph plugin, like the local test network:
 * a hub without TerraPlusMinus and a "terra" server with Terra1 (y offset 0) and Terra2 (-4032).
 * Runs only when {@code PANTOGRAPH_GAMETEST_SERVER} is set (e.g. {@code localhost:25565});
 * {@code PANTOGRAPH_GAMETEST_RCON} points to the network's rcon.py, used to move the player to Terra2.
 */
public final class ServerPluginGameTest implements FabricClientGameTest {

	private static final int TIMEOUT = 20 * 30;
	/** Block columns: Stephansplatz in Vienna, and a spot just below the summit of Mont Blanc. */
	private static final int[] VIENNA = {3889648, -4676654};
	private static final int[] MONT_BLANC = {3083476, -4601094};

	@Override
	public void runTest(ClientGameTestContext context) {
		TestKeys.freeMapKey(context);
		String address = System.getenv("PANTOGRAPH_GAMETEST_SERVER");
		if (address == null || address.isBlank()) {
			Pantograph.LOGGER.info("Server game test skipped: PANTOGRAPH_GAMETEST_SERVER is not set");
			return;
		}

		context.runOnClient(client -> ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(address),
				new ServerData("Pantograph test", address, ServerData.Type.OTHER), false, null));

		// Wherever the network puts us first: the plugin answers there.
		context.waitFor(client -> client.player != null && ProjectionContext.world() != null, TIMEOUT);
		log(context, "first server");

		// Hub: the plugin answers, the world has no real-world position.
		if (!"world".equals(context.computeOnClient(client -> ProjectionContext.world()))) {
			context.runOnClient(client -> client.getConnection().sendCommand("server hub"));
		}
		waitForWorld(context, "world");
		expect(!context.computeOnClient(client -> ProjectionContext.available()), "hub world should have no real-world position");
		expect(context.computeOnClient(client -> ServerChannel.serverPlugin()) != null, "hub should run the plugin");
		log(context, "hub");

		// Terra server: the player lands where they left it, in Terra1 or Terra2.
		context.runOnClient(client -> client.getConnection().sendCommand("server terra"));
		context.waitFor(client -> client.player != null
				&& ("Terra1".equals(ProjectionContext.world()) || "Terra2".equals(ProjectionContext.world())), TIMEOUT);
		expect(context.computeOnClient(client -> ProjectionContext.available()), "terra worlds should have a real-world position");
		expect(context.computeOnClient(client -> ProjectionContext.source()) == ProjectionContext.Source.SERVER, "source should be the server");
		log(context, "terra");

		// A second player for the map: MapBot, a Mineflayer bot that goes to the terra server. Started
		// now: the proxy refuses a second login from the same address within 3 seconds.
		String botScript = System.getenv("PANTOGRAPH_GAMETEST_BOT");
		Process bot = null;
		if (botScript != null && !botScript.isBlank()) {
			try {
				java.io.File script = new java.io.File(botScript);
				bot = new ProcessBuilder("node", script.getName()).directory(script.getParentFile())
						.redirectErrorStream(true).redirectOutput(new java.io.File("mapbot.log")).start();
			} catch (IOException e) {
				throw new AssertionError("Could not start the bot", e);
			}
		}

		try {
			// Both layers, moved there through RCON (vanilla tp: Multiverse's /mv tp searches a safe spot by
			// loading chunks on the main thread, which can take longer than RCON waits for fresh terrain).
			String rcon = System.getenv("PANTOGRAPH_GAMETEST_RCON");
			if (rcon != null && !rcon.isBlank()) {
				moveTo(context, rcon, "minecraft:overworld", "Terra1");
				expect(context.computeOnClient(client -> ProjectionContext.yOffset()) == 0, "Terra1 y offset should be 0");
				log(context, "Terra1");
				this.checkSelection(context, rcon);
				this.checkSelectionShapes(context, rcon);

				moveTo(context, rcon, "minecraft:terra2", "Terra2");
				expect(context.computeOnClient(client -> ProjectionContext.yOffset()) == -4032, "Terra2 y offset should be -4032");
				log(context, "Terra2");
				this.checkSelectionInLinkedWorld(context);

				context.getInput().setCursorPos(300, 300);
				context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
				context.waitForScreen(MapScreen.class);
				context.waitTicks(60);
				context.takeScreenshot("pantograph-server-terra2");

				if (bot != null) {
					this.checkOtherPlayers(context, rcon);
				}
				context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
				context.waitForScreen(null);
				if (bot != null) {
					context.waitTicks(40);
					context.takeScreenshot("pantograph-players-minimap");
				}
			}
		} finally {
			// Also when a check fails: a bot left online blocks the next run's bot ("already connected").
			if (bot != null) {
				bot.destroy();
			}
		}

		context.runOnClient(client -> client.disconnect(new TitleScreen(), false));
		context.waitForScreen(TitleScreen.class);
	}

	/**
	 * Setting WorldEdit positions without teleporting (the player is in Terra1): pos1 directly, pos2 through
	 * the map's context menu. Both land on the highest block of their column, which the client can check
	 * against its own copy of the chunk's height map.
	 */
	private void checkSelection(ClientGameTestContext context, String rcon) {
		String player = context.computeOnClient(client -> client.getUser().getName());
		rcon(rcon, "terra", "lp user " + player + " permission settemp worldedit.selection.pos true 10m");
		rcon(rcon, "terra", "lp user " + player + " permission settemp t+-.tpll.ungenerated-chunks true 10m");
		expect(context.computeOnClient(client -> ServerChannel.serverPlugin().canSelect()), "the plugin should offer selections");

		// Vienna (about 170 m, so in Terra1), dropped from above in creative mode.
		rcon(rcon, "terra", "gamemode creative " + player);
		rcon(rcon, "terra", String.format(java.util.Locale.ROOT, "execute in minecraft:overworld run tp %s %d 320 %d",
				player, VIENNA[0], VIENNA[1]));
		context.waitFor(client -> Math.abs(client.player.getX() - VIENNA[0]) < 2 && client.player.onGround(), TIMEOUT);

		int[] column = {VIENNA[0] + 23, VIENNA[1] - 17};
		context.waitFor(client -> client.level.hasChunk(column[0] >> 4, column[1] >> 4), TIMEOUT);
		// LuckPerms applies the permission asynchronously: ask again until it has.
		Message.PositionSelected pos1 = null;
		for (int attempt = 0; attempt < 10 && (pos1 == null || pos1.status() == Message.Status.NO_PERMISSION); attempt++) {
			if (attempt > 0) {
				context.waitTicks(20);
			}
			context.runOnClient(client -> {
				Selections.clear();
				Selections.request(Message.SelectPosition.PRIMARY, column[0], column[1]);
			});
			pos1 = waitForSelection(context, Message.SelectPosition.PRIMARY);
		}
		Pantograph.LOGGER.info("Game test: pos1 {}", pos1);
		expect(pos1.status() == Message.Status.OK, "pos1 should be set, was " + pos1.status());
		expect(pos1.world().equals("Terra1") && pos1.x() == column[0] && pos1.z() == column[1], "pos1 should be in the asked column");
		expectGround(context, pos1);

		// Mont Blanc (about 4800 m): Terra1 is solid to its top there, the ground is in Terra2 above.
		context.runOnClient(client -> {
			Selections.clear();
			Selections.request(Message.SelectPosition.PRIMARY, MONT_BLANC[0], MONT_BLANC[1]);
		});
		Message.PositionSelected high = waitForSelection(context, Message.SelectPosition.PRIMARY);
		Pantograph.LOGGER.info("Game test: pos1 on Mont Blanc {}", high);
		expect(high.status() == Message.Status.OK && high.world().equals("Terra2"), "Mont Blanc's ground should be in Terra2, was " + high);
		expect(Math.abs(high.y() + 4032 - 4800) < 100, "Mont Blanc's ground should be near 4800 m, was " + (high.y() + 4032));

		// pos2 like a player: right-click the map, then "Set pos2" (the third entry).
		context.getInput().setCursorPos(300, 300);
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
		context.waitForScreen(MapScreen.class);
		context.waitTicks(20);
		double scale = context.computeOnClient(client -> (double) client.getWindow().getGuiScale());
		int[] size = context.computeOnClient(client -> new int[] {client.gui.screen().width, client.gui.screen().height});
		double clickX = size[0] / 2.0 - 30;
		double clickY = size[1] / 2.0 + 25;
		context.getInput().setCursorPos(clickX * scale, clickY * scale);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		context.waitTicks(2);
		double[] pos2Entry = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).contextMenuEntry("pantograph.menu.pos2"));
		context.getInput().setCursorPos(pos2Entry[0] * scale, pos2Entry[1] * scale);
		context.waitTicks(2);
		context.takeScreenshot("pantograph-selection-menu");
		context.runOnClient(client -> Selections.clear());
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		Message.PositionSelected pos2 = waitForSelection(context, Message.SelectPosition.SECONDARY);
		Pantograph.LOGGER.info("Game test: pos2 {}", pos2);
		expect(pos2.status() == Message.Status.OK, "pos2 should be set, was " + pos2.status());
		expect(pos2.x() != pos1.x() || pos2.z() != pos1.z(), "pos2 should be where the map was clicked, not at pos1");
		expectGround(context, pos2);
		context.waitTicks(5);
		context.takeScreenshot("pantograph-selection-notice");
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
		context.waitForScreen(null);
	}

	/**
	 * The selection on the map, as WorldEdit has it: a cuboid, a polygon (pos1 and three pos2s) and a sphere, each
	 * set from the map and then shown on it (screenshots), all around the player in Vienna.
	 */
	private void checkSelectionShapes(ClientGameTestContext context, String rcon) {
		String player = context.computeOnClient(client -> client.getUser().getName());
		rcon(rcon, "terra", "lp user " + player + " permission settemp worldedit.analysis.sel true 10m");
		expect(context.computeOnClient(client -> ServerChannel.serverPlugin().canShowSelection()), "the plugin should send selections");
		context.getInput().setCursorPos(300, 300);
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
		context.waitForScreen(MapScreen.class);
		for (int i = 0; i < 3; i++) {
			context.getInput().pressKey(TestKeys.KEYPAD_PLUS);
		}

		// Cuboid: pos1 and pos2. WorldEdit keeps sessions across reconnects, so start from the cuboid type.
		context.runOnClient(client -> client.getConnection().sendCommand("/sel cuboid"));
		context.waitTicks(20);
		select(context, Message.SelectPosition.PRIMARY, -60, -40);
		select(context, Message.SelectPosition.SECONDARY, 50, 30);
		Message.Selection cuboid = waitForShape(context, Message.Shape.CUBOID, 2);
		expect(cuboid.points().get(0).primary() && cuboid.points().get(0).x() == VIENNA[0] - 60
				&& cuboid.points().get(1).x() == VIENNA[0] + 50, "the cuboid should have the map's corners, was " + cuboid);
		context.waitTicks(5);
		context.takeScreenshot("pantograph-selection-cuboid");
		// Hover pos1: its tooltip.
		double scale = context.computeOnClient(client -> (double) client.getWindow().getGuiScale());
		double[] pos1 = context.computeOnClient(client -> ((MapScreen) client.gui.screen())
				.guiPositionOf(com.alpsbte.pantograph.selection.WorldEditSelection.placed().markers().get(0).pos()));
		context.getInput().setCursorPos(pos1[0] * scale, pos1[1] * scale);
		context.waitTicks(3);
		context.takeScreenshot("pantograph-selection-tooltip");
		context.getInput().setCursorPos(5, 300);

		// Drag pos2 to another block: the cuboid's other corner stays.
		Message.Selection draggedCuboid = drag(context, 1, VIENNA[0] + 35, VIENNA[1] + 45, Message.Shape.CUBOID);
		expect(draggedCuboid.points().get(0).equals(cuboid.points().get(0)), "pos1 should stay where it was");
		context.takeScreenshot("pantograph-selection-dragged");

		// Polygon: pos1 and then several pos2s, which all count.
		// Through the map's selection type button (top left): its menu, then "Poly". WorldEdit turns the old selection into
		// the new type, so it isn't empty: wait for the type.
		context.clickScreenButton("pantograph.map.selection_type");
		context.waitTicks(2);
		double[] polyEntry = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).contextMenuEntry("pantograph.selection.type.poly"));
		context.getInput().setCursorPos(polyEntry[0] * scale, polyEntry[1] * scale);
		context.waitTicks(2);
		context.takeScreenshot("pantograph-selection-type-menu");
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitFor(client -> com.alpsbte.pantograph.selection.WorldEditSelection.current().shape() == Message.Shape.POLYGON, TIMEOUT);
		select(context, Message.SelectPosition.PRIMARY, -70, 0);
		select(context, Message.SelectPosition.SECONDARY, -10, -60);
		select(context, Message.SelectPosition.SECONDARY, 60, -20);
		select(context, Message.SelectPosition.SECONDARY, 30, 50);
		Message.Selection polygon = waitForShape(context, Message.Shape.POLYGON, 4);
		expect(polygon.points().get(0).primary() && !polygon.points().get(3).primary(), "pos1 first, then the pos2s: " + polygon);
		context.waitTicks(5);
		context.takeScreenshot("pantograph-selection-polygon");
		// Drag the third point (a pos2): only it moves, the polygon keeps its four points.
		Message.Selection draggedPolygon = drag(context, 2, VIENNA[0] + 70, VIENNA[1] - 50, Message.Shape.POLYGON);
		expect(draggedPolygon.points().size() == 4 && draggedPolygon.points().get(3).equals(polygon.points().get(3))
				&& draggedPolygon.points().get(1).equals(polygon.points().get(1)), "the other points should stay: " + draggedPolygon);
		context.takeScreenshot("pantograph-selection-polygon-dragged");

		// Sphere: centre, then a point on its edge.
		context.runOnClient(client -> client.getConnection().sendCommand("/sel sphere"));
		context.waitFor(client -> com.alpsbte.pantograph.selection.WorldEditSelection.current().shape() == Message.Shape.ELLIPSOID, TIMEOUT);
		select(context, Message.SelectPosition.PRIMARY, 0, 0);
		select(context, Message.SelectPosition.SECONDARY, 40, 0);
		context.waitFor(client -> com.alpsbte.pantograph.selection.WorldEditSelection.current().radiusX() > 30, TIMEOUT);
		Message.Selection sphere = waitForShape(context, Message.Shape.ELLIPSOID, 1);
		Pantograph.LOGGER.info("Game test: sphere {}", sphere);
		expect(Math.abs(sphere.centerX() - (VIENNA[0] + 0.5)) < 1e-9, "the sphere's centre should be pos1's block centre");
		context.waitTicks(5);
		context.takeScreenshot("pantograph-selection-sphere");
		// Drag the centre: the whole sphere moves, at the same size.
		Message.Selection draggedSphere = drag(context, 0, VIENNA[0] + 20, VIENNA[1] + 15, Message.Shape.ELLIPSOID);
		expect(Math.abs(draggedSphere.centerX() - (VIENNA[0] + 20.5)) < 1e-9 && draggedSphere.radiusX() == sphere.radiusX(),
				"the sphere should move with its centre and keep its radius: " + draggedSphere);

		// The clear button: no selection left.
		context.clickScreenButton("pantograph.map.selection_clear");
		context.waitFor(client -> WorldEditSelection.current().empty(), TIMEOUT);
		context.getInput().setCursorPos(5, 300);
		context.waitTicks(3);
		context.takeScreenshot("pantograph-selection-cleared");

		context.runOnClient(client -> client.getConnection().sendCommand("/sel cuboid"));
		context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
		context.waitForScreen(null);
	}

	/**
	 * Drags a selection point on the open map, with the mouse, onto a block, and waits until the plugin reports
	 * the point there.
	 */
	private static Message.Selection drag(ClientGameTestContext context, int index, int toX, int toZ, Message.Shape shape) {
		double scale = context.computeOnClient(client -> (double) client.getWindow().getGuiScale());
		double[] from = context.computeOnClient(client -> {
			WorldEditSelection.Marker marker = WorldEditSelection.placed().markers().stream()
					.filter(m -> m.index() == index).findFirst().orElseThrow();
			return ((MapScreen) client.gui.screen()).guiPositionOf(marker.pos());
		});
		double[] to = context.computeOnClient(client -> {
			try {
				return ((MapScreen) client.gui.screen()).guiPositionOf(ProjectionContext.projection().toGeo(toX + 0.5, toZ + 0.5));
			} catch (net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException e) {
				throw new AssertionError(e);
			}
		});
		context.getInput().setCursorPos(from[0] * scale, from[1] * scale);
		context.waitTicks(2); // the map finds the marker under the mouse while drawing
		context.runOnClient(client -> Selections.clear());
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(1);
		for (int step = 1; step <= 4; step++) {
			double t = step / 4.0;
			context.getInput().setCursorPos((from[0] + t * (to[0] - from[0])) * scale, (from[1] + t * (to[1] - from[1])) * scale);
			context.waitTicks(1);
		}
		context.takeScreenshot("pantograph-selection-dragging-" + shape.name().toLowerCase(java.util.Locale.ROOT));
		context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
		Message.PositionSelected result = waitForSelection(context, index == 0 ? 1 : 2);
		Pantograph.LOGGER.info("Game test: dragged point {} of the {} to {}, {}: {}", index, shape, toX, toZ, result);
		expect(result.status() == Message.Status.OK && result.x() == toX && result.z() == toZ, "the point should be moved, was " + result);
		context.waitFor(client -> {
			Message.Selection current = WorldEditSelection.current();
			return current.shape() == shape && current.points().size() > index
					&& current.points().get(index).x() == toX && current.points().get(index).z() == toZ;
		}, TIMEOUT);
		context.getInput().setCursorPos(5, 300);
		context.waitTicks(3);
		return context.computeOnClient(client -> WorldEditSelection.current());
	}

	/** Sets a corner at an offset from Vienna and waits for the answer. */
	private static void select(ClientGameTestContext context, int corner, int dx, int dz) {
		context.runOnClient(client -> {
			Selections.clear();
			Selections.request(corner, VIENNA[0] + dx, VIENNA[1] + dz);
		});
		Message.PositionSelected result = waitForSelection(context, corner);
		expect(result.status() == Message.Status.OK, "pos" + corner + " should be set, was " + result);
	}

	private static Message.Selection waitForShape(ClientGameTestContext context, Message.Shape shape, int points) {
		context.waitFor(client -> {
			Message.Selection current = com.alpsbte.pantograph.selection.WorldEditSelection.current();
			return current.shape() == shape && current.points().size() == points;
		}, TIMEOUT);
		return context.computeOnClient(client -> com.alpsbte.pantograph.selection.WorldEditSelection.current());
	}

	/** In Terra2 above low ground: the column is empty there, so the ground is found in Terra1 below. */
	private void checkSelectionInLinkedWorld(ClientGameTestContext context) {
		int[] column = context.computeOnClient(client -> new int[] {client.player.getBlockX(), client.player.getBlockZ()});
		context.runOnClient(client -> {
			Selections.clear();
			Selections.request(Message.SelectPosition.PRIMARY, column[0], column[1]);
		});
		Message.PositionSelected pos1 = waitForSelection(context, Message.SelectPosition.PRIMARY);
		Pantograph.LOGGER.info("Game test: pos1 from Terra2 {}", pos1);
		expect(pos1.status() == Message.Status.OK && pos1.world().equals("Terra1"), "pos1 should be set in Terra1, was " + pos1);
		expect(pos1.y() > 0 && pos1.y() < 2000, "Terra1 ground should be at a plausible height, was " + pos1.y());
	}

	private static Message.PositionSelected waitForSelection(ClientGameTestContext context, int corner) {
		// The caller cleared the last answer before sending, so only the answer to this request counts.
		context.waitFor(client -> Selections.lastResult() != null && Selections.lastResult().corner() == corner, TIMEOUT);
		return context.computeOnClient(client -> Selections.lastResult());
	}

	/** The selected block is the top of its column, if the client has that chunk (near the player). */
	private static void expectGround(ClientGameTestContext context, Message.PositionSelected selected) {
		// Only chunks near the player: the client's level answers for any chunk, with empty ones far away.
		Integer top = context.computeOnClient(client -> Math.abs((selected.x() >> 4) - client.player.chunkPosition().x()) <= 4
				&& Math.abs((selected.z() >> 4) - client.player.chunkPosition().z()) <= 4
				&& client.level.hasChunk(selected.x() >> 4, selected.z() >> 4)
				? client.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, selected.x(), selected.z()) - 1
				: null);
		Pantograph.LOGGER.info("Game test: client's top block at {}, {}: {}", selected.x(), selected.z(), top);
		if (top != null) {
			expect(top == selected.y(), "the selected block should be the top one (" + top + "), was " + selected.y());
		}
	}

	/**
	 * MapBot on the map: first 300 blocks away in the player's world (beyond render distance, so only the
	 * plugin can report it), then in the other layer (Terra1, while the player is in Terra2).
	 */
	private void checkOtherPlayers(ClientGameTestContext context, String rcon) {
		context.waitFor(client -> client.getConnection().getPlayerInfo("MapBot") != null, TIMEOUT);
		// Zoom in to street level: 300 blocks are then a few hundred pixels.
		for (int i = 0; i < 8; i++) {
			context.getInput().pressKey(TestKeys.KEYPAD_PLUS);
		}
		double[] xz = context.computeOnClient(client -> new double[] {client.player.getX(), client.player.getZ()});

		rcon(rcon, "terra", String.format(java.util.Locale.ROOT, "execute in minecraft:terra2 run tp MapBot %.1f 120 %.1f",
				xz[0] + 300, xz[1] - 100));
		OtherPlayers.Entry far = waitForMapBot(context, "Terra2");
		Pantograph.LOGGER.info("Game test: MapBot 300 blocks away at {} ({} m, {})", far.pos().format(), far.elevation(), far.world());
		expect(Math.abs(far.elevation() - (120 + 4032)) < 1, "MapBot's elevation should be 4152 m");
		context.waitTicks(20);
		context.takeScreenshot("pantograph-players-same-world");

		// Names above the heads, with the prefix and colour of the player's team.
		rcon(rcon, "terra", "team add maptest");
		rcon(rcon, "terra", "team modify maptest prefix {text:\"[Builder] \",color:\"gold\"}");
		rcon(rcon, "terra", "team join maptest MapBot");
		context.runOnClient(client -> {
			Pantograph.config().players.namePosition = PantographConfig.Players.NamePosition.ABOVE;
			Pantograph.config().players.displayNames = true;
		});
		context.waitFor(client -> PlayerHeads.displayNameOf(far.id(), far.name()).getString().equals("[Builder] MapBot"), TIMEOUT);
		context.waitTicks(5);
		context.takeScreenshot("pantograph-players-display-names");
		context.runOnClient(client -> {
			Pantograph.config().players.namePosition = PantographConfig.Players.NamePosition.BELOW;
			Pantograph.config().players.displayNames = false;
		});
		rcon(rcon, "terra", "team remove maptest");

		rcon(rcon, "terra", String.format(java.util.Locale.ROOT, "execute in minecraft:overworld run tp MapBot %.1f 120 %.1f",
				xz[0] - 150, xz[1] + 120));
		OtherPlayers.Entry otherLayer = waitForMapBot(context, "Terra1");
		Pantograph.LOGGER.info("Game test: MapBot in the other layer at {} ({} m, {})", otherLayer.pos().format(),
				otherLayer.elevation(), otherLayer.world());
		expect(Math.abs(otherLayer.elevation() - 120) < 1, "MapBot's elevation in Terra1 should be 120 m");
		context.waitTicks(20);
		// Hover the head: the tooltip shows name, elevation and world.
		double scale = context.computeOnClient(client -> (double) client.getWindow().getGuiScale());
		double[] head = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).guiPositionOf(otherLayer.pos()));
		context.getInput().setCursorPos(head[0] * scale, head[1] * scale);
		context.waitTicks(5);
		context.takeScreenshot("pantograph-players-other-layer");
	}

	private static OtherPlayers.Entry waitForMapBot(ClientGameTestContext context, String world) {
		context.waitFor(client -> findMapBot(client, world) != null, TIMEOUT);
		return context.computeOnClient(client -> findMapBot(client, world));
	}

	private static OtherPlayers.Entry findMapBot(net.minecraft.client.Minecraft client, String world) {
		return OtherPlayers.current(client, 1f).stream()
				.filter(entry -> entry.name().equals("MapBot") && world.equals(entry.world()))
				.findFirst().orElse(null);
	}

	/** Teleports the player to the same X/Z in another dimension of the terra server, at Y 100. */
	private static void moveTo(ClientGameTestContext context, String rcon, String dimension, String world) {
		String player = context.computeOnClient(client -> client.getUser().getName());
		double[] xz = context.computeOnClient(client -> new double[] {client.player.getX(), client.player.getZ()});
		rcon(rcon, "terra", String.format(java.util.Locale.ROOT, "execute in %s run tp %s %.1f 100 %.1f", dimension, player, xz[0], xz[1]));
		waitForWorld(context, world);
	}

	private static void waitForWorld(ClientGameTestContext context, String world) {
		context.waitFor(client -> client.player != null && Objects.equals(ProjectionContext.world(), world), TIMEOUT);
	}

	private static void log(ClientGameTestContext context, String step) {
		context.runOnClient(client -> Pantograph.LOGGER.info("Server game test, {}: world {}, available {}, y offset {}, source {}, plugin {}",
				step, ProjectionContext.world(), ProjectionContext.available(), ProjectionContext.yOffset(),
				ProjectionContext.source(), ServerChannel.serverPlugin()));
	}

	private static void expect(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static void rcon(String script, String server, String command) {
		try {
			Process process = new ProcessBuilder("python3", script, server, command).redirectErrorStream(true).start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (process.waitFor() != 0) {
				throw new AssertionError("rcon failed: " + output);
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new AssertionError(e);
		}
	}
}
