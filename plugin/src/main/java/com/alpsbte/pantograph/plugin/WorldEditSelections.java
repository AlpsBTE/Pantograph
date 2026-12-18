package com.alpsbte.pantograph.plugin;

import com.alpsbte.pantograph.protocol.Message;
import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extension.platform.permission.ActorSelectorLimits;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.RegionSelector;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import com.alpsbte.pantograph.protocol.PantographProtocol;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.Vector2;
import com.sk89q.worldedit.math.Vector3;
import com.sk89q.worldedit.regions.ConvexPolyhedralRegion;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.CylinderRegion;
import com.sk89q.worldedit.regions.EllipsoidRegion;
import com.sk89q.worldedit.regions.Polygonal2DRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.selector.ConvexPolyhedralRegionSelector;
import com.sk89q.worldedit.regions.selector.CylinderRegionSelector;
import com.sk89q.worldedit.regions.selector.EllipsoidRegionSelector;
import com.sk89q.worldedit.regions.selector.ExtendingCuboidRegionSelector;
import com.sk89q.worldedit.regions.selector.SphereRegionSelector;
import com.sk89q.worldedit.regions.selector.Polygonal2DRegionSelector;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Sets WorldEdit selection corners the way the selection wand does, and reads selections for the map. Only loaded when WorldEdit (or
 * FastAsyncWorldEdit, which implements the same API) is installed. Main thread only.
 */
final class WorldEditSelections {

	/** WorldEdit's permission for the wand and {@code //pos1}/{@code //pos2}. */
	static final String PERMISSION = "worldedit.selection.pos";

	private WorldEditSelections() {}

	static boolean mayUse(Player player) {
		return player.hasPermission(PERMISSION);
	}

	/**
	 * Sets a corner of the player's selection in a world and prints WorldEdit's usual message
	 * ("First position set to ..."), which also updates WorldEdit CUI.
	 */
	static Message.Status select(Player player, World world, int x, int y, int z, boolean primary) {
		com.sk89q.worldedit.entity.Player actor = BukkitAdapter.adapt(player);
		LocalSession session = WorldEdit.getInstance().getSessionManager().get(actor);
		// A selection in another world is replaced, as with the wand.
		RegionSelector selector = session.getRegionSelector(BukkitAdapter.adapt(world));
		BlockVector3 position = BlockVector3.at(x, y, z);
		ActorSelectorLimits limits = ActorSelectorLimits.forActor(actor);
		boolean changed = primary ? selector.selectPrimary(position, limits) : selector.selectSecondary(position, limits);
		// A cuboid selector only says no when the corner already is there, which is what was asked for. Other
		// selectors (e.g. polygons) also say no at their limits.
		boolean alreadyThere = selector instanceof CuboidRegionSelector || primary && position.equals(primaryOf(selector));
		if (!changed && !alreadyThere) {
			return Message.Status.REFUSED;
		}
		if (primary) {
			selector.explainPrimarySelection(actor, session, position);
		} else {
			selector.explainSecondarySelection(actor, session, position);
		}
		return Message.Status.OK;
	}

	/**
	 * The player's current selection, as the map shows it. {@link Message.Selection#NONE} without a session or
	 * selection world. Doesn't create a WorldEdit session.
	 */
	static Message.Selection current(Player player) {
		com.sk89q.worldedit.entity.Player actor = BukkitAdapter.adapt(player);
		LocalSession session = WorldEdit.getInstance().getSessionManager().getIfPresent(actor);
		if (session == null || session.getSelectionWorld() == null) {
			return Message.Selection.NONE;
		}
		com.sk89q.worldedit.world.World world = session.getSelectionWorld();
		// With its own world, this returns the selector as is (another world would replace it).
		RegionSelector selector = session.getRegionSelector(world);
		return describe(world.getName(), selector);
	}

