package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.projection.GeoPos;
import java.util.function.Predicate;

/**
 * A dataset the map can show as one of its layers. {@link LayerLabel} is what the lists call it.
 *
 * @param id          stable identifier, stored in the config
 * @param name        what the dataset is called by those who make it ("OpenStreetMap", "swisstopo SWISSIMAGE"), not where it is
 * @param description what else is worth knowing to choose it, e.g. its resolution ("10 cm"); may be empty
 * @param category    what it shows
 * @param place       where it has imagery
 * @param source      where the tiles come from
 * @param bounds      area the source covers, or null for its outline's, or else the whole world. No tiles are requested outside it
 */
public record MapLayer(String id, String name, String description, LayerCategory category, LayerPlace place, TileSource source,
		GeoBounds bounds) {

	public MapLayer {
		if (bounds == null && source.outline() != null) {
			bounds = source.outline().bounds();
		}
	}

	/** Whether the tile has any imagery in this layer. */
	public boolean covers(TileKey key) {
		return key.z() >= this.source.minZoom()
				&& (this.bounds == null || this.bounds.intersects(GeoBounds.ofTile(key)))
				&& (this.source.outline() == null || this.source.outline().touches(key));
	}

	/** Whether the layer has imagery at a place. One that is cut to an outline ends exactly there. */
	public boolean covers(GeoPos pos) {
		return (this.bounds == null || this.bounds.contains(pos))
				&& (this.source.outline() == null ? this.inCountries(code -> Countries.covers(code, pos)) : this.source.outline().contains(pos));
	}

	/** Whether the layer has imagery no further from a place than a distance in km. */
	public boolean isWithin(GeoPos pos, double km) {
		return (this.bounds == null || this.bounds.distance(pos) <= km)
				&& (this.source.outline() == null || this.source.outline().isWithin(pos, km))
				&& this.inCountries(code -> Countries.isWithin(code, pos, km));
	}

	/** How far a place is from the layer's bounds and outline, in km; 0 inside, or if it has none. */
	public double limitsDistance(GeoPos pos) {
		double outline = this.source.outline() == null ? 0 : this.source.outline().distance(pos, Double.POSITIVE_INFINITY);
		return Math.max(outline, this.bounds == null ? 0 : this.bounds.distance(pos));
	}

	/** Whether the layer has imagery in an area. */
	public boolean touches(GeoBounds area) {
		return (this.bounds == null || this.bounds.intersects(area))
				&& (this.source.outline() == null || this.source.outline().touches(area))
				&& this.inCountries(code -> Countries.touches(code, area));
	}

	/** Whether something is true for one of the layer's countries, or it isn't of any. */
	private boolean inCountries(Predicate<String> condition) {
		return this.place.countries().isEmpty() || this.place.countries().stream().anyMatch(condition);
	}

	/** The zoom of a small picture of it that makes it easy to tell what kind of map or image it is: streets, houses, or a whole town. */
	public int pictureZoom() {
		int zoom = switch (this.category) {
			case MAP, OTHER -> 15;
			case ORTHOPHOTO -> 17;
			case SATELLITE -> 13;
		};
		return Math.clamp(zoom, this.source.minZoom(), this.source.maxZoom());
	}
}
