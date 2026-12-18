package com.alpsbte.pantograph.projection;

/**
 * The per-server part of the BTE projection: TerraPlusMinus' {@code terrain_offset.x} and
 * {@code terrain_offset.z}. The vertical offset doesn't change lat/lon, so it isn't here.
 */
public record ProjectionSettings(double xOffset, double zOffset) {

	/** The BTE standard: no offset. */
	public static final ProjectionSettings DEFAULT = new ProjectionSettings(0, 0);
}
