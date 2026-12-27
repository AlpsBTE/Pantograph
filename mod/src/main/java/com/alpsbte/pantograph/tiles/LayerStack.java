package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.config.PantographConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The layers on the map, topmost first, each shown or hidden. Where a layer has no imagery, the ones below it show.
 * A layer is in it at most once.
 */
public final class LayerStack {

	/** A layer on the map. */
	public record Entry(MapLayer layer, boolean visible) {}

	private final Runnable onChange;
	private List<Entry> entries;
	private List<MapLayer> visible;

	/** @param onChange run after every change */
	private LayerStack(List<Entry> entries, Runnable onChange) {
		this.onChange = onChange;
		this.set(entries);
	}

	/** The config's layers, without those that don't exist (anymore). */
	public static LayerStack from(PantographConfig config, MapLayers layers, Runnable onChange) {
		List<Entry> entries = new ArrayList<>();
		for (PantographConfig.Layer saved : config.layers) {
			MapLayer layer = layers.get(saved.id);
			if (layer != null) {
				entries.add(new Entry(layer, saved.visible));
			}
		}
		return new LayerStack(entries, onChange);
	}

	/** As it is saved in the config. */
	public List<PantographConfig.Layer> toConfig() {
		List<PantographConfig.Layer> saved = new ArrayList<>();
		this.entries.forEach(entry -> saved.add(new PantographConfig.Layer(entry.layer().id(), entry.visible())));
		return saved;
	}

	/** Every layer, topmost first. */
	public List<Entry> entries() {
		return this.entries;
	}

	/** The layers that are shown, topmost first. */
	public List<MapLayer> visible() {
		return this.visible;
	}

	public boolean contains(MapLayer layer) {
		return this.indexOf(layer) >= 0;
	}

	/** Puts a layer on top of the others; nothing if it is on the map already. */
	public void add(MapLayer layer) {
		if (!this.contains(layer)) {
			this.change(list -> list.addFirst(new Entry(layer, true)));
		}
	}

	public void remove(MapLayer layer) {
		int index = this.indexOf(layer);
		if (index >= 0) {
			this.change(list -> list.remove(index));
		}
	}

	public void setVisible(MapLayer layer, boolean visible) {
		int index = this.indexOf(layer);
		if (index >= 0 && this.entries.get(index).visible() != visible) {
			this.change(list -> list.set(index, new Entry(layer, visible)));
		}
	}

	/** Moves a layer to a place in the order; 0 is the top. */
	public void move(MapLayer layer, int index) {
		int from = this.indexOf(layer);
		if (from < 0) {
			return;
		}
		int to = Math.clamp(index, 0, this.entries.size() - 1);
		if (from != to) {
			this.change(list -> list.add(to, list.remove(from)));
		}
	}

	/** Where a layer is in the order, 0 being the top; -1 if it isn't on the map. */
	public int indexOf(MapLayer layer) {
		for (int i = 0; i < this.entries.size(); i++) {
			if (this.entries.get(i).layer().id().equals(layer.id())) {
				return i;
			}
		}
		return -1;
	}

	private void change(Consumer<List<Entry>> change) {
		List<Entry> changed = new ArrayList<>(this.entries);
		change.accept(changed);
		this.set(changed);
		this.onChange.run();
	}

	private void set(List<Entry> entries) {
		this.entries = List.copyOf(entries);
		this.visible = this.entries.stream().filter(Entry::visible).map(Entry::layer).toList();
	}
}
