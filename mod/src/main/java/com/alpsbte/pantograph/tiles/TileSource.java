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
 * @param whiteIsNoData whether near-white pixels mean "no imagery here" and are made transparent, so the
 *                      layers below show through (national orthophotos pad their low zooms with white)
 * @param shortAttribution credit for small maps like the minimap
 * @param whiteTileIsMissing whether a completely white tile means "no tile here", so the layers below are
 *                      shown instead (maps that return white tiles outside their area; unlike
 *                      {@code whiteIsNoData}, white inside a tile stays, as it is part of the map)
 * @param outline   what the imagery is cut to, or null: for sources that fill up the area around theirs with
 *                      something else, which would cover the layers below
 */
public record TileSource(String urlTemplate, int maxZoom, String attribution, String id, boolean whiteIsNoData,
		String shortAttribution, boolean whiteTileIsMissing, Outline outline) {

	public static final int TILE_SIZE = 256;

	public static TileSource of(String urlTemplate, int maxZoom, String attribution) {
		return new TileSource(urlTemplate, maxZoom, attribution, idFor(urlTemplate), false, attribution, false, null);
	}

	public TileSource withWhiteAsNoData(boolean whiteIsNoData) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.id, whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, this.outline);
	}

	public TileSource withShortAttribution(String shortAttribution) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.id, this.whiteIsNoData,
				shortAttribution == null || shortAttribution.isBlank() ? this.attribution : shortAttribution, this.whiteTileIsMissing,
				this.outline);
	}

	public TileSource withWhiteTileAsMissing(boolean whiteTileIsMissing) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.id, this.whiteIsNoData, this.shortAttribution,
				whiteTileIsMissing, this.outline);
	}

	public TileSource withOutline(Outline outline) {
		return new TileSource(this.urlTemplate, this.maxZoom, this.attribution, this.id, this.whiteIsNoData, this.shortAttribution,
				this.whiteTileIsMissing, outline);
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
