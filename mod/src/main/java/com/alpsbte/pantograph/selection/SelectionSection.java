package com.alpsbte.pantograph.selection;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.map.sidebar.SettingRow;
import com.alpsbte.pantograph.map.sidebar.SettingsSection;
import com.alpsbte.pantograph.server.ServerChannel;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** The sidebar's "Selection" section: how the WorldEdit selection is shown. Every change is saved right away. */
public final class SelectionSection {

	private SelectionSection() {}

	public static SettingsSection create() {
		return new SettingsSection("selection", Component.translatable("pantograph.sidebar.selection"), List.of(
				new SettingRow.Toggle(Component.translatable("pantograph.selection.show"),
						() -> settings().show, value -> change(() -> settings().show = value)),
				new SettingRow.Choice<>(Component.translatable("pantograph.selection.color"), PantographConfig.Selection.Color.values(),
						color -> Component.translatable("pantograph.selection.color." + color.name().toLowerCase(Locale.ROOT)),
						() -> settings().color, value -> change(() -> settings().color = value)),
				new SettingRow.Toggle(Component.translatable("pantograph.selection.fill"),
						() -> settings().fill, value -> change(() -> settings().fill = value)),
				new SettingRow.Toggle(Component.translatable("pantograph.selection.minimap"),
						() -> settings().onMinimap, value -> change(() -> settings().onMinimap = value))));
	}

	private static PantographConfig.Selection settings() {
		return Pantograph.config().selection;
	}

	private static void change(Runnable change) {
		change.run();
		Pantograph.saveConfig();
		// The server only sends the selection while it's shown somewhere.
		ServerChannel.updateSubscription();
	}
}
