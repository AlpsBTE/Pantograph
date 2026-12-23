package com.alpsbte.pantograph.browser;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class TileRequestsTest {

	private final TileRequests requests = new TileRequests();

	@Test
	void aLaterRequestDropsThoseItDoesNotName() {
		this.requests.received("a", 1, Set.of());
		this.requests.received("a", 2, Set.of(1));
		assertTrue(this.requests.isWanted("a", 1));
		this.requests.received("a", 3, Set.of(2));
		assertFalse(this.requests.isWanted("a", 1));
		assertTrue(this.requests.isWanted("a", 2));
		assertTrue(this.requests.isWanted("a", 3));
	}

	@Test
	void theOrderTheyArriveInDoesNotMatter() {
		this.requests.received("a", 3, Set.of(2));
		this.requests.received("a", 2, Set.of(1));
		this.requests.received("a", 1, Set.of());
		assertTrue(this.requests.isWanted("a", 3));
		assertTrue(this.requests.isWanted("a", 2));
		assertFalse(this.requests.isWanted("a", 1));
	}

	@Test
	void pagesDoNotAffectEachOther() {
		this.requests.received("a", 1, Set.of());
		this.requests.received("b", 5, Set.of());
		assertTrue(this.requests.isWanted("a", 1));
		assertTrue(this.requests.isWanted("unknown", 1));
	}
}
