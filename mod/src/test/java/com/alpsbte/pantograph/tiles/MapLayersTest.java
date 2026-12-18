package com.alpsbte.pantograph.tiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.config.PantographConfig;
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
		assertTrue(austria.coversFully(vienna));

		// Zoom 2 tile with all of Europe: touches Austria, but isn't inside it.
		TileKey europe = new TileKey(2, 2, 1);
		assertTrue(austria.covers(europe));
		assertFalse(austria.coversFully(europe));

		// New York.
		TileKey newYork = new TileKey(12, 1206, 1539);
		assertFalse(austria.covers(newYork));
		assertTrue(DEFAULTS.get(MapLayers.SENTINEL_2).covers(newYork));
	}

	@Test
	void fallbacks() {
		assertEquals(MapLayers.SENTINEL_2, DEFAULTS.fallbackOf(DEFAULTS.get(MapLayers.SWISSTOPO)).id());
		assertNull(DEFAULTS.fallbackOf(DEFAULTS.get(MapLayers.OSM)));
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

	@Test
	void nationalMapsFallBackToOsm() {
		MapLayer swiss = DEFAULTS.get(MapLayers.SWISSTOPO_MAP);
		MapLayer austria = DEFAULTS.get(MapLayers.BASEMAP_AT_MAP);
		assertEquals(MapLayers.OSM, DEFAULTS.fallbackOf(swiss).id());
		assertEquals(MapLayers.OSM, DEFAULTS.fallbackOf(austria).id());
		assertTrue(swiss.source().whiteTileIsMissing());
		assertFalse(swiss.source().whiteIsNoData(), "white inside a map tile is content");
		assertFalse(austria.source().whiteIsNoData());
		// Bern is covered by the Swiss map, not by the Austrian one.
		TileKey bern = new TileKey(15, 17061, 11532);
		assertTrue(swiss.covers(bern));
		assertFalse(austria.covers(bern));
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
	void unknownLayerIsOsm() {
		assertEquals(MapLayers.OSM, DEFAULTS.get("removed-layer").id());
		assertEquals(MapLayers.OSM, DEFAULTS.get(null).id());
	}

	@Test
	void customLayersAddAndReplace() {
		PantographConfig config = new PantographConfig();
		PantographConfig.CustomLayer topo = new PantographConfig.CustomLayer();
		topo.id = "topo";
		topo.name = "Topo";
		topo.url = "https://example.org/{z}/{x}/{y}.png";
		topo.bounds = new double[] {45, 5, 48, 11};
		topo.fallback = MapLayers.OSM;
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
		assertEquals("https://tiles.example.org/{z}/{x}/{y}.png", layers.get(MapLayers.OSM).source().urlTemplate());
		assertEquals(MapLayers.OSM, layers.all().getFirst().id(), "a replaced layer keeps its place");
	}
}
