package com.alpsbte.pantograph.minimap;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.map.sidebar.SettingRow;
import com.alpsbte.pantograph.map.sidebar.SettingsSection;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** The sidebar's "Minimap" section. Every change is saved right away. */
public final class MinimapSection {

	private static final int SIZE_STEP = 16;
	private static final double ZOOM_STEP = 0.5;

	private MinimapSection() {}

	public static SettingsSection create() {
		return new SettingsSection("minimap", Component.translatable("pantograph.sidebar.minimap"), List.of(
				new SettingRow.Toggle(Component.translatable("pantograph.minimap.show"),
						() -> settings().enabled, value -> change(() -> settings().enabled = value)),
				new SettingRow.CornerPicker<>(Component.translatable("pantograph.minimap.position"),
						new PantographConfig.Corner[] {
							PantographConfig.Corner.TOP_LEFT, PantographConfig.Corner.TOP_RIGHT,
							PantographConfig.Corner.BOTTOM_LEFT, PantographConfig.Corner.BOTTOM_RIGHT},
						() -> settings().corner, value -> change(() -> settings().corner = value)),
				new SettingRow.Stepper(Component.translatable("pantograph.minimap.size"),
						() -> Integer.toString(settings().size),
						() -> change(() -> settings().size = Math.max(PantographConfig.Minimap.MIN_SIZE, settings().size - SIZE_STEP)),
						() -> change(() -> settings().size = Math.min(PantographConfig.Minimap.MAX_SIZE, settings().size + SIZE_STEP))),
				new SettingRow.Stepper(Component.translatable("pantograph.minimap.zoom"),
						() -> String.format(Locale.ROOT, "%.1f", settings().zoom),
						() -> change(() -> settings().zoom = Math.max(PantographConfig.Minimap.MIN_ZOOM, settings().zoom - ZOOM_STEP)),
						() -> change(() -> settings().zoom = Math.min(Pantograph.config().map.maxZoom, settings().zoom + ZOOM_STEP))),
				new SettingRow.Toggle(Component.translatable("pantograph.minimap.rotate"),
						() -> settings().rotate, value -> change(() -> settings().rotate = value)),
				new SettingRow.Toggle(Component.translatable("pantograph.minimap.coordinates"),
						() -> settings().showCoordinates, value -> change(() -> settings().showCoordinates = value)),
				new SettingRow.Toggle(Component.translatable("pantograph.minimap.direction"),
						() -> settings().showDirection, value -> change(() -> settings().showDirection = value))));
	}

	private static PantographConfig.Minimap settings() {
		return Pantograph.config().minimap;
	}

	private static void change(Runnable change) {
		change.run();
		Pantograph.saveConfig();
	}
}
