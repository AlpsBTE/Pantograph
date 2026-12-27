package com.alpsbte.pantograph.tiles;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** What categories and places are called, in the game's language. */
public interface LayerNames {

	LayerNames GAME = new LayerNames() {
		@Override
		public String text(String key, Object... args) {
			return Component.translatable("pantograph.layers." + key, args).getString();
		}

		@Override
		public Locale language() {
			// "de_at"
			String[] parts = Minecraft.getInstance().getLanguageManager().getSelected().split("_");
			return parts.length < 2 ? Locale.of(parts[0]) : Locale.of(parts[0], parts[1]);
		}
	};

	/** One of the texts about layers. */
	String text(String key, Object... args);

	Locale language();

	default String country(String code) {
		return Countries.name(code, this.language());
	}

	/** One layer of a category: "Orthophoto". */
	default String kind(LayerCategory category) {
		return this.text("kind." + category.key());
	}

	/** All of a category: "Orthophotos". */
	default String category(LayerCategory category) {
		return this.text("category." + category.key());
	}
}
