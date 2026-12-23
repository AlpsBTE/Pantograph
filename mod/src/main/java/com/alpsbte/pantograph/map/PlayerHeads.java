package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.players.OtherPlayers;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import org.joml.Matrix3x2fStack;

/**
 * Player heads on the map: the front of the head from the player's skin, with the outer (hat) layer on
 * top, and a thin dark outline. Every skin pixel covers a whole number of screen pixels, so the face
 * stays crisp at every GUI scale.
 */
public final class PlayerHeads {

	private static final int SKIN_SIZE = 64;
	private static final int OUTLINE = 0xC0000000;
	private static final int LABEL_BACKGROUND = 0x90000000;
	private static final int LABEL = 0xFFFFFFFF;

	private PlayerHeads() {}

	/** The player's skin: from the player list (tab), else the default skin for their UUID. */
	public static PlayerSkin skinOf(UUID id) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		PlayerInfo info = connection == null ? null : connection.getPlayerInfo(id);
		return info != null ? info.getSkin() : DefaultPlayerSkin.get(id);
	}

	/** The player's name as the player list (tab) shows it, with rank prefix and colours, else {@code name}. */
	public static Component displayNameOf(UUID id, String name) {
		Minecraft client = Minecraft.getInstance();
		ClientPacketListener connection = client.getConnection();
		PlayerInfo info = connection == null ? null : connection.getPlayerInfo(id);
		return info != null ? client.gui.hud.getTabList().getNameForDisplay(info) : Component.literal(name);
	}

	/** What a player is called on the full map. */
	public static Component nameOf(OtherPlayers.Entry player, PantographConfig.Players settings) {
		return settings.displayNames ? displayNameOf(player.id(), player.name()) : Component.literal(player.name());
	}

	/** Side length in screen pixels for a head of about {@code size} GUI pixels: a multiple of 8. */
	public static int sidePixels(int size, int guiScale) {
		return Math.max(1, Math.round(size * guiScale / 8f)) * 8;
	}

	/**
	 * @param centerX, centerY center in GUI units
	 * @param size             approximate side length in GUI units
	 * @return the side length actually drawn, in GUI units
	 */
	public static float draw(GuiGraphicsExtractor graphics, PlayerSkin skin, float centerX, float centerY, int size, int guiScale) {
		int side = sidePixels(size, guiScale);
		int pixel = side / 8;
		// Top left corner on a whole screen pixel.
		int left = Math.round(centerX * guiScale - side / 2f);
		int top = Math.round(centerY * guiScale - side / 2f);
		Identifier texture = skin.body().texturePath();

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		// Screen pixel units.
		pose.translate((float) left / guiScale, (float) top / guiScale);
		pose.scale(1f / guiScale);
		graphics.fill(-1, -1, side + 1, side + 1, OUTLINE);
		// Skin pixel units.
		pose.scale(pixel);
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture, 0, 0, 8, 8, 8, 8, 8, 8, SKIN_SIZE, SKIN_SIZE);
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture, 0, 0, 40, 8, 8, 8, 8, 8, SKIN_SIZE, SKIN_SIZE);
		pose.popMatrix();
		return (float) side / guiScale;
	}

	/**
	 * The name below or above a head.
	 *
	 * @param side the head's side length in GUI units, as returned by {@link #draw}
	 */
	public static void drawName(GuiGraphicsExtractor graphics, Font font, Component name, float centerX, float centerY, float side,
			boolean above) {
		int width = font.width(name);
		int x = Math.round(centerX - width / 2f);
		int y = above ? Math.round(centerY - side / 2) - 2 - font.lineHeight : Math.round(centerY + side / 2) + 2;
		graphics.fill(x - 2, y - 1, x + width + 1, y + font.lineHeight, LABEL_BACKGROUND);
		graphics.text(font, name, x, y, LABEL, false);
	}
}
