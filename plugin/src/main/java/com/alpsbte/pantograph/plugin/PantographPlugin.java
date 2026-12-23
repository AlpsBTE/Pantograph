package com.alpsbte.pantograph.plugin;

import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.protocol.PantographProtocol;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Server side of the Pantograph mod. Players without the mod are not affected: nothing is sent to a
 * client that didn't say Hello on the channel.
 */
public final class PantographPlugin extends JavaPlugin {

	/** TerraPlusMinus' plugin name and the package of its world generator. */
	static final String TERRA_PLUS_MINUS = "Terraplusminus";
	private static final String TERRA_PLUS_MINUS_PACKAGE = "de.btegermany.terraplusminus.";

	/** Plugin names of WorldEdit; FastAsyncWorldEdit implements its API. */
	private static final List<String> WORLD_EDIT = List.of("WorldEdit", "FastAsyncWorldEdit");

	private ClientChannel channel;

	@Override
	public void onEnable() {
		this.saveDefaultConfig();
		this.channel = new ClientChannel(this);
		this.getServer().getMessenger().registerOutgoingPluginChannel(this, PantographProtocol.CHANNEL);
		this.getServer().getMessenger().registerIncomingPluginChannel(this, PantographProtocol.CHANNEL, this.channel);
		this.getServer().getPluginManager().registerEvents(this.channel, this);

		Plugin terra = this.terraPlusMinus();
		if (terra == null) {
			this.getSLF4JLogger().info("TerraPlusMinus is not installed: worlds have no real-world position");
		} else {
			TerraPlusMinusSettings settings = TerraPlusMinusSettings.read(terra.getConfig());
			this.getSLF4JLogger().info("TerraPlusMinus {} found: offset x={} z={}", terra.getPluginMeta().getVersion(),
					settings.xOffset(), settings.zOffset());
			for (World world : this.getServer().getWorlds()) {
				Message.WorldInfo info = this.worldInfo(world);
				this.getSLF4JLogger().info("  {}: {}", world.getName(),
						info.terraWorld() ? "TerraPlusMinus world, y offset " + info.yOffset() : "no real-world position");
			}
		}

		if (!this.getConfig().getBoolean("selection.enabled", true)) {
			this.getSLF4JLogger().info("WorldEdit selections on the map are turned off (selection.enabled: false)");
		} else if (this.worldEdit() == null) {
			this.getSLF4JLogger().info("WorldEdit is not installed: no selections on the map");
		} else {
			this.getSLF4JLogger().info("Players can see and set their WorldEdit selection on the map ({} {})",
					this.worldEdit().getName(), this.worldEdit().getPluginMeta().getVersion());
			long interval = Math.max(1, this.getConfig().getLong("selection.interval-ticks", 10));
			this.getServer().getScheduler().runTaskTimer(this, (Runnable) this::broadcastSelections, interval, interval);
		}

		if (this.getConfig().getBoolean("player-positions.enabled", true)) {
			long interval = Math.max(1, this.getConfig().getLong("player-positions.interval-ticks", 20));
			this.getServer().getScheduler().runTaskTimer(this, (Runnable) this::broadcastPlayerPositions, interval, interval);
			this.getSLF4JLogger().info("Sharing player positions with the mod every {} ticks", interval);
		} else {
			this.getSLF4JLogger().info("Player positions are not shared (player-positions.enabled: false)");
		}
	}

	@Override
	public void onDisable() {
		this.getServer().getMessenger().unregisterIncomingPluginChannel(this);
		this.getServer().getMessenger().unregisterOutgoingPluginChannel(this);
	}

	/** Sends every subscribed player the positions of the others. */
	private void broadcastPlayerPositions() {
		if (this.channel.positionSubscribers().isEmpty()) {
			return;
		}
		List<Located> located = this.locatePlayers();
		for (UUID id : this.channel.positionSubscribers()) {
			Player viewer = this.getServer().getPlayer(id);
			if (viewer != null) {
				this.channel.send(viewer, positionsFor(viewer, located));
			}
		}
	}

	/** Sends one subscribed player the positions of the others, now. */
	void sendPlayerPositions(Player viewer) {
		if (!this.getConfig().getBoolean("selection.enabled", true)) {
			this.getSLF4JLogger().info("WorldEdit selections on the map are turned off (selection.enabled: false)");
		} else if (this.worldEdit() == null) {
			this.getSLF4JLogger().info("WorldEdit is not installed: no selections on the map");
		} else {
			this.getSLF4JLogger().info("Players can see and set their WorldEdit selection on the map ({} {})",
					this.worldEdit().getName(), this.worldEdit().getPluginMeta().getVersion());
			long interval = Math.max(1, this.getConfig().getLong("selection.interval-ticks", 10));
			this.getServer().getScheduler().runTaskTimer(this, (Runnable) this::broadcastSelections, interval, interval);
		}

		if (this.getConfig().getBoolean("player-positions.enabled", true)) {
			this.channel.send(viewer, positionsFor(viewer, this.locatePlayers()));
		}
	}

