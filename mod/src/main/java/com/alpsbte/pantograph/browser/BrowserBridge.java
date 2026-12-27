package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.map.ExternalMap;
import com.alpsbte.pantograph.map.MapActions;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.server.Selections;
import com.alpsbte.pantograph.tiles.GeoBounds;
import com.alpsbte.pantograph.tiles.TileDownloader;
import com.alpsbte.pantograph.tiles.TileFetcher;
import com.alpsbte.pantograph.commands.ServerCompletions;
import com.alpsbte.pantograph.commands.WorldEditCommands;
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
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * A small HTTP server on the loopback address for the Pantograph browser extension: it asks which of the map's
 * actions can be used at a spot, and runs them, as the map's right-click menu does; and has the player follow a
 * Street View ({@link StreetViewSync}). Also serves the map in the browser ({@link WebMap}).
 * {@link BridgeRequests} keeps web pages out.
 */
public final class BrowserBridge {

	/** Version of the HTTP API; the extension sends the version it speaks in the {@value BridgeRequests#HEADER} header. */
	public static final int API_VERSION = 1;
	private static final int MAX_BODY_BYTES = 4096;
	private static final int WORKERS = 4;
	private static final String MAP_API = "/v1/map/";
	private static final String TILES = MAP_API + "tiles/";
	private static final String ICONS = MAP_API + "icons.png";
	private static final String HEADS = MAP_API + "heads/";
	private static final String GLYPH = MAP_API + "glyph";
	private static final String REGIONS = MAP_API + "journeymap/";
	/** The page only loads its own files and can't be framed; blobs are the block icons, which it fetches itself. */
	private static final String PAGE_POLICY = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob:; connect-src 'self'; font-src 'self'; "
			+ "base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
	/** How long a request waits for the game's render thread. */
	private static final long GAME_TIMEOUT_MILLIS = 3_000;
	/** How long setting a corner waits for the server's answer before answering "being set". */
	private static final long ANSWER_TIMEOUT_MILLIS = 5_000;
	static final Gson GSON = new Gson();

	/** Whether the bridge runs: the port it listens on, or why it doesn't. */
	public record State(boolean enabled, int port, boolean running) {}

