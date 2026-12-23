package com.alpsbte.pantograph.players;

import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.protocol.Message;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * The other players to show on the map. Render thread only.
 *
 * <p>Two sources: the server's Pantograph plugin sends everyone on the server about once a second
 * ({@link #update}); players the client sees itself (within render distance) are taken from their
 * entities, so they move smoothly, and also work on servers without the plugin.
 */
public final class OtherPlayers {

	/** Server data older than this is dropped (the plugin stopped sending, or we unsubscribed). */
	private static final long STALE_MILLIS = 10_000;

	/**
	 * @param elevation real-world height in metres
	 * @param world     the world's name on the server, or null if unknown
	 */
	public record Entry(UUID id, String name, String world, GeoPos pos, double elevation) {}

	private static List<Message.PlayerPosition> fromServer = List.of();
	private static long receivedAt = 0;

	private OtherPlayers() {}

	public static void update(Message.PlayerPositions positions) {
		fromServer = positions.players();
		receivedAt = System.currentTimeMillis();
	}

	public static void clear() {
		fromServer = List.of();
		receivedAt = 0;
	}

	/** Everyone to show right now, except the player themselves. Empty if this world has no real-world position. */
	public static List<Entry> current(Minecraft client, float tickProgress) {
		if (client.player == null || client.level == null || !ProjectionContext.available()) {
			return List.of();
		}
		UUID self = client.player.getUUID();
		Map<UUID, Entry> entries = new LinkedHashMap<>();

		if (System.currentTimeMillis() - receivedAt < STALE_MILLIS) {
			for (Message.PlayerPosition position : fromServer) {
				if (!position.id().equals(self)) {
					GeoPos pos = geo(position.x(), position.z());
					if (pos != null) {
						entries.put(position.id(), new Entry(position.id(), position.name(), position.world(), pos, position.elevation()));
					}
				}
			}
		}

		// Players in view: their live position, more current than the server's.
		for (AbstractClientPlayer player : client.level.players()) {
			if (player.getUUID().equals(self) || player.isSpectator()) {
				continue;
			}
			Vec3 position = player.getPosition(tickProgress);
			GeoPos pos = geo(position.x, position.z);
			if (pos != null) {
				entries.put(player.getUUID(), new Entry(player.getUUID(), player.getGameProfile().name(), ProjectionContext.world(), pos,
						position.y - ProjectionContext.yOffset()));
			}
		}
		return new ArrayList<>(entries.values());
	}

	/** Whether {@code entry} is in another world than the player (another layer of a stacked world). */
	public static boolean inOtherWorld(Entry entry) {
		return entry.world() != null && ProjectionContext.world() != null && !Objects.equals(entry.world(), ProjectionContext.world());
	}

	private static GeoPos geo(double x, double z) {
		try {
			return ProjectionContext.projection().toGeo(x, z);
		} catch (OutOfProjectionBoundsException e) {
			return null;
		}
	}
}
