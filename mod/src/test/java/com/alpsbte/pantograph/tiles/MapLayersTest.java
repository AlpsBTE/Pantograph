package com.alpsbte.pantograph.tiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.projection.GeoPos;
import java.util.List;
import org.junit.jupiter.api.Test;

class MapLayersTest {

	private static final MapLayers DEFAULTS = MapLayers.from(new PantographConfig());

	@Test
	void tileBounds() {
		// Stephansplatz, Vienna at zoom 16.
		GeoBounds tile = GeoBounds.ofTile(new TileKey(16, 35748, 22724));
		assertTrue(tile.minLat() < 48.2082 && 48.2082 < tile.maxLat());
		assertTrue(tile.minLon() < 16.3738 && 16.3738 < tile.maxLon());
		assertEquals(360.0 / (1 << 16), tile.maxLon() - tile.minLon(), 1e-9);

		GeoBounds world = GeoBounds.ofTile(new TileKey(0, 0, 0));
		assertEquals(-180, world.minLon(), 1e-9);
		assertEquals(85.0511287798066, world.maxLat(), 1e-9);
	}

	@Test
	void nationalLayerCoverage() {
		MapLayer austria = DEFAULTS.get(MapLayers.BASEMAP_AT);
		TileKey vienna = new TileKey(16, 35748, 22724);
		assertTrue(austria.covers(vienna));
		// Zoom 2 tile with all of Europe.
		assertTrue(austria.covers(new TileKey(2, 2, 1)));

		// New York.
		TileKey newYork = new TileKey(12, 1206, 1539);
		assertFalse(austria.covers(newYork));
		assertTrue(DEFAULTS.get(MapLayers.SENTINEL_2).covers(newYork));
	}

	/** SWISSIMAGE has a coarse satellite image around Switzerland, which must not cover Austria's orthophoto. */
	@Test
	void swissOrthophotoIsCutToItsArea() {
		MapLayer swiss = DEFAULTS.get(MapLayers.SWISSTOPO);
		assertTrue(swiss.covers(tileAt(16, 46.948, 7.447)), "Bern");
		assertTrue(swiss.covers(tileAt(16, 47.141, 9.522)), "Vaduz");
		assertFalse(swiss.covers(tileAt(16, 47.503, 9.747)), "Bregenz, within the rectangle around Switzerland");
		assertFalse(swiss.covers(tileAt(16, 47.269, 11.404)), "Innsbruck");
	}

	/** Vienna's map is only roughly coloured in around the city. */
	@Test
	void viennasMapIsCutToTheCity() {
		MapLayer vienna = DEFAULTS.get(MapLayers.VIENNA_MAP);
		assertTrue(vienna.covers(tileAt(16, 48.2082, 16.3738)), "Stephansplatz");
		assertTrue(vienna.covers(new GeoPos(48.1467, 16.2960)), "Liesing");
		assertFalse(vienna.covers(tileAt(16, 48.3050, 16.3250)), "Klosterneuburg");
		assertFalse(vienna.covers(tileAt(16, 48.1400, 16.4750)), "Schwechat");
	}

	/** Around their area they may be white or black, and from far away everywhere. */
	@Test
	void regionalPhotosAreCutToTheirArea() {
		assertRegional(MapLayers.VORARLBERG, new GeoPos(47.503, 9.747), new GeoPos(47.166, 9.510));
		for (String zurich : List.of(MapLayers.ZURICH_SUMMER_2024, MapLayers.ZURICH_WINTER_2021, MapLayers.ZURICH_SUMMER_2026)) {
			assertRegional(zurich, new GeoPos(47.3717, 8.5423), new GeoPos(47.0505, 8.3064));
			assertFalse(DEFAULTS.get(zurich).covers(new GeoPos(47.2152, 8.7383)), "the lake near Rapperswil, where there are no photos");
		}
		assertRegional(MapLayers.BASEL, new GeoPos(47.5565, 7.5925), new GeoPos(47.4846, 7.7345));
		assertRegional(MapLayers.LUCERNE, new GeoPos(47.0505, 8.3064), new GeoPos(47.1662, 8.5155));
		assertRegional(MapLayers.BERN, new GeoPos(46.9480, 7.4474), new GeoPos(46.7580, 7.6280));
	}

