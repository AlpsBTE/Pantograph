package com.alpsbte.pantograph.minimap;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.location.PlayerLocator;
import com.alpsbte.pantograph.grid.GridOverlay;
import com.alpsbte.pantograph.journeymap.JourneyMapOverlay;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.map.MapView;
import com.alpsbte.pantograph.map.PlayerHeads;
import com.alpsbte.pantograph.map.PlayerMarker;
import com.alpsbte.pantograph.players.OtherPlayers;
import com.alpsbte.pantograph.selection.SelectionOverlay;
import com.alpsbte.pantograph.map.TileRenderer;
import com.alpsbte.pantograph.tiles.MapLayer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;

/**
 * The minimap on the HUD: the selected map layer around the player, in a screen corner. North-up, or
 * turned so the player's facing direction is up. Below it, optionally, the player's coordinates and a
 * {@link CompassTape} with the real-world direction they face. Hidden while the full map or the debug screen is open.
 */
public final class Minimap implements HudElement {

	public static final Identifier ID = Identifier.fromNamespaceAndPath(Pantograph.MOD_ID, "minimap");

	private static final int MARGIN = 4;
	private static final int MARKER_SIZE = 14;

	private static final int BORDER = 0xFF000000;
	private static final int FRAME = 0xFF6B7078;
	private static final int BACKGROUND = 0xFFDDD8D0;
	private static final int PANEL = 0xA0000000;
	static final int TEXT = 0xFFFFFFFF;
	static final int TEXT_DIM = 0xFFB0B0B0;
	static final int NORTH = 0xFFE04040;

