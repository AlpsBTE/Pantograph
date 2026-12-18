package com.alpsbte.pantograph.tiles;

/**
 * A selectable map layer.
 *
 * @param id       stable identifier, stored in the config as the selected layer
 * @param name     shown in the layer list
 * @param description second line in the layer list (source, coverage), may be empty
 * @param source   where the tiles come from
 * @param bounds   area the source covers, or null for the whole world. No tiles are requested outside it
 * @param fallback id of the layer drawn outside {@code bounds}, or null for none
 */
public record MapLayer(String id, String name, String description, TileSource source, GeoBounds bounds, String fallback) {

	/** Whether the tile has any imagery in this layer. */
	public boolean covers(TileKey key) {
		return this.bounds == null || this.bounds.intersects(GeoBounds.ofTile(key));
	}

	/** Whether the tile is completely inside this layer's coverage. */
	public boolean coversFully(TileKey key) {
		return this.bounds == null || this.bounds.contains(GeoBounds.ofTile(key));
	}
}