	private static void assertRegional(String id, GeoPos inside, GeoPos outside) {
		MapLayer layer = DEFAULTS.get(id);
		assertTrue(layer.covers(inside), id);
		assertTrue(layer.covers(TileKey.at(inside, 9)), id);
		assertFalse(layer.covers(TileKey.at(inside, 8)), id);
		assertFalse(layer.covers(outside), id);
		assertFalse(layer.covers(TileKey.at(outside, 16)), id);
	}

	private static TileKey tileAt(int zoom, double lat, double lon) {
		return TileKey.at(new GeoPos(lat, lon), zoom);
	}

	/** One with an outline ends there; the borders of the others aren't as exact. */
	@Test
	void places() {
		GeoPos bangs = new GeoPos(47.27, 9.54);
		MapLayer photo = DEFAULTS.get(MapLayers.SWISSTOPO);
		assertFalse(photo.covers(bangs), "a few hundred metres into Austria");
		assertTrue(photo.isWithin(bangs, 1));
		assertTrue(DEFAULTS.get(MapLayers.SWISSTOPO_MAP).covers(bangs));
		assertTrue(DEFAULTS.get(MapLayers.BASEMAP_AT).covers(bangs));
		assertFalse(DEFAULTS.get(MapLayers.SWISSTOPO_MAP).covers(new GeoPos(47.503, 9.747)), "Bregenz");
		assertTrue(DEFAULTS.get(MapLayers.OSM).covers(bangs));
	}

	/** Without its own bounds, those of the outline. */
	@Test
	void boundsOfTheOutline() {
		GeoBounds bounds = DEFAULTS.get(MapLayers.SWISSTOPO).bounds();
		assertEquals(45.817, bounds.minLat(), 1e-3);
		assertEquals(5.9546, bounds.minLon(), 1e-3);
		assertEquals(47.8094, bounds.maxLat(), 1e-3);
		assertEquals(10.4933, bounds.maxLon(), 1e-3);
	}

	@Test
	void noDataWhite() {
		assertTrue(TileDownloader.isNoDataWhite(0xFFFFFFFF));
		assertTrue(TileDownloader.isNoDataWhite(0xFFF8FAF5), "JPEG noise around white");
		assertFalse(TileDownloader.isNoDataWhite(0xFFE8E8E8), "light grey roof");
		assertFalse(TileDownloader.isNoDataWhite(0xFFFFFFC0), "bright but tinted");
		assertTrue(DEFAULTS.get(MapLayers.BASEMAP_AT).source().whiteIsNoData());
		assertFalse(DEFAULTS.get(MapLayers.SENTINEL_2).source().whiteIsNoData());
	}

	/** A white roof or car is part of the photo; "no data" is a large white area. */
	@Test
	void onlyMuchWhiteIsNoData() {
		assertEquals(0, clearedPixels(9), "just under 1 %");
		assertEquals(10, clearedPixels(10));
		assertEquals(1000, clearedPixels(1000));
	}

	/** How many pixels of a 100 × 10 tile are made transparent if the first ones are white. */
	private static int clearedPixels(int white) {
		int[] cleared = {0};
		TileDownloader.clearNoDataWhite(100, 10, (x, y) -> y * 100 + x < white ? 0xFFFFFFFF : 0xFF405060, (x, y) -> cleared[0]++);
		return cleared[0];
	}

	@Test
	void nationalMaps() {
		MapLayer swiss = DEFAULTS.get(MapLayers.SWISSTOPO_MAP);
		MapLayer austria = DEFAULTS.get(MapLayers.BASEMAP_AT_MAP);
		assertTrue(swiss.source().whiteTileIsMissing());
		assertFalse(swiss.source().whiteIsNoData(), "white inside a map tile is content");
		assertFalse(austria.source().whiteIsNoData());
		// Bern is covered by the Swiss map, not by the Austrian one.
		TileKey bern = new TileKey(15, 17061, 11532);
		assertTrue(swiss.covers(bern));
		assertFalse(austria.covers(bern));
	}

