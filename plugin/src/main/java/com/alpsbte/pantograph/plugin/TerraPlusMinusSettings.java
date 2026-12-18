package com.alpsbte.pantograph.plugin;

import com.alpsbte.pantograph.protocol.Message;
import java.util.List;
import org.bukkit.configuration.ConfigurationSection;

/**
 * The parts of TerraPlusMinus' config.yml that place its terrain, read through the Bukkit config API
 * (no TerraPlusMinus classes are used). Mirrors how TerraPlusMinus applies them:
 * <ul>
 *   <li>{@code terrain_offset.x} / {@code .z} shift the projection on every world.
 *   <li>A world's vertical offset: with {@code linked_worlds} enabled and method {@code MULTIVERSE},
 *       the {@code offset} of the world's entry; otherwise, and when that offset is 0 or the world
 *       has no entry, {@code terrain_offset.y} ({@code Terraplusminus#getDefaultWorldGenerator} and
 *       the {@code RealWorldGenerator} constructor).
 *   <li>{@code min/max_latitude/longitude} limit {@code /tpll}; all four 0 means no limit.
 * </ul>
 */
public record TerraPlusMinusSettings(double xOffset, double zOffset, int yOffset, boolean linkedMultiverse,
		boolean linkedServers, List<LinkedWorld> linkedWorlds, Message.Bounds tpllBounds) {

	public record LinkedWorld(String name, int offset) {}

	public static TerraPlusMinusSettings read(ConfigurationSection config) {
		boolean linked = config.getBoolean("linked_worlds.enabled");
		String method = config.getString("linked_worlds.method", "");
		boolean multiverse = linked && "MULTIVERSE".equalsIgnoreCase(method);
		boolean servers = linked && "SERVER".equalsIgnoreCase(method);
		List<LinkedWorld> worlds = config.getMapList("linked_worlds.worlds").stream()
				.filter(entry -> entry.get("name") != null && entry.get("offset") instanceof Number)
				.map(entry -> new LinkedWorld(entry.get("name").toString(), ((Number) entry.get("offset")).intValue()))
				.toList();

		double minLat = config.getDouble("min_latitude");
		double maxLat = config.getDouble("max_latitude");
		double minLon = config.getDouble("min_longitude");
		double maxLon = config.getDouble("max_longitude");
		Message.Bounds bounds = minLat == 0 && maxLat == 0 && minLon == 0 && maxLon == 0
				? null
				: new Message.Bounds(minLat, maxLat, minLon, maxLon);

		// TerraPlusMinus reads the offsets with getInt.
		return new TerraPlusMinusSettings(config.getInt("terrain_offset.x"), config.getInt("terrain_offset.z"),
				config.getInt("terrain_offset.y"), multiverse, servers, worlds, bounds);
	}

	/** Vertical offset of a world: real height = Minecraft Y − offset. */
	public int yOffsetOf(String worldName) {
		if (this.linkedMultiverse) {
			for (LinkedWorld world : this.linkedWorlds) {
				if (world.name().equalsIgnoreCase(worldName) && world.offset() != 0) {
					return world.offset();
				}
			}
		}
		return this.yOffset;
	}

	/**
	 * The linked world above ({@code step} +1) or below (−1) a world, in the order of {@code linked_worlds.worlds}
	 * like TerraPlusMinus' {@code ConfigurationHelper#getNextServerName}. Null without MULTIVERSE linked worlds,
	 * for worlds not in the list, and past its ends.
	 */
	public LinkedWorld neighbour(String worldName, int step) {
		if (!this.linkedMultiverse) {
			return null;
		}
		for (int i = 0; i < this.linkedWorlds.size(); i++) {
			if (this.linkedWorlds.get(i).name().equalsIgnoreCase(worldName)) {
				int next = i + step;
				return next >= 0 && next < this.linkedWorlds.size() ? this.linkedWorlds.get(next) : null;
			}
		}
		return null;
	}

	public Message.WorldInfo worldInfo(String worldName, boolean terraWorld) {
		return new Message.WorldInfo(worldName, terraWorld, this.xOffset, this.zOffset, this.yOffsetOf(worldName), this.tpllBounds);
	}

	/** For worlds on a server without TerraPlusMinus: no real-world position. */
	public static Message.WorldInfo noTerra(String worldName) {
		return new Message.WorldInfo(worldName, false, 0, 0, 0, null);
	}

}
