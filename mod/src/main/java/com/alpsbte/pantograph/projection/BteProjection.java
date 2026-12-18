package com.alpsbte.pantograph.projection;

/**
 * Minecraft X/Z ↔ WGS84, exactly as TerraPlusMinus maps them:
 * {@code offset(terrain_offset.x, terrain_offset.z) → scale(7318261.522857145) → flip vertical → BTE conformal dymaxion}.
 * Projection x is Minecraft X, projection y is Minecraft Z. One block is roughly one metre.
 *
 * <p>Instances are immutable and thread-safe.
 */
public final class BteProjection {

	/** The scale of the BTE generator settings ({@code bte_generator_settings.json5}). */
	public static final double SCALE = 7318261.522857145;

	private static final BteDymaxionProjection DYMAXION = new BteDymaxionProjection();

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

	/** lat/lon → Minecraft {X, Z}. */
	public double[] fromGeo(GeoPos pos) throws OutOfProjectionBoundsException {
		double[] p = DYMAXION.fromGeo(pos.lon(), pos.lat());
		double x = p[0] * SCALE + this.settings.xOffset();
		double z = -p[1] * SCALE + this.settings.zOffset();
		return new double[] {x, z};
	}
}
