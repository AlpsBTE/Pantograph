package com.alpsbte.pantograph.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.projection.GeoPos;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BridgeRequestsTest {

	private static final int PORT = 47480;

	@Test
	void extensionsAndLocalToolsAreLetIn() {
		assertTrue(BridgeRequests.allowed("1", "chrome-extension://abcdefghijklmnop", "127.0.0.1:47480", PORT));
		assertTrue(BridgeRequests.allowed("1", "moz-extension://0b7e1c2a-1234-4cde-8f00-123456789abc", "localhost:47480", PORT));
		assertTrue(BridgeRequests.allowed("1", "safari-web-extension://ABC", "[::1]:47480", PORT));
		// curl and other local tools send no Origin.
		assertTrue(BridgeRequests.allowed("1", null, "127.0.0.1:47480", PORT));
	}

	@Test
	void webPagesAreKeptOut() {
		// Without the header (a page can't send it without a preflight, which is refused).
		assertFalse(BridgeRequests.allowed(null, null, "127.0.0.1:47480", PORT));
		assertFalse(BridgeRequests.allowed(" ", null, "127.0.0.1:47480", PORT));
		// With it, from a page.
		assertFalse(BridgeRequests.allowed("1", "https://www.google.com", "127.0.0.1:47480", PORT));
		assertFalse(BridgeRequests.allowed("1", "http://localhost:8080", "127.0.0.1:47480", PORT));
		assertFalse(BridgeRequests.allowed("1", "null", "127.0.0.1:47480", PORT));
		// A site's own name pointed at 127.0.0.1 (DNS rebinding), or the wrong port.
		assertFalse(BridgeRequests.allowed("1", null, "evil.example:47480", PORT));
		assertFalse(BridgeRequests.allowed("1", null, "127.0.0.1.evil.example:47480", PORT));
		assertFalse(BridgeRequests.allowed("1", null, "127.0.0.1:80", PORT));
		assertFalse(BridgeRequests.allowed("1", null, "127.0.0.1", PORT));
		assertFalse(BridgeRequests.allowed("1", null, null, PORT));
	}

	@Test
	void theOwnPageIsLetIn() {
		assertTrue(BridgeRequests.allowed("1", "http://127.0.0.1:47480", "127.0.0.1:47480", PORT));
		assertTrue(BridgeRequests.allowed("1", "http://localhost:47480", "localhost:47480", PORT));
		// Other servers on this computer aren't it.
		assertFalse(BridgeRequests.allowed("1", "http://127.0.0.1:8080", "127.0.0.1:47480", PORT));
		assertFalse(BridgeRequests.allowed("1", "https://127.0.0.1:47480", "127.0.0.1:47480", PORT));
		assertFalse(BridgeRequests.allowed("1", "http://127.0.0.1.evil.example:47480", "127.0.0.1:47480", PORT));
	}

	@Test
	void onlyTheOwnPageUsesTheMap() {
		assertTrue(BridgeRequests.fromOwnPage("POST", "http://127.0.0.1:47480", PORT));
		assertTrue(BridgeRequests.fromOwnPage("GET", null, PORT));
		// A browser always sends the origin with a POST.
		assertFalse(BridgeRequests.fromOwnPage("POST", null, PORT));
		assertFalse(BridgeRequests.fromOwnPage("POST", "chrome-extension://abcdefghijklmnop", PORT));
		assertFalse(BridgeRequests.fromOwnPage("GET", "chrome-extension://abcdefghijklmnop", PORT));
		assertFalse(BridgeRequests.fromOwnPage("POST", "http://127.0.0.1:8080", PORT));
	}

	@Test
	void queryStrings() {
		assertEquals(Map.of("lat", "48.2", "lon", "16.37"), BridgeRequests.query("lat=48.2&lon=16.37"));
		assertEquals(Map.of("a", "x y", "b", ""), BridgeRequests.query("a=x%20y&b"));
		assertEquals(Map.of("ok", "1"), BridgeRequests.query("bad=%zz&ok=1"));
		assertTrue(BridgeRequests.query(null).isEmpty());
	}

	@Test
	void coordinates() {
		assertEquals(new GeoPos(48.207889, 16.375946), BridgeRequests.coordinates("48.207889", " 16.375946 "));
		assertEquals(new GeoPos(-33.5, 151), BridgeRequests.coordinates(-33.5, 151));
		assertNull(BridgeRequests.coordinates("91", "0"));
		assertNull(BridgeRequests.coordinates("0", "-180.5"));
		assertNull(BridgeRequests.coordinates("NaN", "0"));
		assertNull(BridgeRequests.coordinates("Infinity", "0"));
		assertNull(BridgeRequests.coordinates("48,2", "16"));
		assertNull(BridgeRequests.coordinates(null, "16"));
		assertNull(BridgeRequests.coordinates(true, "16"));
	}

	@Test
	void directions() {
		assertEquals(new BridgeRequests.Direction(90, 10), BridgeRequests.direction(90, 10));
		// Headings turned into 0..360, numbers as strings too.
		assertEquals(new BridgeRequests.Direction(270, -5.5), BridgeRequests.direction(-90, "-5.5"));
		assertEquals(new BridgeRequests.Direction(30, 90), BridgeRequests.direction(390.0, 90));
		assertNull(BridgeRequests.direction(0, 91));
		assertNull(BridgeRequests.direction("north", 0));
		assertNull(BridgeRequests.direction(Double.NaN, 0));
		assertNull(BridgeRequests.direction(0, null));
	}
}
