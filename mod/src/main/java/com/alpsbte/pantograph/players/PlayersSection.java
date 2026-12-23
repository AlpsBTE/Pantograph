package com.alpsbte.pantograph.players;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.map.sidebar.SettingRow;
import com.alpsbte.pantograph.map.sidebar.SettingsSection;
import com.alpsbte.pantograph.server.ServerChannel;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** The sidebar's "Players" section. Every change is saved right away. */
public final class PlayersSection {

	private static final int SIZE_STEP = 2;

	private PlayersSection() {}

	public static SettingsSection create() {
		return new SettingsSection("players", Component.translatable("pantograph.sidebar.players"), List.of(
				new SettingRow.Toggle(Component.translatable("pantograph.players.show"),
						() -> settings().show, value -> {
							change(() -> settings().show = value);
							ServerChannel.updateSubscription();
						}),
				new SettingRow.Toggle(Component.translatable("pantograph.players.names"),
						() -> settings().showNames, value -> change(() -> settings().showNames = value)),
				new SettingRow.Choice<>(Component.translatable("pantograph.players.name_position"), PantographConfig.Players.NamePosition.values(),
						position -> Component.translatable("pantograph.players.name_position." + position.name().toLowerCase(Locale.ROOT)),
						() -> settings().namePosition, value -> change(() -> settings().namePosition = value)),
				new SettingRow.Toggle(Component.translatable("pantograph.players.display_names"),
						() -> settings().displayNames, value -> change(() -> settings().displayNames = value)),
				new SettingRow.Toggle(Component.translatable("pantograph.players.minimap"),
						() -> settings().onMinimap, value -> change(() -> settings().onMinimap = value)),
				new SettingRow.Stepper(Component.translatable("pantograph.players.head_size"),
						() -> Integer.toString(settings().headSize),
						() -> change(() -> settings().headSize = Math.max(PantographConfig.Players.MIN_HEAD_SIZE, settings().headSize - SIZE_STEP)),
						() -> change(() -> settings().headSize = Math.min(PantographConfig.Players.MAX_HEAD_SIZE, settings().headSize + SIZE_STEP)))));
	}

	private static PantographConfig.Players settings() {
		return Pantograph.config().players;
	}

	private static void change(Runnable change) {
		change.run();
		Pantograph.saveConfig();
	}
}