	/** A WMS is asked for the area of a tile; further out than it shows anything, not at all. */
	@Test
	void cadastres() {
		MapLayer austria = DEFAULTS.get(MapLayers.BEV_CADASTRE);
		TileKey vienna = new TileKey(16, 35748, 22724);
		String url = austria.source().uri(vienna).toString();
		assertTrue(url.contains("&BBOX=1822258.754,6141256.601,1822870.251,6141868.097&"), url);
		assertTrue(austria.covers(vienna));
		assertTrue(austria.covers(vienna.ancestor(2)));
		assertFalse(austria.covers(vienna.ancestor(3)), "empty at zoom 13");

		MapLayer swiss = DEFAULTS.get(MapLayers.SWISS_CADASTRE);
		assertTrue(swiss.covers(tileAt(15, 47.141, 9.522)), "Vaduz");
		assertFalse(swiss.covers(tileAt(14, 47.141, 9.522)), "Vaduz at zoom 14");
		assertFalse(swiss.covers(tileAt(16, 47.503, 9.747)), "Bregenz");
	}

	@Test
	void blankAndTransparentTiles() {
		int white = 0xFFFFFFFF;
		int noisyWhite = 0xFFF9FBF7;
		int glacier = 0xFFE6F4FA;
		int clear = 0x00FFFFFF;
		assertTrue(TileDownloader.isBlankWhite(4, 4, (x, y) -> (x + y) % 2 == 0 ? white : noisyWhite));
		assertFalse(TileDownloader.isBlankWhite(4, 4, (x, y) -> x == 3 && y == 3 ? glacier : white), "one coloured pixel is content");
		assertFalse(TileDownloader.isBlankWhite(4, 4, (x, y) -> clear), "transparent isn't white");

		assertTrue(TileDownloader.hasTransparency(4, 4, (x, y) -> x == 0 ? clear : white));
		assertFalse(TileDownloader.hasTransparency(4, 4, (x, y) -> glacier));
	}

	@Test
	void unknownLayers() {
		assertNull(DEFAULTS.get("removed-layer"));
		assertNull(DEFAULTS.get(null));
	}

	@Test
	void customLayersAddAndReplace() {
		PantographConfig config = new PantographConfig();
		PantographConfig.CustomLayer topo = new PantographConfig.CustomLayer();
		topo.id = "topo";
		topo.name = "Topo";
		topo.url = "https://example.org/{z}/{x}/{y}.png";
		topo.bounds = new double[] {45, 5, 48, 11};
		topo.category = LayerCategory.MAP;
		topo.countries = List.of("fr", "Italy");
		topo.area = "Savoie";
		PantographConfig.CustomLayer osm = new PantographConfig.CustomLayer();
		osm.id = MapLayers.OSM;
		osm.url = "https://tiles.example.org/{z}/{x}/{y}.png";
		PantographConfig.CustomLayer broken = new PantographConfig.CustomLayer();
		broken.id = "broken";
		config.customLayers.add(topo);
		config.customLayers.add(osm);
		config.customLayers.add(broken);

		MapLayers layers = MapLayers.from(config);
		assertEquals(MapLayers.BUILT_IN.size() + 1, layers.all().size(), "built-in + topo, OSM replaced, broken ignored");
		assertEquals(new GeoBounds(45, 5, 48, 11), layers.get("topo").bounds());
		assertEquals(LayerCategory.MAP, layers.get("topo").category());
		assertEquals(new LayerPlace(List.of("FR"), "Savoie", false), layers.get("topo").place(), "without what is no code");
		assertEquals(LayerPlace.UNKNOWN, layers.get(MapLayers.OSM).place());
		assertEquals(LayerCategory.OTHER, layers.get(MapLayers.OSM).category(), "without a category");
		assertEquals("https://tiles.example.org/{z}/{x}/{y}.png", layers.get(MapLayers.OSM).source().urlTemplate());
		assertEquals(MapLayers.OSM, layers.all().getFirst().id(), "a replaced layer keeps its place");
	}
}
