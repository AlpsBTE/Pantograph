package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The layers the map offers: the built-in ones, plus custom layers from the config (a custom layer
 * with a built-in id replaces it).
 */
public final class MapLayers {

	public static final String OSM = "osm";
	public static final String BASEMAP_AT_MAP = "basemap-at-map";
	public static final String SWISSTOPO_MAP = "swisstopo-map";
	public static final String SENTINEL_2 = "sentinel-2-cloudless";
	public static final String BASEMAP_AT = "basemap-at-orthofoto";
	public static final String SWISSTOPO = "swisstopo-swissimage";

	/** Built-in layers. Each source's terms ask for the attribution shown on the map. */
	public static final List<MapLayer> BUILT_IN = List.of(
			new MapLayer(OSM, "OpenStreetMap", "openstreetmap.org",
					TileSource.of("https://tile.openstreetmap.org/{z}/{x}/{y}.png", 19, "© OpenStreetMap contributors")
							.withShortAttribution("© OpenStreetMap"),
					null, null),
			// basemap.at standard map ("Geoland Basemap"), CC BY 4.0. Transparent outside Austria, so
			// OpenStreetMap shows through. Bounds from the WMTS capabilities.
			new MapLayer(BASEMAP_AT_MAP, "Map Austria", "basemap.at",
					TileSource.of("https://mapsneu.wien.gv.at/basemap/geolandbasemap/normal/google3857/{z}/{y}/{x}.png", 19,
							"Datenquelle: basemap.at").withShortAttribution("basemap.at"),
					new GeoBounds(46.358770, 8.782379, 49.037872, 17.5), OSM),
			// swisstopo national map ("Landeskarten", all scales), free geodata of the Swiss Confederation.
			// Plain white tiles outside its area at high zoom: those count as missing, OpenStreetMap shows.
			new MapLayer(SWISSTOPO_MAP, "Map Switzerland", "swisstopo",
					TileSource.of("https://wmts.geo.admin.ch/1.0.0/ch.swisstopo.pixelkarte-farbe/default/current/3857/{z}/{x}/{y}.jpeg", 19,
							"© Data: swisstopo").withShortAttribution("© swisstopo").withWhiteTileAsMissing(true),
					new GeoBounds(45.398181, 5.140242, 48.230651, 11.47757), OSM),
			// EOX Sentinel-2 cloudless: global, CC BY-NC-SA 4.0. 10 m per pixel, so zoom 14 is the
			// native resolution; EOX serves deeper zooms only upscaled, so they are scaled up locally instead.
			new MapLayer(SENTINEL_2, "Satellite", "Sentinel-2 cloudless (10 m)",
					TileSource.of("https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2025_3857/default/g/{z}/{y}/{x}.jpg", 14,
							"Sentinel-2 cloudless 2025 by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2025)")
							.withShortAttribution("Sentinel-2 cloudless by EOX"),
					null, null),
			// basemap.at Orthofoto, CC BY 4.0. Bounds from the WMTS capabilities.
			new MapLayer(BASEMAP_AT, "Orthophoto Austria", "basemap.at",
					TileSource.of("https://mapsneu.wien.gv.at/basemap/bmaporthofoto30cm/normal/google3857/{z}/{y}/{x}.jpeg", 20,
							"Datenquelle: basemap.at").withWhiteAsNoData(true).withShortAttribution("basemap.at"),
					new GeoBounds(46.358770, 8.782379, 49.037872, 17.5), SENTINEL_2),
			// swisstopo SWISSIMAGE, free geodata of the Swiss Confederation. Bounds from the WMTS capabilities.
			new MapLayer(SWISSTOPO, "Orthophoto Switzerland", "swisstopo",
					TileSource.of("https://wmts.geo.admin.ch/1.0.0/ch.swisstopo.swissimage/default/current/3857/{z}/{x}/{y}.jpeg", 20,
							"© swisstopo").withWhiteAsNoData(true),
					new GeoBounds(45.398181, 5.140242, 48.230651, 11.47757), SENTINEL_2));

	private final Map<String, MapLayer> layers;

	private MapLayers(Map<String, MapLayer> layers) {
		this.layers = layers;
	}

	public static MapLayers from(PantographConfig config) {
		Map<String, MapLayer> layers = new LinkedHashMap<>();
		for (MapLayer layer : BUILT_IN) {
			layers.put(layer.id(), layer);
		}
		for (PantographConfig.CustomLayer custom : config.customLayers) {
			if (custom.id == null || custom.id.isBlank() || custom.url == null || custom.url.isBlank()) {
				Pantograph.LOGGER.warn("Ignoring custom layer without id or url");
				continue;
			}
			GeoBounds bounds = custom.bounds == null || custom.bounds.length != 4 ? null
					: new GeoBounds(custom.bounds[0], custom.bounds[1], custom.bounds[2], custom.bounds[3]);
			layers.put(custom.id, new MapLayer(custom.id, custom.name == null ? custom.id : custom.name,
					custom.description == null ? "" : custom.description,
					TileSource.of(custom.url, Math.clamp(custom.maxZoom, 0, 22), custom.attribution == null ? "" : custom.attribution)
							.withWhiteAsNoData(custom.whiteIsNoData).withShortAttribution(custom.shortAttribution)
							.withWhiteTileAsMissing(custom.whiteTileIsMissing),
					bounds, custom.fallback));
		}
		return new MapLayers(layers);
	}

	public List<MapLayer> all() {
		return new ArrayList<>(this.layers.values());
	}

	/** The layer with this id, or OpenStreetMap if there is none. */
	public MapLayer get(String id) {
		MapLayer layer = id == null ? null : this.layers.get(id);
		return layer != null ? layer : this.layers.get(OSM);
	}

	/** The fallback of a layer, or null if it has none (or it doesn't exist). */
	public MapLayer fallbackOf(MapLayer layer) {
		if (layer.fallback() == null || layer.fallback().equals(layer.id())) {
			return null;
		}
		return this.layers.get(layer.fallback());
	}
}
