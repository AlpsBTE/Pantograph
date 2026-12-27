package com.alpsbte.pantograph.commands;

import com.alpsbte.pantograph.server.Selections;
import java.util.Optional;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;

/**
 * Runs commands from the map as if typed in chat, and shows the server's answer (WorldEdit's "Operation
 * completed" or its error) on the map, where chat isn't visible. Render thread only.
 */
public final class WorldEditCommands {

	/** How long after a command its answer is expected; each answer extends it a little for follow-up lines. */
	private static final long ANSWER_MILLIS = 5_000;
	private static final long FOLLOW_UP_MILLIS = 600;

	private static final TextColor RED = TextColor.fromLegacyFormat(ChatFormatting.RED);
	private static final TextColor DARK_RED = TextColor.fromLegacyFormat(ChatFormatting.DARK_RED);

	private static long awaitingAnswerUntil = 0;

	private WorldEditCommands() {}

	public static void register() {
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay || System.currentTimeMillis() > awaitingAnswerUntil) {
				return;
			}
			Minecraft.getInstance().execute(() -> {
				awaitingAnswerUntil = Math.min(awaitingAnswerUntil, System.currentTimeMillis() + FOLLOW_UP_MILLIS);
				Selections.message(message, isError(message));
			});
		});
	}

	/** Why a command can't be run, or null if it can. The server only sends the commands the player may use. */
	public static Component unavailableReason(String command) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection == null) {
			return Component.translatable("pantograph.menu.teleport.not_connected");
		}
		String node = CommandText.node(command);
		if (node.isEmpty()) {
			return Component.translatable("pantograph.commands.empty");
		}
		return connection.getCommands().getRoot().getChild(node) == null
				? Component.translatable("pantograph.commands.unavailable", "/" + node)
				: null;
	}

	/**
	 * Sends a command as typed in chat ({@code //line orange}), and shows it on the map until the answer comes.
	 *
	 * @return whether it was sent
	 */
	public static boolean run(String command) {
		String text = command.strip();
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection == null || text.isEmpty() || unavailableReason(text) != null) {
			return false;
		}
		ChatCommands.send(connection, CommandText.withoutSlash(text));
		awaitingAnswerUntil = System.currentTimeMillis() + ANSWER_MILLIS;
		Selections.message(Component.translatable("pantograph.commands.running", text), false);
		return true;
	}

	/** WorldEdit's errors are red. */
	private static boolean isError(Component message) {
		return message.visit((style, text) -> {
			TextColor color = style.getColor();
			return !text.isBlank() && (RED.equals(color) || DARK_RED.equals(color)) ? Optional.of(true) : Optional.empty();
		}, net.minecraft.network.chat.Style.EMPTY).orElse(false);
	}
}
