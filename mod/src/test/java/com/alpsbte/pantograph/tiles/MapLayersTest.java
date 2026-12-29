package com.alpsbte.pantograph.tiles;

import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.projection.GeoPos;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class MapLayersTest {

	private static final MapLayers DEFAULTS = MapLayers.from(new PantographConfig());

	/** The source of a layer that has just one. */
	private static TileSource source(String id) {
		List<TileSource> sources = DEFAULTS.get(id).sources();
		assertEquals(1, sources.size(), id);
		return sources.getFirst();
	}

	private static boolean covers(MapLayer layer, GeoPos pos) {
		return !layer.sourcesAt(pos).isEmpty();
	}

	/** The one source of a layer that is shown at a place at a zoom. */
	private static TileSource sourceShown(MapLayer layer, GeoPos place, int zoom) {
		List<TileSource> sources = layer.sources().stream()
				.filter(source -> source.contains(place) && source.covers(TileKey.at(place, zoom))).toList();
		assertEquals(1, sources.size(), () -> place.format() + " at zoom " + zoom + ": " + sources);
		return sources.getFirst();
	}

	/** Each place is shown by the one source that has a text in its URL. */
	private static void assertSources(MapLayer layer, Map<GeoPos, String> places, int zoom) {
		places.forEach((place, url) -> {
			TileSource source = sourceShown(layer, place, zoom);
			assertTrue(source.urlTemplate().contains(url), url + ": " + source);
			assertEquals(source, layer.sourcesAt(place).getFirst());
		});
	}

	/** Everywhere in an area there is exactly one source. */
	private static void assertFitTogether(MapLayer layer, GeoBounds area) {
		Random random = new Random(1);
		for (int i = 0; i < 5000; i++) {
			sourceShown(layer, new GeoPos(random.nextDouble(area.minLat(), area.maxLat()), random.nextDouble(area.minLon(), area.maxLon())), 16);
		}
	}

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
		TileSource austria = source(MapLayers.BASEMAP_AT);
		TileKey vienna = new TileKey(16, 35748, 22724);
		assertTrue(austria.covers(vienna));
		// Zoom 2 tile with all of Europe.
		assertTrue(austria.covers(new TileKey(2, 2, 1)));

		// New York.
		TileKey newYork = new TileKey(12, 1206, 1539);
		assertFalse(austria.covers(newYork));
		assertTrue(source(MapLayers.SENTINEL_2).covers(newYork));
	}

	/** SWISSIMAGE has a coarse satellite image around Switzerland, which must not cover Austria's orthophoto. */
	@Test
	void swissOrthophotoIsCutToItsArea() {
		TileSource swiss = source(MapLayers.SWISSTOPO);
		assertTrue(swiss.covers(tileAt(16, 46.948, 7.447)), "Bern");
		assertTrue(swiss.covers(tileAt(16, 47.141, 9.522)), "Vaduz");
		assertFalse(swiss.covers(tileAt(16, 47.503, 9.747)), "Bregenz, within the rectangle around Switzerland");
		assertFalse(swiss.covers(tileAt(16, 47.269, 11.404)), "Innsbruck");
	}

	/** Vienna's map is only roughly coloured in around the city. */
	@Test
	void viennasMapIsCutToTheCity() {
		TileSource vienna = source(MapLayers.VIENNA_MAP);
		assertTrue(vienna.covers(tileAt(16, 48.2082, 16.3738)), "Stephansplatz");
		assertTrue(vienna.contains(new GeoPos(48.1467, 16.2960)), "Liesing");
		assertFalse(vienna.covers(tileAt(16, 48.3050, 16.3250)), "Klosterneuburg");
		assertFalse(vienna.covers(tileAt(16, 48.1400, 16.4750)), "Schwechat");
	}

	/** Around their area they may be white or black, and from far away everywhere. */
	@Test
	void regionalPhotosAreCutToTheirArea() {
		assertRegional(MapLayers.VORARLBERG, new GeoPos(47.503, 9.747), new GeoPos(47.166, 9.510));
		for (String zurich : List.of(MapLayers.ZURICH_SUMMER_2024, MapLayers.ZURICH_WINTER_2021, MapLayers.ZURICH_SUMMER_2026)) {
			assertRegional(zurich, new GeoPos(47.3717, 8.5423), new GeoPos(47.0505, 8.3064));
			assertFalse(covers(DEFAULTS.get(zurich), new GeoPos(47.2152, 8.7383)), "the lake near Rapperswil, where there are no photos");
		}
		assertRegional(MapLayers.BASEL, new GeoPos(47.5565, 7.5925), new GeoPos(47.4846, 7.7345));
		assertRegional(MapLayers.LUCERNE, new GeoPos(47.0505, 8.3064), new GeoPos(47.1662, 8.5155));
		assertRegional(MapLayers.BERN, new GeoPos(46.9480, 7.4474), new GeoPos(46.7580, 7.6280));
	}

	/** Each place has the imagery of the state it is in, and of no other. */
	@Test
	void germanyIsMadeOfItsStates() {
		MapLayer germany = DEFAULTS.get(MapLayers.GERMANY_PHOTO);
		Map<GeoPos, String> places = Map.ofEntries(
				entry(new GeoPos(48.7758, 9.1829), "lgl-bw.de"),
				entry(new GeoPos(48.1374, 11.5755), "bayern.de"),
				entry(new GeoPos(52.5163, 13.3777), "geobasis-bb.de"),
				entry(new GeoPos(52.3989, 13.0657), "geobasis-bb.de"),
				entry(new GeoPos(53.0758, 8.8072), "bremen.de"),
				entry(new GeoPos(53.5396, 8.5809), "bremen.de"),
				entry(new GeoPos(53.5503, 9.9920), "hamburg.de"),
				entry(new GeoPos(50.1109, 8.6821), "hessen.de"),
				entry(new GeoPos(52.3744, 9.7386), "niedersachsen.de"),
				entry(new GeoPos(53.6288, 11.4148), "geodaten-mv.de"),
				entry(new GeoPos(51.2254, 6.7763), "nrw.de"),
				entry(new GeoPos(49.9988, 8.2737), "rlp.de"),
				entry(new GeoPos(49.2340, 6.9960), "saarland.de"),
				entry(new GeoPos(51.0520, 13.7370), "sachsen.de"),
				entry(new GeoPos(52.1316, 11.6399), "sachsen-anhalt.de"),
				entry(new GeoPos(54.3233, 10.1394), "gdi-sh.de"),
				entry(new GeoPos(50.9787, 11.0328), "geoportal-th.de"));
		assertSources(germany, places, 16);
		places.keySet().forEach(place -> sourceShown(germany, place, 6));
		assertFalse(covers(germany, new GeoPos(47.8095, 13.0550)), "Salzburg");
		assertFalse(covers(germany, new GeoPos(48.5734, 7.7521)), "Strasbourg");
	}

	/** They are cut along the same lines: in the middle of the country every place has the imagery of one state. */
	@Test
	void germanStatesFitTogether() {
		assertFitTogether(DEFAULTS.get(MapLayers.GERMANY_PHOTO), new GeoBounds(49.5, 8, 53.3, 11.5));
	}

	/** Around the country the photos are black, and its cadastre is only there up close. */
	@Test
	void polandIsCutToTheCountry() {
		for (String id : List.of(MapLayers.POLAND_PHOTO, MapLayers.POLAND_PHOTO_DETAILED, MapLayers.POLISH_CADASTRE)) {
			MapLayer layer = DEFAULTS.get(id);
			assertTrue(covers(layer, new GeoPos(52.2319, 21.0067)), id + ": Warsaw");
			assertTrue(covers(layer, new GeoPos(51.1493, 15.0060)), id + ": Zgorzelec");
			assertTrue(covers(layer, new GeoPos(54.6080, 18.8010)), id + ": Hel");
			assertFalse(covers(layer, new GeoPos(51.1557, 14.9885)), id + ": Görlitz");
			assertFalse(covers(layer, new GeoPos(54.7100, 20.5100)), id + ": Kaliningrad");
			assertFalse(source(id).covers(tileAt(16, 54.95, 17.50)), id + ": the sea");
		}
		assertTrue(source(MapLayers.POLAND_PHOTO).covers(tileAt(5, 52.2319, 21.0067)));
		assertFalse(source(MapLayers.POLISH_CADASTRE).covers(tileAt(16, 52.2319, 21.0067)));
		assertTrue(source(MapLayers.POLISH_CADASTRE).covers(tileAt(17, 52.2319, 21.0067)));
	}

	/** Each region has the photos of the year it was flown over, and none are missing in between. */
	@Test
	void italyIsMadeOfThreeYears() {
		MapLayer photo = DEFAULTS.get(MapLayers.ITALY_PHOTO);
		assertSources(photo, Map.ofEntries(
				entry(new GeoPos(43.7731, 11.2560), "2022"),
				entry(new GeoPos(38.1157, 13.3615), "2022"),
				entry(new GeoPos(39.2150, 9.1100), "2022"),
				entry(new GeoPos(35.5020, 12.6090), "2022"),
				entry(new GeoPos(41.8902, 12.4922), "2023"),
				entry(new GeoPos(41.9022, 12.4539), "2023"),
				entry(new GeoPos(43.9360, 12.4470), "2023"),
				entry(new GeoPos(46.4983, 11.3548), "2023"),
				entry(new GeoPos(40.6404, 15.8056), "2023"),
				entry(new GeoPos(45.4642, 9.1900), "2024"),
				entry(new GeoPos(45.9680, 8.9710), "2024"),
				entry(new GeoPos(38.9098, 16.5877), "2024")), 16);
		assertFitTogether(photo, new GeoBounds(42.2, 11.8, 43.4, 13.4));
	}

	@Test
	void italyIsCutToTheCountry() {
		for (String id : List.of(MapLayers.ITALY_PHOTO, MapLayers.IGM_MAP)) {
			MapLayer layer = DEFAULTS.get(id);
			assertTrue(covers(layer, new GeoPos(41.9022, 12.4539)), id + ": the Vatican");
			assertTrue(covers(layer, new GeoPos(43.9360, 12.4470)), id + ": San Marino");
			assertTrue(covers(layer, new GeoPos(45.9680, 8.9710)), id + ": Campione");
			assertFalse(covers(layer, new GeoPos(46.0037, 8.9511)), id + ": Lugano");
			assertFalse(covers(layer, new GeoPos(45.8330, 9.0310)), id + ": Chiasso");
			assertFalse(covers(layer, new GeoPos(47.2692, 11.4041)), id + ": Innsbruck");
			assertFalse(covers(layer, new GeoPos(43.7745, 7.4975)), id + ": Menton");
			assertFalse(covers(layer, new GeoPos(45.5480, 13.7300)), id + ": Koper");
		}
	}

	/** South Tyrol and San Marino have cadastres of their own, and Trentino's can't be shown. */
	@Test
	void italianCadastre() {
		MapLayer cadastre = DEFAULTS.get(MapLayers.ITALIAN_CADASTRE);
		assertSources(cadastre, Map.of(
				new GeoPos(41.8902, 12.4922), "agenziaentrate.gov.it",
				new GeoPos(46.4983, 11.3548), "civis.bz.it",
				new GeoPos(43.9360, 12.4470), "mappeonline.pa.sm"), 17);
		assertFalse(covers(cadastre, new GeoPos(46.0697, 11.1211)), "Trento");
		assertTrue(cadastre.sources().stream().noneMatch(source -> source.covers(tileAt(15, 41.8902, 12.4922))));

		TileSource sanMarino = source(MapLayers.SAN_MARINO_PHOTO);
		assertTrue(sanMarino.covers(tileAt(16, 43.9360, 12.4470)));
		assertFalse(sanMarino.contains(new GeoPos(44.0678, 12.5695)), "Rimini");
	}

	/** For a server that only has degrees and writes its name below: asked for more to the south, which is cut off again. */
	@Test
	void stampBelowTheTile() throws IOException {
		TileKey vienna = new TileKey(16, 35748, 22724);
		TileSource source = TileSource.of("https://example.org/?BBOX={latlon}&HEIGHT={height}", 19, "");
		assertEquals("https://example.org/?BBOX=48.206371336,16.369628906,48.210032122,16.375122070&HEIGHT=256", source.uri(vienna).toString());
		TileSource stamped = source.withStampHeight(128);
		assertEquals("https://example.org/?BBOX=48.204540845,16.369628906,48.210032122,16.375122070&HEIGHT=384", stamped.uri(vienna).toString());
		assertEquals("https://example.org/1822258.754,6140950.852,1822870.251,6141868.097",
				TileSource.of("https://example.org/{bbox}", 19, "").withStampHeight(128).uri(vienna).toString());

		BufferedImage image = new BufferedImage(256, 384, BufferedImage.TYPE_INT_ARGB);
		image.setRGB(10, 255, 0xFF102030);
		image.setRGB(10, 256, 0xFFFF0000);
		ByteArrayOutputStream png = new ByteArrayOutputStream();
		ImageIO.write(image, "png", png);
		assertArrayEquals(png.toByteArray(), source.withoutStamp(png.toByteArray()));
		BufferedImage tile = ImageIO.read(new ByteArrayInputStream(stamped.withoutStamp(png.toByteArray())));
		assertEquals(256, tile.getHeight());
		assertEquals(0xFF102030, tile.getRGB(10, 255));
	}

	/** Its photos are of the whole world when zoomed out, and white around the country up close. */
	@Test
	void franceIsCutToTheCountry() {
		for (String id : List.of(MapLayers.FRANCE_MAP, MapLayers.FRANCE_PHOTO, MapLayers.FRENCH_CADASTRE)) {
			MapLayer layer = DEFAULTS.get(id);
			assertTrue(covers(layer, new GeoPos(48.8566, 2.3522)), id + ": Paris");
			assertTrue(covers(layer, new GeoPos(48.5734, 7.7521)), id + ": Strasbourg");
			assertTrue(covers(layer, new GeoPos(48.3300, -4.4500)), id + ": the bay of Brest");
			assertTrue(covers(layer, new GeoPos(-20.8789, 55.4481)), id + ": Réunion");
			assertFalse(covers(layer, new GeoPos(48.5760, 7.8150)), id + ": Kehl");
			assertFalse(covers(layer, new GeoPos(46.2044, 6.1432)), id + ": Geneva");
			assertFalse(covers(layer, new GeoPos(42.4640, 1.9800)), id + ": Llívia, a part of Spain inside");
			assertFalse(source(id).covers(tileAt(16, 47.0, -4.5)), id + ": the sea");
		}
		assertTrue(DEFAULTS.get(MapLayers.FRANCE_PHOTO).isWithin(new GeoPos(14.6161, -61.0588), 0), "Martinique");
		assertEquals(2, DEFAULTS.get(MapLayers.FRANCE_PHOTO_DETAILED).sourcesAt(new GeoPos(48.8566, 2.3522)).size(), "only one of them has photos of Paris");
		GeoPos monaco = new GeoPos(43.7396, 7.4275);
		assertTrue(covers(DEFAULTS.get(MapLayers.FRANCE_PHOTO), monaco));
		assertTrue(covers(DEFAULTS.get(MapLayers.FRANCE_MAP), monaco));
		assertFalse(source(MapLayers.FRENCH_CADASTRE).covers(tileAt(15, 48.8566, 2.3522)));
		for (TileSource source : DEFAULTS.get(MapLayers.FRANCE_PHOTO_DETAILED).sources()) {
			assertTrue(source.whiteIsNoData());
			assertTrue(source.covers(tileAt(18, 48.8566, 2.3522)));
			assertFalse(source.covers(tileAt(18, -20.8789, 55.4481)), "only in Europe");
		}
	}

	/** Around the country the photos are a coarse satellite image, and the map is grey. */
	@Test
	void spainIsCutToTheCountry() {
		for (String id : List.of(MapLayers.SPAIN_MAP, MapLayers.SPAIN_PHOTO)) {
			MapLayer layer = DEFAULTS.get(id);
			assertTrue(covers(layer, new GeoPos(40.4168, -3.7038)), id + ": Madrid");
			assertTrue(covers(layer, new GeoPos(39.5696, 2.6502)), id + ": Palma");
			assertTrue(covers(layer, new GeoPos(28.4636, -16.2518)), id + ": Tenerife");
			assertTrue(covers(layer, new GeoPos(35.8951, -5.3158)), id + ": the harbour of Ceuta");
			assertTrue(covers(layer, new GeoPos(35.2923, -2.9381)), id + ": Melilla");
			assertTrue(covers(layer, new GeoPos(42.4640, 1.9800)), id + ": Llívia");
			assertTrue(covers(layer, new GeoPos(37.7300, -0.7800)), id + ": the Mar Menor");
			assertFalse(covers(layer, new GeoPos(36.1400, -5.3500)), id + ": Gibraltar");
			assertFalse(covers(layer, new GeoPos(42.5063, 1.5218)), id + ": Andorra");
			assertFalse(covers(layer, new GeoPos(38.8810, -7.1630)), id + ": Elvas");
			assertFalse(covers(layer, new GeoPos(43.3590, -1.7740)), id + ": Hendaye");
			assertFalse(source(id).covers(tileAt(16, 39.0, 0.7)), id + ": the sea");
		}
	}

	/** Madrid's are older and coarser outside the city, and in the forest of El Pardo. */
	@Test
	void detailedPhotosOfSpain() {
		MapLayer photo = DEFAULTS.get(MapLayers.SPAIN_PHOTO_DETAILED);
		assertSources(photo, Map.of(
				new GeoPos(41.3870, 2.1700), "icgc.cat",
				new GeoPos(43.2630, -2.9350), "euskadi.eus",
				new GeoPos(40.4168, -3.7038), "madrid.es",
				new GeoPos(40.5205, -3.7750), "madrid.es",
				new GeoPos(40.5300, -3.5750), "madrid.es"), 18);
		assertFalse(covers(photo, new GeoPos(40.5300, -3.8200)), "the forest of El Pardo");
		assertFalse(covers(photo, new GeoPos(40.4350, -3.8130)), "Pozuelo");
		assertFalse(covers(photo, new GeoPos(42.6986, 2.8956)), "Perpignan, in the rectangle around Catalonia");
	}

	/** Its photos are white around the country, and further out there are only those of a satellite. */
	@Test
	void portugalIsCutToTheMainland() {
		MapLayer layer = DEFAULTS.get(MapLayers.PORTUGAL_PHOTO);
		assertTrue(covers(layer, new GeoPos(38.7139, -9.1394)), "Lisbon");
		assertTrue(covers(layer, new GeoPos(38.7300, -9.0500)), "the Tejo");
		assertTrue(covers(layer, new GeoPos(41.1840, -8.7060)), "the harbour of Leixões");
		assertTrue(covers(layer, new GeoPos(39.4152, -9.5090)), "Berlenga");
		assertTrue(covers(layer, new GeoPos(38.8810, -7.1630)), "Elvas");
		assertFalse(covers(layer, new GeoPos(38.8794, -6.9707)), "Badajoz");
		assertFalse(covers(layer, new GeoPos(42.0470, -8.6440)), "Tui");
		assertFalse(covers(layer, new GeoPos(32.6496, -16.9086)), "Funchal");
		for (TileSource source : layer.sources()) {
			assertFalse(source.covers(tileAt(13, 39.0, -9.8)), "the sea");
		}
		for (int zoom = 5; zoom <= 19; zoom++) {
			TileKey lisbon = tileAt(zoom, 38.7139, -9.1394);
			assertEquals(List.of(zoom < 14 ? "ortos.dgterritorio.gov.pt" : "cartografia.dgterritorio.gov.pt"),
					layer.sources().stream().filter(source -> source.covers(lisbon)).map(source -> source.uri(lisbon).getHost()).toList(), "zoom " + zoom);
		}
	}

	@Test
	void madeiraIsALayerOfItsOwn() {
		MapLayer layer = DEFAULTS.get(MapLayers.MADEIRA_PHOTO);
		assertTrue(covers(layer, new GeoPos(32.6496, -16.9086)), "Funchal");
		assertTrue(covers(layer, new GeoPos(33.0600, -16.3360)), "Porto Santo");
		assertTrue(covers(layer, new GeoPos(32.5200, -16.5100)), "the Desertas");
		assertFalse(covers(layer, new GeoPos(38.7139, -9.1394)), "Lisbon");
		assertFalse(covers(layer, new GeoPos(37.7412, -25.6756)), "the Azores");
	}

	/** A tile of the whole world goes through every line. */
	@Test
	void outlinesHaveNoEmptyLines() {
		for (MapLayer layer : MapLayers.BUILT_IN) {
			for (TileSource source : layer.sources()) {
				if (source.outline() != null) {
					assertDoesNotThrow(() -> source.outline().cut(new TileKey(0, 0, 0), 1, 1, (x, y) -> {}), layer.id());
				}
			}
		}
	}

	/** Some servers count their zooms from a later one. */
	@Test
	void laterFirstZoom() {
		TileSource source = TileSource.of("https://example.org/{z-5}/{x}/{y}", 19, "");
		assertEquals("https://example.org/4/271/169", source.uri(new TileKey(9, 271, 169)).toString());
		assertEquals("https://example.org/14/0/0", source.uri(new TileKey(19, 0, 0)).toString());
	}

	private static void assertRegional(String id, GeoPos inside, GeoPos outside) {
		MapLayer layer = DEFAULTS.get(id);
		assertTrue(covers(layer, inside), id);
		assertTrue(source(id).covers(TileKey.at(inside, 9)), id);
		assertFalse(source(id).covers(TileKey.at(inside, 8)), id);
		assertFalse(covers(layer, outside), id);
		assertFalse(source(id).covers(TileKey.at(outside, 16)), id);
	}

	private static TileKey tileAt(int zoom, double lat, double lon) {
		return TileKey.at(new GeoPos(lat, lon), zoom);
	}

	/** One with an outline ends there; the borders of the others aren't as exact. */
	@Test
	void places() {
		GeoPos bangs = new GeoPos(47.27, 9.54);
		MapLayer photo = DEFAULTS.get(MapLayers.SWISSTOPO);
		assertFalse(covers(photo, bangs), "a few hundred metres into Austria");
		assertTrue(photo.isWithin(bangs, 1));
		assertTrue(covers(DEFAULTS.get(MapLayers.SWISSTOPO_MAP), bangs));
		assertTrue(covers(DEFAULTS.get(MapLayers.BASEMAP_AT), bangs));
		assertFalse(covers(DEFAULTS.get(MapLayers.SWISSTOPO_MAP), new GeoPos(47.503, 9.747)), "Bregenz");
		assertTrue(covers(DEFAULTS.get(MapLayers.OSM), bangs));
	}

	/** Without its own bounds, those of the outline. */
	@Test
	void boundsOfTheOutline() {
		GeoBounds bounds = source(MapLayers.SWISSTOPO).bounds();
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
		assertTrue(source(MapLayers.BASEMAP_AT).whiteIsNoData());
		assertFalse(source(MapLayers.SENTINEL_2).whiteIsNoData());
	}

	/** A white roof or car is part of the photo; "no data" is a large white area. */
	@Test
	void onlyMuchWhiteIsNoData() {
		assertEquals(0, clearedPixels(0, 9), "just under 1 %");
		assertEquals(10, clearedPixels(0, 10));
		assertEquals(1000, clearedPixels(0, 1000));
		assertEquals(0, clearedPixels(210, 390), "large, but not at a corner or much of a side");
		assertEquals(0, clearedPixels(10, 29), "just under a fifth of a side");
		assertEquals(20, clearedPixels(10, 30));
	}

	/** How many pixels of a 100 × 10 tile are made transparent if those from one to another are white. */
	private static int clearedPixels(int from, int to) {
		int[] cleared = {0};
		TileDownloader.clearNoDataWhite(100, 10, (x, y) -> y * 100 + x >= from && y * 100 + x < to ? 0xFFFFFFFF : 0xFF405060,
				(x, y) -> cleared[0]++);
		return cleared[0];
	}

	@Test
	void nationalMaps() {
		TileSource swiss = source(MapLayers.SWISSTOPO_MAP);
		TileSource austria = source(MapLayers.BASEMAP_AT_MAP);
		assertTrue(swiss.whiteTileIsMissing());
		assertFalse(swiss.whiteIsNoData(), "white inside a map tile is content");
		assertFalse(austria.whiteIsNoData());
		// Bern is covered by the Swiss map, not by the Austrian one.
		TileKey bern = new TileKey(15, 17061, 11532);
		assertTrue(swiss.covers(bern));
		assertFalse(austria.covers(bern));
	}

	/** A WMS is asked for the area of a tile; further out than it shows anything, not at all. */
	@Test
	void cadastres() {
		TileSource austria = source(MapLayers.BEV_CADASTRE);
		TileKey vienna = new TileKey(16, 35748, 22724);
		String url = austria.uri(vienna).toString();
		assertTrue(url.contains("&BBOX=1822258.754,6141256.601,1822870.251,6141868.097&"), url);
		assertTrue(austria.covers(vienna));
		assertTrue(austria.covers(vienna.ancestor(2)));
		assertFalse(austria.covers(vienna.ancestor(3)), "empty at zoom 13");

		TileSource swiss = source(MapLayers.SWISS_CADASTRE);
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
		assertTrue(TileDownloader.isEmpty(4, 4, (x, y) -> clear));
		assertFalse(TileDownloader.isEmpty(4, 4, (x, y) -> x == 3 && y == 3 ? glacier : clear));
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
		assertEquals(new GeoBounds(45, 5, 48, 11), layers.get("topo").sources().getFirst().bounds());
		assertEquals(LayerCategory.MAP, layers.get("topo").category());
		assertEquals(new LayerPlace(List.of("FR"), "Savoie", false), layers.get("topo").place(), "without what is no code");
		assertEquals(LayerPlace.UNKNOWN, layers.get(MapLayers.OSM).place());
		assertEquals(LayerCategory.OTHER, layers.get(MapLayers.OSM).category(), "without a category");
		assertEquals("https://tiles.example.org/{z}/{x}/{y}.png", layers.get(MapLayers.OSM).sources().getFirst().urlTemplate());
		assertEquals(MapLayers.OSM, layers.all().getFirst().id(), "a replaced layer keeps its place");
	}
}
