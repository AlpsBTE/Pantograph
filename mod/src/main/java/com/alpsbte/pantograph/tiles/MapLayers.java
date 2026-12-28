package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The datasets the map offers as layers: the built-in ones, plus custom layers from the config (a custom layer
 * with a built-in id replaces it). Which of them are on the map is up to the {@link LayerStack}.
 */
public final class MapLayers {

	public static final String OSM = "osm";
	public static final String BASEMAP_AT_MAP = "basemap-at-map";
	public static final String SWISSTOPO_MAP = "swisstopo-map";
	public static final String SENTINEL_2 = "sentinel-2-cloudless";
	public static final String BASEMAP_AT = "basemap-at-orthofoto";
	public static final String SWISSTOPO = "swisstopo-swissimage";
	public static final String BEV_CADASTRE = "bev-kataster";
	public static final String SWISS_CADASTRE = "geodienste-amtliche-vermessung";
	public static final String VIENNA_MAP = "wien-grundkarte";
	public static final String VORARLBERG = "vorarlberg-orthofoto-2025";
	public static final String ZURICH_SUMMER_2024 = "zuerich-orthofoto-sommer-2024";
	public static final String ZURICH_WINTER_2021 = "zuerich-orthofoto-winter-2021";
	public static final String ZURICH_SUMMER_2026 = "zuerich-orthofoto-sommer-2026";
	public static final String BASEL = "basel-stadt-orthofoto-2026";
	public static final String LUCERNE = "luzern-orthofoto-2026";
	public static final String BERN = "stadt-bern-orthofoto-2026";

	/** The rest of a WMS's URL, without the format. */
	private static final String WMS = "&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&STYLES=&CRS=EPSG:3857&BBOX={bbox}"
			+ "&WIDTH=256&HEIGHT=256";
	/** The same for a see-through tile. */
	private static final String WMS_TILE = WMS + "&FORMAT=image/png&TRANSPARENT=TRUE";
	private static final String WMS_PHOTO = WMS + "&FORMAT=image/jpeg";

	/** From basemap.at's WMTS capabilities. */
	private static final GeoBounds AUSTRIA = new GeoBounds(46.358770, 8.782379, 49.037872, 17.5);
	/** With Liechtenstein. */
	private static final Outline SWISS_OUTLINE = Outline.load("switzerland-liechtenstein");
	private static final Outline ZURICH_OUTLINE = Outline.load("zurich");

