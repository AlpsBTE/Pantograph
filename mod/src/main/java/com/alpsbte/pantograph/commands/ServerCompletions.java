package com.alpsbte.pantograph.commands;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

/**
 * Tab completions for a command line, exactly as chat gets them: the client's command tree, which asks the
 * server where the server completes (WorldEdit's patterns, masks and blocks). Render thread only.
 */
public final class ServerCompletions {

	private String requestedInput = null;
	private int requestedCursor = -1;
	private CompletableFuture<Suggestions> pending = null;
	/** The input the completions are for, and the completions (ranges in that input). */
	private String input = null;
	private List<Suggestion> completions = List.of();

	/**
	 * Asks for the completions of a command line as typed in chat (with its slash), at the cursor. Does nothing
	 * if that was the last request. The answer comes later; {@link #completionsFor} returns it.
	 */
	void request(String commandLine, int cursor) {
		if (commandLine.equals(this.requestedInput) && cursor == this.requestedCursor) {
			return;
		}
		this.requestedInput = commandLine;
		this.requestedCursor = cursor;
		CompletableFuture<Suggestions> future = ask(commandLine, cursor);
		if (future == null) {
			this.clear(commandLine);
			return;
		}
		this.pending = future;
		future.thenAccept(suggestions -> Minecraft.getInstance().execute(() -> {
			if (this.pending == future) {
				this.input = commandLine;
				this.completions = suggestions.getList();
			}
		}));
	}

	/** The completions of a command line at the cursor, once the server answers; null if there is nothing to complete. */
	private static CompletableFuture<Suggestions> ask(String commandLine, int cursor) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		// Nothing to complete before the slash (Brigadier can't), nor for commands the server doesn't have.
		if (connection == null || !commandLine.startsWith("/") || cursor < 1
				|| connection.getCommands().getRoot().getChild(CommandText.node(commandLine)) == null) {
			return null;
		}
		try {
			StringReader reader = new StringReader(commandLine);
			reader.skip(); // the slash, as chat does
			ParseResults<ClientSuggestionProvider> parse = connection.getCommands().parse(reader, connection.getSuggestionsProvider());
			return connection.getCommands().getCompletionSuggestions(parse, Math.min(cursor, commandLine.length()));
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** The completions of a command line at the cursor, once the server answers; for the map in the browser. */
	public static CompletableFuture<List<Completion>> complete(String commandLine, int cursor) {
		CompletableFuture<Suggestions> future = ask(commandLine, cursor);
		return future == null ? CompletableFuture.completedFuture(List.of()) : future.thenApply(suggestions -> suggestions.getList().stream()
				.map(suggestion -> new Completion(suggestion.getText(), suggestion.getRange().getStart())).toList());
	}

	private void clear(String commandLine) {
		this.pending = null;
		this.input = commandLine;
		this.completions = List.of();
	}

	/**
	 * A completion: replaces {@code commandLine[start, cursor)} with {@code text}.
	 */
	public record Completion(String text, int start) {}

	/**
	 * The completions for a command line at the cursor. While the answer for it is still on its way, the last
	 * answer is used, as far as it still fits: same text before the completed part, and the completion starts
	 * with what has been typed of that part since. So the list doesn't flicker while typing.
	 */
	List<Completion> completionsFor(String commandLine, int cursor) {
		if (this.input == null) {
			return List.of();
		}
		List<Completion> result = new java.util.ArrayList<>();
		for (Suggestion suggestion : this.completions) {
			int start = suggestion.getRange().getStart();
			if (start > cursor || start > this.input.length() || !commandLine.regionMatches(0, this.input, 0, start)) {
				continue;
			}
			String typed = commandLine.substring(start, Math.min(cursor, commandLine.length()));
			if (suggestion.getText().regionMatches(true, 0, typed, 0, typed.length()) && !suggestion.getText().equals(typed)) {
				result.add(new Completion(suggestion.getText(), start));
			}
		}
		return result;
	}
}
