package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.projection.GeoPos;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Who may talk to the browser bridge, and reading what they send. Pure Java, no Minecraft classes.
 *
 * <p>The bridge listens on the loopback address, but any web page the player opens can still send requests to
 * it. Three checks keep web pages out while the extension (and tools like curl) get in:
 * <ul>
 *   <li>the {@value #HEADER} header must be set: a web page can only send it after a CORS preflight, which the
 *       bridge never allows;</li>
 *   <li>an {@code Origin} header, if sent, must be a browser extension's or that of the bridge's own page, the map in
 *       the browser (other web pages always send theirs);</li>
 *   <li>the {@code Host} header must be the loopback address, so a site that points its own name at 127.0.0.1
 *       (DNS rebinding) is turned away too.</li>
 * </ul>
 * What only the map in the browser uses is closed to extensions too: see {@link #fromOwnPage}.
 */
public final class BridgeRequests {

	/** Required on every request. Its value is the API version the caller speaks. */
	public static final String HEADER = "X-Pantograph";
	/** Origins of browser extensions: Chrome, Edge and other Chromium browsers; Firefox; Safari. */
	private static final Set<String> EXTENSION_SCHEMES = Set.of("chrome-extension", "moz-extension", "safari-web-extension");
	private static final Set<String> LOOPBACK_HOSTS = Set.of("127.0.0.1", "localhost", "[::1]");

	private BridgeRequests() {}

	/** Whether a request with these headers may use the bridge listening on {@code port}. */
	public static boolean allowed(String header, String origin, String host, int port) {
		return header != null && !header.isBlank() && allowedOrigin(origin, port) && allowedHost(host, port);
	}

	/** Whether a page's origin is the bridge itself: only the map in the browser. */
	static boolean ownOrigin(String origin, int port) {
		return origin != null && origin.startsWith("http://") && allowedHost(origin.substring("http://".length()), port);
	}

	/**
	 * Whether a request for the map in the browser comes from it (on top of {@link #allowed}). Browsers leave out the
	 * Origin of a page's GET requests to its own server, but always send it with a POST.
	 */
	public static boolean fromOwnPage(String method, String origin, int port) {
		return origin == null ? "GET".equals(method) : ownOrigin(origin, port);
	}

	/** No origin (not from a browser page), the bridge's own page, or a browser extension's. */
	static boolean allowedOrigin(String origin, int port) {
		if (origin == null || ownOrigin(origin, port)) {
			return true;
		}
		int colon = origin.indexOf("://");
		return colon > 0 && EXTENSION_SCHEMES.contains(origin.substring(0, colon).toLowerCase(Locale.ROOT));
	}

	/** The loopback address with the bridge's port, as the extension calls it. */
	public static boolean allowedHost(String host, int port) {
		if (host == null) {
			return false;
		}
		String value = host.trim().toLowerCase(Locale.ROOT);
		String suffix = ":" + port;
		return value.endsWith(suffix) && LOOPBACK_HOSTS.contains(value.substring(0, value.length() - suffix.length()));
	}

	/** The parameters of a query string ({@code a=1&b=2}); the last one wins for repeated names. */
	public static Map<String, String> query(String raw) {
		Map<String, String> params = new LinkedHashMap<>();
		if (raw == null || raw.isEmpty()) {
			return params;
		}
		for (String pair : raw.split("&")) {
			int equals = pair.indexOf('=');
			String name = equals < 0 ? pair : pair.substring(0, equals);
			String value = equals < 0 ? "" : pair.substring(equals + 1);
			try {
				params.put(URLDecoder.decode(name, StandardCharsets.UTF_8), URLDecoder.decode(value, StandardCharsets.UTF_8));
			} catch (IllegalArgumentException e) {
				// Malformed escape: skip the pair.
			}
		}
		return params;
	}

	/** The spot, if both are numbers on the globe, else null. */
	public static GeoPos coordinates(Object lat, Object lon) {
		Double latitude = number(lat);
		Double longitude = number(lon);
		if (latitude == null || longitude == null || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
			return null;
		}
		return new GeoPos(latitude, longitude);
	}

	/** Where a camera looks: degrees clockwise from true north (0..360), and degrees above the horizon (-90..90). */
	public record Direction(double heading, double pitch) {}

	/**
	 * A camera direction from a heading (any number, turned into 0..360) and a pitch. Null if either isn't a number or
	 * the pitch is out of range.
	 */
	public static Direction direction(Object heading, Object pitch) {
		Double h = number(heading);
		Double p = number(pitch);
		if (h == null || p == null || Math.abs(p) > 90) {
			return null;
		}
		return new Direction(((h % 360) + 360) % 360, p);
	}

	private static Double number(Object value) {
		double number;
		if (value instanceof Number n) {
			number = n.doubleValue();
		} else if (value instanceof String s) {
			try {
				number = Double.parseDouble(s.trim());
			} catch (NumberFormatException e) {
				return null;
			}
		} else {
			return null;
		}
		return Double.isFinite(number) ? number : null;
	}
}
