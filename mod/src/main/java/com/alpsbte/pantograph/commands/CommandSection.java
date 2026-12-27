package com.alpsbte.pantograph.commands;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.map.sidebar.SettingRow;
import com.alpsbte.pantograph.map.sidebar.SettingsSection;
import java.util.List;
import net.minecraft.network.chat.Component;

/** The sidebar's "Command" section: how commands are run from the map. Every change is saved right away. */
public final class CommandSection {

	private CommandSection() {}

	public static SettingsSection create() {
		return new SettingsSection("command", Component.translatable("pantograph.sidebar.command"), List.of(
				new SettingRow.Toggle(Component.translatable("pantograph.commands.chat_history"),
						() -> settings().addToChatHistory, value -> change(() -> settings().addToChatHistory = value))));
	}

	private static PantographConfig.Command settings() {
		return Pantograph.config().command;
	}

	private static void change(Runnable change) {
		change.run();
		Pantograph.saveConfig();
	}
}
