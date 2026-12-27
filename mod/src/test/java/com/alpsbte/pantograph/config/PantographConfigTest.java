package com.alpsbte.pantograph.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PantographConfigTest {

	@TempDir
	Path folder;

	/** The layers a config file has: their ids, hidden ones in brackets. */
	private List<String> layers(String json) throws IOException {
		Path file = this.folder.resolve("pantograph.json");
		Files.writeString(file, json);
		return PantographConfig.load(file).layers.stream().map(layer -> layer.visible ? layer.id : "(" + layer.id + ")").toList();
	}

	@Test
	void layers() throws IOException {
		assertEquals(List.of("osm"), PantographConfig.load(this.folder.resolve("none.json")).layers.stream().map(layer -> layer.id).toList());
		assertEquals(List.of("a", "(b)", "c"), this.layers("""
				{"layers": [{"id": "a"}, {"id": "b", "visible": false}, {"id": "a"}, null, {}, {"id": "c", "visible": true}]}"""));
		assertEquals(List.of(), this.layers("{\"layers\": []}"), "none is a choice too");
		assertEquals(List.of("osm"), this.layers("{\"layers\": null}"));
	}

	@Test
	void favoriteLayers() throws IOException {
		Path file = this.folder.resolve("pantograph.json");
		Files.writeString(file, "{\"favoriteLayers\": [\"a\", null, \"b\"]}");
		assertEquals(List.of("a", "b"), PantographConfig.load(file).favoriteLayers);
		assertEquals(List.of("a", "b"), PantographConfig.load(file).favoriteLayers, "from the file as it was written back");
		Files.writeString(file, "{}");
		assertEquals(List.of(), PantographConfig.load(file).favoriteLayers);
	}

	/** Off unless turned on, also in files from before the option. */
	@Test
	void chatHistory() throws IOException {
		Path file = this.folder.resolve("pantograph.json");
		for (String json : List.of("{}", "{\"command\": null}", "{\"command\": {}}")) {
			Files.writeString(file, json);
			assertFalse(PantographConfig.load(file).command.addToChatHistory, json);
		}
		Files.writeString(file, "{\"command\": {\"addToChatHistory\": true}}");
		assertTrue(PantographConfig.load(file).command.addToChatHistory);
		assertTrue(PantographConfig.load(file).command.addToChatHistory, "from the file as it was written back");
	}

	/** In 1.0.0 there was one layer, with another where it had no imagery. */
	@Test
	void oldLayerSelection() throws IOException {
		assertEquals(List.of("osm"), this.layers("{}"));
		assertEquals(List.of("osm"), this.layers("{\"layer\": \"osm\"}"));
		assertEquals(List.of("swisstopo-swissimage", "sentinel-2-cloudless"), this.layers("{\"layer\": \"swisstopo-swissimage\"}"));
		assertEquals(List.of("basemap-at-map", "osm"), this.layers("{\"layer\": \"basemap-at-map\"}"));
		assertEquals(List.of("topo", "osm"), this.layers("""
				{"layer": "topo", "customLayers": [{"id": "other", "fallback": "x"}, {"id": "topo", "url": "u", "fallback": "osm"}]}"""));
	}
}
