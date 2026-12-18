package com.alpsbte.pantograph.plugin;

import com.alpsbte.pantograph.protocol.Message;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Finds the block a player would stand on after {@code /tpll} to a column: the highest block
 * ({@link World#getHighestBlockYAt(int, int)}, as TerraPlusMinus uses). With MULTIVERSE linked worlds the
 * ground can lie in the world above or below: a column that is solid up to the top continues in the next
 * world, an empty one in the previous world (the same rule TerraPlusMinus' /tpll follows).
 *
 * <p>The search moves through the list of linked worlds in one direction and stops when it would turn
 * back, so it ends after at most one visit per world.
 *
 * <p>Chunks are loaded (and generated if needed) asynchronously; the futures complete on the main thread.
 */
final class GroundFinder {

	/** Either the ground block, or why there is none. */
	record Result(World world, int y, Message.Status failure) {

		static Result found(World world, int y) {
			return new Result(world, y, null);
		}

		static Result failed(Message.Status status) {
			return new Result(null, 0, status);
		}

		boolean ok() {
			return this.failure == null;
		}
	}

	private final TerraPlusMinusSettings settings;
	/** Permission needed to generate chunks, or null if anyone may. */
	private final String generatePermission;

	GroundFinder(TerraPlusMinusSettings settings, String generatePermission) {
		this.settings = settings;
		this.generatePermission = generatePermission == null || generatePermission.isBlank() ? null : generatePermission;
	}

	CompletableFuture<Result> find(Player player, World world, int x, int z) {
		return this.search(player, world, x, z, 0, null, 0);
	}

	/**
	 * @param from     the world searched before, or null
	 * @param fromTop  its highest block
	 * @param lastStep +1 if we came up from {@code from}, −1 if down, 0 at the start
	 */
	private CompletableFuture<Result> search(Player player, World world, int x, int z, int lastStep, World from, int fromTop) {
		if (!world.getWorldBorder().isInside(new Location(world, x + 0.5, world.getMinHeight(), z + 0.5))) {
			return done(Result.failed(Message.Status.OUTSIDE_WORLD));
		}
		int chunkX = x >> 4;
		int chunkZ = z >> 4;
		if (this.generatePermission != null && !world.isChunkGenerated(chunkX, chunkZ) && !player.hasPermission(this.generatePermission)) {
			return done(Result.failed(Message.Status.UNGENERATED));
		}
		return world.getChunkAtAsync(chunkX, chunkZ, true).thenCompose(chunk -> {
			int top = world.getHighestBlockYAt(x, z);
			int step;
			if (top >= world.getMaxHeight() - 1) {
				step = 1; // solid to the top: the surface is higher up
			} else if (top <= world.getMinHeight()) {
				step = -1; // nothing here: the surface is lower down
			} else {
				return done(Result.found(world, top));
			}

			if (lastStep != 0 && step != lastStep) {
				// Full below, empty above (or the other way round): the surface is the top of the full one.
				return done(step > 0 ? Result.found(world, top) : Result.found(from, fromTop));
			}
			TerraPlusMinusSettings.LinkedWorld next = this.settings.neighbour(world.getName(), step);
			if (next == null) {
				if (this.settings.linkedServers()) {
					return done(Result.failed(Message.Status.OTHER_SERVER));
				}
				// No world beyond: a full column's top is the best there is, an empty one has no ground.
				return done(step > 0 ? Result.found(world, top) : Result.failed(Message.Status.NO_GROUND));
			}
			World nextWorld = Bukkit.getWorld(next.name());
			if (nextWorld == null) {
				return done(Result.failed(Message.Status.NO_GROUND));
			}
			return this.search(player, nextWorld, x, z, step, world, top);
		});
	}

	private static CompletableFuture<Result> done(Result result) {
		return CompletableFuture.completedFuture(result);
	}
}