	private static Message.Selection describe(String world, RegionSelector selector) {
		List<Message.SelectionPoint> points = new ArrayList<>();
		BlockVector3 primary = primaryOf(selector);
		switch (selector) {
			case CuboidRegionSelector cuboid -> {
				// Unset corners are (0, 0, 0) in the incomplete region; only defined selections have both.
				CuboidRegion region = cuboid.getIncompleteRegion();
				if (cuboid.isDefined()) {
					// The region's corners: for //sel extend these are the box, not the first click.
					points.add(point(true, region.getPos1()));
					points.add(point(false, region.getPos2()));
				} else if (primary != null) {
					points.add(point(true, primary));
				} else if (!region.getPos2().equals(BlockVector3.ZERO)) {
					points.add(point(false, region.getPos2()));
				}
				if (points.isEmpty()) {
					return Message.Selection.NONE;
				}
				int minY = points.stream().mapToInt(Message.SelectionPoint::y).min().orElse(0);
				int maxY = points.stream().mapToInt(Message.SelectionPoint::y).max().orElse(0);
				return selection(world, Message.Shape.CUBOID, minY, maxY, points, 0, 0, 0, 0);
			}
			case Polygonal2DRegionSelector polygon -> {
				Polygonal2DRegion region = polygon.getIncompleteRegion();
				List<BlockVector2> corners = region.getPoints();
				if (corners.isEmpty()) {
					return Message.Selection.NONE;
				}
				for (int i = 0; i < corners.size(); i++) {
					points.add(new Message.SelectionPoint(i == 0, corners.get(i).x(), region.getMinimumY(), corners.get(i).z()));
				}
				return selection(world, Message.Shape.POLYGON, region.getMinimumY(), region.getMaximumY(), points, 0, 0, 0, 0);
			}
			case CylinderRegionSelector cylinder -> {
				if (primary == null) {
					return Message.Selection.NONE;
				}
				CylinderRegion region = cylinder.getIncompleteRegion();
				points.add(point(true, primary));
				Vector3 center = region.getCenter();
				Vector2 radius = region.getRadius();
				// Blocks count if their centre is within radius + 0.5 of the centre block's centre.
				return selection(world, Message.Shape.CYLINDER, region.getMinimumY(), region.getMaximumY(), points,
						center.x() + 0.5, center.z() + 0.5, radius.x() + 0.5, radius.z() + 0.5);
			}
			case EllipsoidRegionSelector ellipsoid -> {
				EllipsoidRegion region = ellipsoid.getIncompleteRegion();
				// Its primary position is always "set": a cleared one (//sel) is centred on 0, 0, 0 with no radius.
				if (primary == null || primary.equals(BlockVector3.ZERO) && region.getRadius().lengthSq() == 0) {
					return Message.Selection.NONE;
				}
				points.add(point(true, primary));
				Vector3 center = region.getCenter();
				Vector3 radius = region.getRadius();
				return selection(world, Message.Shape.ELLIPSOID, (int) Math.floor(center.y() - radius.y()),
						(int) Math.floor(center.y() + radius.y()), points,
						center.x() + 0.5, center.z() + 0.5, radius.x() + 0.5, radius.z() + 0.5);
			}
			case ConvexPolyhedralRegionSelector convex -> {
				if (primary == null) {
					return Message.Selection.NONE;
				}
				points.add(point(true, primary));
				Region region = convex.getIncompleteRegion();
				if (region instanceof ConvexPolyhedralRegion polyhedron) {
					for (BlockVector3 vertex : polyhedron.getVertices()) {
						if (!vertex.equals(primary) && points.size() < PantographProtocol.MAX_SELECTION_POINTS) {
							points.add(point(false, vertex));
						}
					}
				}
				int minY = points.stream().mapToInt(Message.SelectionPoint::y).min().orElse(0);
				int maxY = points.stream().mapToInt(Message.SelectionPoint::y).max().orElse(0);
				return selection(world, Message.Shape.CONVEX, minY, maxY, points, 0, 0, 0, 0);
			}
			default -> {
				// Other selectors (e.g. FastAsyncWorldEdit's own): their bounding box, once complete.
				Region region;
				try {
					region = selector.getRegion();
				} catch (IncompleteRegionException e) {
					return primary == null ? Message.Selection.NONE
							: selection(world, Message.Shape.BOX, primary.y(), primary.y(), List.of(point(true, primary)), 0, 0, 0, 0);
				}
				BlockVector3 min = region.getMinimumPoint();
				BlockVector3 max = region.getMaximumPoint();
				return selection(world, Message.Shape.BOX, min.y(), max.y(), List.of(point(true, min), point(false, max)), 0, 0, 0, 0);
			}
		}
	}

