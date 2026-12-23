package com.alpsbte.pantograph.projection;

import net.buildtheearth.terracore.geo.projection.GeographicProjection;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.buildtheearth.terracore.geo.projection.dymaxion.BTEDymaxionProjection;

/**
 * Minecraft X/Z ↔ WGS84, exactly as TerraPlusMinus maps them:
 * {@code offset(terrain_offset.x, terrain_offset.z) → scale(7318261.522857145) → flip vertical → BTE conformal dymaxion}.
 * The dymaxion projection itself comes from terracore. Projection x is Minecraft X, projection y is Minecraft Z. One block is roughly one metre.
 *
 * <p>Instances are immutable and thread-safe.
 */
public final class BteProjection {

	/** The scale of the BTE generator settings ({@code bte_generator_settings.json5}). */
	public static final double SCALE = 7318261.522857145;

	private static final GeographicProjection DYMAXION = new BTEDymaxionProjection();

	private final ProjectionSettings settings;

	public BteProjection(ProjectionSettings settings) {
		this.settings = settings;
	}

	public ProjectionSettings settings() {
		return this.settings;
	}

	/** Minecraft X/Z → lat/lon. */
	public GeoPos toGeo(double x, double z) throws OutOfProjectionBoundsException {
		double px = (x - this.settings.xOffset()) / SCALE;
		double py = -((z - this.settings.zOffset()) / SCALE);
		double[] lonLat = DYMAXION.toGeo(px, py);
		return new GeoPos(lonLat[1], lonLat[0]);
	}

	/** Where a square of blocks is: its corner at x/z, and the ones {@code size} further along X and along Z. */
	public GeoPos[] corners(double x, double z, double size) throws OutOfProjectionBoundsException {
		return new GeoPos[] {this.toGeo(x, z), this.toGeo(x + size, z), this.toGeo(x, z + size)};
	}

	/** lat/lon → Minecraft {X, Z}. */
	public double[] fromGeo(GeoPos pos) throws OutOfProjectionBoundsException {
		// terracore's own range check lets NaN through.
		if (Double.isNaN(pos.lat()) || Double.isNaN(pos.lon())) {
			throw OutOfProjectionBoundsException.get();
		}
		double[] p = DYMAXION.fromGeo(pos.lon(), pos.lat());
		double x = p[0] * SCALE + this.settings.xOffset();
		double z = -p[1] * SCALE + this.settings.zOffset();
		return new double[] {x, z};
	}
}
