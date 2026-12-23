package com.alpsbte.pantograph.commands;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The player's saved WorldEdit patterns and commands ({@code config/pantograph-worldedit.json}). Favourites are
 * listed first everywhere; favourite commands are also in the map's right-click menu. Pure Java, no Minecraft classes.
 */
public final class CommandLibrary {

	private static final Logger LOGGER = LoggerFactory.getLogger("Pantograph");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	/** A saved pattern or command. */
	public interface Item {
		String name();

		void setName(String name);

		/** The pattern, or the whole command. */
		String text();

		void setText(String text);

		boolean favorite();

		void setFavorite(boolean favorite);

		/** The name, or the text itself if it has no name. */
		default String displayName() {
			String name = this.name();
			return name == null || name.isBlank() ? this.text() : name.strip();
		}
	}

	/** A WorldEdit pattern, e.g. {@code 70%gray_concrete,30%andesite}. */
	public static final class Pattern implements Item {
		public String name = "";
		public String pattern = "";
		public boolean favorite = false;

		public Pattern() {}

		public Pattern(String name, String pattern, boolean favorite) {
			this.name = name;
			this.pattern = pattern;
			this.favorite = favorite;
		}

		@Override public String name() { return this.name; }
		@Override public void setName(String name) { this.name = name; }
		@Override public String text() { return this.pattern; }
		@Override public void setText(String text) { this.pattern = text; }
		@Override public boolean favorite() { return this.favorite; }
		@Override public void setFavorite(boolean favorite) { this.favorite = favorite; }
	}

	/** A whole command as typed in chat, e.g. {@code //line orange}. */
	public static final class Command implements Item {
		public String name = "";
		public String command = "";
		public boolean favorite = false;

		public Command() {}

		public Command(String name, String command, boolean favorite) {
			this.name = name;
			this.command = command;
			this.favorite = favorite;
		}

		@Override public String name() { return this.name; }
		@Override public void setName(String name) { this.name = name; }
		@Override public String text() { return this.command; }
		@Override public void setText(String text) { this.command = text; }
		@Override public boolean favorite() { return this.favorite; }
		@Override public void setFavorite(boolean favorite) { this.favorite = favorite; }
	}

	public List<Pattern> patterns = new ArrayList<>();
	public List<Command> commands = new ArrayList<>();

	/** What a new player starts with: the usual marking commands as favourites, and an example pattern. */
	public static CommandLibrary defaults() {
		CommandLibrary library = new CommandLibrary();
		library.commands.add(new Command("Line orange", "//line orange", true));
		library.commands.add(new Command("Set orange", "//set orange", true));
		library.commands.add(new Command("Replace with orange", "//replace !0 orange", true));
		library.patterns.add(new Pattern("Orange marker", "orange_wool", true));
		library.patterns.add(new Pattern("Asphalt (mixed)", "70%gray_concrete,30%gray_concrete_powder", false));
		return library;
	}

	/** Reads the file; creates it with the defaults if there is none. A broken file is left alone (and not overwritten). */
	public static CommandLibrary load(Path file) {
		if (!Files.isRegularFile(file)) {
			CommandLibrary library = defaults();
			library.save(file);
			return library;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			CommandLibrary library = GSON.fromJson(reader, CommandLibrary.class);
			if (library == null) {
				library = new CommandLibrary();
			}
			library.sanitize();
			return library;
		} catch (IOException | JsonParseException e) {
			LOGGER.error("Could not read {}, starting with the defaults (the file is left untouched until you change something)", file, e);
			return defaults();
		}
	}

	public void save(Path file) {
		try {
			Files.createDirectories(file.getParent());
			Path temp = file.resolveSibling(file.getFileName() + ".tmp");
			try (Writer writer = Files.newBufferedWriter(temp)) {
				GSON.toJson(this, writer);
			}
			Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			LOGGER.warn("Could not write {}", file, e);
		}
	}

	private void sanitize() {
		if (this.patterns == null) this.patterns = new ArrayList<>();
		if (this.commands == null) this.commands = new ArrayList<>();
		this.patterns.removeIf(p -> p == null || p.pattern == null || p.pattern.isBlank());
		this.commands.removeIf(c -> c == null || c.command == null || c.command.isBlank());
		for (Pattern pattern : this.patterns) {
			if (pattern.name == null) pattern.name = "";
		}
		for (Command command : this.commands) {
			if (command.name == null) command.name = "";
		}
	}

	/** Favourites first, each group in the saved order. */
	public static <T extends Item> List<T> favoritesFirst(List<T> items) {
		List<T> sorted = new ArrayList<>(items.size());
		items.stream().filter(Item::favorite).forEach(sorted::add);
		items.stream().filter(Predicate.not(Item::favorite)).forEach(sorted::add);
		return sorted;
	}

	/** The favourite commands, in order: those in the map's right-click menu. */
	public List<Command> favoriteCommands() {
		return this.commands.stream().filter(Command::favorite).toList();
	}

	/** Whether an item matches a search: its name or text contains every word of it, ignoring case. */
	public static boolean matches(Item item, String search) {
		if (search == null || search.isBlank()) {
			return true;
		}
		String haystack = (Objects.requireNonNullElse(item.name(), "") + " " + item.text()).toLowerCase(java.util.Locale.ROOT);
		for (String word : search.toLowerCase(java.util.Locale.ROOT).trim().split("\\s+")) {
			if (!haystack.contains(word)) {
				return false;
			}
		}
		return true;
	}
}
