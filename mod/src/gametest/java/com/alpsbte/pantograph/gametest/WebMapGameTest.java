package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.browser.BrowserBridge;
import com.alpsbte.pantograph.commands.CommandLibrary;
import com.alpsbte.pantograph.commands.WorldEditOperation;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.players.OtherPlayers;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.server.Selections;
import com.alpsbte.pantograph.server.ServerChannel;
import com.alpsbte.pantograph.tiles.MapLayers;
import com.alpsbte.pantograph.tiles.TileSource;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Font;
import java.awt.FontFormatException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * The map in the browser, called as its page calls it: the page itself, the game's state, setting and moving points of a
 * selection (with a stand-in plugin), running commands and completing them (with the stand-in WorldEdit), the saved commands and
 * patterns, the block icons, and that nobody else can.
 * With {@code PANTOGRAPH_GAMETEST_BROWSER} set, that command is then run with the page's address, to try the page itself.
 */
public final class WebMapGameTest implements FabricClientGameTest {

	private static final GeoPos VIENNA = new GeoPos(48.2082, 16.3738);

	private final HttpClient http = HttpClient.newHttpClient();
	private String origin;

	@Override
	public void runTest(ClientGameTestContext context) {
		int port = context.computeOnClient(client -> BrowserBridge.start(0));
		this.origin = "http://127.0.0.1:" + port;
		FakePlugin.install();
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			singleplayer.getConnection().waitForChunksRender();
			context.waitFor(client -> ServerChannel.serverPlugin() != null, 100);
			this.reload(context, port);
			TestLayers.show(context, MapLayers.SWISSTOPO, MapLayers.OSM);
			context.runOnClient(client -> {
				// Other tests change it.
				Pantograph.config().grid = new PantographConfig.Grid();
				Pantograph.library().commands.clear();
				Pantograph.library().commands.addAll(CommandLibrary.defaults().commands);
				Pantograph.library().patterns.clear();
				Pantograph.library().patterns.addAll(CommandLibrary.defaults().patterns);
			});

			this.page(context);
			this.othersAreKeptOut(context);

			this.post(context, "/v1/actions/teleport", at(VIENNA.lat(), VIENNA.lon()));
			this.waitForState(context, "the player in Vienna", state -> state.has("player")
					&& Math.abs(state.getAsJsonObject("player").get("lat").getAsDouble() - VIENNA.lat()) < 1e-5);

			this.selection(context);
			this.commands(context);
			this.panel(context);
			this.library(context);
			this.selectionTools(context);
			this.settings(context);
			this.players(context);
			this.browser(context);
			Pantograph.LOGGER.info("Game test: browser map answered as expected on port {}", port);
		} finally {
			FakePlugin.uninstall();
			context.runOnClient(client -> BrowserBridge.configure(Pantograph.config().browser));
		}
	}

	/** An open page notices that the config was reloaded. */
	private void reload(ClientGameTestContext context, int port) {
		JsonObject info = json(this.get(context, "/v1/map/info"));
		expect(json(this.get(context, "/v1/map/state")).get("info").equals(info.get("revision")), "the info's revision", null);
		context.runOnClient(client -> {
			Pantograph.reloadConfig(client);
			BrowserBridge.start(port); // it went back to the config's port
		});
		expect(!json(this.get(context, "/v1/map/state")).get("info").equals(info.get("revision")), "another revision after a reload", null);
	}

	private void page(ClientGameTestContext context) {
		// Opened in a browser: without the bridge's header.
		HttpResponse<String> page = this.send(context, HttpRequest.newBuilder(URI.create(this.origin + "/")).GET().build());
		expect(page.statusCode() == 200 && page.body().contains("main.js")
				&& page.headers().firstValue("Content-Security-Policy").orElse("").contains("frame-ancestors 'none'"), "the page", page);
		for (String file : new String[] {"style.css", "main.js", "view.js", "tiles.js", "api.js", "panel.js", "commandtext.js", "sidebar.js", "overlays.js", "tooltip.js", "text.js",
				"dom.js", "layers.js", "glyphs.js", "font.ttf", "icon/tooltip_background.png", "icon/tooltip_frame.png",
				"icon/button.png", "icon/button_highlighted.png", "icon/button_disabled.png", "icon/commands.png",
				"icon/selection_type.png", "icon/selection_clear.png", "icon/selection_remove_point.png", "icon/undo.png", "icon/redo.png", "icon/zoom_in.png",
				"icon/zoom_out.png", "icon/center.png", "icon/sidebar.png", "icon/player_arrow.png", "icon/player_dot.png", "icon/logo.png"}) {
			HttpResponse<String> response = this.send(context, HttpRequest.newBuilder(URI.create(this.origin + "/" + file)).GET().build());
			expect(response.statusCode() == 200, file, response);
		}
		this.font(context);
		JsonObject info = json(this.get(context, "/v1/map/info"));
		expect(info.getAsJsonArray("layers").size() >= 6 && info.getAsJsonObject("texts").get("menu.pos1").getAsString().equals("Set pos1"),
				"info: " + info, null);
		expect(info.get("stack").toString().equals("[{\"id\":\"swisstopo-swissimage\",\"visible\":true},{\"id\":\"osm\",\"visible\":true}]"),
				"the layers on the game's map: " + info.get("stack"), null);
		expect(info.getAsJsonObject("places").get("AT").getAsString().contains("osterreich"), "what a country is found by: " + info.get("places"), null);
		expect(this.get(context, "/v1/map/tiles/osm/0/1/2/0?page=a&number=1&wanted=x").statusCode() == 400, "a broken list of tiles", null);
		// Unknown layers, and tiles that don't exist.
		expect(this.get(context, "/v1/map/tiles/nope/0/1/0/0").statusCode() == 404, "unknown layer", null);
		expect(this.get(context, "/v1/map/tiles/osm/1/1/0/0").statusCode() == 404, "unknown source", null);
		expect(this.get(context, "/v1/map/tiles/osm/0/1/2/0").statusCode() == 404, "tile outside the map", null);
		expect(this.get(context, "/v1/map/tiles/osm/0/40/0/0").statusCode() == 404, "tile too deep", null);
		// Switzerland's orthophoto ends at the border: nothing in Bregenz, and a tile with both sides is see-through on one.
		expect(this.get(context, "/v1/map/tiles/swisstopo-swissimage/0/14/8635/5728").statusCode() == 422, "tile outside the outline", null);
		HttpResponse<String> border = this.get(context, "/v1/map/tiles/swisstopo-swissimage/0/9/269/179");
		expect(border.statusCode() == 200 && border.headers().firstValue("Content-Type").orElse("").equals("image/png"), "tile at the border", null);
		// Germany's is made of the states': Frankfurt is in Hesse, not in Bavaria.
		JsonObject frankfurt = json(this.get(context, "/v1/map/layers/near?lat=50.1109&lon=8.6821&south=50.11&west=8.68&north=50.12&east=8.69"));
		int covering = frankfurt.getAsJsonObject("covering").getAsJsonArray(MapLayers.GERMANY_PHOTO).get(0).getAsInt();
		List<String> states = Pantograph.layers().get(MapLayers.GERMANY_PHOTO).sources().stream().map(TileSource::shortAttribution).toList();
		expect(states.get(covering).equals("HVBG") && this.get(context, "/v1/map/tiles/" + MapLayers.GERMANY_PHOTO + "/"
				+ states.indexOf("Bayer. Vermessungsverwaltung") + "/16/34348/22194").statusCode() == 422, "the state that has the tile: " + covering, null);
	}

	/** The game tests' own assets add symbols to the font, like a server's resource pack: the letters must stay. */
	private void font(ClientGameTestContext context) {
		HttpRequest request = HttpRequest.newBuilder(URI.create(this.origin + "/font.ttf")).GET().build();
		var response = this.http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
		context.waitFor(client -> response.isDone(), 20 * 15);
		try {
			Font font = Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(response.join().body()));
			expect(font.canDisplayUpTo("Teleport 0123 äöüß \ue130\uf800") == -1, "the font has letters and the pack's symbols", null);
		} catch (FontFormatException | IOException e) {
			throw new AssertionError("The font can't be read", e);
		}
	}

	/** Neither other pages, nor extensions, nor requests without an origin may use the map's own requests. */
	private void othersAreKeptOut(ClientGameTestContext context) {
		FakeWorldEdit.lastCommand = null;
		for (String other : new String[] {"https://evil.example", "http://127.0.0.1:1", "chrome-extension://mcongmhghndgabeelebahhbegomgpkbo", null}) {
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.origin + "/v1/map/commands/run"))
					.header("X-Pantograph", "1").header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString("{\"command\":\"//undo\"}"));
			if (other != null) {
				request.header("Origin", other);
			}
			HttpResponse<String> response = this.send(context, request.build());
			expect(response.statusCode() == 403, "a command from " + other, response);
		}
		expect(this.send(context, HttpRequest.newBuilder(URI.create(this.origin + "/v1/map/state")).GET().build()).statusCode() == 403,
				"the state without the header", null);
		context.waitTicks(5);
		expect(FakeWorldEdit.lastCommand == null, "nothing ran", null);
	}

	private void selection(ClientGameTestContext context) {
		this.post(context, "/v1/actions/pos1", at(48.2085, 16.3732));
		this.post(context, "/v1/actions/pos2", at(48.2079, 16.3746));
		JsonObject selection = this.waitForState(context, "both corners",
				state -> state.has("selection") && state.getAsJsonObject("selection").getAsJsonArray("markers").size() == 2).getAsJsonObject("selection");
		expect(selection.get("movable").getAsBoolean() && selection.get("closed").getAsBoolean() && selection.getAsJsonArray("outline").size() >= 4,
				"selection: " + selection, null);
		JsonObject pos2 = selection.getAsJsonArray("markers").get(1).getAsJsonObject();

		// Dropped on the block it is on: nothing is sent, as the server would put the point on the ground.
		Object lastResult = context.computeOnClient(client -> Selections.lastResult());
		HttpResponse<String> same = this.post(context, "/v1/map/selection/move", String.format(Locale.ROOT, "{\"index\":1,\"x\":%d,\"z\":%d,\"lat\":%s,\"lon\":%s}",
				pos2.get("x").getAsInt(), pos2.get("z").getAsInt(), pos2.get("lat").getAsString(), pos2.get("lon").getAsString()));
		context.waitTicks(5);
		expect(json(same).get("ok").getAsBoolean() && context.computeOnClient(client -> Selections.lastResult()) == lastResult, "a move to the same block", same);

		// Dragging shows the point elsewhere, without changing the selection.
		String move = String.format(Locale.ROOT, "{\"index\":1,\"x\":%d,\"z\":%d,\"lat\":48.2076,\"lon\":16.375}",
				pos2.get("x").getAsInt(), pos2.get("z").getAsInt());
		JsonObject preview = json(this.post(context, "/v1/map/selection/preview", move)).getAsJsonObject("selection");
		expect(near(preview.getAsJsonArray("markers"), 48.2076, 16.375), "preview: " + preview, null);
		expect(json(this.get(context, "/v1/map/state")).getAsJsonObject("selection").equals(selection), "the preview changed nothing", null);

		HttpResponse<String> moved = this.post(context, "/v1/map/selection/move", move);
		expect(moved.statusCode() == 200 && json(moved).get("ok").getAsBoolean(), "move", moved);
		this.waitForState(context, "the moved corner", state -> near(state.getAsJsonObject("selection").getAsJsonArray("markers"), 48.2076, 16.375)
				&& state.has("notice") && state.getAsJsonObject("notice").get("runs").toString().contains("Pos2"));

		// The point isn't where it was anymore.
		expect(this.post(context, "/v1/map/selection/move", move).statusCode() == 409, "a stale move", null);
		expect(this.post(context, "/v1/map/selection/preview", move).statusCode() == 409, "a stale preview", null);
	}

	private void commands(ClientGameTestContext context) {
		JsonArray commands = json(this.get(context, "/v1/map/commands")).getAsJsonArray("commands");
		JsonObject first = commands.get(0).getAsJsonObject();
		expect(commands.size() == 3 && first.get("command").getAsString().equals("//line orange") && first.get("enabled").getAsBoolean(),
				"favourites: " + commands, null);
		for (String[] run : new String[][] {{"//line orange", "/line orange"}, {"//undo", "/undo"}, {"//set stone", "/set stone"}}) {
			FakeWorldEdit.lastCommand = null;
			HttpResponse<String> answer = this.post(context, "/v1/map/commands/run", "{\"command\":\"" + run[0] + "\"}");
			expect(answer.statusCode() == 200 && json(answer).get("ok").getAsBoolean(), run[0], answer);
			context.waitFor(client -> run[1].equals(FakeWorldEdit.lastCommand), 100);
		}
		this.waitForState(context, "WorldEdit's answer in its colours", state -> state.has("notice")
				&& state.getAsJsonObject("notice").get("runs").toString().startsWith("[[\"\ue130 \",\"#ff55ff\"],[\"Operation\",\"#ff55ff\",{\"bold\":true}]"));
		for (Object[] check : new Object[][] {{"//set%20stone", true}, {"//nothing%20stone", false}, {"/time%20set%20day", false}}) {
			JsonObject answer = json(this.get(context, "/v1/map/commands/check?command=" + check[0]));
			expect(answer.get("enabled").getAsBoolean() == (boolean) check[1] && answer.has("reason") != (boolean) check[1], check[0] + ": " + answer, null);
		}
		FakeWorldEdit.lastCommand = null;
		// Not WorldEdit's: only if saved.
		HttpResponse<String> unsaved = this.post(context, "/v1/map/commands/run", "{\"command\":\"/time set day\"}");
		expect(unsaved.statusCode() == 403, "a command that isn't saved", unsaved);
		HttpResponse<String> untypeable = this.post(context, "/v1/map/commands/run", "{\"command\":\"//set stone\\n\"}");
		context.waitTicks(5);
		expect(untypeable.statusCode() == 400 && FakeWorldEdit.lastCommand == null, "a line break in a command", untypeable);
	}

	private void panel(ClientGameTestContext context) {
		JsonObject panel = json(this.get(context, "/v1/map/panel"));
		expect(panel.getAsJsonArray("operations").size() == WorldEditOperation.values().length && panel.getAsJsonArray("commands").size() == 3
				&& panel.getAsJsonArray("patterns").size() == 2 && panel.getAsJsonArray("selectionTypes").size() == 7, "panel: " + panel, null);
		for (var operation : panel.getAsJsonArray("operations")) {
			expect(operation.getAsJsonObject().get("enabled").getAsBoolean(), "operation: " + operation, null);
		}

		JsonArray completions = json(this.get(context, "/v1/map/complete?line=//set%2050%25stone,50%25gra&cursor=21")).getAsJsonArray("completions");
		expect(completions.toString().contains("\"50%stone,50%granite\""), "completions: " + completions, null);
		expect(json(this.get(context, "/v1/map/complete?line=nothing&cursor=3")).getAsJsonArray("completions").isEmpty(), "nothing to complete", null);
		expect(this.get(context, "/v1/map/complete?line=//set&cursor=x").statusCode() == 400, "a broken cursor", null);

		JsonObject blocks = json(this.get(context, "/v1/map/blocks"));
		int icons = 0;
		for (var block : blocks.getAsJsonArray("blocks")) {
			icons += block.getAsJsonArray().size() == 3 ? 1 : 0;
		}
		expect(icons > 800, "only " + icons + " block icons", null);
		HttpResponse<String> image = this.get(context, "/v1/map/icons.png");
		expect(image.statusCode() == 200 && image.headers().firstValue("Content-Type").orElse("").equals("image/png"), "the icons", null);
	}

	/** Saves, changes and deletes a command and a pattern. */
	private void library(ClientGameTestContext context) {
		String text = "\"name\":\"Walls\",\"text\":\"//walls stone\"";
		expect(json(this.post(context, "/v1/map/library/save", "{\"kind\":\"command\"," + text + ",\"favorite\":true}")).get("ok").getAsBoolean(),
				"saving a command", null);
		expect(context.computeOnClient(client -> Pantograph.library().commands.getLast().command).equals("//walls stone"), "the saved command", null);
		String change = "{\"kind\":\"command\",\"oldName\":\"Walls\",\"oldText\":\"//walls stone\",\"name\":\"Walls\",\"text\":\"//walls dirt\",\"favorite\":false}";
		expect(json(this.post(context, "/v1/map/library/save", change)).get("ok").getAsBoolean(), "changing a command", null);
		expect(this.post(context, "/v1/map/library/save", change).statusCode() == 409, "changing it again", null);
		expect(context.computeOnClient(client -> Pantograph.library().commands.size()) == 4, "changed, not added", null);

		// Favourite layers, which the game's menu lists first too.
		expect(json(this.post(context, "/v1/map/layers/favorite", "{\"id\":\"osm\",\"favorite\":true}")).get("ok").getAsBoolean(), "a favourite layer", null);
		expect(json(this.get(context, "/v1/map/state")).get("favoriteLayers").toString().equals("[\"osm\"]"), "the favourite layers", null);
		this.post(context, "/v1/map/layers/favorite", "{\"id\":\"osm\",\"favorite\":false}");
		expect(context.computeOnClient(client -> Pantograph.config().favoriteLayers.isEmpty()), "no favourite anymore", null);
		expect(this.post(context, "/v1/map/layers/favorite", "{\"id\":\"nope\",\"favorite\":true}").statusCode() == 404, "an unknown layer", null);

		// What is near for the page's own place: Feldkirch, at the border to Liechtenstein.
		JsonObject near = json(this.get(context, "/v1/map/layers/near?lat=47.237&lon=9.6&south=47.23&west=9.59&north=47.24&east=9.61"));
		JsonObject first = near.getAsJsonArray("groups").get(0).getAsJsonObject();
		JsonObject second = near.getAsJsonArray("groups").get(1).getAsJsonObject();
		JsonObject third = near.getAsJsonArray("groups").get(2).getAsJsonObject();
		List<JsonElement> shared = second.getAsJsonArray("layers").asList();
		List<JsonElement> swiss = third.getAsJsonArray("layers").asList();
		expect(first.get("title").getAsString().equals("Austria") && first.get("here").getAsBoolean()
				&& second.get("title").getAsString().equals("Liechtenstein") && !second.get("folded").getAsBoolean()
				// With the layers it shares with Liechtenstein first, then those of its cantons further away.
				&& third.get("title").getAsString().equals("Switzerland")
				&& swiss.size() > shared.size() && swiss.subList(0, shared.size()).equals(shared),
				"the places near: " + near, null);
		expect(near.getAsJsonObject("covering").has(MapLayers.BASEMAP_AT) && !near.getAsJsonArray("showing").toString().contains("swisstopo"),
				"what has imagery there: " + near, null);
		// Half a kilometre from Switzerland, whose orthophoto is cut at the border.
		near = json(this.get(context, "/v1/map/layers/near?lat=47.27&lon=9.54&south=47.26&west=9.53&north=47.28&east=9.55"));
		expect(!near.getAsJsonObject("covering").has(MapLayers.SWISSTOPO)
				&& near.getAsJsonArray("showing").toString().contains("swisstopo-swissimage"), "imagery across the border: " + near, null);
		expect(this.get(context, "/v1/map/layers/near?lat=x").statusCode() == 400, "a broken place", null);

		// Else a page could save any command to run it.
		HttpResponse<String> other = this.post(context, "/v1/map/library/save", "{\"kind\":\"command\",\"name\":\"\",\"text\":\"/time set day\",\"favorite\":false}");
		expect(!json(other).get("ok").getAsBoolean() && context.computeOnClient(client -> Pantograph.library().commands.size()) == 4,
				"saving a command that isn't WorldEdit's", other);

		String dirt = "{\"kind\":\"command\",\"name\":\"Walls\",\"text\":\"//walls dirt\"";
		this.post(context, "/v1/map/library/favorite", dirt + ",\"favorite\":true}");
		expect(context.computeOnClient(client -> Pantograph.library().commands.getLast().favorite), "the favourite", null);
		expect(this.post(context, "/v1/map/library/delete", dirt + "}").statusCode() == 200, "deleting", null);
		expect(this.post(context, "/v1/map/library/delete", dirt + "}").statusCode() == 409, "deleting it again", null);
		expect(context.computeOnClient(client -> Pantograph.library().commands.size()) == 3, "deleted", null);
	}

	private void selectionTools(ClientGameTestContext context) {
		this.post(context, "/v1/map/selection/type", "{\"type\":\"poly\"}");
		context.waitFor(client -> "/sel poly".equals(FakeWorldEdit.lastCommand), 100);
		expect(this.post(context, "/v1/map/selection/type", "{\"type\":\"poly; op\"}").statusCode() == 400, "an unknown type", null);
		this.post(context, "/v1/map/selection/clear", "{}");
		context.waitFor(client -> "/sel".equals(FakeWorldEdit.lastCommand), 100);

		HttpResponse<String> removed = this.post(context, "/v1/map/selection/remove-point", "{}");
		expect(json(removed).get("ok").getAsBoolean(), "removing a point", removed);
		this.waitForState(context, "one point less", state -> state.getAsJsonObject("selection").getAsJsonArray("markers").size() == 1);
		this.post(context, "/v1/actions/pos2", at(48.2079, 16.3746));
		this.waitForState(context, "both corners again", state -> state.getAsJsonObject("selection").getAsJsonArray("markers").size() == 2);
	}

	/** The sidebar's settings, and the grid they turn on. */
	private void settings(ClientGameTestContext context) {
		JsonArray sections = json(this.get(context, "/v1/map/settings")).getAsJsonArray("sections");
		JsonObject grid = null;
		for (var section : sections) {
			if (section.getAsJsonObject().get("id").getAsString().equals("grid")) {
				grid = section.getAsJsonObject();
			}
		}
		expect(sections.size() >= 4 && grid != null && grid.getAsJsonArray("rows").size() == 6, "settings: " + sections, null);
		String center = "?lat=" + VIENNA.lat() + "&lon=" + VIENNA.lon();
		JsonObject before = json(this.get(context, "/v1/map/state" + center));
		expect(!before.has("grid") && before.getAsJsonObject("blocks").get("x").getAsLong() % 16 == 0, "no grid yet: " + before, null);
		JsonObject changed = json(this.post(context, "/v1/map/settings/change", "{\"section\":\"grid\",\"row\":0,\"change\":1}"));
		expect(changed.get("ok").getAsBoolean() && context.computeOnClient(client -> Pantograph.config().grid.show), "the grid turned on", null);
		JsonObject after = json(this.get(context, "/v1/map/state" + center));
		expect(after.has("grid") && after.get("settings").equals(changed.get("revision")) && !after.get("settings").equals(before.get("settings")),
				"the grid: " + after, null);
		this.post(context, "/v1/map/settings/change", "{\"section\":\"grid\",\"row\":0,\"change\":0}");
		expect(this.post(context, "/v1/map/settings/change", "{\"section\":\"grid\",\"row\":99,\"change\":0}").statusCode() == 404, "no such row", null);
	}

	private void players(ClientGameTestContext context) {
		context.runOnClient(client -> somebodyElse());
		JsonObject player = this.waitForState(context, "another player", state -> state.getAsJsonArray("players").size() == 1)
				.getAsJsonArray("players").get(0).getAsJsonObject();
		expect(player.get("name").toString().equals("[[\"\ue130 \",\"#ffffff\"],[\"Some\",\"#aaaaaa\"],[\"body\",\"#aaaaaa\",{\"bold\":true}]]") && player.get("tooltip").getAsString().startsWith("\ue130 Somebody\n"),
				"player: " + player, null);
		// The badge is drawn as a picture, and the spaces may go backwards.
		JsonObject font = json(this.get(context, "/v1/map/font?font=minecraft:default"));
		expect(font.getAsJsonObject("pictures").keySet().equals(java.util.Set.of("\ue130"))
				&& font.getAsJsonObject("pictures").getAsJsonArray("\ue130").toString().equals("[20.0,7.0,7,21.0]")
				&& font.getAsJsonObject("spaces").get("\uf800").getAsDouble() < -3000, "the font: " + font, null);
		HttpResponse<String> badge = this.get(context, "/v1/map/glyph?font=minecraft:default&character=" + (int) '\ue130');
		expect(badge.statusCode() == 200 && badge.headers().firstValue("Content-Type").orElse("").equals("image/png"), "the badge", badge);
		expect(this.get(context, "/v1/map/glyph?font=minecraft:default&character=1").statusCode() == 404, "a character that isn't there", null);
		expect(this.get(context, "/v1/map/font?font=Not%20a%20font").statusCode() == 400, "a broken font id", null);
		HttpResponse<String> head = this.get(context, "/v1/map/heads/" + player.get("id").getAsString());
		expect(head.statusCode() == 200 && head.headers().firstValue("Content-Type").orElse("").equals("image/png"), "their head", head);
		expect(this.get(context, "/v1/map/heads/nobody").statusCode() == 400, "a head without an id", null);
	}

	/** Another player near Vienna's centre, as the server's plugin would report them. */
	private static void somebodyElse() {
		try {
			double[] at = ProjectionContext.projection().fromGeo(new GeoPos(48.2088, 16.3722));
			OtherPlayers.update(new Message.PlayerPositions(java.util.List.of(
					new Message.PlayerPosition(new UUID(1, 2), "§f\ue130 §7Some§lbody", "Terra1", at[0], at[1], 171))));
		} catch (OutOfProjectionBoundsException e) {
			throw new AssertionError(e);
		}
	}

	private void browser(ClientGameTestContext context) {
		String command = System.getenv("PANTOGRAPH_GAMETEST_BROWSER");
		if (command == null || command.isBlank()) {
			return;
		}
		try {
			Process process = new ProcessBuilder(command, this.origin + "/").inheritIO().start();
			context.waitFor(client -> {
				somebodyElse(); // they are forgotten after a while
				return !process.isAlive();
			}, 20 * 120);
			expect(process.exitValue() == 0, "the browser test failed", null);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static boolean near(JsonArray markers, double lat, double lon) {
		for (var marker : markers) {
			JsonObject json = marker.getAsJsonObject();
			// Within a block or so: markers are at block centres.
			if (Math.abs(json.get("lat").getAsDouble() - lat) < 2e-5 && Math.abs(json.get("lon").getAsDouble() - lon) < 3e-5) {
				return true;
			}
		}
		return false;
	}

	private JsonObject waitForState(ClientGameTestContext context, String what, java.util.function.Predicate<JsonObject> condition) {
		JsonObject state = null;
		for (int i = 0; i < 50; i++) {
			state = json(this.get(context, "/v1/map/state"));
			if (condition.test(state)) {
				return state;
			}
			context.waitTicks(2);
		}
		throw new AssertionError("Browser map, " + what + ": " + state);
	}

	private static String at(double lat, double lon) {
		return String.format(Locale.ROOT, "{\"lat\":%.6f,\"lon\":%.6f}", lat, lon);
	}

	private HttpResponse<String> get(ClientGameTestContext context, String path) {
		return this.send(context, HttpRequest.newBuilder(URI.create(this.origin + path)).header("X-Pantograph", "1").GET().build());
	}

	private HttpResponse<String> post(ClientGameTestContext context, String path, String body) {
		return this.send(context, HttpRequest.newBuilder(URI.create(this.origin + path)).header("X-Pantograph", "1").header("Origin", this.origin)
				.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build());
	}

	/** Sends a request and lets the game run until it is answered. */
	private HttpResponse<String> send(ClientGameTestContext context, HttpRequest request) {
		CompletableFuture<HttpResponse<String>> future = this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
		context.waitFor(client -> future.isDone(), 20 * 15);
		return future.join();
	}

	private static JsonObject json(HttpResponse<String> response) {
		return JsonParser.parseString(response.body()).getAsJsonObject();
	}

	private static void expect(boolean condition, String what, HttpResponse<String> response) {
		if (!condition) {
			throw new AssertionError("Browser map, " + what + (response == null ? "" : ": " + response.statusCode() + " " + response.body()));
		}
	}
}