	/**
	 * Moves one point of the player's selection to a block, keeping the selection's type and other points, like
	 * redoing the selection with that one point elsewhere: a cuboid corner, one corner of a polygon or convex
	 * selection, or the centre of a sphere, ellipsoid or cylinder (which moves the whole shape, at the same size).
	 *
	 * @param world        the selection's world, which the target lies in
	 * @param index        the point's index in {@link #current}'s points
	 * @param fromX, fromZ where the client saw it; if it isn't there anymore: {@link Message.Status#CHANGED}
	 * @return the point's new state as {@link Message.Status#OK}, or why not
	 */
	static Message.Status move(Player player, World world, int index, int fromX, int fromZ, int x, int y, int z) {
		com.sk89q.worldedit.entity.Player actor = BukkitAdapter.adapt(player);
		LocalSession session = WorldEdit.getInstance().getSessionManager().getIfPresent(actor);
		com.sk89q.worldedit.world.World selectionWorld = session == null ? null : session.getSelectionWorld();
		if (selectionWorld == null || !selectionWorld.getName().equals(world.getName())) {
			return Message.Status.CHANGED;
		}
		RegionSelector selector = session.getRegionSelector(selectionWorld);
		List<Message.SelectionPoint> points = describe(selectionWorld.getName(), selector).points();
		if (index >= points.size() || points.get(index).x() != fromX || points.get(index).z() != fromZ) {
			return Message.Status.CHANGED;
		}
		Message.SelectionPoint old = points.get(index);
		BlockVector3 target = BlockVector3.at(x, y, z);
		ActorSelectorLimits limits = ActorSelectorLimits.forActor(actor);

		RegionSelector moved;
		switch (selector) {
			case CuboidRegionSelector cuboid -> {
				if (!cuboid.isDefined()) {
					// Only one corner so far: set it again.
					boolean changed = old.primary() ? cuboid.selectPrimary(target, limits) : cuboid.selectSecondary(target, limits);
					moved = cuboid;
					if (!changed && !target.equals(old.primary() ? primaryOf(cuboid) : cuboid.getIncompleteRegion().getPos2())) {
						return Message.Status.REFUSED;
					}
				} else {
					CuboidRegion region = cuboid.getIncompleteRegion();
					BlockVector3 pos1 = old.primary() ? target : region.getPos1();
					BlockVector3 pos2 = old.primary() ? region.getPos2() : target;
					moved = cuboid instanceof ExtendingCuboidRegionSelector
							? new ExtendingCuboidRegionSelector(selectionWorld, pos1, pos2)
							: new CuboidRegionSelector(selectionWorld, pos1, pos2);
				}
			}
			case Polygonal2DRegionSelector polygon -> {
				Polygonal2DRegion region = polygon.getIncompleteRegion();
				List<BlockVector2> corners = new ArrayList<>(region.getPoints());
				corners.set(index, BlockVector2.at(x, z));
				// Like the wand, a new corner widens the height range to include it.
				moved = new Polygonal2DRegionSelector(selectionWorld, corners, Math.min(region.getMinimumY(), y),
						Math.max(region.getMaximumY(), y));
			}
			case SphereRegionSelector sphere ->
					moved = new SphereRegionSelector(selectionWorld, target, (int) Math.round(sphere.getIncompleteRegion().getRadius().x()));
			case EllipsoidRegionSelector ellipsoid ->
					moved = new EllipsoidRegionSelector(selectionWorld, target, ellipsoid.getIncompleteRegion().getRadius());
			case CylinderRegionSelector cylinder -> {
				CylinderRegion region = cylinder.getIncompleteRegion();
				// The whole cylinder moves with its centre, up or down to the new ground too.
				int shift = y - old.y();
				moved = new CylinderRegionSelector(selectionWorld, BlockVector2.at(x, z), region.getRadius(),
						region.getMinimumY() + shift, region.getMaximumY() + shift);
			}
			case ConvexPolyhedralRegionSelector convex -> {
				ConvexPolyhedralRegionSelector rebuilt = new ConvexPolyhedralRegionSelector(selectionWorld);
				for (int i = 0; i < points.size(); i++) {
					Message.SelectionPoint point = points.get(i);
					BlockVector3 vertex = i == index ? target : BlockVector3.at(point.x(), point.y(), point.z());
					if (i == 0) {
						rebuilt.selectPrimary(vertex, limits);
					} else {
						rebuilt.selectSecondary(vertex, limits);
					}
				}
				moved = rebuilt;
			}
			default -> {
				return Message.Status.UNSUPPORTED;
			}
		}
		if (moved != selector) {
			session.setRegionSelector(selectionWorld, moved);
		}
		if (moved instanceof CuboidRegionSelector) {
			// The wand's message for the corner ("First position set to ...").
			if (old.primary()) {
				moved.explainPrimarySelection(actor, session, target);
			} else {
				moved.explainSecondarySelection(actor, session, target);
			}
		} else {
			moved.explainRegionAdjust(actor, session);
		}
		session.dispatchCUISelection(actor);
		return Message.Status.OK;
	}

	private static Message.Selection selection(String world, Message.Shape shape, int minY, int maxY,
			List<Message.SelectionPoint> points, double centerX, double centerZ, double radiusX, double radiusZ) {
		List<Message.SelectionPoint> limited = points.size() > PantographProtocol.MAX_SELECTION_POINTS
				? points.subList(0, PantographProtocol.MAX_SELECTION_POINTS) : points;
		return new Message.Selection(world, shape, minY, maxY, limited, centerX, centerZ, radiusX, radiusZ);
	}

	private static Message.SelectionPoint point(boolean primary, BlockVector3 position) {
		return new Message.SelectionPoint(primary, position.x(), position.y(), position.z());
	}

	private static BlockVector3 primaryOf(RegionSelector selector) {
		try {
			return selector.getPrimaryPosition();
		} catch (IncompleteRegionException e) {
			return null;
		}
	}
}
