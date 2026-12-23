package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.protocol.MalformedMessageException;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.protocol.MessageCodec;
import com.alpsbte.pantograph.protocol.PantographProtocol;
import com.alpsbte.pantograph.server.ServerChannel;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/**
 * Stand-in for the server plugin in a singleplayer world: keeps a cuboid selection whose corners can be set and moved.
 * Points can be removed too. Only while installed, as other tests check what the map does without the plugin.
 */
final class FakePlugin {

	private static final String WORLD = "Terra1";
	private static final int GROUND = 60;

	/** pos1 and pos2; null while not set. Server thread only. */
	private static final Message.SelectionPoint[] corners = new Message.SelectionPoint[2];

	private FakePlugin() {}

	static void install() {
		corners[0] = null;
		corners[1] = null;
		ServerPlayNetworking.registerGlobalReceiver(ServerChannel.Payload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			try {
				receive(player, MessageCodec.decode(payload.data()));
			} catch (MalformedMessageException e) {
				throw new AssertionError(e);
			}
		});
	}

	static void uninstall() {
		ServerPlayNetworking.unregisterGlobalReceiver(ServerChannel.Payload.TYPE.id());
	}

	private static void receive(ServerPlayer player, Message message) {
		switch (message) {
			case Message.Hello hello -> {
				send(player, new Message.Welcome(PantographProtocol.MAX_VERSION, "test", PantographProtocol.FEATURE_SELECTION));
				send(player, new Message.WorldInfo(WORLD, true, 0, 0, 0, null));
			}
			case Message.SelectPosition select -> set(player, select.corner(), select.x(), select.z());
			case Message.MovePoint move -> set(player, points().get(move.index()).corner(), move.toX(), move.toZ());
			case Message.RemovePoint remove -> {
				Message.SelectionPoint point = points().get(remove.index());
				corners[point.corner() - 1] = null;
				send(player, new Message.PointRemoved(point.corner(), Message.Status.OK, WORLD, point.x(), GROUND, point.z()));
				sendSelection(player);
			}
			default -> { }
		}
	}

	private static void set(ServerPlayer player, int corner, int x, int z) {
		corners[corner - 1] = new Message.SelectionPoint(corner == Message.SelectPosition.PRIMARY, x, GROUND, z);
		send(player, new Message.PositionSelected(corner, Message.Status.OK, WORLD, x, GROUND, z));
		sendSelection(player);
	}

	private static void sendSelection(ServerPlayer player) {
		send(player, new Message.Selection(WORLD, Message.Shape.CUBOID, GROUND, GROUND, points(), 0, 0, 0, 0));
	}

	private static List<Message.SelectionPoint> points() {
		List<Message.SelectionPoint> points = new ArrayList<>();
		for (Message.SelectionPoint corner : corners) {
			if (corner != null) {
				points.add(corner);
			}
		}
		return points;
	}

	private static void send(ServerPlayer player, Message message) {
		ServerPlayNetworking.send(player, new ServerChannel.Payload(MessageCodec.encode(message)));
	}
}
