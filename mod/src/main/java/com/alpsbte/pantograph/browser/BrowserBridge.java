package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.map.MapActions;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.server.Selections;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * A small HTTP server on the loopback address for the Pantograph browser extension: it asks which of the map's
 * actions can be used at a spot, and runs them, as the map's right-click menu does; and has the player follow a
 * Street View ({@link StreetViewSync}). The API is in
 * {@code docs/browser-bridge.md}; {@link BridgeRequests} keeps web pages out.
 */
public final class BrowserBridge {

	/** Version of the HTTP API; the extension sends the version it speaks in the {@value BridgeRequests#HEADER} header. */
	public static final int API_VERSION = 1;
	private static final int MAX_BODY_BYTES = 4096;
	private static final int WORKERS = 4;
	/** How long a request waits for the game's render thread. */
	private static final long GAME_TIMEOUT_MILLIS = 3_000;
	/** How long setting a corner waits for the server's answer before answering "being set". */
	private static final long ANSWER_TIMEOUT_MILLIS = 5_000;
	private static final Gson GSON = new Gson();

	/** Whether the bridge runs: the port it listens on, or why it doesn't. */
	public record State(boolean enabled, int port, boolean running) {}

	private static HttpServer server;
	private static ExecutorService workers;
	private static State state = new State(false, 0, false);

	private BrowserBridge() {}

	/** Starts, restarts or stops the bridge as the config says. */
	public static synchronized void configure(PantographConfig.Browser settings) {
		if (settings.enabled && state.running() && state.port() == settings.port) {
			return;
		}
		stop();
		if (settings.enabled) {
			start(settings.port);
		}
	}

