package com.alpsbte.pantograph.tiles;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** The texts of one of the mod's language files, without the game. */
record TestNames(JsonObject texts, Locale language) implements LayerNames {

	static final LayerNames ENGLISH = read("en_us", Locale.US);
	static final LayerNames GERMAN = read("de_de", Locale.GERMANY);

	private static LayerNames read(String file, Locale language) {
		return new TestNames(new Gson().fromJson(new InputStreamReader(
				TestNames.class.getResourceAsStream("/assets/pantograph/lang/" + file + ".json"), StandardCharsets.UTF_8), JsonObject.class), language);
	}

	@Override
	public String text(String key, Object... args) {
		return String.format(this.texts.get("pantograph.layers." + key).getAsString(), args);
	}
}