	private final MapView view = new MapView(16, PantographConfig.Minimap.MIN_ZOOM, 24);

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft client = Minecraft.getInstance();
		PantographConfig.Minimap settings = Pantograph.config().minimap;
		if (!settings.enabled || client.player == null || client.gui.screen() instanceof MapScreen
				|| client.gui.hud.getDebugOverlay().showDebugScreen()) {
			return;
		}
		Optional<PlayerLocator.Fix> fix = PlayerLocator.locate(client.player, deltaTracker.getGameTimeDeltaPartialTick(true));
		this.draw(graphics, client, settings, fix);
	}

	private void draw(GuiGraphicsExtractor graphics, Minecraft client, PantographConfig.Minimap settings, Optional<PlayerLocator.Fix> fix) {
		Font font = client.font;
		int size = settings.size;
		int guiScale = client.getWindow().getGuiScale();
		int coordinatesHeight = settings.showCoordinates ? font.lineHeight + 3 : 0;
		int directionHeight = settings.showDirection ? CompassTape.height(guiScale) : 0;
		int infoHeight = coordinatesHeight + directionHeight;
		int x = settings.corner.left() ? MARGIN + 1 : graphics.guiWidth() - MARGIN - 1 - size;
		int y = settings.corner.top() ? MARGIN + 1 : graphics.guiHeight() - MARGIN - 1 - size - infoHeight;
		double ratio = (double) client.getWindow().getWidth() / graphics.guiWidth();

		graphics.fill(x - 2, y - 2, x + size + 2, y + size + 2, BORDER);
		graphics.fill(x - 1, y - 1, x + size + 1, y + size + 1, FRAME);
		graphics.fill(x, y, x + size, y + size, BACKGROUND);

		graphics.enableScissor(x, y, x + size, y + size);
		float centerX = x + size / 2f;
		float centerY = y + size / 2f;
		if (fix.isPresent()) {
			double heading = fix.get().heading();
			boolean rotate = settings.rotate && !Double.isNaN(heading);
			List<String> credits = this.drawTiles(graphics, settings, fix.get(), rotate, heading, centerX, centerY, ratio);
			// View pixels to GUI units: around the view's center, turned like the tiles, onto the minimap's center.
			Matrix3x2f toGui = new Matrix3x2f().translate(centerX, centerY);
			if (rotate) {
				toGui.rotate((float) Math.toRadians(-heading));
			}
			toGui.scale((float) (1 / ratio)).translate((float) (-this.view.width() / 2), (float) (-this.view.height() / 2));
			PantographConfig.JourneyMap journeyMap = Pantograph.config().journeyMap;
			if (journeyMap.show && journeyMap.onMinimap) {
				JourneyMapOverlay.draw(graphics, this.view, toGui, new double[] {0, 0, this.view.width(), this.view.height()}, journeyMap, false);
			}
			PantographConfig.Grid grid = Pantograph.config().grid;
			if (grid.show && grid.onMinimap) {
				GridOverlay.draw(graphics, this.view, toGui, guiScale, new double[] {0, 0, this.view.width(), this.view.height()}, grid);
			}
			PantographConfig.Selection selection = Pantograph.config().selection;
			if (selection.onMinimap) {
				SelectionOverlay.draw(graphics, this.view, toGui, guiScale, new float[] {x, y, x + size, y + size}, selection,
						true, smallTextPixels(guiScale), Double.NaN, Double.NaN);
			}
			this.drawPlayers(graphics, client, settings, rotate, heading, centerX, centerY, ratio);
			PlayerMarker.draw(graphics, centerX, centerY, rotate ? 0 : heading, MARKER_SIZE);
			int creditHeight = this.drawCredit(graphics, font, String.join(", ", credits), x, y, size, guiScale);
			if (rotate) {
				this.drawNorth(graphics, font, centerX, centerY, size, heading, y + size - creditHeight);
			}
		} else {
			Component outside = MapScreen.unavailableMessage(true);
			List<FormattedCharSequence> lines = font.split(outside, size - 8);
			int top = (int) centerY - lines.size() * font.lineHeight / 2;
			for (int i = 0; i < lines.size(); i++) {
				graphics.centeredText(font, lines.get(i), (int) centerX, top + i * font.lineHeight, 0xFF404040);
			}
		}
		graphics.disableScissor();

		// Below the minimap, each if turned on: coordinates, then the direction tape.
		int rowTop = y + size + 2;
		if (infoHeight > 0) {
			graphics.fill(x - 2, rowTop, x + size + 2, rowTop + infoHeight, PANEL);
		}
		if (settings.showCoordinates) {
			String text = fix.map(f -> String.format(Locale.ROOT, "%.5f, %.5f", f.pos().lat(), f.pos().lon())).orElse("-");
			graphics.centeredText(font, text, (int) centerX, rowTop + 2, TEXT);
			rowTop += coordinatesHeight;
		}
		if (settings.showDirection) {
			double heading = fix.map(PlayerLocator.Fix::heading).orElse(Double.NaN);
			CompassTape.draw(graphics, font, x - 2, rowTop, size + 4, heading, guiScale);
		}
	}

	/** @return the credits of the sources drawn */
	private List<String> drawTiles(GuiGraphicsExtractor graphics, PantographConfig.Minimap settings, PlayerLocator.Fix fix,
			boolean rotate, double heading, float centerX, float centerY, double ratio) {
		// Turned, the square has to cover the minimap's diagonal.
		double side = rotate ? settings.size * Math.sqrt(2) + 2 : settings.size;
		this.view.setZoom(settings.zoom);
		this.view.setViewport(side * ratio, side * ratio);
		this.view.setCenter(fix.pos());

		MapLayer layer = Pantograph.layer();
		MapLayer fallback = Pantograph.layers().fallbackOf(layer);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		if (rotate) {
			// Facing direction up: turn the map against the heading, around the center.
			pose.translate(centerX, centerY);
			pose.rotate((float) Math.toRadians(-heading));
			pose.translate(-centerX, -centerY);
		}
		TileRenderer.Shown shown = TileRenderer.drawLayer(graphics, ratio, this.view,
				(float) (centerX - side / 2), (float) (centerY - side / 2), layer, fallback);
		pose.popMatrix();
		return shown.credits(layer, fallback, true);
	}

	/** The other players' heads, smaller than on the full map and without names. */
	private void drawPlayers(GuiGraphicsExtractor graphics, Minecraft client, PantographConfig.Minimap settings, boolean rotate,
			double heading, float centerX, float centerY, double ratio) {
		PantographConfig.Players players = Pantograph.config().players;
		if (!players.show || !players.onMinimap) {
			return;
		}
		int guiScale = client.getWindow().getGuiScale();
		int size = Math.max(PantographConfig.Players.MIN_HEAD_SIZE, players.headSize * 2 / 3);
		double angle = Math.toRadians(-heading);
		float tickProgress = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		for (OtherPlayers.Entry player : OtherPlayers.current(client, tickProgress)) {
			double[] xy = this.view.toScreen(player.pos());
			// Relative to the minimap's center, in GUI units.
			double dx = (xy[0] - this.view.width() / 2) / ratio;
			double dy = (xy[1] - this.view.height() / 2) / ratio;
			if (rotate) {
				double rx = dx * Math.cos(angle) - dy * Math.sin(angle);
				double ry = dx * Math.sin(angle) + dy * Math.cos(angle);
				dx = rx;
				dy = ry;
			}
			if (Math.abs(dx) > settings.size || Math.abs(dy) > settings.size) {
				continue;
			}
			PlayerHeads.draw(graphics, PlayerHeads.skinOf(player.id()), (float) (centerX + dx), (float) (centerY + dy), size, guiScale);
		}
	}

	/** An "N" near the edge, in the direction of north, kept above the credit at {@code bottom}. */
	private void drawNorth(GuiGraphicsExtractor graphics, Font font, float centerX, float centerY, int size, double heading, int bottom) {
		double angle = Math.toRadians(-heading);
		float radius = size / 2f - 7;
		int nx = Math.round(centerX + (float) Math.sin(angle) * radius);
		int ny = Math.min(Math.round(centerY - (float) Math.cos(angle) * radius), bottom - 7);
		graphics.fill(nx - 5, ny - 5, nx + 5, ny + 5, PANEL);
		graphics.centeredText(font, "N", nx + 1, ny - font.lineHeight / 2 + 1, NORTH);
	}

	/**
	 * Small text: one screen pixel per font pixel less than normal text (e.g. 3 instead of 4 at GUI
	 * scale 4), never a fraction, since font pixels have to land on whole screen pixels or glyphs come
	 * out unevenly scaled.
	 */
	static int smallTextPixels(int guiScale) {
		return Math.max(1, guiScale - 1);
	}

	/**
	 * The short source credit, small, in the bottom right corner of the minimap. Wrapped, never cut:
	 * the sources' licenses ask for it.
	 *
	 * <p>In {@link #smallTextPixels small text}, placed on whole screen pixels.
	 *
	 * @return the height it takes, in GUI units
	 */
	private int drawCredit(GuiGraphicsExtractor graphics, Font font, String credit, int x, int y, int size, int guiScale) {
		if (credit.isBlank()) {
			return 0;
		}
		int textPixels = smallTextPixels(guiScale);
		float scale = (float) textPixels / guiScale;

		// In screen pixels, from the minimap's bottom right corner.
		int right = (x + size) * guiScale;
		int bottom = (y + size) * guiScale;
		int pad = guiScale;
		List<FormattedCharSequence> lines = font.split(Component.literal(credit), (size * guiScale - 4 * pad) / textPixels);
		int widest = 0;
		for (FormattedCharSequence line : lines) {
			widest = Math.max(widest, font.width(line));
		}
		int lineHeight = font.lineHeight * textPixels;
		int textTop = bottom - lines.size() * lineHeight;

		int backgroundLeft = Math.floorDiv(right - widest * textPixels - 2 * pad, guiScale);
		int backgroundTop = Math.floorDiv(textTop - pad, guiScale);
		graphics.fill(backgroundLeft, backgroundTop, x + size, y + size, PANEL);

		Matrix3x2fStack pose = graphics.pose();
		for (int i = 0; i < lines.size(); i++) {
			int lineLeft = right - pad - font.width(lines.get(i)) * textPixels;
			pose.pushMatrix();
			pose.translate((float) lineLeft / guiScale, (float) (textTop + i * lineHeight) / guiScale);
			pose.scale(scale);
			graphics.text(font, lines.get(i), 0, 0, TEXT_DIM, false);
			pose.popMatrix();
		}
		return y + size - backgroundTop;
	}
}
