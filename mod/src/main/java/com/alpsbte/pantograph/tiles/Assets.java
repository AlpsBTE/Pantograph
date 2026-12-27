package com.alpsbte.pantograph.tiles;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** Reads the mod's own JSON files. */
final class Assets {

	private Assets() {}

	/** @param path below the mod's assets, e.g. "countries.json" */
	static <T> T read(String path, TypeToken<T> type) {
		try (InputStream in = Assets.class.getResourceAsStream("/assets/pantograph/" + path)) {
			if (in == null) {
				throw new IllegalArgumentException("No asset " + path);
			}
			return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), type);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
