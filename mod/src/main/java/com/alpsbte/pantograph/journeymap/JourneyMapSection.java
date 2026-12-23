package com.alpsbte.pantograph.journeymap;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.map.sidebar.SettingRow;
import com.alpsbte.pantograph.map.sidebar.SettingsSection;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/** The sidebar's "JourneyMap" section, only there with JourneyMap installed. Every change is saved right away. */
public final class JourneyMapSection {

	private static final int OPACITY_STEP = 10;

	private JourneyMapSection() {}

	/** @param status what its map shows, or why nothing */
	public static SettingsSection create(Supplier<Component> status) {
		return new SettingsSection("journeymap", Component.translatable("pantograph.sidebar.journeymap"), List.of(
				new SettingRow.Toggle(Component.translatable("pantograph.journeymap.show"),
						() -> settings().show, value -> {
							change(() -> settings().show = value);
							if (!value) {
								// Off: free the textures.
								JourneyMapOverlay.reset();
							}
						}),
				new SettingRow.Stepper(Component.translatable("pantograph.journeymap.opacity"),
						() -> settings().opacity + "%",
						() -> change(() -> settings().opacity = Math.max(PantographConfig.JourneyMap.MIN_OPACITY, settings().opacity - OPACITY_STEP)),
						() -> change(() -> settings().opacity = Math.min(PantographConfig.JourneyMap.MAX_OPACITY, settings().opacity + OPACITY_STEP))),
				new SettingRow.Choice<>(Component.translatable("pantograph.journeymap.type"), PantographConfig.JourneyMap.MapType.values(),
						type -> Component.translatable("pantograph.journeymap.type." + type.name().toLowerCase(Locale.ROOT)),
						() -> settings().type, value -> change(() -> settings().type = value)),
				new SettingRow.Toggle(Component.translatable("pantograph.journeymap.minimap"),
						() -> settings().onMinimap, value -> change(() -> settings().onMinimap = value)),
				new SettingRow.Info(status)));
	}

	private static PantographConfig.JourneyMap settings() {
		return Pantograph.config().journeyMap;
	}

	private static void change(Runnable change) {
		change.run();
		Pantograph.saveConfig();
	}
}
