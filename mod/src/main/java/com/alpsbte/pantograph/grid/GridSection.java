package com.alpsbte.pantograph.grid;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.map.sidebar.SettingRow;
import com.alpsbte.pantograph.map.sidebar.SettingsSection;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** The sidebar's "Grid" section. Every change is saved right away. */
public final class GridSection {

	private static final int OPACITY_STEP = 10;

	private GridSection() {}

	public static SettingsSection create() {
		return new SettingsSection("grid", Component.translatable("pantograph.sidebar.grid"), List.of(
				new SettingRow.Toggle(Component.translatable("pantograph.grid.show"),
						() -> settings().show, value -> change(() -> settings().show = value)),
				new SettingRow.Choice<>(Component.translatable("pantograph.grid.type"), PantographConfig.Grid.Type.values(),
						type -> Component.translatable("pantograph.grid.type." + type.name().toLowerCase(Locale.ROOT)),
						() -> settings().type, value -> change(() -> settings().type = value)),
				new SettingRow.Choice<>(Component.translatable("pantograph.grid.color"), PantographConfig.Grid.Color.values(),
						color -> Component.translatable("pantograph.grid.color." + color.name().toLowerCase(Locale.ROOT)),
						() -> settings().color, value -> change(() -> settings().color = value)),
				new SettingRow.Stepper(Component.translatable("pantograph.grid.opacity"),
						() -> settings().opacity + "%",
						() -> change(() -> settings().opacity = Math.max(PantographConfig.Grid.MIN_OPACITY, settings().opacity - OPACITY_STEP)),
						() -> change(() -> settings().opacity = Math.min(PantographConfig.Grid.MAX_OPACITY, settings().opacity + OPACITY_STEP))),
				new SettingRow.Stepper(Component.translatable("pantograph.grid.width"),
						() -> settings().lineWidth + " px",
						() -> change(() -> settings().lineWidth = Math.max(1, settings().lineWidth - 1)),
						() -> change(() -> settings().lineWidth = Math.min(PantographConfig.Grid.MAX_LINE_WIDTH, settings().lineWidth + 1))),
				new SettingRow.Toggle(Component.translatable("pantograph.grid.minimap"),
						() -> settings().onMinimap, value -> change(() -> settings().onMinimap = value))));
	}

	private static PantographConfig.Grid settings() {
		return Pantograph.config().grid;
	}

	private static void change(Runnable change) {
		change.run();
		Pantograph.saveConfig();
	}
}