	private record Located(Player player, Message.PlayerPosition position) {}

	/** Everyone in a world with a real-world position, except spectators. */
	private List<Located> locatePlayers() {
		Plugin terra = this.terraPlusMinus();
		if (terra == null) {
			return List.of();
		}
		TerraPlusMinusSettings settings = TerraPlusMinusSettings.read(terra.getConfig());
		Map<World, Boolean> terraWorlds = new HashMap<>();
		List<Located> located = new ArrayList<>();
		for (Player player : this.getServer().getOnlinePlayers()) {
			World world = player.getWorld();
			if (player.getGameMode() == GameMode.SPECTATOR || !terraWorlds.computeIfAbsent(world, PantographPlugin::isTerraWorld)) {
				continue;
			}
			Location location = player.getLocation();
			float elevation = (float) (location.getY() - settings.yOffsetOf(world.getName()));
			located.add(new Located(player, new Message.PlayerPosition(player.getUniqueId(), player.getName(), world.getName(),
					location.getX(), location.getZ(), elevation)));
		}
		return located;
	}

	/** The positions a viewer may see: not their own, only players they can see (vanish plugins hide players). */
	private static Message.PlayerPositions positionsFor(Player viewer, List<Located> located) {
		List<Message.PlayerPosition> visible = new ArrayList<>();
		for (Located entry : located) {
			if (!entry.player().equals(viewer) && viewer.canSee(entry.player())
					&& visible.size() < PantographProtocol.MAX_PLAYERS) {
				visible.add(entry.position());
			}
		}
		return new Message.PlayerPositions(visible);
	}

	/** Sends every player subscribed to their selection its current state, if it changed. */
	private void broadcastSelections() {
		for (UUID id : this.channel.selectionSubscribers()) {
			Player player = this.getServer().getPlayer(id);
			if (player != null) {
				this.channel.sendSelection(player, false);
			}
		}
	}

	/**
	 * A player's WorldEdit selection for the map. Empty without WorldEdit, and for selections in worlds
	 * without a real-world position (the map couldn't place them).
	 */
	Message.Selection selectionOf(Player player) {
		if (!this.selectionAvailable() || this.terraPlusMinus() == null) {
			return Message.Selection.NONE;
		}
		Message.Selection selection = WorldEditSelections.current(player);
		World world = selection.empty() ? null : this.getServer().getWorld(selection.world());
		return world != null && isTerraWorld(world) ? selection : Message.Selection.NONE;
	}

	/** {@code PantographProtocol.FEATURE_*} flags this server offers. */
	int features() {
		return this.selectionAvailable() ? PantographProtocol.FEATURE_SELECTION : 0;
	}

	private boolean selectionAvailable() {
		return this.getConfig().getBoolean("selection.enabled", true) && this.worldEdit() != null;
	}

	/**
	 * Sets a corner of the player's WorldEdit selection to the ground of a column of their world, as if they
	 * had used /tpll there and clicked the block under their feet with the wand. Main thread; the future
	 * completes on the main thread.
	 */
	CompletableFuture<Message.PositionSelected> selectPosition(Player player, Message.SelectPosition request) {
		int corner = request.corner();
		Plugin terra = this.terraPlusMinus();
		if (!this.selectionAvailable()) {
			return completed(Message.PositionSelected.failed(corner, Message.Status.UNSUPPORTED));
		}
		if (!WorldEditSelections.mayUse(player)) {
			return completed(Message.PositionSelected.failed(corner, Message.Status.NO_PERMISSION));
		}
		if (terra == null || !isTerraWorld(player.getWorld())) {
			return completed(Message.PositionSelected.failed(corner, Message.Status.NOT_TERRA_WORLD));
		}
		GroundFinder finder = new GroundFinder(TerraPlusMinusSettings.read(terra.getConfig()),
				this.getConfig().getString("selection.generate-chunks-permission", "t+-.tpll.ungenerated-chunks"));
		return finder.find(player, player.getWorld(), request.x(), request.z()).thenApply(ground -> {
			if (!ground.ok()) {
				return Message.PositionSelected.failed(corner, ground.failure());
			}
			if (!player.isOnline()) {
				return Message.PositionSelected.failed(corner, Message.Status.FAILED);
			}
			Message.Status status = WorldEditSelections.select(player, ground.world(), request.x(), ground.y(), request.z(),
					corner == Message.SelectPosition.PRIMARY);
			return status == Message.Status.OK
					? new Message.PositionSelected(corner, status, ground.world().getName(), request.x(), ground.y(), request.z())
					: Message.PositionSelected.failed(corner, status);
		});
	}

