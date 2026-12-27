package com.alpsbte.pantograph.tiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.config.PantographConfig;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LayerStackTest {

	private final MapLayers layers = MapLayers.from(new PantographConfig());
	private final MapLayer osm = this.layers.get(MapLayers.OSM);
	private final MapLayer austria = this.layers.get(MapLayers.BASEMAP_AT);
	private final MapLayer swiss = this.layers.get(MapLayers.SWISSTOPO);
	private LayerStack stack;
	private int changes = 0;

	@BeforeEach
	void defaults() {
		this.stack = LayerStack.from(new PantographConfig(), this.layers, () -> this.changes++);
	}

	@Test
	void newLayersGoOnTop() {
		assertEquals(List.of(this.osm), this.stack.visible(), "the default");
		this.stack.add(this.austria);
		this.stack.add(this.swiss);
		assertEquals(List.of(this.swiss, this.austria, this.osm), this.stack.visible());
		assertEquals(2, this.changes);
		this.stack.add(this.austria);
		assertEquals(List.of(this.swiss, this.austria, this.osm), this.stack.visible(), "each only once");
		assertEquals(2, this.changes);
	}

	@Test
	void hideAndRemove() {
		this.stack.add(this.austria);
		this.stack.setVisible(this.osm, false);
		assertEquals(List.of(this.austria), this.stack.visible());
		assertTrue(this.stack.contains(this.osm), "a hidden layer keeps its place");
		this.stack.setVisible(this.osm, true);
		assertEquals(List.of(this.austria, this.osm), this.stack.visible());
		this.stack.remove(this.austria);
		this.stack.remove(this.osm);
		assertTrue(this.stack.entries().isEmpty());
		assertFalse(this.stack.contains(this.osm));
	}

	@Test
	void move() {
		this.stack.add(this.austria);
		this.stack.add(this.swiss);
		this.stack.move(this.swiss, 1);
		assertEquals(List.of(this.austria, this.swiss, this.osm), this.stack.visible());
		this.stack.move(this.austria, 99);
		assertEquals(List.of(this.swiss, this.osm, this.austria), this.stack.visible());
		this.stack.move(this.austria, 0);
		assertEquals(List.of(this.austria, this.swiss, this.osm), this.stack.visible());
		int before = this.changes;
		this.stack.move(this.swiss, 1);
		assertEquals(before, this.changes, "it is there already");
	}

	@Test
	void savedInTheConfig() {
		this.stack.add(this.austria);
		this.stack.setVisible(this.austria, false);
		PantographConfig config = new PantographConfig();
		config.layers = this.stack.toConfig();
		config.layers.add(new PantographConfig.Layer("removed-layer", true));
		assertEquals(this.stack.entries(), LayerStack.from(config, this.layers, () -> {}).entries());
	}
}