	private static HttpServer server;
	private static ExecutorService workers;
	/**
	 * Tiles wait for tile servers, so they have threads of their own: as many as needed, so that cached tiles don't wait for a
	 * slow server. There are few: a page has few requests at once, and those it gave up end soon ({@link TileRequests}).
	 */
	private static ExecutorService tileWorkers;
	private static final TileRequests tileRequests = new TileRequests();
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
			tileWorkers = Executors.newCachedThreadPool(Thread.ofPlatform().name("Pantograph browser tiles").daemon().factory());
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
		if (tileWorkers != null) {
			tileWorkers.shutdownNow();
			tileWorkers = null;
		}
		WebMap.closeTiles();
		state = new State(false, 0, false);
	}

	/** Lets go of the tile servers of the map in the browser, e.g. after the layers changed. */
	public static void closeTiles() {
		WebMap.closeTiles();
	}

	/** The map in the browser draws from the resource packs: when these change, again. */
	public static void resourcesReloaded() {
		BlockIcons.clear();
		GameTextures.clear();
	}

	public static synchronized State state() {
		return state;
	}

	/** The address of the map in the browser, or null while the bridge isn't running. */
	public static URI mapUri() {
		State current = state();
		return current.running() ? URI.create("http://127.0.0.1:" + current.port() + "/") : null;
	}

	private static void handle(HttpExchange exchange, int port) {
		boolean handedOn = false;
		try {
			var headers = exchange.getRequestHeaders();
			boolean single = headers.getOrDefault("Origin", List.of()).size() <= 1
					&& headers.getOrDefault("Host", List.of()).size() <= 1;
			String path = exchange.getRequestURI().getPath();
			String method = exchange.getRequestMethod();
			WebMap.PageFile file = WebMap.pageFile(path);
			if (file != null && single && BridgeRequests.allowedHost(headers.getFirst("Host"), port)) {
				// Opened like any page, so without the header. Nothing in it is private.
				requireMethod(method, "GET");
				respondPage(exchange, file);
				return;
			}
			if (!single || !BridgeRequests.allowed(headers.getFirst(BridgeRequests.HEADER), headers.getFirst("Origin"), headers.getFirst("Host"), port)) {
				// Also every CORS preflight: no web page gets an answer it can read.
				respond(exchange, 403, error("Forbidden"));
				return;
			}
			if (path.startsWith(MAP_API) && !BridgeRequests.fromOwnPage(method, headers.getFirst("Origin"), port)) {
				respond(exchange, 403, error("Forbidden"));
				return;
			}
			if (path.startsWith(TILES)) {
				requireMethod(method, "GET");
				handedOn = handOnTile(exchange, path.substring(TILES.length()));
			} else if (path.equals(ICONS)) {
				requireMethod(method, "GET");
				respondImage(exchange, BlockIcons.get().png());
			} else if (path.startsWith(HEADS)) {
				requireMethod(method, "GET");
				respondImage(exchange, GameTextures.head(uuid(path.substring(HEADS.length()))));
			} else if (path.equals(GLYPH)) {
				requireMethod(method, "GET");
				Map<String, String> query = query(exchange);
				respondImage(exchange, GameTextures.glyph(font(query), integer(query, "character")));
			} else if (path.startsWith(REGIONS)) {
				requireMethod(method, "GET");
				Map<String, String> query = query(exchange);
				respondImage(exchange, WebJourneyMap.image(path.substring(REGIONS.length()), integer(query, "x"), integer(query, "z"), integer(query, "size")));
			} else if (path.startsWith(MAP_API)) {
				respond(exchange, 200, map(exchange, method, path.substring(MAP_API.length())));
			} else if (path.equals("/v1/status")) {
				requireMethod(method, "GET");
				respond(exchange, 200, status());
			} else if (path.equals("/v1/actions")) {
				requireMethod(method, "GET");
				Map<String, String> query = query(exchange);
				respond(exchange, 200, actions(target(query.get("lat"), query.get("lon"))));
			} else if (path.startsWith("/v1/actions/")) {
				requireMethod(method, "POST");
				String action = path.substring("/v1/actions/".length());
				JsonObject body = readBody(exchange);
				respond(exchange, 200, run(action, target(body.get("lat"), body.get("lon"))));
			} else if (path.equals("/v1/streetview")) {
				requireMethod(method, "GET");
				String session = query(exchange).get("session");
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
			if (!handedOn) {
				exchange.close();
			}
		}
	}

	private static Map<String, String> query(HttpExchange exchange) {
		return BridgeRequests.query(exchange.getRequestURI().getRawQuery());
	}

	/** Has a tile thread answer the request, and close it. @return false if the bridge is stopping */
	private static boolean handOnTile(HttpExchange exchange, String tile) {
		ExecutorService executor;
		synchronized (BrowserBridge.class) {
			executor = tileWorkers;
		}
		if (executor == null) {
			return false;
		}
		BooleanSupplier wanted = wanted(query(exchange));
		try {
			executor.execute(() -> {
				try {
					TileFetcher.Result result = WebMap.tile(tile, wanted);
					if (result != null && result.data() != null) {
						respond(exchange, 200, TileFetcher.contentType(result.data()), result.data());
					} else {
						// Nobody reads the answer if it isn't wanted anymore.
						// 404: the server has no such tile. 422: not usable as one. 503: worth another try.
						TileDownloader.Failure failure = result == null ? TileDownloader.Failure.NOT_FOUND : result.failure();
						respond(exchange, switch (failure) {
							case NOT_FOUND -> 404;
							case UNUSABLE -> 422;
							case TEMPORARY -> 503;
						}, error("No tile"));
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				} catch (RuntimeException e) {
					Pantograph.LOGGER.warn("Browser map: tile {} failed", tile, e);
					respond(exchange, 500, error("Internal error"));
				} finally {
					exchange.close();
				}
			});
			return true;
		} catch (RejectedExecutionException e) {
			return false;
		}
	}

	/** Whether the page still wants the tile of this request: {page, number, wanted: the earlier ones it still wants}. */
	private static BooleanSupplier wanted(Map<String, String> query) {
		String page = query.get("page");
		if (page == null) {
			return () -> true;
		}
		int number = integer(query, "number");
		Set<Integer> others = new HashSet<>();
		try {
			for (String other : query.getOrDefault("wanted", "").split(",")) {
				if (!other.isEmpty()) {
					others.add(Integer.parseInt(other));
				}
			}
		} catch (NumberFormatException e) {
			throw new RequestException(400, "wanted must be whole numbers");
		}
		tileRequests.received(page, number, others);
		return () -> tileRequests.isWanted(page, number);
	}

	/** Requests of the map in the browser. */
	private static JsonObject map(HttpExchange exchange, String method, String path) {
		switch (path) {
			case "blocks" -> {
				requireMethod(method, "GET");
				return BlockIcons.get().index();
			}
			case "font" -> {
				requireMethod(method, "GET");
				return GameTextures.describeFont(font(query(exchange)));
			}
			case "complete" -> {
				requireMethod(method, "GET");
				return complete(query(exchange));
			}
			case "library/save", "library/delete", "library/favorite" -> {
				requireMethod(method, "POST");
				return library(path, readBody(exchange));
			}
			case "layers/favorite" -> {
				requireMethod(method, "POST");
				JsonObject body = readBody(exchange);
				String id = string(body, "id");
				boolean favorite = flag(body, "favorite");
				if (!onGame(() -> WebMap.setFavoriteLayer(id, favorite))) {
					throw new RequestException(404, "No such layer");
				}
				JsonObject answer = new JsonObject();
				answer.addProperty("ok", true);
				return answer;
			}
			case "layers/near" -> {
				requireMethod(method, "GET");
				Map<String, String> query = query(exchange);
				GeoPos center = target(query.get("lat"), query.get("lon"));
				GeoPos southWest = target(query.get("south"), query.get("west"));
				GeoPos northEast = target(query.get("north"), query.get("east"));
				GeoBounds area = new GeoBounds(southWest.lat(), southWest.lon(), northEast.lat(), northEast.lon());
				return WebMap.layersNear(center, area);
			}
			case "selection/type", "selection/clear", "selection/remove-point" -> {
				requireMethod(method, "POST");
				return selectionTool(path, readBody(exchange));
			}
			case "state" -> {
				requireMethod(method, "GET");
				Map<String, String> query = query(exchange);
				GeoPos center = query.containsKey("lat") ? target(query.get("lat"), query.get("lon")) : null;
				return onGame(() -> WebMap.state(center));
			}
			case "journeymap" -> {
				requireMethod(method, "GET");
				Map<String, String> query = query(exchange);
				return WebJourneyMap.regions(integer(query, "fromX"), integer(query, "toX"), integer(query, "fromZ"), integer(query, "toZ"));
			}
			case "settings/change" -> {
				requireMethod(method, "POST");
				JsonObject body = readBody(exchange);
				String section = string(body, "section");
				int row = integer(body, "row");
				int change = integer(body, "change");
				JsonObject settings = onGame(() -> WebMap.changeSetting(section, row, change));
				if (settings == null) {
					throw new RequestException(404, "No such setting");
				}
				return settings;
			}
			case "info", "settings", "commands", "panel" -> {
				requireMethod(method, "GET");
				return onGame(switch (path) {
					case "info" -> WebMap::info;
					case "settings" -> WebMap::settings;
					case "panel" -> WebMap::panel;
					default -> WebMap::commands;
				});
			}
			case "commands/check" -> {
				requireMethod(method, "GET");
				String command = query(exchange).getOrDefault("command", "").strip();
				return onGame(() -> WebMap.check(command));
			}
			case "commands/run" -> {
				requireMethod(method, "POST");
				String command = text(readBody(exchange), "command").strip();
				return onGame(() -> runCommand(command));
			}
			case "selection/preview", "selection/move" -> {
				requireMethod(method, "POST");
				JsonObject body = readBody(exchange);
				GeoPos target = target(body.get("lat"), body.get("lon"));
				int index = integer(body, "index");
				int x = integer(body, "x");
				int z = integer(body, "z");
				return onGame(() -> {
					JsonObject answer = null;
					if (path.equals("selection/preview")) {
						answer = WebMap.previewMove(index, x, z, target);
					} else {
						Selections.Notice notice = WebMap.move(index, x, z, target);
						if (notice != null) {
							answer = result(!notice.error(), notice.text());
						}
					}
					if (answer == null) {
						throw new RequestException(409, "The selection changed");
					}
					return answer;
				});
			}
			default -> throw new RequestException(404, "Not found");
		}
	}

	private static Identifier font(Map<String, String> query) {
		Identifier font = Identifier.tryParse(query.getOrDefault("font", ""));
		if (font == null || font.getPath().isEmpty()) {
			throw new RequestException(400, "font must be a font's id");
		}
		return font;
	}

	/** The server's completions of a command line; none if it doesn't answer in time. */
	private static JsonObject complete(Map<String, String> query) {
		String line = query.getOrDefault("line", "");
		if (!WebMap.typeable(line)) {
			throw new RequestException(400, "line can't be typed in chat");
		}
		JsonArray list = new JsonArray();
		try {
			int cursor = Integer.parseInt(query.getOrDefault("cursor", ""));
			for (ServerCompletions.Completion completion : onGame(() -> ServerCompletions.complete(line, cursor))
					.get(GAME_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
				JsonObject entry = new JsonObject();
				entry.addProperty("text", completion.text());
				entry.addProperty("start", completion.start());
				list.add(entry);
			}
		} catch (NumberFormatException e) {
			throw new RequestException(400, "cursor must be a whole number");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (ExecutionException | TimeoutException | CancellationException e) {
			// No answer, or a newer request (chat's, say) took its place.
		}
		JsonObject json = new JsonObject();
		json.add("completions", list);
		return json;
	}

	/** Changes the saved commands and patterns. 409 if the item isn't there (anymore). */
	private static JsonObject library(String path, JsonObject body) {
		String kind = string(body, "kind");
		boolean command = kind.equals("command");
		if (!command && !kind.equals("pattern")) {
			throw new RequestException(400, "kind must be command or pattern");
		}
		String name = string(body, "name");
		String text = string(body, "text");
		JsonObject answer = switch (path) {
			case "library/delete" -> onGame(() -> WebMap.delete(command, name, text)) ? new JsonObject() : null;
			case "library/favorite" -> {
				boolean favorite = flag(body, "favorite");
				yield onGame(() -> WebMap.setFavorite(command, name, text, favorite)) ? new JsonObject() : null;
			}
			default -> {
				if (text.isBlank() || !WebMap.typeable(text) || !WebMap.typeable(name)) {
					throw new RequestException(400, "text missing, or something that can't be typed in chat");
				}
				boolean favorite = flag(body, "favorite");
				boolean change = body.has("oldText");
				String oldName = change ? string(body, "oldName") : null;
				String oldText = change ? string(body, "oldText") : null;
				Selections.Notice notice = onGame(() -> WebMap.save(command, oldName, oldText, name.strip(), text.strip(), favorite));
				yield notice == null ? null : result(!notice.error(), notice.text());
			}
		};
		if (answer == null) {
			throw new RequestException(409, "Not saved anymore");
		}
		if (!answer.has("ok")) {
			answer.addProperty("ok", true);
		}
		return answer;
	}

	/** The toolbar's selection buttons. */
	private static JsonObject selectionTool(String path, JsonObject body) {
		String type = path.equals("selection/type") ? string(body, "type") : null;
		if (type != null && !MapActions.SELECTION_TYPES.contains(type)) {
			throw new RequestException(400, "Unknown selection type");
		}
		return onGame(() -> {
			Minecraft minecraft = Minecraft.getInstance();
			boolean remove = path.equals("selection/remove-point");
			Component reason = remove ? MapActions.removePointUnavailableReason(minecraft) : MapActions.selectionTypeUnavailableReason(minecraft);
			if (reason != null) {
				return result(false, reason);
			}
			if (remove) {
				MapActions.removeLastPoint(minecraft);
			} else if (type != null) {
				MapActions.setSelectionType(minecraft, type);
			} else {
				MapActions.clearSelection(minecraft);
			}
			JsonObject json = new JsonObject();
			json.addProperty("ok", true);
			return json;
		});
	}

	private static JsonObject runCommand(String command) {
		if (!WebMap.mayRun(command)) {
			throw new RequestException(403, "Neither a WorldEdit command nor a saved one");
		}
		Component reason = WorldEditCommands.unavailableReason(command);
		if (reason != null) {
			return result(false, reason);
		}
		boolean sent = WorldEditCommands.run(command);
		return result(sent, sent ? Component.translatable("pantograph.commands.running", command)
				: Component.translatable("pantograph.menu.teleport.not_connected"));
	}

	private static JsonObject status() {
		JsonObject json = new JsonObject();
		json.addProperty("api", API_VERSION);
		json.addProperty("version", Pantograph.version());
		json.addProperty("inWorld", onGame(() -> Minecraft.getInstance().getConnection() != null));
		return json;
	}

	/** Each action with whether it can be used at the spot, and if not, why (in the game's language); and the spot on map sites. */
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
			JsonArray sites = new JsonArray();
			for (ExternalMap site : ExternalMap.values()) {
				JsonObject entry = new JsonObject();
				entry.addProperty("name", Component.translatable(site.translationKey()).getString());
				entry.addProperty("url", site.uri(target).toString());
				sites.add(entry);
			}
			json.add("sites", sites);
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
				if (!MapActions.teleport(minecraft, target, true)) {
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
		return string(body, "session");
	}

	private static String string(JsonObject body, String name) {
		JsonElement value = body.get(name);
		if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
			throw new RequestException(400, name + " missing");
		}
		return value.getAsString();
	}

	/** A string that can be typed in chat. */
	private static String text(JsonObject body, String name) {
		String text = string(body, name);
		if (!WebMap.typeable(text)) {
			throw new RequestException(400, name + " can't be typed in chat");
		}
		return text;
	}

	private static int integer(Map<String, String> query, String name) {
		try {
			return Integer.parseInt(query.getOrDefault(name, ""));
		} catch (NumberFormatException e) {
			throw new RequestException(400, name + " must be a whole number");
		}
	}

	private static UUID uuid(String text) {
		try {
			return UUID.fromString(text);
		} catch (IllegalArgumentException e) {
			throw new RequestException(400, "Not a player id");
		}
	}

	private static boolean flag(JsonObject body, String name) {
		if (body.get(name) instanceof JsonPrimitive primitive && primitive.isBoolean()) {
			return primitive.getAsBoolean();
		}
		throw new RequestException(400, name + " must be true or false");
	}

	private static int integer(JsonObject body, String name) {
		if (unwrap(body.get(name)) instanceof Number number && number.doubleValue() == number.intValue()) {
			return number.intValue();
		}
		throw new RequestException(400, name + " must be a whole number");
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
	static <T> T onGame(Supplier<T> task) {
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

	/** @param png null if there is none */
	private static void respondImage(HttpExchange exchange, byte[] png) {
		if (png == null) {
			throw new RequestException(404, "No image");
		}
		respond(exchange, 200, "image/png", png);
	}

	private static void respondPage(HttpExchange exchange, WebMap.PageFile file) {
		try {
			byte[] bytes = file.source().read();
			exchange.getResponseHeaders().set("Content-Security-Policy", PAGE_POLICY);
			exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
			respond(exchange, 200, file.contentType(), bytes);
		} catch (IOException e) {
			Pantograph.LOGGER.warn("Browser map: could not read {}", file.name(), e);
			respond(exchange, 500, error("Internal error"));
		}
	}

	private static void respond(HttpExchange exchange, int status, JsonObject body) {
		respond(exchange, status, "application/json; charset=utf-8", GSON.toJson(body).getBytes(StandardCharsets.UTF_8));
	}

	private static void respond(HttpExchange exchange, int status, String contentType, byte[] bytes) {
		try {
			exchange.getResponseHeaders().set("Content-Type", contentType);
			exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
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
