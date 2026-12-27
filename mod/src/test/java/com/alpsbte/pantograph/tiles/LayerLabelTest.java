package com.alpsbte.pantograph.tiles;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alpsbte.pantograph.config.PantographConfig;
import java.util.List;
import org.junit.jupiter.api.Test;

class LayerLabelTest {

	private static final MapLayers LAYERS = MapLayers.from(new PantographConfig());
	private static final MapLayer BAVARIA = layer("LDBV DOP20", "20 cm", LayerCategory.ORTHOPHOTO, new LayerPlace(List.of("DE"), "Bavaria", false));
	private static final MapLayer PLAN_IGN = layer("Plan IGN", "", LayerCategory.MAP, LayerPlace.of("FR"));

	private static MapLayer layer(String name, String description, LayerCategory category, LayerPlace place) {
		return new MapLayer("test", name, description, category, place, TileSource.of("https://example.org/{z}/{x}/{y}", 19, ""), null);
	}

	@Test
	void byItself() {
		assertLabel("Austria | basemap.at Orthofoto · 30 cm", LAYERS.get(MapLayers.BASEMAP_AT), false);
		assertLabel("Austria | basemap.at · Map", LAYERS.get(MapLayers.BASEMAP_AT_MAP), false);
		assertLabel("Bavaria | LDBV DOP20 · Orthophoto · 20 cm", BAVARIA, false);
		assertLabel("France | Plan IGN · Map", PLAN_IGN, false);
		assertLabel("OpenStreetMap | Map", LAYERS.get(MapLayers.OSM), false);
		assertLabel("Sentinel-2 cloudless | Satellite · 2025, 10 m", LAYERS.get(MapLayers.SENTINEL_2), false);
	}

	/** The heading above it has the country. */
	@Test
	void underItsPlace() {
		assertLabel("basemap.at Orthofoto | 30 cm", LAYERS.get(MapLayers.BASEMAP_AT), true);
		assertLabel("Plan IGN | Map", PLAN_IGN, true);
		assertLabel("Bavaria | LDBV DOP20 · Orthophoto · 20 cm", BAVARIA, true);
		assertLabel("Sentinel-2 cloudless | Satellite · 2025, 10 m", LAYERS.get(MapLayers.SENTINEL_2), true);
	}

	@Test
	void severalCountries() {
		LayerLabel label = LayerLabel.of(LAYERS.get(MapLayers.SWISSTOPO), false, TestNames.ENGLISH);
		assertEquals("Switzerland, Liechtenstein", label.title());
		assertEquals("Switzerland, LI", label.shortTitle());
	}

	@Test
	void inTheGamesLanguage() {
		LayerLabel label = LayerLabel.of(LAYERS.get(MapLayers.BASEMAP_AT_MAP), false, TestNames.GERMAN);
		assertEquals("Österreich | basemap.at · Karte", label.title() + " | " + label.detail());
	}

	/** Whatever the language of the name. */
	@Test
	void saysItsKindItself() {
		assertLabel("Italy | Ortofoto AGEA · 20 cm", layer("Ortofoto AGEA", "20 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("IT")), false);
	}

	/** From before layers had places. */
	@Test
	void customLayers() {
		assertLabel("My map | example.org", layer("My map", "example.org", LayerCategory.OTHER, LayerPlace.UNKNOWN), false);
		assertLabel("City plan | Map · 2024", layer("City plan", "2024", LayerCategory.MAP, LayerPlace.UNKNOWN), false);
	}

	private static void assertLabel(String expected, MapLayer layer, boolean underPlace) {
		LayerLabel label = LayerLabel.of(layer, underPlace, TestNames.ENGLISH);
		assertEquals(expected, label.title() + " | " + label.detail());
	}
}
