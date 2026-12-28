package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.tiles.LayerStack;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.tiles.TileSource;
import com.alpsbte.pantograph.tiles.TileTextures;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** The layers on the map in the game tests. */
final class TestLayers {

	private TestLayers() {}

	/** Puts just these layers on the map, topmost first. */
	static void show(ClientGameTestContext context, String... ids) {
		context.runOnClient(client -> {
			LayerStack stack = Pantograph.layerStack();
			for (LayerStack.Entry entry : stack.entries()) {
				stack.remove(entry.layer());
			}
			for (String id : List.of(ids).reversed()) {
				stack.add(Pantograph.layers().get(id));
			}
		});
	}

	/** Waits until everything on screen has been downloaded, and is drawn. */
	static void waitForTiles(ClientGameTestContext context) {
		// A tile that turns out to be missing asks for others.
		for (int i = 0; i < 3; i++) {
			context.waitTicks(10);
			context.waitFor(client -> Pantograph.loadedTiles().stream().anyMatch(tiles -> tiles.loadedCount() > 0)
					&& Pantograph.loadedTiles().stream().allMatch(tiles -> tiles.queuedDownloads() == 0), 20 * 60);
		}
		context.waitTicks(10);
	}

	/** Checks the layers on the map, topmost first; hidden ones in brackets. */
	static void expect(ClientGameTestContext context, String... expected) {
		List<String> layers = context.computeOnClient(client -> Pantograph.layerStack().entries().stream()
				.map(entry -> entry.visible() ? entry.layer().id() : "(" + entry.layer().id() + ")").toList());
		if (!layers.equals(List.of(expected))) {
			throw new AssertionError("Layers " + layers + ", expected " + List.of(expected));
		}
	}

	/** The credits of a layer's sources that have tiles loaded. */
	static Set<String> loadedCredits(String id) {
		List<TileSource> sources = Pantograph.layers().get(id).sources();
		return Pantograph.loadedTiles().stream().filter(tiles -> tiles.loadedCount() > 0).map(TileTextures::source)
				.filter(sources::contains).map(TileSource::attribution).collect(Collectors.toSet());
	}

	/** The tiles of a layer with one source that is on screen. */
	static TileTextures tiles(String id) {
		MapLayer layer = Pantograph.layers().get(id);
		return Pantograph.tiles(layer.sources().getFirst());
	}
}
