package com.alpsbte.pantograph.tiles;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alpsbte.pantograph.projection.GeoPos;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class LayerGroupsTest {

	private static final GeoPos VIENNA = new GeoPos(48.2082, 16.3738);
	private static final GeoPos FELDKIRCH = new GeoPos(47.237, 9.6);
	private static final GeoPos MUNICH = new GeoPos(48.137, 11.575);
	private static final GeoPos TOKYO = new GeoPos(35.68, 139.76);

	/** Some of the built-in ones, so that a new one doesn't change what is expected here, and the test's own. */
	private static final List<MapLayer> LAYERS = new ArrayList<>(MapLayers.BUILT_IN.stream().filter(layer -> Set.of(MapLayers.OSM,
			MapLayers.BASEMAP_AT_MAP, MapLayers.SWISSTOPO_MAP, MapLayers.BEV_CADASTRE, MapLayers.SWISS_CADASTRE, MapLayers.VIENNA_MAP,
			MapLayers.BASEMAP_AT, MapLayers.SWISSTOPO, MapLayers.VORARLBERG, MapLayers.ZURICH_SUMMER_2024, MapLayers.ZURICH_SUMMER_2026,
			MapLayers.BERN, MapLayers.SENTINEL_2).contains(layer.id())).toList());

	// A country with several states, and a custom layer.
	static {
		LAYERS.add(layer("de", LayerCategory.MAP, LayerPlace.of("DE"), null));
		LAYERS.add(layer("bavaria", LayerCategory.ORTHOPHOTO, new LayerPlace(List.of("DE"), "Bavaria", false), new GeoBounds(47.27, 8.98, 50.56, 13.84)));
		LAYERS.add(layer("berlin", LayerCategory.ORTHOPHOTO, new LayerPlace(List.of("DE"), "Berlin", false), new GeoBounds(52.34, 13.09, 52.68, 13.76)));
		LAYERS.add(layer("mine", LayerCategory.OTHER, LayerPlace.UNKNOWN, null));
	}

	private static MapLayer layer(String id, LayerCategory category, LayerPlace place, GeoBounds bounds) {
		return new MapLayer(id, id, "", category, place,
				TileSource.of("https://example.org/{z}/{x}/{y}", 19, "").withBounds(bounds));
	}

	/** Each group's title, with its layers unless they are folded up; then how many. */
	private static String show(List<LayerGroups.Group> groups) {
		return groups.stream().map(group -> {
			String title = group.title(TestNames.ENGLISH) + (group.away(TestNames.ENGLISH).isEmpty() ? "" : " (" + group.away(TestNames.ENGLISH) + ")");
			return title + ": " + (group.kind().folded() ? group.layers().size()
					: group.layers().stream().map(MapLayer::id).collect(Collectors.joining(", ")));
		}).collect(Collectors.joining("\n"));
	}

	private static String find(GeoPos center, String search, LayerCategory category) {
		return LayerGroups.find(LayerGroups.around(center, LAYERS, List.of()), search, category, TestNames.ENGLISH).stream()
				.map(group -> group.title(TestNames.ENGLISH) + ": " + group.layers().stream().map(MapLayer::id).collect(Collectors.joining(", ")))
				.collect(Collectors.joining("\n"));
	}

	@Test
	void whatIsHereComesFirst() {
		assertEquals("""
				Austria (Here): wien-grundkarte, basemap-at-map, bev-kataster, basemap-at-orthofoto, vorarlberg-orthofoto-2025
				Custom: mine
				Worldwide: osm, sentinel-2-cloudless
				Germany: 3
				Switzerland: 6
				Liechtenstein: 3""", show(LayerGroups.around(VIENNA, LAYERS, List.of())));
	}

	/** Those over the border too; one that covers both neighbours is listed for each. */
	@Test
	void nearABorder() {
		assertEquals("""
				Austria (Here): vorarlberg-orthofoto-2025, basemap-at-map, bev-kataster, basemap-at-orthofoto, wien-grundkarte
				Liechtenstein (3 km): swisstopo-map, geodienste-amtliche-vermessung, swisstopo-swissimage
				Switzerland (6 km): swisstopo-map, geodienste-amtliche-vermessung, swisstopo-swissimage, zuerich-orthofoto-sommer-2024, zuerich-orthofoto-sommer-2026, stadt-bern-orthofoto-2026
				Custom: mine
				Worldwide: osm, sentinel-2-cloudless
				Germany: 3""", show(LayerGroups.around(FELDKIRCH, LAYERS, List.of())));
	}

	/** The state's own layers before the country's, and the other states' last. */
	@Test
	void partsOfACountry() {
		assertEquals("""
				Germany (Here): bavaria, de, berlin
				Custom: mine
				Worldwide: osm, sentinel-2-cloudless
				Austria: 5
				Switzerland: 6
				Liechtenstein: 3""", show(LayerGroups.around(MUNICH, LAYERS, List.of())));
	}

	/** Those of the canton first; all of them are found by its name. */
	@Test
	void severalOfACanton() {
		String zurich = "zuerich-orthofoto-sommer-2024, zuerich-orthofoto-sommer-2026";
		assertEquals("Switzerland (Here): " + zurich + ", swisstopo-map, geodienste-amtliche-vermessung, swisstopo-swissimage, stadt-bern-orthofoto-2026",
				show(LayerGroups.around(new GeoPos(47.42, 8.55), LAYERS, List.of())).lines().findFirst().orElseThrow());
		assertEquals("Switzerland: " + zurich, find(VIENNA, "zürich", null));
	}

	@Test
	void nothingHere() {
		String shown = show(LayerGroups.around(TOKYO, LAYERS, List.of()));
		assertEquals("Japan (Here): \nCustom: mine\nWorldwide: osm, sentinel-2-cloudless", shown.lines().limit(3).collect(Collectors.joining("\n")));
	}

	@Test
	void favoritesAreAtTheTopToo() {
		String shown = show(LayerGroups.around(VIENNA, LAYERS, List.of("berlin", MapLayers.BASEMAP_AT)));
		assertEquals("Favorites: basemap-at-orthofoto, berlin\nAustria (Here): wien-grundkarte, basemap-at-map, bev-kataster, basemap-at-orthofoto, vorarlberg-orthofoto-2025",
				shown.lines().limit(2).collect(Collectors.joining("\n")));
	}

	@Test
	void search() {
		assertEquals("Germany: bavaria, berlin", find(VIENNA, "ortho germ", null));
		assertEquals("Germany: bavaria", find(VIENNA, " BAVARIA ", null));
		assertEquals("Switzerland: swisstopo-map, swisstopo-swissimage\nLiechtenstein: swisstopo-map, swisstopo-swissimage",
				find(VIENNA, "swisstopo", null), "for both countries");
		assertEquals("Liechtenstein: swisstopo-map, geodienste-amtliche-vermessung, swisstopo-swissimage", find(VIENNA, "liecht", null), "not as Switzerland's");
		assertEquals("Worldwide: sentinel-2-cloudless", find(VIENNA, "satellite", null));
		assertEquals("", find(VIENNA, "ortho japan", null));
	}

	/** What they are called there, whatever the game's language. */
	@Test
	void searchByLocalName() {
		assertEquals("Austria: wien-grundkarte, basemap-at-map, bev-kataster", find(VIENNA, "osterreich", LayerCategory.MAP));
		assertEquals("Switzerland: swisstopo-map, geodienste-amtliche-vermessung", find(VIENNA, "suisse", LayerCategory.MAP));
	}

	/** The Canary Islands are close, but not what a layer of mainland Spain shows. */
	@Test
	void islandsFarFromTheLayers() {
		List<MapLayer> layers = List.of(layer("es", LayerCategory.MAP, LayerPlace.of("ES"), new GeoBounds(36, -9.3, 43.8, 3.3)),
				layer("pt", LayerCategory.MAP, LayerPlace.of("PT"), null));
		assertEquals("Morocco (Here): \nPortugal: 1\nSpain: 1", show(LayerGroups.around(new GeoPos(28.44, -11.1), layers, List.of())));
	}

	@Test
	void category() {
		assertEquals("Austria: wien-grundkarte, basemap-at-map, bev-kataster\nWorldwide: osm\nGermany: de\n"
						+ "Switzerland: swisstopo-map, geodienste-amtliche-vermessung\nLiechtenstein: swisstopo-map, geodienste-amtliche-vermessung",
				find(VIENNA, "", LayerCategory.MAP));
		assertEquals("Austria: wien-grundkarte, basemap-at-map, bev-kataster", find(VIENNA, "austria", LayerCategory.MAP));
	}

	@Test
	void searchInAnotherLanguage() {
		List<LayerGroups.Group> groups = LayerGroups.around(VIENNA, LAYERS, List.of());
		for (String search : List.of("österreich karte", "osterreich", "austria")) {
			assertEquals("Österreich", LayerGroups.find(groups, search, null, TestNames.GERMAN).getFirst().title(TestNames.GERMAN), search);
		}
	}
}
