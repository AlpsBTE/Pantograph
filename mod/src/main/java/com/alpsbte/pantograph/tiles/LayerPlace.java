package com.alpsbte.pantograph.tiles;

import java.util.List;

/**
 * Where a layer has imagery, as people would say it: in a country, in several, in a part of one, or all over the world.
 *
 * @param countries their ISO 3166 codes ("AT"), the main one first; empty if worldwide or unknown
 * @param area      the part of the country, e.g. a state or a city; null for all of it
 * @param worldwide whether it is everywhere
 */
public record LayerPlace(List<String> countries, String area, boolean worldwide) {

	public static final LayerPlace WORLDWIDE = new LayerPlace(List.of(), null, true);
	/** Custom layers that don't say. */
	public static final LayerPlace UNKNOWN = new LayerPlace(List.of(), null, false);

	public static LayerPlace of(String... countries) {
		return new LayerPlace(List.of(countries), null, false);
	}
}
