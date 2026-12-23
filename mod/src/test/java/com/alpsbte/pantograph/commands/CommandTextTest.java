package com.alpsbte.pantograph.commands;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandTextTest {

	@Test
	void elementStartStopsAtPatternSeparators() {
		assertEquals(0, CommandText.elementStart("gra", 3));
		assertEquals(9, CommandText.elementStart("50%stone,50%gra", 9));
		assertEquals(12, CommandText.elementStart("50%stone,50%gra", 15));
		assertEquals(1, CommandText.elementStart("!air", 4));
		assertEquals(6, CommandText.elementStart("//set st", 8));
	}

	@Test
	void pickingABlockReplacesOnlyTheElement() {
		String text = "50%stone,50%gra";
		int start = CommandText.elementStart(text, text.length());
		assertEquals("50%stone,50%granite", CommandText.replace(text, start, CommandText.elementEnd(text, start, false), "granite"));
		// In the middle: up to the next separator.
		text = "50%sto,50%granite";
		start = CommandText.elementStart(text, 5);
		assertEquals("50%stone,50%granite", CommandText.replace(text, start, CommandText.elementEnd(text, start, false), "stone"));
	}

	@Test
	void firstBlockSkipsWeightsStatesAndRandomMarkers() {
		assertEquals("orange", CommandText.firstBlock("orange"));
		assertEquals("oak_stairs", CommandText.firstBlock("60%*oak_stairs[facing=east],stone"));
		assertEquals("sulfur_stairs", CommandText.firstBlock("minecraft:sulfur_stairs[facing=east]"));
		assertEquals("gray_concrete", CommandText.firstBlock("70%gray_concrete,30%andesite"));
		assertEquals("mod:block", CommandText.firstBlock("mod:block"));
		assertNull(CommandText.firstBlock("#clipboard"));
		assertNull(CommandText.firstBlock("##wool"));
		assertNull(CommandText.firstBlock(""));
	}

	@Test
	void patternOfACommandIsItsLastRealArgument() {
		assertEquals("orange", CommandText.patternOf("//line orange"));
		assertEquals("orange", CommandText.patternOf("//replace !0 orange"));
		assertEquals("stone", CommandText.patternOf("//line stone 2"));
		assertEquals("stone", CommandText.patternOf("//line -h stone 2"));
		assertNull(CommandText.patternOf("//undo"));
	}

	@Test
	void nodeIsTheCommandWithOneSlashLess() {
		assertEquals("/line", CommandText.node("//line orange"));
		assertEquals("tpll", CommandText.node("/tpll 48 16"));
		assertEquals("/undo", CommandText.node("  //undo "));
		assertEquals("/set stone", CommandText.withoutSlash("//set stone"));
	}

	@Test
	void operationsBuildCommands() {
		assertEquals("//set orange", WorldEditOperation.SET.command("ignored", " orange ", 3));
		assertEquals("//replace orange", WorldEditOperation.REPLACE.command("", "orange", 0));
		assertEquals("//replace !0 orange", WorldEditOperation.REPLACE.command("!0", "orange", 0));
		assertEquals("//line sulfur_stairs[facing=east]", WorldEditOperation.LINE.command("", "sulfur_stairs[facing=east]", 0));
		assertEquals("//curve stone 2", WorldEditOperation.CURVE.command("", "stone", 2));
		assertEquals("/faces", WorldEditOperation.FACES.node());
	}

	@Test
	void favoritesComeFirstInTheirOrder() {
		List<CommandLibrary.Command> commands = List.of(
				new CommandLibrary.Command("a", "//a", false),
				new CommandLibrary.Command("b", "//b", true),
				new CommandLibrary.Command("c", "//c", false),
				new CommandLibrary.Command("d", "//d", true));
		assertEquals(List.of("b", "d", "a", "c"), CommandLibrary.favoritesFirst(commands).stream().map(c -> c.name).toList());
	}

	@Test
	void searchMatchesNameAndTextWordByWord() {
		CommandLibrary.Pattern pattern = new CommandLibrary.Pattern("Asphalt (mixed)", "70%gray_concrete,30%gray_concrete_powder", false);
		assertTrue(CommandLibrary.matches(pattern, "asph"));
		assertTrue(CommandLibrary.matches(pattern, "powder ASPHALT"));
		assertFalse(CommandLibrary.matches(pattern, "stone"));
		assertEquals("orange_wool", new CommandLibrary.Pattern(" ", "orange_wool", false).displayName());
	}

	@Test
	void libraryStartsWithDefaultsAndRoundTrips(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("pantograph-worldedit.json");
		CommandLibrary library = CommandLibrary.load(file);
		assertTrue(Files.isRegularFile(file));
		assertEquals(List.of("//line orange", "//set orange", "//replace !0 orange"),
				library.favoriteCommands().stream().map(c -> c.command).toList());

		library.commands.add(new CommandLibrary.Command("", "//line sulfur_stairs[facing=east]", true));
		library.commands.getFirst().favorite = false;
		library.save(file);
		CommandLibrary read = CommandLibrary.load(file);
		assertEquals(List.of("//set orange", "//replace !0 orange", "//line sulfur_stairs[facing=east]"),
				read.favoriteCommands().stream().map(c -> c.command).toList());
		assertEquals(library.patterns.size(), read.patterns.size());

		// Deleted defaults stay deleted.
		read.commands.clear();
		read.save(file);
		assertTrue(CommandLibrary.load(file).commands.isEmpty());
	}

	@Test
	void brokenEntriesAreDropped(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("library.json");
		Files.writeString(file, "{\"commands\": [null, {\"command\": \"\"}, {\"command\": \"//set stone\"}], \"patterns\": null}");
		CommandLibrary library = CommandLibrary.load(file);
		assertEquals(1, library.commands.size());
		assertEquals("", library.commands.getFirst().name);
		assertTrue(library.patterns.isEmpty());
	}
}
