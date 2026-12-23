package com.alpsbte.pantograph.plugin;

import com.alpsbte.pantograph.protocol.MalformedMessageException;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.protocol.MessageCodec;
import com.alpsbte.pantograph.protocol.PantographProtocol;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jetbrains.annotations.NotNull;

/**
 * Server side of the {@code pantograph:main} channel ({@code docs/protocol.md}). The mod speaks first
 * with Hello; we answer with Welcome and the WorldInfo of the player's world, and send a new WorldInfo
 * whenever the player changes worlds.
 */
final class ClientChannel implements PluginMessageListener, Listener {

	private final PantographPlugin plugin;
	/** Players whose mod completed the handshake, with the negotiated protocol version. */
	private final Map<UUID, Integer> sessions = new ConcurrentHashMap<>();
	/** Players whose mod subscribed to player positions (protocol 2+). */
	private final Set<UUID> positionSubscribers = ConcurrentHashMap.newKeySet();
	/**
	 * Hellos that arrived before the client registered the channel on its side. Bukkit drops plugin
	 * messages to players who don't listen on the channel, so these are answered once it's registered.
	 */
	private final Map<UUID, Message.Hello> pendingHellos = new ConcurrentHashMap<>();
	/** Players whose mod subscribed to their selection (protocol 4+), with the selection last sent to them. */
	private final Map<UUID, Message.Selection> selectionSubscribers = new ConcurrentHashMap<>();
	/** "uuid/corner" of SelectPosition requests in progress. */
	private final Set<String> pendingSelections = ConcurrentHashMap.newKeySet();

	ClientChannel(PantographPlugin plugin) {
		this.plugin = plugin;
	}

	int sessionCount() {
		return this.sessions.size();
	}

