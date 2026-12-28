package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.projection.GeoPos;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A raster XYZ tile server (256 px Web Mercator tiles), or a server that is asked for the area of the same tiles.
 *
 * @param urlTemplate URL with {z}, {x} and {y}, or one with {bbox} (in EPSG:3857), like a WMS's GetMap. {z-5} if the server
 *                    calls zoom 5 its zoom 0
 * @param maxZoom     deepest zoom the server has
 * @param attribution credit shown on the map
 * @param whiteIsNoData whether near-white pixels mean "no imagery here" and are made transparent, so the
 *                      layers below show through (national orthophotos pad their low zooms with white)
 * @param shortAttribution credit for where there is little room, like on the minimap
 * @param whiteTileIsMissing whether a completely white tile means "no tile here", so the layers below are
 *                      shown instead (maps that return white tiles outside their area; unlike
 *                      {@code whiteIsNoData}, white inside a tile stays, as it is part of the map)
 * @param outline   what the imagery is cut to, or null: for sources that fill up the area around theirs with
 *                      something else, which would cover the layers below
 * @param minZoom   first zoom the server has something at. A WMS answers further out too, with empty images
 * @param lastZoom  last zoom it is shown at, for one that only stands in for another further out. Unlike after {@code maxZoom}, it isn't scaled up
 * @param bounds    area the source covers, by default the outline's, or null for the whole world. No tiles are requested outside it
 */
public record TileSource(String urlTemplate, int maxZoom, String attribution, boolean whiteIsNoData,
		String shortAttribution, boolean whiteTileIsMissing, Outline outline, int minZoom, int lastZoom, GeoBounds bounds) {

	public static final int TILE_SIZE = 256;

	private static final Pattern LATER_ZOOM = Pattern.compile("\\{z-(\\d+)}");

	public static TileSource of(String urlTemplate, int maxZoom, String attribution) {
		return new TileSource(urlTemplate, maxZoom, attribution, false, attribution, false, null, 0, Integer.MAX_VALUE, null);
	}

	public TileSource withWhiteAsNoData(boolean whiteIsNoData) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, this.outline, this.minZoom, this.lastZoom, this.bounds);
	}

	public TileSource withShortAttribution(String shortAttribution) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData,
				shortAttribution == null || shortAttribution.isBlank() ? this.attribution : shortAttribution, this.whiteTileIsMissing,
				this.outline, this.minZoom, this.lastZoom, this.bounds);
	}

	public TileSource withWhiteTileAsMissing(boolean whiteTileIsMissing) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData, this.shortAttribution,
				whiteTileIsMissing, this.outline, this.minZoom, this.lastZoom, this.bounds);
	}

	public TileSource withOutline(Outline outline) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, outline, this.minZoom, this.lastZoom, this.bounds);
	}

	public TileSource withMinZoom(int minZoom) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, this.outline, minZoom, this.lastZoom, this.bounds);
	}

	public TileSource withLastZoom(int lastZoom) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, this.outline, this.minZoom, lastZoom, this.bounds);
	}

	public TileSource withBounds(GeoBounds bounds) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, this.outline, this.minZoom, this.lastZoom, bounds);
	}

	@Override
	public GeoBounds bounds() {
		return this.bounds == null && this.outline != null ? this.outline.bounds() : this.bounds;
	}

	/** Whether the tile has any imagery. */
	public boolean covers(TileKey key) {
		return key.z() >= this.minZoom && key.z() <= this.lastZoom
				&& (this.outline == null || this.outline.touches(key))
				&& (this.bounds == null || this.bounds.intersects(GeoBounds.ofTile(key)));
	}

	public boolean contains(GeoPos pos) {
		return (this.bounds() == null || this.bounds().contains(pos)) && (this.outline == null || this.outline.contains(pos));
	}

	public boolean isWithin(GeoPos pos, double km) {
		return (this.bounds() == null || this.bounds().distance(pos) <= km) && (this.outline == null || this.outline.isWithin(pos, km));
	}

	/** How far a place is from the bounds and the outline, in km; 0 inside, or if there are none. */
	public double distance(GeoPos pos) {
		return Math.max(this.outline == null ? 0 : this.outline.distance(pos, Double.POSITIVE_INFINITY),
				this.bounds == null ? 0 : this.bounds.distance(pos));
	}

	public boolean touches(GeoBounds area) {
		return (this.bounds() == null || this.bounds().intersects(area)) && (this.outline == null || this.outline.touches(area));
	}

	public URI uri(TileKey key) {
		return URI.create(LATER_ZOOM.matcher(this.urlTemplate)
				.replaceAll(first -> Integer.toString(key.z() - Integer.parseInt(first.group(1))))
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

	/** Folder-name safe identifier: host name plus a short hash of the template, e.g. {@code tile.openstreetmap.org-3f2a9c1b}. */
	public String id() {
		String host;
		try {
			host = this.uri(new TileKey(0, 0, 0)).getHost();
		} catch (IllegalArgumentException e) {
			host = null;
		}
		if (host == null) {
			host = "tiles";
		}
		String safeHost = host.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(this.urlTemplate.getBytes(StandardCharsets.UTF_8));
			return safeHost + "-" + HexFormat.of().formatHex(hash, 0, 4);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
