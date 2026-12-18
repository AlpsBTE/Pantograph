package com.alpsbte.pantograph.tiles;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * A raster XYZ tile server (256 px Web Mercator tiles).
 *
 * @param urlTemplate URL with {z}, {x} and {y}
 * @param maxZoom     deepest zoom the server has
 * @param attribution credit shown on the map
 * @param id          folder and texture-name safe identifier, derived from the URL
 * @param whiteIsNoData whether near-white pixels mean "no imagery here" and are made transparent, so a
 *                      fallback layer shows through (national orthophotos pad their low zooms with white)
 * @param shortAttribution credit for small maps like the minimap
 * @param whiteTileIsMissing whether a completely white tile means "no tile here", so the fallback layer is
 *                      shown instead (maps that return white tiles outside their area; unlike
 *                      {@code whiteIsNoData}, white inside a tile stays, as it is part of the map)
 */
public record TileSource(String urlTemplate, int maxZoom, String attribution, String id, boolean whiteIsNoData,
		String shortAttribution, boolean whiteTileIsMissing) {

	public static final int TILE_SIZE = 256;

	public static TileSource of(String urlTemplate, int maxZoom, String attribution) {
		return new TileSource(urlTemplate, maxZoom, attribution, idFor(urlTemplate), false, attribution, false);
	}

	public TileSource withWhiteAsNoData(boolean whiteIsNoData) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.id, whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing);
	}

	public TileSource withShortAttribution(String shortAttribution) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.id, this.whiteIsNoData,
				shortAttribution == null || shortAttribution.isBlank() ? this.attribution : shortAttribution, this.whiteTileIsMissing);
	}

	public TileSource withWhiteTileAsMissing(boolean whiteTileIsMissing) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.id, this.whiteIsNoData, this.shortAttribution,
				whiteTileIsMissing);
	}

	public URI uri(TileKey key) {
		return URI.create(this.urlTemplate
				.replace("{z}", Integer.toString(key.z()))
				.replace("{x}", Integer.toString(key.x()))
				.replace("{y}", Integer.toString(key.y())));
	}

	/** Host name plus a short hash of the template, e.g. {@code tile.openstreetmap.org-3f2a9c1b}. */
	static String idFor(String urlTemplate) {
		String host;
		try {
			host = URI.create(urlTemplate.replace("{z}", "0").replace("{x}", "0").replace("{y}", "0")).getHost();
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
