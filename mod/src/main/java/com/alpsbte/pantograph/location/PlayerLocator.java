package com.alpsbte.pantograph.location;

import com.alpsbte.pantograph.projection.BteProjection;
import com.alpsbte.pantograph.projection.GeoPos;
import java.util.Optional;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Where an entity is on Earth, and which way it faces. */
public final class PlayerLocator {

	/** Distance in blocks to the second point used for the heading. */
	private static final double HEADING_PROBE = 10;

	private PlayerLocator() {}

	/**
	 * @param pos       real-world position
	 * @param heading   true heading in degrees clockwise from north, or NaN if it couldn't be computed
	 * @param elevation real-world height in metres (Minecraft Y minus the world's offset), or NaN if unknown
	 */
	public record Fix(GeoPos pos, double heading, double elevation) {}

	/**
	 * @param tickProgress progress through the current tick (0..1) to interpolate with, e.g.
	 *                     {@code DeltaTracker.getGameTimeDeltaPartialTick(true)}
	 */
	public static Optional<Fix> locate(Entity entity, float tickProgress) {
		if (!ProjectionContext.available()) {
			return Optional.empty();
		}
		// Not getX(double)/getZ(double): those return a point on the hitbox (x + width * factor).
		Vec3 pos = entity.getPosition(tickProgress);
		return locate(ProjectionContext.projection(), pos.x, pos.z, entity.getYRot(tickProgress))
				.map(fix -> new Fix(fix.pos(), fix.heading(), pos.y - ProjectionContext.yOffset()));
	}

	/**
	 * The BTE projection rotates north differently in every region, so the heading is the bearing from
	 * the player to a point a few blocks ahead, both projected.
	 */
	public static Optional<Fix> locate(BteProjection projection, double x, double z, float yRot) {
		GeoPos pos;
		try {
			pos = projection.toGeo(x, z);
		} catch (OutOfProjectionBoundsException e) {
			return Optional.empty();
		}

		// Minecraft yaw: 0 faces +Z, 90 faces -X.
		double yaw = Math.toRadians(yRot);
		double dx = -Math.sin(yaw) * HEADING_PROBE;
		double dz = Math.cos(yaw) * HEADING_PROBE;

		double heading = Double.NaN;
		try {
			heading = bearing(pos, projection.toGeo(x + dx, z + dz));
		} catch (OutOfProjectionBoundsException ahead) {
			try {
				heading = (bearing(pos, projection.toGeo(x - dx, z - dz)) + 180) % 360;
			} catch (OutOfProjectionBoundsException behind) {
				// Right at a projection edge in both directions: no heading.
			}
		}
		return Optional.of(new Fix(pos, heading, Double.NaN));
	}

	/** Initial great-circle bearing from {@code a} to {@code b}, degrees clockwise from north in [0, 360). */
	public static double bearing(GeoPos a, GeoPos b) {
		double phi1 = Math.toRadians(a.lat());
		double phi2 = Math.toRadians(b.lat());
		double dLambda = Math.toRadians(b.lon() - a.lon());
		double y = Math.sin(dLambda) * Math.cos(phi2);
		double x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLambda);
		double deg = Math.toDegrees(Math.atan2(y, x));
		return (deg + 360) % 360;
	}
}
