package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.projection.GeoPos;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * A dataset the map can show as one of its layers. {@link LayerLabel} is what the lists call it.
 *
 * @param id          stable identifier, stored in the config
 * @param name        what the dataset is called by those who make it ("OpenStreetMap", "swisstopo SWISSIMAGE"), not where it is
 * @param description what else is worth knowing to choose it, e.g. its resolution ("10 cm"); may be empty
 * @param category    what it shows
 * @param place       where it has imagery
 * @param sources     where the tiles come from: one for all of it, or one for each part of it. Where they overlap, the first is on top
 */
public record MapLayer(String id, String name, String description, LayerCategory category, LayerPlace place, List<TileSource> sources) {

	public MapLayer(String id, String name, String description, LayerCategory category, LayerPlace place, TileSource source) {
		this(id, name, description, category, place, List.of(source));
	}

	/** The source that has the imagery at a place. One that is cut to an outline ends exactly there. */
	public Optional<TileSource> sourceAt(GeoPos pos) {
		return this.sources.stream().filter(source -> source.contains(pos)
				&& (source.outline() != null || this.inCountries(code -> Countries.covers(code, pos)))).findFirst();
	}

	/** Whether the layer has imagery no further from a place than a distance in km. */
	public boolean isWithin(GeoPos pos, double km) {
		return this.sources.stream().anyMatch(source -> source.isWithin(pos, km))
				&& this.inCountries(code -> Countries.isWithin(code, pos, km));
	}

	/** How far a place is from what limits the layer's sources, in km; 0 inside, or if nothing does. */
	public double limitsDistance(GeoPos pos) {
		return this.sources.stream().mapToDouble(source -> source.distance(pos)).min().orElse(0);
	}

	/** Whether the layer has imagery in an area. */
	public boolean touches(GeoBounds area) {
		return this.sources.stream().anyMatch(source -> source.touches(area))
				&& this.inCountries(code -> Countries.touches(code, area));
	}

	/** Whether something is true for one of the layer's countries, or it isn't of any. */
	private boolean inCountries(Predicate<String> condition) {
		return this.place.countries().isEmpty() || this.place.countries().stream().anyMatch(condition);
	}

	/** The zoom of a small picture of it that makes it easy to tell what kind of map or image it is: streets, houses, or a whole town. */
	public int pictureZoom(TileSource source) {
		int zoom = switch (this.category) {
			case MAP, OTHER -> 15;
			case ORTHOPHOTO -> 17;
			case SATELLITE -> 13;
		};
		return Math.clamp(zoom, source.minZoom(), source.maxZoom());
	}
}
