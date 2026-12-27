package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.location.PlayerLocator;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.MapActions;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.server.Selections;
import java.util.Objects;
import java.util.UUID;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Makes the player follow a Google Street View in the browser: /tpll to where the panorama was taken, and the camera
 * turned as the panorama is. One view at a time: each start begins a new session and ends the one before, whose
 * updates are refused from then on, so the extension that sent them can tell its tab. Render thread only.
 */
public final class StreetViewSync {

	/**
	 * What a Street View shows.
	 *
	 * @param heading degrees clockwise from true north
	 * @param pitch   degrees above the horizon (negative: looking down)
	 */
	public record View(GeoPos pos, double heading, double pitch) {}

	/** The answer to an update: whether the session still syncs, and a message for the player if the view couldn't be followed fully. */
	public record Result(boolean active, Component problem) {}

	/** Panoramas closer than this to the last one (or to the player, at the start) are reached without a teleport. */
	private static final double SAME_SPOT_METRES = 1.0;
	/** How long to wait for a /tpll to move the player before giving up on turning the camera back after it. */
	private static final long TELEPORT_WAIT_MILLIS = 5_000;
	/**
	 * How quickly the camera catches up with the view, in seconds: each frame it covers the share of the way left that
	 * this time constant gives. The browser sends the view some 30 times a second, in steps (the compass reads whole
	 * degrees); easing turns them into one smooth movement, a few frames behind.
	 */
	private static final double EASE_SECONDS = 0.07;
	/** Close enough to the view to stop easing, in degrees. */
	private static final float SETTLED_DEGREES = 0.01f;
	/** How far ahead the heading is projected to find north in the world, in degrees of latitude. */
	private static final double HEADING_PROBE_DEGREES = 1e-4;

	private static String session;
	/** Where the last /tpll went, and while it is on its way, where the player was when it was sent. */
	private static GeoPos teleportTarget;
	private static Vec3 positionBeforeTeleport;
	private static long teleportSentAt;
	/** Where the camera eases to (Minecraft yaw and pitch), while it isn't there yet. */
	private static float targetYaw;
	private static float targetPitch;
	private static boolean easing;
	private static long lastFrameNanos;

	private StreetViewSync() {}

	/**
	 * Starts following a view, instead of whatever was followed before. The caller checks first that the player can
	 * teleport there ({@link MapActions#teleportUnavailableReason}), so there is a player.
	 *
	 * @return the new session
	 */
	public static String start(Minecraft minecraft, View start) {
		end();
		session = UUID.randomUUID().toString();
		follow(minecraft, start, false);
		Selections.info(Component.translatable("pantograph.streetview.started"));
		return session;
	}

	/** Whether this session is the one being followed. */
	public static boolean active(String id) {
		return session != null && session.equals(id);
	}

	/** Follows the view, if the session is still the one being followed. */
	public static Result update(Minecraft minecraft, String id, View next) {
		if (!active(id)) {
			return new Result(false, null);
		}
		return new Result(true, follow(minecraft, next, true));
	}

	/** Stops following, if the session is the one being followed. */
	public static void stop(Minecraft minecraft, String id) {
		if (active(id)) {
			end();
			Selections.info(Component.translatable("pantograph.streetview.stopped"));
		}
	}

	/** Each tick: ends with the connection; turns the camera back once a /tpll has moved the player, in case the server turned it. */
	public static void tick(Minecraft minecraft) {
		if (session == null) {
			return;
		}
		LocalPlayer player = minecraft.player;
		if (player == null || minecraft.getConnection() == null) {
			end();
			return;
		}
		if (positionBeforeTeleport != null) {
			if (player.position().distanceTo(positionBeforeTeleport) > 0.5) {
				positionBeforeTeleport = null;
				snapToTarget(player);
			} else if (System.currentTimeMillis() - teleportSentAt > TELEPORT_WAIT_MILLIS) {
				positionBeforeTeleport = null;
			}
		}
	}

	/**
	 * Each frame: eases the camera towards the view. Per frame rather than per tick, so it moves as smoothly as the
	 * game draws.
	 */
	public static void frame(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		if (!easing || session == null || player == null) {
			return;
		}
		long now = System.nanoTime();
		double seconds = Math.min(0.1, (now - lastFrameNanos) / 1e9);
		lastFrameNanos = now;
		float share = (float) (1 - Math.exp(-seconds / EASE_SECONDS));
		float yawLeft = Mth.wrapDegrees(targetYaw - player.getYRot());
		float pitchLeft = targetPitch - player.getXRot();
		if (Math.abs(yawLeft) < SETTLED_DEGREES && Math.abs(pitchLeft) < SETTLED_DEGREES) {
			snapToTarget(player);
			return;
		}
		applyRotation(player, player.getYRot() + yawLeft * share, player.getXRot() + pitchLeft * share);
	}

