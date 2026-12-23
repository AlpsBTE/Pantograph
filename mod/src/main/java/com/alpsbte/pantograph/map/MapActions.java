package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.protocol.PantographProtocol;
import com.alpsbte.pantograph.server.ServerChannel;
import com.mojang.blaze3d.Blaze3D;
import java.net.URI;
import java.util.Locale;
import java.util.function.Consumer;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;

/**
 * The actions for a spot on the map: teleporting there, setting a WorldEdit selection corner there and opening it
 * in a map site. Shared by the map's right-click menu and the browser extension, so both offer the same and explain
 * the same when they can't. Render thread only.
 */
public final class MapActions {

	private static final String TPLL = "tpll";

	/** Opens a page in the system's browser. The game test puts a stand-in here, so no browser opens. */
	public static Consumer<URI> browser = Blaze3D::openUri;

	private MapActions() {}

	/** The block column (x, z) at a position, as /tpll would land in it, or null outside the projection. */
	public static int[] blockAt(GeoPos target) {
		try {
			double[] xz = ProjectionContext.projection().fromGeo(target);
			return new int[] {(int) Math.floor(xz[0]), (int) Math.floor(xz[1])};
		} catch (OutOfProjectionBoundsException e) {
			return null;
		}
	}

	/** Why /tpll can't be used here, or null if it can. */
	public static Component teleportUnavailableReason(Minecraft minecraft, GeoPos target) {
		ClientPacketListener connection = minecraft.getConnection();
		if (connection == null) {
			return Component.translatable("pantograph.menu.teleport.not_connected");
		}
		// The server only sends commands the player may use, so this also covers missing permissions.
		if (connection.getCommands().getRoot().getChild(TPLL) == null) {
			return Component.translatable("pantograph.menu.teleport.unavailable");
		}
		// Known only from the server plugin: TerraPlusMinus refuses /tpll outside these bounds.
		Message.Bounds bounds = ProjectionContext.tpllBounds();
		if (bounds != null && !bounds.contains(target.lat(), target.lon())) {
			return Component.translatable("pantograph.menu.teleport.out_of_bounds");
		}
		return null;
	}

	/** Runs {@code /tpll <lat> <lon>}, as if typed in chat. @return whether it was sent */
	public static boolean teleport(Minecraft minecraft, GeoPos target) {
		ClientPacketListener connection = minecraft.getConnection();
		if (connection == null) {
			return false;
		}
		connection.sendCommand(String.format(Locale.ROOT, "%s %.7f %.7f", TPLL, target.lat(), target.lon()));
		return true;
	}

	/** Why the server can't set a selection corner in this block column (null: outside the projection), or null if it can. */
	public static Component selectUnavailableReason(Minecraft minecraft, int[] block) {
		if (minecraft.getConnection() == null) {
			return Component.translatable("pantograph.menu.teleport.not_connected");
		}
		ServerChannel.ServerPlugin plugin = ServerChannel.serverPlugin();
		if (plugin == null || !plugin.usable()) {
			return Component.translatable("pantograph.menu.select.no_plugin");
		}
		if (plugin.protocol() < PantographProtocol.VERSION_SELECTION) {
			return Component.translatable("pantograph.menu.select.old_plugin");
		}
		if (!plugin.canSelect()) {
			return Component.translatable("pantograph.menu.select.unsupported");
		}
		if (!ProjectionContext.available()) {
			return Component.translatable("pantograph.menu.select.no_terra_world");
		}
		if (block == null) {
			return Component.translatable("pantograph.menu.select.outside_projection");
		}
		return null;
	}

	/** Opens the spot in a map site, in the system's browser. */
	public static void openIn(ExternalMap site, GeoPos target) {
		browser.accept(site.uri(target));
	}
}