	/**
	 * Moves a point of the player's selection to the ground of another column of the selection's world. Main
	 * thread; the future completes on the main thread.
	 */
	CompletableFuture<Message.PositionSelected> movePoint(Player player, Message.MovePoint request) {
		Plugin terra = this.terraPlusMinus();
		PointRequest checked = this.checkPointRequest(player, request.index());
		int corner = checked.corner();
		if (checked.failure() != null) {
			return completed(Message.PositionSelected.failed(corner, checked.failure()));
		}
		World world = this.getServer().getWorld(checked.selection().world());
		if (terra == null || world == null || !isTerraWorld(world)) {
			return completed(Message.PositionSelected.failed(corner, Message.Status.NOT_TERRA_WORLD));
		}
		GroundFinder finder = new GroundFinder(TerraPlusMinusSettings.read(terra.getConfig()),
				this.getConfig().getString("selection.generate-chunks-permission", "t+-.tpll.ungenerated-chunks"));
		return finder.find(player, world, request.toX(), request.toZ()).thenApply(ground -> {
			if (!ground.ok()) {
				return Message.PositionSelected.failed(corner, ground.failure());
			}
			if (!ground.world().equals(world)) {
				// A selection lies in one world; this point's ground is in another one.
				return new Message.PositionSelected(corner, Message.Status.OTHER_WORLD, ground.world().getName(), 0, 0, 0);
			}
			if (!player.isOnline()) {
				return Message.PositionSelected.failed(corner, Message.Status.FAILED);
			}
			Message.Status status = WorldEditSelections.move(player, world, request.index(), request.fromX(), request.fromZ(),
					request.toX(), ground.y(), request.toZ());
			return status == Message.Status.OK
					? new Message.PositionSelected(corner, status, world.getName(), request.toX(), ground.y(), request.toZ())
					: Message.PositionSelected.failed(corner, status);
		});
	}

	/** Removes a point of the player's selection. Main thread. */
	Message.PointRemoved removePoint(Player player, Message.RemovePoint request) {
		PointRequest checked = this.checkPointRequest(player, request.index());
		int corner = checked.corner();
		if (checked.failure() != null) {
			return Message.PointRemoved.failed(corner, checked.failure());
		}
		Message.SelectionPoint point = checked.selection().points().get(request.index());
		Message.Status status = WorldEditSelections.remove(player, request.index(), request.x(), request.z());
		return status == Message.Status.OK
				? new Message.PointRemoved(corner, status, checked.selection().world(), point.x(), point.y(), point.z())
				: Message.PointRemoved.failed(corner, status);
	}

	/**
	 * A request about point {@code index} of the player's selection (MovePoint, RemovePoint), checked.
	 *
	 * @param corner  the point's corner, or 2 if there is no such point
	 * @param failure why it can't be done, or null
	 */
	private record PointRequest(Message.Selection selection, int corner, Message.Status failure) {}

	private PointRequest checkPointRequest(Player player, int index) {
		if (!this.selectionAvailable()) {
			return new PointRequest(Message.Selection.NONE, Message.SelectPosition.SECONDARY, Message.Status.UNSUPPORTED);
		}
		Message.Selection selection = WorldEditSelections.current(player);
		if (index >= selection.points().size()) {
			return new PointRequest(selection, Message.SelectPosition.SECONDARY, Message.Status.CHANGED);
		}
		int corner = selection.points().get(index).corner();
		Message.Status failure = WorldEditSelections.mayUse(player) ? null : Message.Status.NO_PERMISSION;
		return new PointRequest(selection, corner, failure);
	}

	private static CompletableFuture<Message.PositionSelected> completed(Message.PositionSelected result) {
		return CompletableFuture.completedFuture(result);
	}

	private Plugin worldEdit() {
		for (String name : WORLD_EDIT) {
			Plugin plugin = this.getServer().getPluginManager().getPlugin(name);
			if (plugin != null && plugin.isEnabled()) {
				return plugin;
			}
		}
		return null;
	}

	/** The real-world context of a world, read from TerraPlusMinus' current config. */
	Message.WorldInfo worldInfo(World world) {
		Plugin terra = this.terraPlusMinus();
		if (terra == null || !isTerraWorld(world)) {
			return TerraPlusMinusSettings.noTerra(world.getName());
		}
		return TerraPlusMinusSettings.read(terra.getConfig()).worldInfo(world.getName(), true);
	}

	private Plugin terraPlusMinus() {
		Plugin plugin = this.getServer().getPluginManager().getPlugin(TERRA_PLUS_MINUS);
		return plugin != null && plugin.isEnabled() ? plugin : null;
	}

	/** Whether TerraPlusMinus generates the world. */
	private static boolean isTerraWorld(World world) {
		ChunkGenerator generator = world.getGenerator();
		return generator != null && generator.getClass().getName().startsWith(TERRA_PLUS_MINUS_PACKAGE);
	}
}
