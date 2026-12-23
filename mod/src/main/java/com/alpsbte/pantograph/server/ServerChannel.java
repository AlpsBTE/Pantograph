package com.alpsbte.pantograph.server;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.players.OtherPlayers;
import com.alpsbte.pantograph.selection.WorldEditSelection;
import com.alpsbte.pantograph.protocol.MalformedMessageException;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.protocol.MessageCodec;
import com.alpsbte.pantograph.protocol.PantographProtocol;
import java.util.HexFormat;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ServerboundPlayChannelEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Client side of the {@code pantograph:main} channel to the Pantograph server plugin
 * ({@code docs/protocol.md}). Render thread only.
 *
 * <p>The server never speaks first. We send Hello once per play connection, as soon as the server has
 * registered the channel: at join if it already has, else when it does. A server switch behind a proxy
 * is a new play connection, which starts from scratch with the defaults. Servers without the plugin
 * never register the channel, so the defaults stay.
 */
public final class ServerChannel {

	/** The raw bytes of one message; {@link MessageCodec} reads and writes them. */
	public record Payload(byte[] data) implements CustomPacketPayload {

		public static final Type<Payload> TYPE = new Type<>(Identifier.parse(PantographProtocol.CHANNEL));

		public static final StreamCodec<FriendlyByteBuf, Payload> CODEC = StreamCodec.of(
				(buf, payload) -> buf.writeBytes(payload.data()),
				buf -> {
					byte[] data = new byte[buf.readableBytes()];
					buf.readBytes(data);
					return new Payload(data);
				});

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	/** What the server's plugin told us in Welcome, or null if it hasn't (yet). */
	public record ServerPlugin(String version, int protocol, int features) {

		public boolean usable() {
			return PantographProtocol.speaks(this.protocol);
		}

		/** Whether the plugin sends the WorldEdit selection ({@link Message.Selection}). */
		public boolean canShowSelection() {
			return this.canSelect() && this.protocol >= PantographProtocol.VERSION_SHOW_SELECTION;
		}

		/** Whether the plugin can move points of the selection ({@link Message.MovePoint}). */
		public boolean canMovePoints() {
			return this.canSelect() && this.protocol >= PantographProtocol.VERSION_MOVE_POINT;
		}

		/** Whether the plugin can remove points of the selection ({@link Message.RemovePoint}). */
		public boolean canRemovePoints() {
			return this.canSelect() && this.protocol >= PantographProtocol.VERSION_REMOVE_POINT;
		}

		/** Whether the plugin can set WorldEdit selections ({@link Message.SelectPosition}). */
		public boolean canSelect() {
			return this.usable() && this.protocol >= PantographProtocol.VERSION_SELECTION
					&& (this.features & PantographProtocol.FEATURE_SELECTION) != 0;
		}
	}

	private static final int LOGGED_BYTES = 64;

	private static boolean helloSent = false;
	private static ServerPlugin serverPlugin = null;

	private ServerChannel() {}

	public static void register() {
		PayloadTypeRegistry.serverboundPlay().register(Payload.TYPE, Payload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (payload, context) -> receive(payload.data()));

		// A new play connection (also after a server switch behind a proxy): back to the defaults.
		ClientPlayConnectionEvents.INIT.register((listener, client) -> {
			helloSent = false;
			serverPlugin = null;
			OtherPlayers.clear();
			Selections.clear();
			WorldEditSelection.clear();
			ProjectionContext.resolve(client, Pantograph.config());
		});
		ClientPlayConnectionEvents.JOIN.register((listener, sender, client) -> {
			if (!helloSent) {
				sendHello("join");
			}
		});
		// The server registers the channel after join: say Hello then. Once per connection; a server
		// switch behind a proxy is a new connection (INIT), which allows the next Hello.
		ServerboundPlayChannelEvents.REGISTER.register((listener, sender, client, channels) -> {
			if (channels.contains(Payload.TYPE.id())) {
				client.execute(() -> {
					if (!helloSent) {
						sendHello("channel registered");
					}
				});
			}
		});
	}

