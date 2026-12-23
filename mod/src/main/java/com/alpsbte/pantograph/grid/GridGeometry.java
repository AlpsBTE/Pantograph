package com.alpsbte.pantograph.grid;

import com.alpsbte.pantograph.map.MapView;
import com.alpsbte.pantograph.projection.BteProjection;
import com.alpsbte.pantograph.projection.GeoPos;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import java.util.Optional;

/**
 * Where Minecraft blocks are on the map, around the view's center: an affine transform from block
 * coordinates to view pixels. Pure math, no Minecraft classes.
 *
 * <p>The BTE projection turns and stretches Minecraft's axes differently in every region, so the grid
 * is neither axis-aligned nor square on a Web Mercator map. Both projections are conformal, so over
 * a screen's worth of area a linear transform, fitted at the center, is very close to exact.
 *
 * @param originX, originZ a chunk corner near the view's center, in blocks
 * @param x0, y0           view pixel position of that corner
 * @param exX, exY         view pixels per block along Minecraft X
 * @param ezX, ezY         view pixels per block along Minecraft Z
 */
public record GridGeometry(long originX, long originZ, double x0, double y0, double exX, double exY, double ezX, double ezY) {

	public static final int CHUNK = 16;

	/** The transform around the view's center, or empty if the center is outside the projection. */
	public static Optional<GridGeometry> at(MapView view, BteProjection projection) {
		try {
			double[] center = projection.fromGeo(view.center());
			long originX = chunkCorner(center[0]);
			long originZ = chunkCorner(center[1]);
			GeoPos[] corners = projection.corners(originX, originZ, CHUNK);
			double[] p0 = view.toScreen(corners[0]);
			double[] px = view.toScreen(corners[1]);
			double[] pz = view.toScreen(corners[2]);
			return Optional.of(new GridGeometry(originX, originZ, p0[0], p0[1],
					(px[0] - p0[0]) / CHUNK, (px[1] - p0[1]) / CHUNK, (pz[0] - p0[0]) / CHUNK, (pz[1] - p0[1]) / CHUNK));
		} catch (OutOfProjectionBoundsException e) {
			return Optional.empty();
		}
	}

	/** The first block of the chunk a coordinate is in. */
	public static long chunkCorner(double block) {
		return Math.floorDiv((long) Math.floor(block), CHUNK) * CHUNK;
	}

	/** Exact view position of a block coordinate (through both projections). */
	static double[] screen(MapView view, BteProjection projection, double x, double z) throws OutOfProjectionBoundsException {
		GeoPos pos = projection.toGeo(x, z);
		return view.toScreen(pos);
	}

	/** View pixels per block (along X; Z is the same within rounding, the projections being conformal). */
	public double pixelsPerBlock() {
		return Math.hypot(this.exX, this.exY);
	}

	/** View position of blocks {@code dx}, {@code dz} from the origin, by the transform. */
	public double[] toScreen(double dx, double dz) {
		return new double[] {this.x0 + dx * this.exX + dz * this.ezX, this.y0 + dx * this.exY + dz * this.ezY};
	}

	/** Blocks from the origin {dx, dz} at a view position: the inverse transform. */
	public double[] toBlocks(double screenX, double screenY) {
		double det = this.exX * this.ezY - this.ezX * this.exY;
		double sx = screenX - this.x0;
		double sy = screenY - this.y0;
		return new double[] {(sx * this.ezY - sy * this.ezX) / det, (sy * this.exX - sx * this.exY) / det};
	}

	/**
	 * The block range (from the origin) that a view rectangle covers, by the inverse transform of its corners:
	 * {minX, maxX, minZ, maxZ}.
	 *
	 * @param clip {left, top, right, bottom} in view coordinates
	 */
	public double[] visibleBlocks(double[] clip) {
		double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		for (double[] corner : new double[][] {{clip[0], clip[1]}, {clip[2], clip[1]}, {clip[0], clip[3]}, {clip[2], clip[3]}}) {
			double[] blocks = this.toBlocks(corner[0], corner[1]);
			minX = Math.min(minX, blocks[0]);
			maxX = Math.max(maxX, blocks[0]);
			minZ = Math.min(minZ, blocks[1]);
			maxZ = Math.max(maxZ, blocks[1]);
		}
		return new double[] {minX, maxX, minZ, maxZ};
	}
}
