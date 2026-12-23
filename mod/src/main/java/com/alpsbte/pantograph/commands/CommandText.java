package com.alpsbte.pantograph.commands;

import java.util.Locale;
import java.util.regex.Pattern;

/** Reading WorldEdit commands and patterns as text: what to complete, which block to show as icon. Pure Java. */
public final class CommandText {

	private static final Pattern WEIGHT = Pattern.compile("^\\d+(\\.\\d+)?%");
	private static final Pattern BLOCK_ID = Pattern.compile("[a-z0-9_.\\-]+(:[a-z0-9_.\\-/]+)?");
	private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");

	private CommandText() {}

	/**
	 * Where the pattern element being typed starts: after the last comma, weight ({@code 50%}), negation
	 * ({@code !}) or space before the cursor. A block picked from the list replaces only that element, so
	 * {@code 50%stone,50%gra} becomes {@code 50%stone,50%granite}.
	 */
	public static int elementStart(String text, int cursor) {
		int end = Math.clamp(cursor, 0, text.length());
		for (int i = end - 1; i >= 0; i--) {
			char c = text.charAt(i);
			if (c == ',' || c == '%' || c == '!' || c == ' ') {
				return i + 1;
			}
		}
		return 0;
	}

	/** Where the word at the cursor starts (after the last space before it). */
	public static int wordStart(String text, int cursor) {
		int end = Math.clamp(cursor, 0, text.length());
		int space = text.lastIndexOf(' ', end - 1);
		return space + 1;
	}

	/** Where the element or word starting at {@code start} ends: at the next separator, or the end of the text. */
	public static int elementEnd(String text, int start, boolean wordOnly) {
		for (int i = Math.max(0, start); i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == ' ' || (!wordOnly && (c == ',' || c == '%'))) {
				return i;
			}
		}
		return text.length();
	}

	/** Replaces {@code text[start, end)} with {@code insert}. */
	public static String replace(String text, int start, int end, String insert) {
		return text.substring(0, Math.clamp(start, 0, text.length())) + insert + text.substring(Math.clamp(end, start, text.length()));
	}

	/**
	 * The block a pattern starts with, as a lower-case id ("minecraft:" left out), or null if it doesn't start
	 * with one (e.g. {@code #clipboard}). Weights, states and random-state markers are skipped:
	 * {@code 60%*oak_stairs[facing=east],stone} gives "oak_stairs".
	 */
	public static String firstBlock(String pattern) {
		if (pattern == null) {
			return null;
		}
		String element = pattern.strip();
		int comma = element.indexOf(',');
		if (comma >= 0) {
			element = element.substring(0, comma);
		}
		element = WEIGHT.matcher(element).replaceFirst("");
		if (element.startsWith("*")) {
			element = element.substring(1);
		}
		int state = indexOfAny(element, '[', '{');
		if (state >= 0) {
			element = element.substring(0, state);
		}
		element = element.toLowerCase(Locale.ROOT);
		if (element.startsWith("minecraft:")) {
			element = element.substring("minecraft:".length());
		}
		return !element.isEmpty() && BLOCK_ID.matcher(element).matches() ? element : null;
	}

	/**
	 * The pattern of a command: its last argument that isn't a flag ({@code -h}) or a number. For
	 * {@code //replace !0 orange} that's "orange", for {@code //line stone 2} "stone"; null if there is none.
	 */
	public static String patternOf(String command) {
		if (command == null) {
			return null;
		}
		String[] words = command.strip().split("\\s+");
		for (int i = words.length - 1; i >= 1; i--) {
			String word = words[i];
			if (word.isEmpty() || NUMBER.matcher(word).matches() || (word.startsWith("-") && word.length() > 1 && Character.isLetter(word.charAt(1)))) {
				continue;
			}
			return word;
		}
		return null;
	}

	/**
	 * The node of a command in the client's command tree, from its text as typed in chat: one leading slash
	 * removed, up to the first space. {@code //line orange} is the command "/line", {@code /tpll 1 2} "tpll".
	 */
	public static String node(String command) {
		String stripped = withoutSlash(command.strip());
		int space = stripped.indexOf(' ');
		return space < 0 ? stripped : stripped.substring(0, space);
	}

	/** The command as sent to the server: without its leading slash (WorldEdit's {@code //set} is sent as "/set"). */
	public static String withoutSlash(String command) {
		return command.startsWith("/") ? command.substring(1) : command;
	}

	/** Shortened to at most {@code max} characters, with an ellipsis. */
	public static String abbreviate(String text, int max) {
		return text.length() <= max ? text : text.substring(0, Math.max(0, max - 1)) + "…";
	}

	private static int indexOfAny(String text, char a, char b) {
		int ia = text.indexOf(a);
		int ib = text.indexOf(b);
		if (ia < 0) return ib;
		if (ib < 0) return ia;
		return Math.min(ia, ib);
	}
}