	/** The plugin of the current server, or null if there is none (or it hasn't answered yet). */
	public static ServerPlugin serverPlugin() {
		return serverPlugin;
	}

	/** @return false if there is no connection, or the server hasn't registered the channel */
	public static boolean sendHello(String reason) {
		if (!ClientPlayNetworking.canSend(Payload.TYPE)) {
			return false;
		}
		Message.Hello hello = new Message.Hello(PantographProtocol.MIN_VERSION, PantographProtocol.MAX_VERSION, Pantograph.version());
		try {
			ClientPlayNetworking.send(new Payload(MessageCodec.encode(hello)));
		} catch (IllegalStateException e) {
			Pantograph.LOGGER.warn("Could not send Hello ({}): {}", reason, e.getMessage());
			return false;
		}
		helloSent = true;
		Pantograph.LOGGER.debug("Hello sent ({})", reason);
		return true;
	}

	/**
	 * Tells the server which updates we want, from the settings. Call after the settings change. Does
	 * nothing without a plugin that speaks protocol 2.
	 */
	public static void updateSubscription() {
		if (serverPlugin == null || serverPlugin.protocol() < PantographProtocol.VERSION_PLAYER_POSITIONS
				|| !ClientPlayNetworking.canSend(Payload.TYPE)) {
			return;
		}
		boolean players = Pantograph.config().players.show;
		PantographConfig.Selection selectionSettings = Pantograph.config().selection;
		boolean selection = serverPlugin.canShowSelection() && (selectionSettings.show || selectionSettings.onMinimap);
		int flags = (players ? PantographProtocol.SUBSCRIBE_PLAYER_POSITIONS : 0) | (selection ? PantographProtocol.SUBSCRIBE_SELECTION : 0);
		ClientPlayNetworking.send(new Payload(MessageCodec.encode(new Message.Subscribe(flags))));
		if (!players) {
			OtherPlayers.clear();
		}
		if (!selection) {
			WorldEditSelection.clear();
		}
	}

	/** Sends a message to the server's plugin. @return false if there is no session or it can't be sent */
	static boolean send(Message message) {
		if (serverPlugin == null || !serverPlugin.usable() || !ClientPlayNetworking.canSend(Payload.TYPE)) {
			return false;
		}
		try {
			ClientPlayNetworking.send(new Payload(MessageCodec.encode(message)));
			return true;
		} catch (IllegalStateException e) {
			Pantograph.LOGGER.warn("Could not send {}: {}", message, e.getMessage());
			return false;
		}
	}

	private static void receive(byte[] data) {
		Message message;
		try {
			message = MessageCodec.decode(data);
		} catch (MalformedMessageException e) {
			Pantograph.LOGGER.warn("Ignoring malformed message from the server ({}), {} bytes: {}{}", e.getMessage(), data.length,
					HexFormat.of().formatHex(data, 0, Math.min(data.length, LOGGED_BYTES)), data.length > LOGGED_BYTES ? "..." : "");
			return;
		}
		switch (message) {
			case Message.Welcome welcome -> {
				serverPlugin = new ServerPlugin(welcome.pluginVersion(), welcome.version(), welcome.features());
				if (serverPlugin.usable()) {
					Pantograph.LOGGER.info("Server runs the Pantograph plugin {} (protocol {})", welcome.pluginVersion(), welcome.version());
					updateSubscription();
				} else {
					Pantograph.LOGGER.warn("Server runs the Pantograph plugin {}, but it doesn't speak protocol {}..{}; using defaults",
							welcome.pluginVersion(), PantographProtocol.MIN_VERSION, PantographProtocol.MAX_VERSION);
				}
			}
			case Message.WorldInfo info -> {
				if (serverPlugin != null && serverPlugin.usable()) {
					ProjectionContext.applyFromServer(info);
				}
			}
			case Message.PlayerPositions positions -> OtherPlayers.update(positions);
			case Message.PositionSelected selected -> Selections.onResult(selected);
			case Message.PointRemoved removed -> Selections.onRemoved(removed);
			case Message.Selection selection -> WorldEditSelection.update(selection);
			default -> Pantograph.LOGGER.debug("Ignoring message {}", message);
		}
	}
}