	/** Built-in layers. Each source's terms ask for the attribution shown on the map. */
	public static final List<MapLayer> BUILT_IN = List.of(
			new MapLayer(OSM, "OpenStreetMap", "", LayerCategory.MAP, LayerPlace.WORLDWIDE,
					TileSource.of("https://tile.openstreetmap.org/{z}/{x}/{y}.png", 19, "© OpenStreetMap contributors")
							.withShortAttribution("© OpenStreetMap"),
					null),
			// basemap.at standard map ("Geoland Basemap"), CC BY 4.0. Transparent outside Austria.
			new MapLayer(BASEMAP_AT_MAP, "basemap.at", "", LayerCategory.MAP, LayerPlace.of("AT"),
					TileSource.of("https://mapsneu.wien.gv.at/basemap/geolandbasemap/normal/google3857/{z}/{y}/{x}.png", 19,
							"Datenquelle: basemap.at").withShortAttribution("basemap.at"),
					AUSTRIA),
			// swisstopo national map ("Landeskarten", all scales), free geodata of the Swiss Confederation.
			// Plain white tiles outside its area at high zoom: those count as missing.
			new MapLayer(SWISSTOPO_MAP, "swisstopo", "", LayerCategory.MAP, LayerPlace.of("CH", "LI"),
					TileSource.of("https://wmts.geo.admin.ch/1.0.0/ch.swisstopo.pixelkarte-farbe/default/current/3857/{z}/{x}/{y}.jpeg", 19,
							"© Data: swisstopo").withShortAttribution("© swisstopo").withWhiteTileAsMissing(true),
					new GeoBounds(45.398181, 5.140242, 48.230651, 11.47757)),
			// Land use of the Austrian cadastre, without the parcel numbers, CC BY 4.0. A WMS: empty below zoom 14.
			new MapLayer(BEV_CADASTRE, "BEV Kataster", "", LayerCategory.MAP, LayerPlace.of("AT"),
					TileSource.of("https://data.bev.gv.at/geoserver/BEVdataKAT/wms?LAYERS=DKM_NFL" + WMS_TILE, 20,
							"© BEV").withMinZoom(14),
					AUSTRIA),
			// Land cover and single objects of the Swiss and Liechtenstein cadastral survey, without the parcels, from the
			// cantons' WMS. Empty below zoom 15 and without gardens and yards below 17. Its fair use is about 55 tiles a
			// minute, so it isn't asked for any outside the two countries.
			new MapLayer(SWISS_CADASTRE, "Amtliche Vermessung", "geodienste.ch", LayerCategory.MAP, LayerPlace.of("CH", "LI"),
					TileSource.of("https://geodienste.ch/db/avc_0/deu?LAYERS=Bodenbedeckung,Einzelobjekte" + WMS_TILE, 20,
							"© Amtliche Vermessung Schweiz / FL (geodienste.ch)").withShortAttribution("© AV Schweiz / FL")
							.withMinZoom(15).withOutline(SWISS_OUTLINE),
					null),
			// Vienna's city map (Flächen-Mehrzweckkarte), CC BY 4.0. Outside the city it is only roughly coloured in, which
			// would cover the layers below.
			new MapLayer(VIENNA_MAP, "Stadtplan Grundkarte", "", LayerCategory.MAP, new LayerPlace(List.of("AT"), "Vienna", false),
					TileSource.of("https://mapsneu.wien.gv.at/wmts/fmzk/pastell/google3857/{z}/{y}/{x}.jpeg", 19,
							"Datenquelle: Stadt Wien – data.wien.gv.at").withShortAttribution("Stadt Wien")
							.withOutline(Outline.load("vienna")),
					null),
			// basemap.at Orthofoto, CC BY 4.0.
			new MapLayer(BASEMAP_AT, "basemap.at Orthofoto", "30 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("AT"),
					TileSource.of("https://mapsneu.wien.gv.at/basemap/bmaporthofoto30cm/normal/google3857/{z}/{y}/{x}.jpeg", 20,
							"Datenquelle: basemap.at").withWhiteAsNoData(true).withShortAttribution("basemap.at"),
					AUSTRIA),
			// swisstopo SWISSIMAGE, free geodata of the Swiss Confederation. Around Switzerland and Liechtenstein, as far as
			// Innsbruck, it has a satellite image (10 m per pixel) in every zoom, which would cover the neighbours' orthophotos.
			new MapLayer(SWISSTOPO, "swisstopo SWISSIMAGE", "10 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("CH", "LI"),
					TileSource.of("https://wmts.geo.admin.ch/1.0.0/ch.swisstopo.swissimage/default/current/3857/{z}/{x}/{y}.jpeg", 20,
							"© swisstopo").withOutline(SWISS_OUTLINE),
					null),
			// Of states, cantons and cities, where they are better than their country's. The names are short, so that the
			// sidebar has room for the year.
			regionalPhoto(VORARLBERG, "Orthofoto 2025", "10 cm", "AT", "Vorarlberg", Outline.load("vorarlberg"),
					TileSource.of("https://vogis.cnv.at/mapserver/mapserv?map=i_luftbilder_r_wms.map&LAYERS=ef2025_10cm" + WMS_PHOTO, 20,
							"Datenquelle: Land Vorarlberg – data.vorarlberg.gv.at").withShortAttribution("Land Vorarlberg")),
			// In the winter one, the trees have no leaves.
			zurichPhoto(ZURICH_SUMMER_2024, "Orthofoto 2024/25", "5 cm", "ortho_s_2024", 21),
			zurichPhoto(ZURICH_WINTER_2021, "Orthofoto Winter 2021", "5 cm", "ortho_w_2021", 21),
			zurichPhoto(ZURICH_SUMMER_2026, "Orthofoto 2026", "10 cm", "ortho_s_2026", 20),
			regionalPhoto(BASEL, "Orthofoto 2026", "5 cm", "CH", "Basel-Stadt", Outline.load("basel-stadt"),
					TileSource.of("https://wms.geo.bs.ch/?LAYERS=OF_TrueOrthofoto2026Maerz" + WMS_PHOTO, 21,
							"Quelle: Geodaten Kanton Basel-Stadt").withShortAttribution("Kanton Basel-Stadt")),
			regionalPhoto(LUCERNE, "Orthofoto 2026", "8 cm", "CH", "Lucerne", Outline.load("lucerne"),
					TileSource.of("https://public.geo.lu.ch/ogd/rest/services/managed/OF26HI08_DS_V1_IM/ImageServer/exportImage"
									+ "?bbox={bbox}&bboxSR=3857&imageSR=3857&size=256,256&format=jpg&f=image", 21,
							"© Kanton Luzern")),
			regionalPhoto(BERN, "Orthofoto 2026", "10 cm", "CH", "City of Bern", Outline.load("bern-city"),
					TileSource.of("https://map.bern.ch/arcgis/services/Geoportal/Orthofoto_2026/MapServer/WMSServer?LAYERS=0" + WMS_PHOTO, 20,
							"© Geoinformation Stadt Bern").withShortAttribution("© Stadt Bern")),
			// EOX Sentinel-2 cloudless: global, CC BY-NC-SA 4.0. 10 m per pixel, so zoom 14 is the
			// native resolution; EOX serves deeper zooms only upscaled, so they are scaled up locally instead.
			new MapLayer(SENTINEL_2, "Sentinel-2 cloudless", "2025, 10 m", LayerCategory.SATELLITE, LayerPlace.WORLDWIDE,
					TileSource.of("https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2025_3857/default/g/{z}/{y}/{x}.jpg", 14,
							"Sentinel-2 cloudless 2025 by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2025)")
							.withShortAttribution("Sentinel-2 cloudless by EOX"),
					null));

