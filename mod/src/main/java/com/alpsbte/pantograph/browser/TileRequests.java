package com.alpsbte.pantograph.browser;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Which tiles the open pages still want. The server doesn't notice when a page gives up a request, so a page numbers its
 * tile requests, and each says which of the earlier ones are still wanted. Thread-safe.
 */
final class TileRequests {

	/** Pages remembered; requests of a forgotten one count as wanted. */
	private static final int MAX_PAGES = 16;

	/** A page's newest request, and the numbers of those wanted when it was sent. */
	private record Newest(int number, Set<Integer> wanted) {}

	private final Map<String, Newest> pages = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Newest> eldest) {
			return this.size() > MAX_PAGES;
		}
	};

	/** A request came in. They may come in another order than they were sent. */
	synchronized void received(String page, int number, Set<Integer> wanted) {
		Newest newest = this.pages.get(page);
		if (newest == null || number > newest.number()) {
			this.pages.put(page, new Newest(number, Set.copyOf(wanted)));
		}
	}

	synchronized boolean isWanted(String page, int number) {
		Newest newest = this.pages.get(page);
		return newest == null || number >= newest.number() || newest.wanted().contains(number);
	}
}
