package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.browser.BrowserBridge;
import com.alpsbte.pantograph.location.PlayerLocator;
import com.alpsbte.pantograph.projection.GeoPos;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.entity.player.Player;

/**
 * The browser extension's bridge, called as the extension calls it (the same headers Chromium sends): what the
 * actions say at a spot, teleporting through it (with the stand-in /tpll), following a Street View, and that web
 * pages are turned away.
 * Runs on a free port, so a Minecraft running alongside doesn't get in the way.
 */
public final class BrowserBridgeGameTest implements FabricClientGameTest {

	private static final String EXTENSION_ORIGIN = "chrome-extension://mcongmhghndgabeelebahhbegomgpkbo";
	private static final GeoPos VIENNA = new GeoPos(48.2082, 16.3738);

	private record Reply(int status, JsonObject json, HttpResponse<String> response) {}

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private int port;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.port = context.computeOnClient(client -> BrowserBridge.start(0));
		if (this.port <= 0) {
			throw new AssertionError("The browser bridge did not start");
		}
		try {
			Reply status = this.call(context, this.get("/v1/status"));
			expect(status.status() == 200 && status.json().get("api").getAsInt() == BrowserBridge.API_VERSION
					&& !status.json().get("inWorld").getAsBoolean(), "status on the title screen", status);

			this.webPagesAreTurnedAway(context);

			try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
				singleplayer.getConnection().waitForChunksRender();
				Reply inWorld = this.call(context, this.get("/v1/status"));
				expect(inWorld.json().get("inWorld").getAsBoolean(), "status in a world", inWorld);

				// The stand-in /tpll is there; no server plugin, so no selection.
				Reply actions = this.call(context, this.get("/v1/actions?lat=48.2082&lon=16.3738"));
				expect(actions.status() == 200, "actions", actions);
				JsonObject teleport = actions.json().getAsJsonArray("actions").get(0).getAsJsonObject();
				JsonObject pos1 = actions.json().getAsJsonArray("actions").get(1).getAsJsonObject();
				expect(teleport.get("id").getAsString().equals("teleport") && teleport.get("enabled").getAsBoolean(), "teleport usable", actions);
				expect(pos1.get("id").getAsString().equals("pos1") && !pos1.get("enabled").getAsBoolean()
						&& pos1.get("reason").getAsString().contains("plugin"), "pos1 explains it needs the plugin", actions);

				context.runOnClient(client -> Pantograph.config().command.addToChatHistory = true);
				FakeTpll.lastTarget = null;
				Reply teleported = this.call(context, this.post("/v1/actions/teleport", "{\"lat\":48.2082,\"lon\":16.3738}"));
				expect(teleported.status() == 200 && teleported.json().get("ok").getAsBoolean()
						&& teleported.json().get("message").getAsString().contains("48.2082000"), "teleport", teleported);
				context.waitFor(client -> FakeTpll.lastTarget != null, 100);
				GeoPos target = FakeTpll.lastTarget;
				expect(Math.abs(target.lat() - VIENNA.lat()) < 1e-6 && Math.abs(target.lon() - VIENNA.lon()) < 1e-6,
						"/tpll got the spot: " + target, teleported);
				expect(lastInChatHistory(context).equals("/tpll 48.2082000 16.3738000"), "teleport in the chat history", teleported);

				Reply refused = this.call(context, this.post("/v1/actions/pos2", "{\"lat\":48.2082,\"lon\":16.3738}"));
				expect(refused.status() == 200 && !refused.json().get("ok").getAsBoolean(), "pos2 refused without the plugin", refused);

				this.streetView(context);
				expect(lastInChatHistory(context).equals("/tpll 48.2082000 16.3738000"), "Street View's teleports not in the chat history", null);

				// Bad requests.
				expect(this.call(context, this.get("/v1/actions?lat=north&lon=16")).status() == 400, "bad coordinates", null);
				expect(this.call(context, this.post("/v1/actions/fly", "{\"lat\":1,\"lon\":2}")).status() == 404, "unknown action", null);
				expect(this.call(context, this.request("/v1/actions/teleport").header("Content-Type", "text/plain")
						.POST(HttpRequest.BodyPublishers.ofString("{\"lat\":1,\"lon\":2}")).build()).status() == 415, "not JSON", null);
				expect(this.call(context, this.request("/v1/status").POST(HttpRequest.BodyPublishers.noBody()).build()).status() == 405,
						"wrong method", null);
			}
			Pantograph.LOGGER.info("Game test: browser bridge answered as expected on port {}", this.port);
		} finally {
			context.runOnClient(client -> {
				Pantograph.config().command.addToChatHistory = false;
				BrowserBridge.configure(Pantograph.config().browser);
			});
		}
	}

	private static String lastInChatHistory(ClientGameTestContext context) {
		return context.computeOnClient(client -> String.valueOf(client.gui.hud.getChat().getRecentChat().peekLast()));
	}

	/**
	 * Following a Street View: the player goes to the panorama and looks as it does; turning the view only turns the
	 * camera; a second start (another tab or browser) replaces the first, whose updates are then refused.
	 */
	private void streetView(ClientGameTestContext context) {
		// About 110 m north of where the teleport above went.
		String spot = "\"lat\":48.2092,\"lon\":16.3738";
		FakeTpll.lastTarget = null;
		Reply started = this.call(context, this.post("/v1/streetview/start", "{" + spot + ",\"heading\":90,\"pitch\":10}"));
		expect(started.status() == 200 && started.json().get("ok").getAsBoolean() && started.json().has("session"), "Street View start", started);
		String first = started.json().get("session").getAsString();
		context.waitFor(client -> FakeTpll.lastTarget != null, 100);
		expect(Math.abs(FakeTpll.lastTarget.lat() - 48.2092) < 1e-6, "/tpll to the panorama: " + FakeTpll.lastTarget, started);
		// Arrived, and looking east, 10 degrees up, after the teleport too.
		context.waitFor(client -> PlayerLocator.locate(client.player, 1f).map(fix -> Math.abs(fix.pos().lat() - 48.2092) < 1e-5).orElse(false), 100);
		context.waitTicks(5);
		this.expectLooking(context, 90, 10, started);

		// Turning the view turns the camera, without a teleport.
		FakeTpll.lastTarget = null;
		Reply turned = this.call(context, this.post("/v1/streetview/update",
				"{\"session\":\"" + first + "\"," + spot + ",\"heading\":200,\"pitch\":-20}"));
		expect(turned.status() == 200 && turned.json().get("ok").getAsBoolean() && !turned.json().has("message"), "Street View turn", turned);
		this.expectLooking(context, 200, -20, turned);
		expect(FakeTpll.lastTarget == null, "no /tpll for a turn", turned);

		// Another tab takes over: the first session's updates are refused, and it reads as inactive.
		Reply second = this.call(context, this.post("/v1/streetview/start", "{" + spot + ",\"heading\":0,\"pitch\":0}"));
		String secondSession = second.json().get("session").getAsString();
		Reply stale = this.call(context, this.post("/v1/streetview/update",
				"{\"session\":\"" + first + "\"," + spot + ",\"heading\":45,\"pitch\":0}"));
		expect(stale.status() == 409, "replaced session refused", stale);
		expect(!this.call(context, this.get("/v1/streetview?session=" + first)).json().get("active").getAsBoolean(), "first inactive", null);
		expect(this.call(context, this.get("/v1/streetview?session=" + secondSession)).json().get("active").getAsBoolean(), "second active", null);
		this.expectLooking(context, 0, 0, second);

		Reply stopped = this.call(context, this.post("/v1/streetview/stop", "{\"session\":\"" + secondSession + "\"}"));
		expect(stopped.status() == 200, "Street View stop", stopped);
		expect(!this.call(context, this.get("/v1/streetview?session=" + secondSession)).json().get("active").getAsBoolean(), "stopped", null);

		expect(this.call(context, this.post("/v1/streetview/start", "{" + spot + ",\"heading\":0,\"pitch\":100}")).status() == 400,
				"pitch out of range", null);
		expect(this.call(context, this.post("/v1/streetview/update", "{" + spot + ",\"heading\":0,\"pitch\":0}")).status() == 400,
				"update without a session", null);
		Pantograph.LOGGER.info("Game test: Street View followed, taken over and stopped");
	}

	/** The player looks at the true heading (from the projection) and pitch above the horizon, once the camera has eased there. */
	private void expectLooking(ClientGameTestContext context, double heading, double pitch, Reply reply) {
		try {
			context.waitFor(client -> lookingOff(client.player, heading, pitch) < 0.5, 40);
		} catch (RuntimeException | AssertionError e) {
			// Reported below, with the angles.
		}
		double[] actual = context.computeOnClient(client -> new double[] {
				PlayerLocator.locate(client.player, 1f).orElseThrow().heading(), -client.player.getXRot()});
		expect(context.computeOnClient(client -> lookingOff(client.player, heading, pitch)) < 0.5,
				String.format(Locale.ROOT, "looking %.2f / %.2f, expected %.0f / %.0f", actual[0], actual[1], heading, pitch), reply);
	}

	/** How far, in degrees, the player looks from a true heading and pitch (the larger of the two). */
	private static double lookingOff(Player player, double heading, double pitch) {
		double actual = PlayerLocator.locate(player, 1f).orElseThrow().heading();
		double headingError = Math.abs(((actual - heading) % 360 + 540) % 360 - 180);
		return Math.max(headingError, Math.abs(-player.getXRot() - pitch));
	}

	private void webPagesAreTurnedAway(ClientGameTestContext context) {
		// A page's request without the header (a "simple" request a page may send).
		Reply simple = this.call(context, HttpRequest.newBuilder(this.uri("/v1/actions/teleport"))
				.header("Origin", "https://www.google.com").header("Content-Type", "text/plain")
				.POST(HttpRequest.BodyPublishers.ofString("{\"lat\":1,\"lon\":2}")).build());
		expect(simple.status() == 403, "page without the header", simple);
		// The preflight a page sends before it may set the header: refused, without CORS headers.
		Reply preflight = this.call(context, HttpRequest.newBuilder(this.uri("/v1/actions/teleport"))
				.header("Origin", "https://www.google.com").header("Access-Control-Request-Method", "POST")
				.header("Access-Control-Request-Headers", "x-pantograph,content-type")
				.method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build());
		expect(preflight.status() == 403 && preflight.response().headers().firstValue("Access-Control-Allow-Origin").isEmpty(),
				"preflight", preflight);
		// With the header, from a page (not possible in a browser, but not let in either).
		Reply page = this.call(context, HttpRequest.newBuilder(this.uri("/v1/status")).header("X-Pantograph", "1")
				.header("Origin", "https://evil.example").GET().build());
		expect(page.status() == 403, "page origin", page);
		// A page's Origin next to an extension's.
		Reply both = this.call(context, this.request("/v1/status").header("Origin", "https://evil.example").GET().build());
		expect(both.status() == 403, "two origins", both);
	}

	private HttpRequest get(String path) {
		// Chromium sends no Origin with the extension's GET requests.
		return HttpRequest.newBuilder(this.uri(path)).header("X-Pantograph", "1").GET().build();
	}

	private HttpRequest post(String path, String json) {
		return this.request(path).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build();
	}

	/** With the headers the extension's POST requests have. */
	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(this.uri(path)).header("X-Pantograph", "1").header("Origin", EXTENSION_ORIGIN);
	}

	private URI uri(String path) {
		return URI.create("http://127.0.0.1:" + this.port + path);
	}

	/** Sends a request and lets the game run until it is answered (the bridge answers on the render thread). */
	private Reply call(ClientGameTestContext context, HttpRequest request) {
		CompletableFuture<HttpResponse<String>> future = this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
		context.waitFor(client -> future.isDone(), 20 * 15);
		HttpResponse<String> response = future.join();
		JsonObject json;
		try {
			json = JsonParser.parseString(response.body()).getAsJsonObject();
		} catch (RuntimeException e) {
			json = new JsonObject();
		}
		return new Reply(response.statusCode(), json, response);
	}

	private static void expect(boolean condition, String what, Reply reply) {
		if (!condition) {
			throw new AssertionError("Browser bridge, " + what + ": " + (reply == null ? "" : reply.status() + " " + reply.json()));
		}
	}
}
