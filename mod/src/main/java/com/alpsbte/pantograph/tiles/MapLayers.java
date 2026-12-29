package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import java.time.Year;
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
	public static final String BASEMAP_DE_MAP = "basemap-de-map";
	public static final String SWISSTOPO_MAP = "swisstopo-map";
	public static final String FRANCE_MAP = "plan-ign";
	public static final String IGM_MAP = "igm-carta";
	public static final String SPAIN_MAP = "ign-mapa-base";
	public static final String SENTINEL_2 = "sentinel-2-cloudless";
	public static final String BASEMAP_AT = "basemap-at-orthofoto";
	public static final String SWISSTOPO = "swisstopo-swissimage";
	public static final String GERMANY_PHOTO = "deutschland-orthofoto";
	public static final String POLAND_PHOTO = "polska-ortofotomapa";
	public static final String POLAND_PHOTO_DETAILED = "polska-ortofotomapa-wysoka-rozdzielczosc";
	public static final String FRANCE_PHOTO = "france-orthophoto";
	public static final String FRANCE_PHOTO_DETAILED = "france-orthophoto-tres-haute-resolution";
	public static final String ITALY_PHOTO = "agea-ortofoto";
	public static final String SAN_MARINO_PHOTO = "san-marino-ortofoto";
	public static final String SPAIN_PHOTO = "pnoa-ortofoto";
	public static final String SPAIN_PHOTO_DETAILED = "espana-ortofoto-alta-resolucion";
	public static final String PORTUGAL_PHOTO = "portugal-ortofoto";
	public static final String MADEIRA_PHOTO = "madeira-ortofoto";
	public static final String BEV_CADASTRE = "bev-kataster";
	public static final String SWISS_CADASTRE = "geodienste-amtliche-vermessung";
	public static final String POLISH_CADASTRE = "polska-ewidencja-gruntow";
	public static final String FRENCH_CADASTRE = "france-cadastre";
	public static final String ITALIAN_CADASTRE = "italia-catasto";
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

	/** Some of the terms ask for the year the data is from the server. */
	private static final int YEAR = Year.now().getValue();

	private static final String GUGIK = "Źródło: Główny Urząd Geodezji i Kartografii (geoportal.gov.pl)";

	/** From basemap.at's WMTS capabilities. */
	private static final GeoBounds AUSTRIA = new GeoBounds(46.358770, 8.782379, 49.037872, 17.5);
	/** With Liechtenstein. */
	private static final Outline SWISS_OUTLINE = Outline.load("switzerland-liechtenstein");
	private static final Outline ZURICH_OUTLINE = Outline.load("zurich");
	private static final GeoBounds GERMANY = new GeoBounds(47.27, 5.86, 55.06, 15.05);

	private static final Outline POLISH_OUTLINE = Outline.load("poland");
	/** With Monaco and the overseas departments and islands, but without those in the Pacific. */
	private static final Outline FRENCH_OUTLINE = Outline.load("france");
	private static final GeoBounds METROPOLITAN_FRANCE = new GeoBounds(41.3, -5.2, 51.1, 9.6);

	private static final Outline SAN_MARINO_OUTLINE = Outline.load("san-marino");
	/** With the islands, Ceuta and Melilla, but without the islets off Morocco, most of which have no photos. */
	private static final Outline SPANISH_OUTLINE = Outline.load("spain/country");

	private static final Outline PORTUGUESE_OUTLINE = Outline.load("portugal-mainland");

	private static final TileSource BAVARIA = germanState("bavaria",
			"https://geoservices.bayern.de/od/wms/dop/v1/dop20?LAYERS=by_dop20c" + WMS_PHOTO, 19,
			"Bayerische Vermessungsverwaltung – www.geodaten.bayern.de").withShortAttribution("Bayer. Vermessungsverwaltung").withMinZoom(7);

	private static final List<TileSource> GERMAN_STATES = List.of(
			germanState("baden-wuerttemberg", "https://owsproxy.lgl-bw.de/owsproxy/ows/WMS_LGL-BW_ATKIS_DOP_20_C?LAYERS=IMAGES_DOP_20_RGB" + WMS_PHOTO, 19,
					"LGL, www.lgl-bw.de"),
			BAVARIA,
			germanState("berlin-brandenburg", "https://isk.geobasis-bb.de/mapproxy/dop20c/service/wms?LAYERS=bebb_dop20c" + WMS_PHOTO, 19,
					"© GeoBasis-DE/LGB"),
			germanState("bremen", "https://geodienste.bremen.de/wms_dop_lb?LAYERS=dop10_2025_HB,dop10_2025_BHV" + WMS_PHOTO, 20,
					"Landesamt GeoInformation Bremen").withShortAttribution("GeoInformation Bremen"),
			// The latest from before the trees have leaves.
			germanState("hamburg", "https://geodienste.hamburg.de/wms_dop_zeitreihe_unbelaubt?LAYERS=dop_zeitreihe_unbelaubt" + WMS_PHOTO, 19,
					"Freie und Hansestadt Hamburg, Landesbetrieb Geoinformation und Vermessung (LGV)").withShortAttribution("LGV Hamburg"),
			germanState("hesse", "https://www.gds-srv.hessen.de/cgi-bin/lika-services/ogc-free-images.ows?LAYERS=he_dop_rgb" + WMS_PHOTO, 19,
					"Hessische Verwaltung für Bodenmanagement und Geoinformation").withShortAttribution("HVBG"),
			germanState("lower-saxony", "https://opendata.lgln.niedersachsen.de/doorman/noauth/dop_wms?LAYERS=ni_dop20" + WMS_PHOTO, 19,
					"© GeoBasis-DE/LGLN " + YEAR),
			// Its WMS writes the credit into every tile.
			germanState("mecklenburg-vorpommern", "https://www.geodaten-mv.de/dienste/dop_wmts/wmts/mv_dop/GoogleMapsCompatible/{z-5}/{x}/{y}.png", 19,
					"© GeoBasis-DE/M-V " + YEAR),
			germanState("north-rhine-westphalia", "https://www.wms.nrw.de/geobasis/wms_nw_dop?LAYERS=nw_dop_rgb" + WMS_PHOTO, 20,
					"Geobasis NRW"),
			germanState("rhineland-palatinate", "https://geo4.service24.rlp.de/wms/rp_dop20.fcgi?LAYERS=rp_dop20" + WMS_PHOTO, 19,
					"© GeoBasis-DE / LVermGeoRP " + YEAR + ", dl-de/by-2-0, www.lvermgeo.rlp.de")
					.withShortAttribution("© GeoBasis-DE / LVermGeoRP " + YEAR),
			germanState("saarland", "https://geoportal.saarland.de/freewms/truedop?LAYERS=sl_dop20_rgb" + WMS_PHOTO, 19,
					"© GeoBasis DE/LVGL-SL " + YEAR),
			germanState("saxony", "https://geodienste.sachsen.de/wms_geosn_dop-rgb/guest?LAYERS=sn_dop_020" + WMS_PHOTO, 19,
					"© GeoSN"),
			germanState("saxony-anhalt", "https://www.geodatenportal.sachsen-anhalt.de/wss/service/ST_LVermGeo_DOP_WMS_OpenData/guest"
							+ "?LAYERS=lsa_lvermgeo_dop20_2" + WMS_PHOTO, 19,
					"© GeoBasis-DE/LVermGeo ST"),
			germanState("schleswig-holstein", "https://dienste.gdi-sh.de/WMS_SH_DOP20col_OpenGBD?LAYERS=sh_dop20_rgb" + WMS_PHOTO, 19,
					"© GeoBasis-DE/LVermGeo SH/CC BY 4.0"),
			germanState("thuringia", "https://www.geoproxy.geoportal-th.de/geoproxy/services/DOP?LAYERS=th_dop&DPI=20" + WMS_PHOTO, 19,
					"© GDI-Th"),
			// For the zoom Bavaria's WMS has nothing at: a satellite image.
			TileSource.of("https://wmtsod1.bayernwolke.de/wmts/by_dop/smerc/{z}/{x}/{y}", 6,
							"Bayerische Vermessungsverwaltung, © Europäische Union, enthält Copernicus Sentinel-2 Daten 2018, "
									+ "verarbeitet durch das Bundesamt für Kartographie und Geodäsie (BKG)")
					.withShortAttribution("Bayer. Vermessungsverwaltung, © EU, Copernicus Sentinel-2 2018, BKG")
					.withOutline(BAVARIA.outline()).withMinZoom(6).withLastZoom(6));

	/** Built-in layers. Each source's terms ask for the attribution shown on the map. */
	public static final List<MapLayer> BUILT_IN = List.of(
			new MapLayer(OSM, "OpenStreetMap", "", LayerCategory.MAP, LayerPlace.WORLDWIDE,
					TileSource.of("https://tile.openstreetmap.org/{z}/{x}/{y}.png", 19, "© OpenStreetMap contributors")
							.withShortAttribution("© OpenStreetMap")),
			// basemap.at standard map ("Geoland Basemap"), CC BY 4.0. Transparent outside Austria.
			new MapLayer(BASEMAP_AT_MAP, "basemap.at", "", LayerCategory.MAP, LayerPlace.of("AT"),
					TileSource.of("https://mapsneu.wien.gv.at/basemap/geolandbasemap/normal/google3857/{z}/{y}/{x}.png", 19,
							"Datenquelle: basemap.at").withShortAttribution("basemap.at").withBounds(AUSTRIA)),
			// basemap.de, CC BY 4.0. Transparent outside Germany.
			new MapLayer(BASEMAP_DE_MAP, "basemap.de", "", LayerCategory.MAP, LayerPlace.of("DE"),
					TileSource.of("https://sgx.geodatenzentrum.de/wmts_basemapde/tile/1.0.0/de_basemapde_web_raster_farbe/default/GLOBAL_WEBMERCATOR"
									+ "/{z}/{y}/{x}.png", 19,
							"© GeoBasis-DE / BKG (" + YEAR + ") CC BY 4.0").withShortAttribution("© GeoBasis-DE / BKG").withBounds(GERMANY)),
			// swisstopo national map ("Landeskarten", all scales), free geodata of the Swiss Confederation.
			// Plain white tiles outside its area at high zoom: those count as missing.
			new MapLayer(SWISSTOPO_MAP, "swisstopo", "", LayerCategory.MAP, LayerPlace.of("CH", "LI"),
					TileSource.of("https://wmts.geo.admin.ch/1.0.0/ch.swisstopo.pixelkarte-farbe/default/current/3857/{z}/{x}/{y}.jpeg", 19,
							"© Data: swisstopo").withShortAttribution("© swisstopo").withWhiteTileAsMissing(true)
							.withBounds(new GeoBounds(45.398181, 5.140242, 48.230651, 11.47757))),
			// Plan IGN, Licence Ouverte. White around the country.
			new MapLayer(FRANCE_MAP, "Plan IGN", "", LayerCategory.MAP, LayerPlace.of("FR", "MC"),
					ign("tms/1.0.0/GEOGRAPHICALGRIDSYSTEMS.PLANIGNV2/{z}/{x}/{y}.png", 19, "© IGN – Plan IGN")),
			// Of the Istituto Geografico Militare, CC BY 4.0. White further out than zoom 6, and around the country up close.
			new MapLayer(IGM_MAP, "IGM", "", LayerCategory.MAP, LayerPlace.of("IT", "SM", "VA"),
					TileSource.of("https://igmi.esercito.difesa.it/porta-magna/wmts/xyz/?iz={z}&ix={x}&iy={y}&key=4243", 16,
							"© Istituto Geografico Militare").withShortAttribution("© IGM").withMinZoom(6).withOutline(Outline.load("italy/country"))),
			// Mapa Base of the Instituto Geográfico Nacional, CC BY 4.0. Grey or white around the country.
			new MapLayer(SPAIN_MAP, "IGN Base", "", LayerCategory.MAP, LayerPlace.of("ES"),
					spanish("ign-base", "IGNBaseTodo", "Mapa Base de España CC BY 4.0 scne.es")),
			// Land use of the Austrian cadastre, without the parcel numbers, CC BY 4.0. A WMS: empty below zoom 14.
			new MapLayer(BEV_CADASTRE, "BEV Kataster", "", LayerCategory.MAP, LayerPlace.of("AT"),
					TileSource.of("https://data.bev.gv.at/geoserver/BEVdataKAT/wms?LAYERS=DKM_NFL" + WMS_TILE, 20,
							"© BEV").withMinZoom(14).withBounds(AUSTRIA)),
			// Land cover and single objects of the Swiss and Liechtenstein cadastral survey, without the parcels, from the
			// cantons' WMS. Empty below zoom 15 and without gardens and yards below 17. Its fair use is about 55 tiles a
			// minute, so it isn't asked for any outside the two countries.
			new MapLayer(SWISS_CADASTRE, "Amtliche Vermessung", "geodienste.ch", LayerCategory.MAP, LayerPlace.of("CH", "LI"),
					TileSource.of("https://geodienste.ch/db/avc_0/deu?LAYERS=Bodenbedeckung,Einzelobjekte" + WMS_TILE, 20,
							"© Amtliche Vermessung Schweiz / FL (geodienste.ch)").withShortAttribution("© AV Schweiz / FL")
							.withMinZoom(15).withOutline(SWISS_OUTLINE)),
			// Parcels and buildings of the Polish cadastre, from the counties' servers: where one of them doesn't answer, it is
			// empty. So it is below zoom 17, and without the buildings below 18.
			new MapLayer(POLISH_CADASTRE, "Ewidencja gruntów", "geoportal.gov.pl", LayerCategory.MAP, LayerPlace.of("PL"),
					TileSource.of("https://integracja.gugik.gov.pl/cgi-bin/KrajowaIntegracjaEwidencjiGruntow?LAYERS=dzialki,budynki" + WMS_TILE, 20,
							"Źródło: GUGiK, Krajowa Integracja Ewidencji Gruntów (geoportal.gov.pl)").withShortAttribution("GUGiK (KIEG)")
							.withMinZoom(17).withOutline(POLISH_OUTLINE)),
			// Parcels with their numbers, and buildings, of the French cadastre. Only sections below zoom 16, no buildings below 17.
			new MapLayer(FRENCH_CADASTRE, "Cadastre", "", LayerCategory.MAP, LayerPlace.of("FR"),
					ign("tms/1.0.0/CADASTRALPARCELS.PARCELLAIRE_EXPRESS/{z}/{x}/{y}.png", 19, "© IGN, DGFiP – Parcellaire Express (PCI)").withMinZoom(16)),
			// Parcels and buildings, without their numbers. Italy's own has neither Trentino, which only has downloads, nor South Tyrol.
			new MapLayer(ITALIAN_CADASTRE, "Catasto", "", LayerCategory.MAP, LayerPlace.of("IT", "SM"), List.of(
					TileSource.of("https://wms.cartografia.agenziaentrate.gov.it/inspire/wms/ows01.php?LAYERS=CP.CadastralParcel,fabbricati,strade,acque"
									+ "&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&STYLES=&CRS=EPSG:6706&BBOX={latlon}&WIDTH=256&HEIGHT={height}"
									+ "&FORMAT=image/png&TRANSPARENT=TRUE", 20,
							"© Agenzia delle Entrate – Cartografia catastale").withShortAttribution("© Agenzia delle Entrate").withStampHeight(28)
							.withMinZoom(17).withOutline(Outline.load("italy/without-trentino-south-tyrol")),
					TileSource.of("https://geoservices5.civis.bz.it/geoserver/ows?LAYERS=p_bz-Cadastre:ParcelsPolygons"
									+ WMS_TILE.replace("STYLES=", "STYLES=ParcelsPolygons-Web-NoLabel"), 20,
							"Provincia autonoma di Bolzano – Alto Adige / Autonome Provinz Bozen – Südtirol").withShortAttribution("Provincia di Bolzano")
							.withMinZoom(16).withOutline(Outline.load("italy/south-tyrol")),
					sanMarino("arcgis/rest/services/Cartografia/catasto_GR", "&format=png32&transparent=true&layers=show:6,9,10,11,16,17,18")
							.withMinZoom(16))),
			// Vienna's city map (Flächen-Mehrzweckkarte), CC BY 4.0. Outside the city it is only roughly coloured in, which
			// would cover the layers below.
			new MapLayer(VIENNA_MAP, "Stadtplan Grundkarte", "", LayerCategory.MAP, new LayerPlace(List.of("AT"), "Vienna", false),
					TileSource.of("https://mapsneu.wien.gv.at/wmts/fmzk/pastell/google3857/{z}/{y}/{x}.jpeg", 19,
							"Datenquelle: Stadt Wien – data.wien.gv.at").withShortAttribution("Stadt Wien")
							.withOutline(Outline.load("vienna"))),
			// basemap.at Orthofoto, CC BY 4.0.
			new MapLayer(BASEMAP_AT, "basemap.at Orthofoto", "30 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("AT"),
					TileSource.of("https://mapsneu.wien.gv.at/basemap/bmaporthofoto30cm/normal/google3857/{z}/{y}/{x}.jpeg", 20,
							"Datenquelle: basemap.at").withWhiteAsNoData(true).withShortAttribution("basemap.at").withBounds(AUSTRIA)),
			// swisstopo SWISSIMAGE, free geodata of the Swiss Confederation. Around Switzerland and Liechtenstein, as far as
			// Innsbruck, it has a satellite image (10 m per pixel) in every zoom, which would cover the neighbours' orthophotos.
			new MapLayer(SWISSTOPO, "swisstopo SWISSIMAGE", "10 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("CH", "LI"),
					TileSource.of("https://wmts.geo.admin.ch/1.0.0/ch.swisstopo.swissimage/default/current/3857/{z}/{x}/{y}.jpeg", 20,
							"© swisstopo").withOutline(SWISS_OUTLINE)),
			// The states' own, as the one of the whole country isn't free.
			new MapLayer(GERMANY_PHOTO, "Orthofoto", "10–20 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("DE"), GERMAN_STATES),
			// Always the newest photos there are. Black around the country, and a satellite image up to zoom 11.
			new MapLayer(POLAND_PHOTO, "Ortofoto", "25 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("PL"),
					TileSource.of("https://mapy.geoportal.gov.pl/wss/service/PZGIK/ORTO/WMTS/StandardResolution?SERVICE=WMTS&VERSION=1.0.0"
									+ "&REQUEST=GetTile&LAYER=ORTOFOTOMAPA&STYLE=default&FORMAT=image/jpeg&TILEMATRIXSET=EPSG:3857"
									+ "&TILEMATRIX=EPSG:3857:{z}&TILECOL={x}&TILEROW={y}", 19, GUGIK)
							.withShortAttribution("GUGiK").withMinZoom(5).withOutline(POLISH_OUTLINE)),
			// The sharpest ones instead, even if they are older, and only where there are any. What is empty has the background
			// colour, which is see-through: by default white, as some roofs are.
			new MapLayer(POLAND_PHOTO_DETAILED, "Ortofoto", "5–10 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("PL"),
					TileSource.of("https://mapy.geoportal.gov.pl/wss/service/PZGIK/ORTO/WMS/HighResolution?LAYERS=Raster&BGCOLOR=0x010203" + WMS_TILE, 21, GUGIK)
							.withShortAttribution("GUGiK").withMinZoom(6).withOutline(POLISH_OUTLINE)),
			// Always the newest photos there are. Up to zoom 12 it is a satellite image of the whole world, then white around the country.
			new MapLayer(FRANCE_PHOTO, "Orthophoto", "20 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("FR", "MC"),
					ign("tms/1.0.0/ORTHOIMAGERY.ORTHOPHOTOS/{z}/{x}/{y}.jpeg", 19, "© IGN – BD ORTHO")),
			// The sharpest ones instead, even if they are older, and only where there are any: made for the maps of streets
			// (PCRS), and of a few cities.
			new MapLayer(FRANCE_PHOTO_DETAILED, "Orthophoto", "5–10 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("FR"), List.of(
					ignDetailed("wms-r/wms?LAYERS=PCRS.LAMB93" + WMS + "&FORMAT=image/png", "© IGN et partenaires – PCRS"),
					ignDetailed("tms/1.0.0/THR.ORTHOIMAGERY.ORTHOPHOTOS/{z}/{x}/{y}.jpeg", "© IGN – BD ORTHO"))),
			// Three years' flights over different regions, CC BY 4.0. In Basilicata only up to zoom 16.
			new MapLayer(ITALY_PHOTO, "Ortofoto AGEA", "40 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("IT", "SM", "VA"),
					List.of(italianPhotos(2022), italianPhotos(2023), italianPhotos(2024))),
			// Layer 0 is a pale band around the country.
			new MapLayer(SAN_MARINO_PHOTO, "Ortofoto 2026", "10 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("SM"),
					sanMarino("arcgis2/rest/services/Basemaps/Ortofoto_2026_WGS", "&format=jpg&layers=show:1").withMinZoom(9)),
			// Always the newest photos there are, CC BY 4.0. Up to zoom 12, and around the country, it is a satellite image.
			new MapLayer(SPAIN_PHOTO, "Ortofoto PNOA", "15–25 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("ES"),
					spanish("pnoa-ma", "OI.OrthoimageCoverage", "PNOA CC BY 4.0 scne.es")),
			// The sharpest ones instead, even if they are older, and only where there are any: of towns in Catalonia and the
			// Basque Country, and of Madrid, where its outline leaves out the older and coarser photos around it.
			new MapLayer(SPAIN_PHOTO_DETAILED, "Ortofoto", "5–10 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("ES"), List.of(
					TileSource.of("https://geoserveis.icgc.cat/servei/catalunya/orto-local/wms?LAYERS=orto-local-rgb-vigents" + WMS_TILE, 21,
							"© Institut Cartogràfic i Geològic de Catalunya (ICGC) CC BY 4.0").withShortAttribution("© ICGC")
							.withMinZoom(6).withOutline(SPANISH_OUTLINE).withBounds(new GeoBounds(40.5, 0.1, 42.9, 3.4)),
					TileSource.of("https://www.geo.euskadi.eus/WMS_ORTOARGAZKIAK?LAYERS=ORTO_VERDADERA_URBANA_2026" + WMS_TILE, 21,
							"Eusko Jaurlaritza / Gobierno Vasco. geoEuskadi").withShortAttribution("geoEuskadi")
							.withMinZoom(6).withOutline(SPANISH_OUTLINE).withBounds(new GeoBounds(42.4, -3.5, 43.5, -1.7)),
					TileSource.of("https://servpub.madrid.es/georaster/ORTOFOTOS/ORTOFOTO_MADRID/ows?LAYERS=ORTOFOTO_MADRID" + WMS_PHOTO, 21,
							"© Ayuntamiento de Madrid CC BY 4.0").withShortAttribution("© Ayto. de Madrid")
							.withMinZoom(6).withOutline(Outline.load("spain/madrid")))),
			// CC BY 4.0. Further out than zoom 14 the photos are empty, so it is a satellite image there.
			new MapLayer(PORTUGAL_PHOTO, "Ortofoto 2025", "25 cm", LayerCategory.ORTHOPHOTO, LayerPlace.of("PT"), List.of(
					TileSource.of("https://cartografia.dgterritorio.gov.pt/wms/ortos2025?LAYERS=Ortos2025-RGB" + WMS_PHOTO, 19,
							"Fonte: Direção-Geral do Território (DGT) CC BY 4.0").withShortAttribution("© DGT")
							.withMinZoom(14).withOutline(PORTUGUESE_OUTLINE),
					TileSource.of("https://ortos.dgterritorio.gov.pt/wms/ortosat2023?LAYERS=ortoSat2023-CorVerdadeira" + WMS_PHOTO, 13,
							"Fonte: Direção-Geral do Território (DGT), © Airbus DS (2023)").withShortAttribution("© DGT, Airbus DS (2023)")
							.withMinZoom(5).withLastZoom(13).withOutline(PORTUGUESE_OUTLINE))),
			// With Porto Santo and the Desertas. Transparent around them.
			new MapLayer(MADEIRA_PHOTO, "Ortofoto 2023", "10 cm", LayerCategory.ORTHOPHOTO, new LayerPlace(List.of("PT"), "Madeira", false),
					TileSource.of("https://irig-sig.madeira.gov.pt/ows/pg/qwc_config/DIR_orto_mosaico?LAYERS=Ortos" + WMS_TILE, 21,
							"Direção Regional do Ordenamento do Território (DROTe), Madeira").withShortAttribution("DROTe")
							.withMinZoom(6).withBounds(new GeoBounds(32.38, -17.29, 33.14, -16.26))),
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
							.withShortAttribution("Sentinel-2 cloudless by EOX")));

	/**
	 * An orthophoto of a state, canton or city, cut to it: around it many servers send white or black, which would cover
	 * the layers below, and further out than zoom 9 some send nothing else.
	 */
	private static MapLayer regionalPhoto(String id, String name, String description, String country, String area, Outline outline,
			TileSource source) {
		return new MapLayer(id, name, description, LayerCategory.ORTHOPHOTO, new LayerPlace(List.of(country), area, false),
				source.withOutline(outline).withMinZoom(9));
	}

	/** Further out than zoom 6, Hesse and Saxony send only white. */
	private static TileSource germanState(String outline, String url, int maxZoom, String attribution) {
		return TileSource.of(url, maxZoom, attribution).withOutline(Outline.load("germany/" + outline)).withMinZoom(6);
	}

	/** One of the French national mapping agency's, Licence Ouverte. */
	private static TileSource ign(String path, int maxZoom, String attribution) {
		return TileSource.of("https://data.geopf.fr/" + path, maxZoom, attribution).withShortAttribution("© IGN").withOutline(FRENCH_OUTLINE);
	}

	private static TileSource ignDetailed(String path, String attribution) {
		return ign(path, 21, attribution).withWhiteAsNoData(true).withMinZoom(6).withBounds(METROPOLITAN_FRANCE);
	}

	private static TileSource italianPhotos(int year) {
		return TileSource.of("https://geoportale.agea.gov.it/image/rest/services/AgEA/Ortofoto_AgEA_" + year + "/ImageServer/tile/{z}/{y}/{x}", 18,
				"© AGEA – Agenzia per le Erogazioni in Agricoltura").withShortAttribution("© AGEA").withMinZoom(5)
				.withOutline(Outline.load("italy/photos-" + year));
	}

	/** One of the land registry's ArcGIS services. */
	private static TileSource sanMarino(String service, String options) {
		return TileSource.of("https://mappeonline.pa.sm/" + service
						+ "/MapServer/export?bbox={bbox}&bboxSR=3857&imageSR=3857&size=256,256&dpi=96&f=image" + options, 20,
				"© Repubblica di San Marino, Ufficio Tecnico del Catasto e Cartografia").withShortAttribution("© UTCC San Marino")
				.withOutline(SAN_MARINO_OUTLINE);
	}

	private static TileSource spanish(String service, String layer, String attribution) {
		return TileSource.of("https://www.ign.es/wmts/" + service + "?SERVICE=WMTS&VERSION=1.0.0&REQUEST=GetTile&LAYER=" + layer
						+ "&STYLE=default&FORMAT=image/jpeg&TILEMATRIXSET=GoogleMapsCompatible&TILEMATRIX={z}&TILECOL={x}&TILEROW={y}", 20, attribution)
				.withShortAttribution("scne.es").withOutline(SPANISH_OUTLINE);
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
							.withWhiteTileAsMissing(custom.whiteTileIsMissing).withBounds(bounds)));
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
