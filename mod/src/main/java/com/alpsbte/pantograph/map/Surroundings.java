package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.tiles.GeoBounds;
import com.alpsbte.pantograph.tiles.LayerGroups;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.tiles.MapLayers;
import com.alpsbte.pantograph.tiles.TileSource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the lists of layers go by: where the player is, for the layers near them and their pictures, and what is on screen,
 * for those that have something to show there. Moving the map doesn't change what is near.
 */
public final class Surroundings {

	/** Often enough to follow the player and the map, without sorting the layers in every frame. */
	private static final long STEP_NANOS = 100_000_000L;

	private GeoPos place = new GeoPos(0, 0);
	private GeoBounds area = new GeoBounds(0, 0, 0, 0);
	private long steppedAt = 0;
	/** Per layer id, what {@link #shows} and {@link #sourcesHere} have answered. */
	private final Map<String, Boolean> shown = new HashMap<>();
	private final Map<String, List<TileSource>> covering = new HashMap<>();

	private MapLayers layers = null;
	private List<String> favorites = List.of();
	private List<LayerGroups.Group> groups = null;

	/** Call every frame, with what is on screen and where the player is; without that, the centre of the map stands in. */
	void update(MapView view, Optional<GeoPos> player) {
		long now = System.nanoTime();
		if (this.steppedAt != 0 && now - this.steppedAt < STEP_NANOS) {
			return;
		}
		this.steppedAt = now;
		GeoBounds area = areaOf(view);
		if (!area.equals(this.area)) {
			this.area = area;
			this.shown.clear();
		}
		GeoPos place = player.orElseGet(() -> view.fromScreen(view.width() / 2, view.height() / 2));
		if (!place.equals(this.place)) {
			this.place = place;
			this.covering.clear();
			this.groups = null;
		}
	}

	private static GeoBounds areaOf(MapView view) {
		GeoPos topLeft = view.fromScreen(0, 0);
		GeoPos bottomRight = view.fromScreen(view.width(), view.height());
		// All around, or across the 180th meridian.
		boolean around = view.width() >= view.worldSize() || topLeft.lon() >= bottomRight.lon();
		return new GeoBounds(bottomRight.lat(), around ? -180 : topLeft.lon(), topLeft.lat(), around ? 180 : bottomRight.lon());
	}

	/** Where the player is. */
	public GeoPos place() {
		return this.place;
	}

	/** Whether the layer has imagery in the part of the world that is on screen. */
	public boolean shows(MapLayer layer) {
		return this.shown.computeIfAbsent(layer.id(), id -> layer.touches(this.area));
	}

	/** The layer's sources that may have imagery where the player is, the topmost first. */
	public List<TileSource> sourcesHere(MapLayer layer) {
		return this.covering.computeIfAbsent(layer.id(), id -> layer.sourcesAt(this.place));
	}

	/** All the layers there are, by place. */
	public List<LayerGroups.Group> groups() {
		if (this.groups == null || this.layers != Pantograph.layers() || !this.favorites.equals(Pantograph.config().favoriteLayers)) {
			this.layers = Pantograph.layers();
			this.favorites = List.copyOf(Pantograph.config().favoriteLayers);
			this.groups = LayerGroups.around(this.place, this.layers.all(), this.favorites);
		}
		return this.groups;
	}
}
