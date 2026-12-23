package com.alpsbte.pantograph.commands;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

/** The game's blocks as WorldEdit names them, with their items as icons. Render thread only. */
public final class Blocks {

	/**
	 * @param id   as typed in a pattern: the path for vanilla blocks ("orange_wool"), else namespace:path
	 * @param icon empty for blocks without an item (air, fire, ...)
	 */
	public record Entry(String id, ItemStack icon) {}

	private static List<Entry> all = null;
	private static final Map<String, ItemStack> ICONS = new HashMap<>();
	private static String lastQuery = null;
	private static List<Entry> lastMatches = List.of();

	private Blocks() {}

	/** Every block, alphabetically. */
	public static List<Entry> all() {
		if (all == null) {
			List<Entry> entries = new ArrayList<>();
			for (Block block : BuiltInRegistries.BLOCK) {
				Identifier key = BuiltInRegistries.BLOCK.getKey(block);
				String id = key.getNamespace().equals("minecraft") ? key.getPath() : key.toString();
				entries.add(new Entry(id, iconOf(block)));
			}
			entries.sort(Comparator.comparing(Entry::id));
			all = List.copyOf(entries);
		}
		return all;
	}

	/** Blocks whose id contains the query; those starting with it first. */
	public static List<Entry> matching(String query) {
		String q = query.toLowerCase(Locale.ROOT).strip();
		if (q.startsWith("minecraft:")) {
			q = q.substring("minecraft:".length());
		}
		if (q.equals(lastQuery)) {
			return lastMatches;
		}
		List<Entry> starting = new ArrayList<>();
		List<Entry> containing = new ArrayList<>();
		for (Entry entry : all()) {
			if (entry.id().startsWith(q)) {
				starting.add(entry);
			} else if (entry.id().contains(q)) {
				containing.add(entry);
			}
		}
		starting.addAll(containing);
		lastQuery = q;
		lastMatches = starting;
		return starting;
	}

	/** Whether a name is a plain block id, as the block list already shows it. */
	public static boolean isPlainBlock(String text) {
		String id = text.toLowerCase(Locale.ROOT);
		Identifier key = Identifier.tryParse(id.contains(":") ? id : "minecraft:" + id);
		return key != null && BuiltInRegistries.BLOCK.containsKey(key);
	}

	/**
	 * The icon for a pattern: the item of the block it starts with. A bare colour, which WorldEdit takes as that
	 * colour of wool ({@code //line orange}), shows the wool. Empty if there is no such block.
	 */
	public static ItemStack iconOfPattern(String pattern) {
		String id = CommandText.firstBlock(pattern);
		if (id == null) {
			return ItemStack.EMPTY;
		}
		return ICONS.computeIfAbsent(id, Blocks::lookUpIcon);
	}

	private static ItemStack lookUpIcon(String id) {
		ItemStack icon = blockIcon(id);
		return icon.isEmpty() ? blockIcon(id + "_wool") : icon;
	}

	private static ItemStack blockIcon(String id) {
		Identifier key = Identifier.tryParse(id.contains(":") ? id : "minecraft:" + id);
		if (key == null || !BuiltInRegistries.BLOCK.containsKey(key)) {
			return ItemStack.EMPTY;
		}
		return iconOf(BuiltInRegistries.BLOCK.getValue(key));
	}

	private static ItemStack iconOf(Block block) {
		return block.asItem() == Items.AIR ? ItemStack.EMPTY : new ItemStack(block);
	}
}
