package com.alpsbte.pantograph.commands;

import com.alpsbte.pantograph.Pantograph;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/** Sends the commands the player runs from the map as if typed in chat. Render thread only. */
public final class ChatCommands {

	private ChatCommands() {}

	/**
	 * Sends a command, and adds it to the chat's history (arrow up in chat) if the player turned that on.
	 *
	 * @param command as it is sent: without its leading slash
	 */
	public static void send(ClientPacketListener connection, String command) {
		String typed = "/" + command;
		// The chat's text field would cut off a longer one, and running what is left could do something else.
		if (Pantograph.config().command.addToChatHistory && typed.length() <= SharedConstants.MAX_CHAT_LENGTH) {
			Minecraft.getInstance().gui.hud.getChat().addRecentChat(typed);
		}
		connection.sendCommand(command);
	}
}
