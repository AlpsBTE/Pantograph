package com.alpsbte.pantograph.server;

import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.protocol.Message;
import com.alpsbte.pantograph.selection.WorldEditSelection;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Setting WorldEdit selection corners from the map through the server plugin, and the feedback for it.
 * The plugin finds the ground and sets the corner; we show what it answered. Render thread only.
 */
public final class Selections {

	/** A short message about the last request, shown on the map (or in the action bar when the map is closed). */
	public record Notice(Component text, boolean error, long shownAt, long until) {

		public boolean visible(long now) {
			return now < this.until;
		}
	}

	private static final long PENDING_MILLIS = 15_000;
	private static final long RESULT_MILLIS = 4_000;
	private static final long ERROR_MILLIS = 6_000;

	private static Notice notice = null;
	private static Message.PositionSelected lastResult = null;

	private Selections() {}

	/** The notice to show now, or null. */
	public static Notice notice() {
		return notice != null && notice.visible(System.currentTimeMillis()) ? notice : null;
	}

	/** Shows a short message on the map (or in the action bar). */
	public static void info(Component text) {
		show(text, false, RESULT_MILLIS);
	}

	/** The server's last answer on this connection, or null. */
	public static Message.PositionSelected lastResult() {
		return lastResult;
	}

	/** Forget the notice and answer, e.g. on a new connection. */
	public static void clear() {
		notice = null;
		lastResult = null;
	}

	/**
	 * Asks the server to set a corner to the ground of the column at block x, z.
	 *
	 * @param corner {@link Message.SelectPosition#PRIMARY} or {@link Message.SelectPosition#SECONDARY}
	 */
	public static void request(int corner, int x, int z) {
		if (ServerChannel.send(new Message.SelectPosition(corner, x, z))) {
			show(Component.translatable("pantograph.selection.pending", corner), false, PENDING_MILLIS);
		} else {
			show(Component.translatable("pantograph.selection.failed", corner), true, ERROR_MILLIS);
		}
	}

	/**
	 * Asks the server to move a point of the selection to the ground of another column.
	 *
	 * @param from the point as the server last sent it
	 */
	public static void move(int index, Message.SelectionPoint from, int toX, int toZ) {
		int corner = from.primary() ? Message.SelectPosition.PRIMARY : Message.SelectPosition.SECONDARY;
		if (ServerChannel.send(new Message.MovePoint(index, from.x(), from.z(), toX, toZ))) {
			WorldEditSelection.moveSent();
			show(Component.translatable("pantograph.selection.moving", corner), false, PENDING_MILLIS);
		} else {
			WorldEditSelection.cancelMove();
			show(Component.translatable("pantograph.selection.failed", corner), true, ERROR_MILLIS);
		}
	}

	static void onResult(Message.PositionSelected result) {
		lastResult = result;
		if (result.status() != Message.Status.OK) {
			// A move that didn't happen: show the point where it is.
			WorldEditSelection.cancelMove();
		}
		int corner = result.corner();
		if (result.status() == Message.Status.OK) {
			String coordinates = String.format(Locale.ROOT, "%d, %d, %d", result.x(), result.y(), result.z());
			Component text = Component.translatable("pantograph.selection.ok", corner, coordinates);
			String world = ProjectionContext.world();
			if (world != null && !world.equals(result.world())) {
				// The ground lies in a linked world above or below this one.
				text = Component.translatable("pantograph.selection.ok_other_world", corner, coordinates, result.world());
			}
			show(text, false, RESULT_MILLIS);
		} else {
			String key = "pantograph.selection.status." + result.status().name().toLowerCase(Locale.ROOT);
			Component reason = result.status() == Message.Status.OTHER_WORLD
					? Component.translatable(key, result.world())
					: Component.translatable(key);
			show(Component.translatable("pantograph.selection.error", corner, reason), true, ERROR_MILLIS);
		}
	}

	private static void show(Component text, boolean error, long millis) {
		long now = System.currentTimeMillis();
		notice = new Notice(text, error, now, now + millis);
		Minecraft minecraft = Minecraft.getInstance();
		// The map shows the notice itself; elsewhere the action bar does.
		if (!(minecraft.gui.screen() instanceof com.alpsbte.pantograph.map.MapScreen)) {
			minecraft.gui.hud.setOverlayMessage(error ? text.copy().withStyle(ChatFormatting.RED) : text, false);
		}
	}
}