	/**
	 * Listens on {@code port} (0: any free port), instead of the current one if running.
	 *
	 * @return the port listened on, or -1 if it could not be opened
	 */
	public static synchronized int start(int port) {
		stop();
		try {
			HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 8);
			int bound = http.getAddress().getPort();
			// Setting a corner holds a thread for up to ANSWER_TIMEOUT_MILLIS; enough threads that Street View
			// updates don't queue behind a few of those.
			workers = Executors.newFixedThreadPool(WORKERS, Thread.ofPlatform().name("Pantograph browser bridge").daemon().factory());
			http.setExecutor(workers);
			http.createContext("/", exchange -> handle(exchange, bound));
			http.start();
			server = http;
			state = new State(true, bound, true);
			Pantograph.LOGGER.info("Browser extension bridge listening on {}:{}", InetAddress.getLoopbackAddress().getHostAddress(), bound);
			return bound;
		} catch (BindException e) {
			Pantograph.LOGGER.warn("Browser extension bridge: port {} is in use (is another Minecraft with Pantograph running?). "
					+ "Change browser.port in config/pantograph.json and in the extension's options", port);
		} catch (IOException | RuntimeException e) {
			Pantograph.LOGGER.warn("Browser extension bridge: could not listen on port {}", port, e);
		}
		state = new State(true, port, false);
		return -1;
	}

	public static synchronized void stop() {
		if (server != null) {
			server.stop(0);
			server = null;
		}
		if (workers != null) {
			workers.shutdownNow();
			workers = null;
		}
		state = new State(false, 0, false);
	}

	public static synchronized State state() {
		return state;
	}

	private static void handle(HttpExchange exchange, int port) {
		try {
			var headers = exchange.getRequestHeaders();
			boolean single = headers.getOrDefault("Origin", List.of()).size() <= 1
					&& headers.getOrDefault("Host", List.of()).size() <= 1;
			if (!single || !BridgeRequests.allowed(headers.getFirst(BridgeRequests.HEADER), headers.getFirst("Origin"), headers.getFirst("Host"), port)) {
				// Also every CORS preflight: no web page gets an answer it can read.
				respond(exchange, 403, error("Forbidden"));
				return;
			}
			String path = exchange.getRequestURI().getPath();
			String method = exchange.getRequestMethod();
			if (path.equals("/v1/status")) {
				requireMethod(method, "GET");
				respond(exchange, 200, status());
			} else if (path.equals("/v1/actions")) {
				requireMethod(method, "GET");
				Map<String, String> query = BridgeRequests.query(exchange.getRequestURI().getRawQuery());
				respond(exchange, 200, actions(target(query.get("lat"), query.get("lon"))));
			} else if (path.startsWith("/v1/actions/")) {
				requireMethod(method, "POST");
				String action = path.substring("/v1/actions/".length());
				JsonObject body = readBody(exchange);
				respond(exchange, 200, run(action, target(body.get("lat"), body.get("lon"))));
			} else if (path.equals("/v1/streetview")) {
				requireMethod(method, "GET");
				String session = BridgeRequests.query(exchange.getRequestURI().getRawQuery()).get("session");
				respond(exchange, 200, streetViewActive(session));
			} else if (path.startsWith("/v1/streetview/")) {
				requireMethod(method, "POST");
				JsonObject body = readBody(exchange);
				switch (path.substring("/v1/streetview/".length())) {
					case "start" -> respond(exchange, 200, streetViewStart(view(body)));
					case "update" -> respond(exchange, 200, streetViewUpdate(session(body), view(body)));
					case "stop" -> respond(exchange, 200, streetViewStop(session(body)));
					default -> throw new RequestException(404, "Not found");
				}
			} else {
				respond(exchange, 404, error("Not found"));
			}
		} catch (RequestException e) {
			respond(exchange, e.status, error(e.getMessage()));
		} catch (RuntimeException e) {
			Pantograph.LOGGER.warn("Browser extension bridge: request failed", e);
			respond(exchange, 500, error("Internal error"));
		} finally {
			exchange.close();
		}
	}

	private static JsonObject status() {
		JsonObject json = new JsonObject();
		json.addProperty("api", API_VERSION);
		json.addProperty("version", Pantograph.version());
		json.addProperty("inWorld", onGame(() -> Minecraft.getInstance().getConnection() != null));
		return json;
	}

	/** Each action with whether it can be used at the spot, and if not, why (in the game's language). */
	private static JsonObject actions(GeoPos target) {
		return onGame(() -> {
			Minecraft minecraft = Minecraft.getInstance();
			Component teleport = MapActions.teleportUnavailableReason(minecraft, target);
			Component select = MapActions.selectUnavailableReason(minecraft, MapActions.blockAt(target));
			JsonObject json = new JsonObject();
			JsonArray list = new JsonArray();
			list.add(action("teleport", teleport));
			list.add(action("pos1", select));
			list.add(action("pos2", select));
			json.add("actions", list);
			return json;
		});
	}

	private static JsonObject action(String id, Component unavailableReason) {
		JsonObject json = new JsonObject();
		json.addProperty("id", id);
		json.addProperty("enabled", unavailableReason == null);
		if (unavailableReason != null) {
			json.addProperty("reason", unavailableReason.getString());
		}
		return json;
	}

	/** Runs an action at a spot; answers whether it worked and a message for the player. */
	private static JsonObject run(String action, GeoPos target) {
		return switch (action) {
			case "teleport" -> onGame(() -> {
				Minecraft minecraft = Minecraft.getInstance();
				Component reason = MapActions.teleportUnavailableReason(minecraft, target);
				if (reason != null) {
					return result(false, reason);
				}
				if (!MapActions.teleport(minecraft, target)) {
					return result(false, Component.translatable("pantograph.menu.teleport.not_connected"));
				}
				return result(true, Component.translatable("pantograph.browser.teleporting", target.format()));
			});
			case "pos1" -> select(Message.SelectPosition.PRIMARY, target);
			case "pos2" -> select(Message.SelectPosition.SECONDARY, target);
			default -> throw new RequestException(404, "Unknown action " + action);
		};
	}

	/** Asks the server to set a corner and waits a moment for its answer (where it was set, or why not). */
	private static JsonObject select(int corner, GeoPos target) {
		CompletableFuture<JsonObject> answer = onGame(() -> {
			Minecraft minecraft = Minecraft.getInstance();
			int[] block = MapActions.blockAt(target);
			Component reason = MapActions.selectUnavailableReason(minecraft, block);
			if (reason != null) {
				return CompletableFuture.completedFuture(result(false, reason));
			}
			Selections.Notice pending = Selections.request(corner, block[0], block[1]);
			if (pending.error()) {
				return CompletableFuture.completedFuture(result(false, pending.text()));
			}
			// Without an answer in time: sent, and the game shows the answer when it comes. The timeout also ends the
			// wait in Selections, so it doesn't keep it.
			return Selections.nextResult(corner).orTimeout(ANSWER_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
					.handle((notice, failed) -> notice != null ? result(!notice.error(), notice.text()) : result(true, pending.text()));
		});
		return answer.join();
	}

	/** Starts following a Street View in place of any other: {ok, session, message}, or {ok: false, message}. */
	private static JsonObject streetViewStart(StreetViewSync.View view) {
		return onGame(() -> {
			Minecraft minecraft = Minecraft.getInstance();
			Component reason = MapActions.teleportUnavailableReason(minecraft, view.pos());
			if (reason != null) {
				return result(false, reason);
			}
			JsonObject json = result(true, Component.translatable("pantograph.streetview.started"));
			json.addProperty("session", StreetViewSync.start(minecraft, view));
			return json;
		});
	}

	/** Follows the view: {ok: true}, with a message if it couldn't go there; 409 if the session was replaced or ended. */
	private static JsonObject streetViewUpdate(String session, StreetViewSync.View view) {
		return onGame(() -> {
			StreetViewSync.Result result = StreetViewSync.update(Minecraft.getInstance(), session, view);
			if (!result.active()) {
				throw new RequestException(409, "Replaced");
			}
			JsonObject json = new JsonObject();
			json.addProperty("ok", true);
			if (result.problem() != null) {
				json.addProperty("message", result.problem().getString());
			}
			return json;
		});
	}

	private static JsonObject streetViewStop(String session) {
		onGame(() -> {
			StreetViewSync.stop(Minecraft.getInstance(), session);
			return null;
		});
		JsonObject json = new JsonObject();
		json.addProperty("ok", true);
		return json;
	}

	private static JsonObject streetViewActive(String session) {
		JsonObject json = new JsonObject();
		json.addProperty("active", session != null && onGame(() -> StreetViewSync.active(session)));
		return json;
	}

	private static StreetViewSync.View view(JsonObject body) {
		BridgeRequests.Direction direction = BridgeRequests.direction(unwrap(body.get("heading")), unwrap(body.get("pitch")));
		if (direction == null) {
			throw new RequestException(400, "heading and pitch must be degrees, pitch within -90..90");
		}
		return new StreetViewSync.View(target(body.get("lat"), body.get("lon")), direction.heading(), direction.pitch());
	}

	private static String session(JsonObject body) {
		JsonElement session = body.get("session");
		if (session == null || !session.isJsonPrimitive() || !session.getAsJsonPrimitive().isString()) {
			throw new RequestException(400, "session missing");
		}
		return session.getAsString();
	}

	private static JsonObject result(boolean ok, Component message) {
		JsonObject json = new JsonObject();
		json.addProperty("ok", ok);
		json.addProperty("message", message.getString());
		return json;
	}

	private static GeoPos target(Object lat, Object lon) {
		GeoPos target = BridgeRequests.coordinates(unwrap(lat), unwrap(lon));
		if (target == null) {
			throw new RequestException(400, "lat and lon must be coordinates");
		}
		return target;
	}

	/** A JSON number or string as a Number or String; anything else as is. */
	private static Object unwrap(Object value) {
		if (value instanceof JsonPrimitive primitive) {
			return primitive.isNumber() ? primitive.getAsNumber() : primitive.isString() ? primitive.getAsString() : null;
		}
		return value instanceof JsonElement ? null : value;
	}

	private static JsonObject readBody(HttpExchange exchange) {
		String type = exchange.getRequestHeaders().getFirst("Content-Type");
		if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("application/json")) {
			throw new RequestException(415, "Send JSON");
		}
		byte[] bytes;
		try (InputStream in = exchange.getRequestBody()) {
			bytes = in.readNBytes(MAX_BODY_BYTES + 1);
		} catch (IOException e) {
			throw new RequestException(400, "Could not read the request");
		}
		if (bytes.length > MAX_BODY_BYTES) {
			throw new RequestException(413, "Request too large");
		}
		try {
			JsonElement json = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
			if (!json.isJsonObject()) {
				throw new RequestException(400, "Send a JSON object");
			}
			return json.getAsJsonObject();
		} catch (JsonSyntaxException e) {
			throw new RequestException(400, "Invalid JSON");
		}
	}

	/** Runs on the game's render thread and waits for it. */
	private static <T> T onGame(Supplier<T> task) {
		try {
			return Minecraft.getInstance().submit(task).get(GAME_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
		} catch (TimeoutException e) {
			throw new RequestException(503, "The game is busy");
		} catch (ExecutionException e) {
			throw e.getCause() instanceof RuntimeException runtime ? runtime : new IllegalStateException(e.getCause());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new RequestException(503, "Interrupted");
		}
	}

	private static void requireMethod(String method, String expected) {
		if (!expected.equals(method)) {
			throw new RequestException(405, "Use " + expected);
		}
	}

	private static JsonObject error(String message) {
		JsonObject json = new JsonObject();
		json.addProperty("error", message);
		return json;
	}

	private static void respond(HttpExchange exchange, int status, JsonObject body) {
		byte[] bytes = GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
		try {
			exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
			exchange.getResponseHeaders().set("Cache-Control", "no-store");
			exchange.sendResponseHeaders(status, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		} catch (IOException e) {
			// The caller went away.
		}
	}

	private static final class RequestException extends RuntimeException {
		private final int status;

		RequestException(int status, String message) {
			super(message, null, false, false);
			this.status = status;
		}
	}
}