	@Override
	public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player, byte @NotNull [] data) {
		if (!PantographProtocol.CHANNEL.equals(channel)) {
			return;
		}
		Message message;
		try {
			message = MessageCodec.decode(data);
		} catch (MalformedMessageException e) {
			this.plugin.getSLF4JLogger().warn("Ignoring malformed message from {}: {}", player.getName(), e.getMessage());
			return;
		}
		switch (message) {
			case Message.Hello hello -> this.onHello(player, hello);
			case Message.Subscribe subscribe -> this.onSubscribe(player, subscribe);
			case Message.SelectPosition select -> this.onSelectPosition(player, select);
			case Message.MovePoint move -> this.onMovePoint(player, move);
			case Message.RemovePoint remove -> this.onRemovePoint(player, remove);
			default -> {
				// Server-to-client messages, or types from a newer version.
			}
		}
	}

	private void onHello(Player player, Message.Hello hello) {
		if (!player.getListeningPluginChannels().contains(PantographProtocol.CHANNEL)) {
			this.pendingHellos.put(player.getUniqueId(), hello);
			return;
		}
		int version = PantographProtocol.negotiate(hello.minVersion(), hello.maxVersion(),
				PantographProtocol.MIN_VERSION, PantographProtocol.MAX_VERSION);
		this.send(player, new Message.Welcome(version, this.plugin.getPluginMeta().getVersion(), this.plugin.features()));
		if (version == PantographProtocol.NO_VERSION) {
			this.sessions.remove(player.getUniqueId());
			this.plugin.getSLF4JLogger().info("{} uses Pantograph {} with protocol {}..{}, which this plugin doesn't speak",
					player.getName(), hello.modVersion(), hello.minVersion(), hello.maxVersion());
			return;
		}
		this.sessions.put(player.getUniqueId(), version);
		this.positionSubscribers.remove(player.getUniqueId());
		this.selectionSubscribers.remove(player.getUniqueId());
		this.plugin.getSLF4JLogger().info("{} uses Pantograph {} (protocol {})", player.getName(), hello.modVersion(), version);
		this.sendWorldInfo(player, player.getWorld());
	}

	private void onSubscribe(Player player, Message.Subscribe subscribe) {
		Integer version = this.sessions.get(player.getUniqueId());
		if (version == null || version < PantographProtocol.VERSION_PLAYER_POSITIONS) {
			return;
		}
		if (subscribe.playerPositions()) {
			this.positionSubscribers.add(player.getUniqueId());
			// Right away, not only at the next interval.
			this.plugin.sendPlayerPositions(player);
		} else {
			this.positionSubscribers.remove(player.getUniqueId());
		}
		if (version >= PantographProtocol.VERSION_SHOW_SELECTION && subscribe.selection()) {
			if (!this.selectionSubscribers.containsKey(player.getUniqueId())) {
				// Right away, even when empty: the client may still show one from before.
				this.selectionSubscribers.put(player.getUniqueId(), Message.Selection.NONE);
				this.sendSelection(player, true);
			}
		} else {
			this.selectionSubscribers.remove(player.getUniqueId());
		}
	}

	/** Sends a subscribed player their selection if it changed since the last time (or always, with {@code force}). */
	void sendSelection(Player player, boolean force) {
		Message.Selection last = this.selectionSubscribers.get(player.getUniqueId());
		if (last == null) {
			return;
		}
		Message.Selection current = this.plugin.selectionOf(player);
		if (force || !current.equals(last)) {
			this.selectionSubscribers.put(player.getUniqueId(), current);
			this.send(player, current);
		}
	}

	/** Players subscribed to their selection. */
	Set<UUID> selectionSubscribers() {
		return this.selectionSubscribers.keySet();
	}

	private void onSelectPosition(Player player, Message.SelectPosition select) {
		if (!this.speaks(player, PantographProtocol.VERSION_SELECTION)) {
			return;
		}
		// One request per corner at a time: finding the ground can mean generating chunks.
		String key = player.getUniqueId() + "/" + select.corner();
		if (!this.pendingSelections.add(key)) {
			this.send(player, Message.PositionSelected.failed(select.corner(), Message.Status.BUSY));
			return;
		}
		this.plugin.selectPosition(player, select).whenComplete((result, error) -> {
			this.pendingSelections.remove(key);
			if (error != null) {
				this.plugin.getSLF4JLogger().warn("Could not set pos{} of {} at {}, {}", select.corner(), player.getName(),
						select.x(), select.z(), error);
				result = Message.PositionSelected.failed(select.corner(), Message.Status.FAILED);
			}
			if (player.isOnline() && this.sessions.containsKey(player.getUniqueId())) {
				this.send(player, result);
				// The map shows the new selection now, not at the next check.
				this.sendSelection(player, false);
			}
		});
	}

	private void onMovePoint(Player player, Message.MovePoint move) {
		if (!this.speaks(player, PantographProtocol.VERSION_MOVE_POINT)) {
			return;
		}
		String key = player.getUniqueId() + "/move";
		if (!this.pendingSelections.add(key)) {
			this.send(player, Message.PositionSelected.failed(Message.SelectPosition.SECONDARY, Message.Status.BUSY));
			return;
		}
		this.plugin.movePoint(player, move).whenComplete((result, error) -> {
			this.pendingSelections.remove(key);
			if (error != null) {
				this.plugin.getSLF4JLogger().warn("Could not move point {} of {}'s selection to {}, {}", move.index(), player.getName(),
						move.toX(), move.toZ(), error);
				result = Message.PositionSelected.failed(Message.SelectPosition.SECONDARY, Message.Status.FAILED);
			}
			if (player.isOnline() && this.sessions.containsKey(player.getUniqueId())) {
				this.send(player, result);
				this.sendSelection(player, false);
			}
		});
	}

	private void onRemovePoint(Player player, Message.RemovePoint remove) {
		if (!this.speaks(player, PantographProtocol.VERSION_REMOVE_POINT)) {
			return;
		}
		Message.PointRemoved result;
		try {
			result = this.plugin.removePoint(player, remove);
		} catch (RuntimeException e) {
			this.plugin.getSLF4JLogger().warn("Could not remove point {} of {}'s selection", remove.index(), player.getName(), e);
			result = Message.PointRemoved.failed(Message.SelectPosition.SECONDARY, Message.Status.FAILED);
		}
		this.send(player, result);
		this.sendSelection(player, false);
	}

	/** Whether the player's mod completed the handshake with at least this protocol version. */
	private boolean speaks(Player player, int version) {
		Integer negotiated = this.sessions.get(player.getUniqueId());
		return negotiated != null && negotiated >= version;
	}

	/** Players subscribed to player positions. */
	Set<UUID> positionSubscribers() {
		return this.positionSubscribers;
	}

	@EventHandler
	public void onRegisterChannel(PlayerRegisterChannelEvent event) {
		if (PantographProtocol.CHANNEL.equals(event.getChannel())) {
			Message.Hello hello = this.pendingHellos.remove(event.getPlayer().getUniqueId());
			if (hello != null) {
				this.onHello(event.getPlayer(), hello);
			}
		}
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onWorldChange(PlayerChangedWorldEvent event) {
		if (this.sessions.containsKey(event.getPlayer().getUniqueId())) {
			this.sendWorldInfo(event.getPlayer(), event.getPlayer().getWorld());
		}
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		this.sessions.remove(event.getPlayer().getUniqueId());
		this.pendingHellos.remove(event.getPlayer().getUniqueId());
		this.positionSubscribers.remove(event.getPlayer().getUniqueId());
		this.selectionSubscribers.remove(event.getPlayer().getUniqueId());
	}

	/** Sends the current WorldInfo to everyone with a session, e.g. after a reload. */
	void resendAll() {
		for (UUID id : this.sessions.keySet()) {
			Player player = this.plugin.getServer().getPlayer(id);
			if (player != null) {
				this.sendWorldInfo(player, player.getWorld());
			}
		}
	}

	private void sendWorldInfo(Player player, World world) {
		this.send(player, this.plugin.worldInfo(world));
	}

	void send(Player player, Message message) {
		player.sendPluginMessage(this.plugin, PantographProtocol.CHANNEL, MessageCodec.encode(message));
	}
}