	private static void end() {
		easing = false;
		session = null;
		teleportTarget = null;
		positionBeforeTeleport = null;
	}

	/**
	 * Turns the camera to the view (eased if {@code smooth}, at once at a start), and teleports there if it is a
	 * different panorama. @return why it couldn't go there, or null
	 */
	private static Component follow(Minecraft minecraft, View next, boolean smooth) {
		LocalPlayer player = Objects.requireNonNull(minecraft.player);
		// The player is busy in the browser: without this, the game would count them as away and draw at 30, then
		// 10 frames per second, and the camera would stutter.
		minecraft.getFramerateLimitTracker().onInputReceived();
		turn(player, next, smooth);

		GeoPos from = teleportTarget;
		if (from == null) {
			from = PlayerLocator.locate(player, 1f).map(PlayerLocator.Fix::pos).orElse(null);
		}
		if (from != null && metresBetween(from, next.pos()) < SAME_SPOT_METRES) {
			return null;
		}
		Component reason = MapActions.teleportUnavailableReason(minecraft, next.pos());
		if (reason != null) {
			return reason;
		}
		// Not in the chat's history: a teleport for each panorama would push out everything else there.
		if (MapActions.teleport(minecraft, next.pos(), false)) {
			teleportTarget = next.pos();
			positionBeforeTeleport = player.position();
			teleportSentAt = System.currentTimeMillis();
		}
		return null;
	}

	/** Turns the camera to look as the view does: eased over the next frames, or at once. */
	private static void turn(LocalPlayer player, View target, boolean smooth) {
		targetYaw = Mth.wrapDegrees((float) yawFor(target.pos(), target.heading()));
		targetPitch = (float) Mth.clamp(-target.pitch(), -90, 90);
		if (!smooth) {
			snapToTarget(player);
		} else if (!easing) {
			easing = true;
			lastFrameNanos = System.nanoTime();
		}
	}

	/** Turns the camera to the target at once, the short way round, and stops easing. */
	private static void snapToTarget(LocalPlayer player) {
		applyRotation(player, player.getYRot() + Mth.wrapDegrees(targetYaw - player.getYRot()), targetPitch);
		easing = false;
	}

	/** Sets the rotation for this frame and the last tick alike, so the game's own tick interpolation doesn't move it further. */
	private static void applyRotation(LocalPlayer player, float yaw, float pitch) {
		player.setYRot(yaw);
		player.setXRot(pitch);
		player.yRotO = yaw;
		player.xRotO = pitch;
		player.setYHeadRot(yaw);
		player.setYBodyRot(yaw);
	}

	/**
	 * Minecraft yaw for a true heading at a spot. The BTE projection turns north differently in every region, so this
	 * projects a point a little way along the heading and takes the direction to it.
	 */
	public static double yawFor(GeoPos pos, double heading) {
		double h = Math.toRadians(heading);
		GeoPos ahead = new GeoPos(pos.lat() + Math.cos(h) * HEADING_PROBE_DEGREES,
				pos.lon() + Math.sin(h) * HEADING_PROBE_DEGREES / Math.cos(Math.toRadians(pos.lat())));
		if (ProjectionContext.available()) {
			try {
				double[] a = ProjectionContext.projection().fromGeo(pos);
				double[] b = ProjectionContext.projection().fromGeo(ahead);
				// Minecraft yaw: 0 faces +Z, 90 faces -X.
				return Math.toDegrees(Math.atan2(-(b[0] - a[0]), b[1] - a[1]));
			} catch (OutOfProjectionBoundsException e) {
				// Fall through: north as -Z.
			}
		}
		return Mth.wrapDegrees(heading + 180);
	}

	/** Distance between two spots in metres; precise enough for a few hundred metres. */
	private static double metresBetween(GeoPos a, GeoPos b) {
		double lat = Math.toRadians((a.lat() + b.lat()) / 2);
		double dy = (b.lat() - a.lat()) * 111_320;
		double dx = (b.lon() - a.lon()) * 111_320 * Math.cos(lat);
		return Math.hypot(dx, dy);
	}
}
