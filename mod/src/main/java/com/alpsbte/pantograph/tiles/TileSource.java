package com.alpsbte.pantograph.tiles;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * A raster XYZ tile server (256 px Web Mercator tiles), or a server that is asked for the area of the same tiles.
 *
 * @param urlTemplate URL with {z}, {x} and {y}, or one with {bbox} (in EPSG:3857), like a WMS's GetMap
 * @param maxZoom     deepest zoom the server has
 * @param attribution credit shown on the map
 * @param whiteIsNoData whether near-white pixels mean "no imagery here" and are made transparent, so the
 *                      layers below show through (national orthophotos pad their low zooms with white)
 * @param shortAttribution credit for small maps like the minimap
 * @param whiteTileIsMissing whether a completely white tile means "no tile here", so the layers below are
 *                      shown instead (maps that return white tiles outside their area; unlike
 *                      {@code whiteIsNoData}, white inside a tile stays, as it is part of the map)
 * @param outline   what the imagery is cut to, or null: for sources that fill up the area around theirs with
 *                      something else, which would cover the layers below
 * @param minZoom   first zoom the server has something at. A WMS answers further out too, with empty images
 */
public record TileSource(String urlTemplate, int maxZoom, String attribution, boolean whiteIsNoData,
		String shortAttribution, boolean whiteTileIsMissing, Outline outline, int minZoom) {

	public static final int TILE_SIZE = 256;

	public static TileSource of(String urlTemplate, int maxZoom, String attribution) {
		return new TileSource(urlTemplate, maxZoom, attribution, false, attribution, false, null, 0);
	}

	public TileSource withWhiteAsNoData(boolean whiteIsNoData) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, this.outline, this.minZoom);
	}

	public TileSource withShortAttribution(String shortAttribution) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData,
				shortAttribution == null || shortAttribution.isBlank() ? this.attribution : shortAttribution, this.whiteTileIsMissing,
				this.outline, this.minZoom);
	}

	public TileSource withWhiteTileAsMissing(boolean whiteTileIsMissing) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData, this.shortAttribution,
				whiteTileIsMissing, this.outline, this.minZoom);
	}

	public TileSource withOutline(Outline outline) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, outline, this.minZoom);
	}

	public TileSource withMinZoom(int minZoom) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, this.outline, minZoom);
	}

	public URI uri(TileKey key) {
		return uri(this.urlTemplate, key);
	}

	private static URI uri(String urlTemplate, TileKey key) {
		return URI.create(urlTemplate
				.replace("{z}", Integer.toString(key.z()))
				.replace("{x}", Integer.toString(key.x()))
				.replace("{y}", Integer.toString(key.y()))
				.replace("{bbox}", bbox(key)));
	}

	/** The tile's west, south, east and north edge in EPSG:3857, as a WMS wants them. */
	private static String bbox(TileKey key) {
		double size = Mercator.WORLD_METRES / TileKey.tilesPerSide(key.z());
		double west = key.x() * size - Mercator.WORLD_METRES / 2;
		double north = Mercator.WORLD_METRES / 2 - key.y() * size;
		return String.format(Locale.ROOT, "%.3f,%.3f,%.3f,%.3f", west, north - size, west + size, north);
	}

	/** Folder-name safe identifier, derived from the URL. */
	public String id() {
		return idFor(this.urlTemplate);
	}

	/** Host name plus a short hash of the template, e.g. {@code tile.openstreetmap.org-3f2a9c1b}. */
	static String idFor(String urlTemplate) {
		String host;
		try {
			host = uri(urlTemplate, new TileKey(0, 0, 0)).getHost();
		} catch (IllegalArgumentException e) {
			host = null;
		}
		if (host == null) {
			host = "tiles";
		}
		String safeHost = host.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(urlTemplate.getBytes(StandardCharsets.UTF_8));
			return safeHost + "-" + HexFormat.of().formatHex(hash, 0, 4);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