	/**
	 * An orthophoto of a state, canton or city, cut to it: around it many servers send white or black, which would cover
	 * the layers below, and further out than zoom 9 some send nothing else.
	 */
	private static MapLayer regionalPhoto(String id, String name, String description, String country, String area, Outline outline,
			TileSource source) {
		return new MapLayer(id, name, description, LayerCategory.ORTHOPHOTO, new LayerPlace(List.of(country), area, false),
				source.withOutline(outline).withMinZoom(9), null);
	}

	private static MapLayer zurichPhoto(String id, String name, String description, String layer, int maxZoom) {
		return regionalPhoto(id, name, description, "CH", "Zurich", ZURICH_OUTLINE,
				TileSource.of("https://wms.zh.ch/OrthoZHWMS?LAYERS=" + layer + WMS_PHOTO, maxZoom,
						"© Geographisches Informationssystem des Kantons Zürich (GIS-ZH)").withShortAttribution("© GIS-ZH"));
	}

	private final Map<String, MapLayer> layers;
	private final List<MapLayer> all;
	private final List<LayerCategory> categories;

	private MapLayers(Map<String, MapLayer> layers) {
		this.layers = layers;
		this.all = List.copyOf(layers.values());
		this.categories = this.all.stream().map(MapLayer::category).distinct().sorted().toList();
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
			layers.put(custom.id, new MapLayer(custom.id, custom.name == null || custom.name.isBlank() ? custom.id : custom.name,
					custom.description == null ? "" : custom.description,
					custom.category == null ? LayerCategory.OTHER : custom.category, placeOf(custom),
					TileSource.of(custom.url, Math.clamp(custom.maxZoom, 0, 22), custom.attribution == null ? "" : custom.attribution)
							.withWhiteAsNoData(custom.whiteIsNoData).withShortAttribution(custom.shortAttribution)
							.withWhiteTileAsMissing(custom.whiteTileIsMissing),
					bounds));
		}
		return new MapLayers(layers);
	}

	private static LayerPlace placeOf(PantographConfig.CustomLayer custom) {
		Set<String> countries = new LinkedHashSet<>();
		for (String country : custom.countries == null ? List.<String>of() : custom.countries) {
			String code = country == null ? "" : country.strip().toUpperCase(Locale.ROOT);
			if (Countries.exists(code)) {
				countries.add(code);
			} else {
				Pantograph.LOGGER.warn("Custom layer {}: no country {}, use its two-letter ISO code", custom.id, country);
			}
		}
		return countries.isEmpty() ? LayerPlace.UNKNOWN
				: new LayerPlace(List.copyOf(countries), custom.area == null || custom.area.isBlank() ? null : custom.area, false);
	}

	public List<MapLayer> all() {
		return this.all;
	}

	/** The categories that have layers. */
	public List<LayerCategory> categories() {
		return this.categories;
	}

	/** The countries that have layers. */
	public Set<String> countries() {
		return this.all.stream().flatMap(layer -> layer.place().countries().stream()).collect(Collectors.toSet());
	}

	/** The layer with this id, or null. */
	public MapLayer get(String id) {
		return id == null ? null : this.layers.get(id);
	}
}
