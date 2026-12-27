package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.commands.CommandLibrary;
import com.alpsbte.pantograph.commands.CommandPanel;
import com.alpsbte.pantograph.commands.WorldEditCommands;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.tiles.MapLayers;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;

/**
 * The WorldEdit commands on the map against stand-in WorldEdit commands ({@link FakeWorldEdit}): a favourite run
 * from the right-click menu, undo in the toolbar, a command put together in the panel from a completed pattern,
 * saved, the Commands and Patterns tabs, and the commands in the chat's history. Screenshots of each step.
 */
public final class CommandsGameTest implements FabricClientGameTest {

	private static final GeoPos VIENNA = new GeoPos(48.2082, 16.3738);

	// CommandPanel's layout.
	private static final int TAB_HEIGHT = 20;
	private static final int OPERATION_HEIGHT = 15;
	private static final int FOOTER = 26;

	@Override
	public void runTest(ClientGameTestContext context) {
		TestKeys.freeMapKey(context);
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			singleplayer.getConnection().waitForChunksRender();
			double[] xz;
			try {
				xz = context.computeOnClient(client -> ProjectionContext.projection().fromGeo(VIENNA));
			} catch (OutOfProjectionBoundsException e) {
				throw new AssertionError(e);
			}
			singleplayer.getServer().runCommand("gamemode creative @a");
			singleplayer.getServer().runCommand(String.format(Locale.ROOT, "tp @a %.2f ~ %.2f 45 0", xz[0], xz[1]));
			context.waitTicks(20);
			// Start from the defaults, whatever earlier runs saved, on OpenStreetMap (the map test leaves another layer).
			TestLayers.show(context, MapLayers.OSM);
			context.runOnClient(client -> {
				CommandLibrary library = Pantograph.library();
				CommandLibrary defaults = CommandLibrary.defaults();
				library.commands.clear();
				library.commands.addAll(defaults.commands);
				library.patterns.clear();
				library.patterns.addAll(defaults.patterns);
				Pantograph.config().command.addToChatHistory = false;
			});

			context.getInput().setCursorPos(300, 200);
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_N));
			context.waitForScreen(MapScreen.class);
			TestLayers.waitForTiles(context);
			context.waitTicks(20);
			context.takeScreenshot("commands-toolbar");

			// Right-click on the map: the favourites after the map's own entries, under a header.
			double scale = context.computeOnClient(client -> (double) client.getWindow().getWidth() / client.getWindow().getGuiScaledWidth());
			int clickX = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth() / 2 + 60);
			int clickY = 40;
			context.getInput().setCursorPos(clickX * scale, clickY * scale);
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
			context.waitTicks(3);
			double[] favorite = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).contextMenuEntry("Line orange"));
			context.getInput().setCursorPos(favorite[0] * scale, favorite[1] * scale);
			context.waitTicks(2);
			context.takeScreenshot("commands-context-menu");
			List<String> history = chatHistory(context);
			FakeWorldEdit.lastCommand = null;
			context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
			context.waitFor(client -> FakeWorldEdit.lastCommand != null, 100);
			expect("first favourite", "/line orange", FakeWorldEdit.lastCommand);
			context.waitTicks(5);
			context.takeScreenshot("commands-ran");
			expect("chat history, turned off", history.toString(), chatHistory(context).toString());

			// Turned on in the sidebar: its last row, at the bottom when scrolled all the way down.
			context.clickScreenButton("pantograph.map.sidebar");
			context.waitTicks(2);
			int sidebarX = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth() - 90);
			// Above the credit line (and 3) with a gap of 4 on either side; then the border (1), the padding (3) and half a row.
			int lastRowY = context.computeOnClient(client -> client.getWindow().getGuiScaledHeight() - client.font.lineHeight) - 3 - 2 * 4 - 1 - 3 - 9;
			context.getInput().setCursorPos(sidebarX * scale, lastRowY * scale);
			context.getInput().scroll(-100);
			context.waitTicks(2);
			click(context, scale, sidebarX, lastRowY);
			context.takeScreenshot("commands-sidebar");
			if (!context.computeOnClient(client -> Pantograph.config().command.addToChatHistory)) {
				throw new AssertionError("The sidebar's last row did not turn the chat history on");
			}
			context.getInput().scroll(100);
			context.waitTicks(2);
			context.clickScreenButton("pantograph.map.sidebar");

			// Undo in the toolbar, twice: once in the history, as when typed twice.
			for (int i = 0; i < 2; i++) {
				FakeWorldEdit.lastCommand = null;
				context.clickScreenButton("pantograph.commands.undo");
				context.waitFor(client -> FakeWorldEdit.lastCommand != null, 100);
				expect("undo", "/undo", FakeWorldEdit.lastCommand);
			}
			List<String> withUndo = chatHistory(context);
			expect("chat history after undo", "//undo", withUndo.getLast());
			if (withUndo.size() > 1 && withUndo.get(withUndo.size() - 2).equals("//undo")) {
				throw new AssertionError("Undo is in the chat history twice: " + withUndo);
			}

			// //sel from the toolbar, a command typed without its slash, and one too long for chat's text field.
			context.clickScreenButton("pantograph.map.selection_clear");
			expect("chat history after clearing the selection", "//sel", chatHistory(context).getLast());
			context.runOnClient(client -> WorldEditCommands.run(" tpll 48.2082 16.3738 "));
			expect("chat history without a slash", "/tpll 48.2082 16.3738", chatHistory(context).getLast());
			context.runOnClient(client -> WorldEditCommands.run("//set " + "stone,".repeat(50) + "stone"));
			context.waitFor(client -> Objects.requireNonNullElse(FakeWorldEdit.lastCommand, "").startsWith("/set stone,"), 100);
			expect("chat history after a long command", "/tpll 48.2082 16.3738", chatHistory(context).getLast());

			// The toolbar's // button opens the panel under it, on the Run tab, its pattern field focused.
			context.getInput().setCursorPos(300, 300);
			context.clickScreenButton("pantograph.commands.panel");
			context.waitTicks(3);
			if (!context.computeOnClient(client -> CommandPanel.isOpen())) {
				throw new AssertionError("The panel didn't open");
			}
			int[] panel = context.computeOnClient(client -> ((MapScreen) client.gui.screen()).commandPanel().bounds());
			context.takeScreenshot("commands-panel-run");

			// Typing is text, not map keys ("c" would centre the map); completions come from the server.
			context.getInput().typeChars("grani");
			context.waitTicks(10);
			context.takeScreenshot("commands-panel-typing");

			// Line, then Tab takes the first entry (the block granite), Enter runs it.
			click(context, scale, panel[0] + 20, operationY(context, panel, 2));
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_TAB));
			FakeWorldEdit.lastCommand = null;
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_RETURN));
			context.waitFor(client -> FakeWorldEdit.lastCommand != null, 100);
			expect("composed", "/line granite", FakeWorldEdit.lastCommand);
			context.waitTicks(5);
			context.takeScreenshot("commands-panel-ran");

			// A weighted pattern: the second element completed with a block state from the server.
			for (int i = 0; i < "granite".length(); i++) {
				context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_BACKSPACE));
			}
			context.getInput().typeChars("50%stone,50%oak_stairs");
			context.waitTicks(10);
			context.takeScreenshot("commands-panel-states");
			// Down to the first completion from the server (oak_stairs[facing=east]), Tab takes it.
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_DOWN));
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_TAB));
			context.waitTicks(2);

			// Save…: the editor, named after the command; Enter saves it.
			int buttonY = panel[1] + panel[3] - FOOTER + 13;
			int saveX = context.computeOnClient(client -> {
				var font = client.font;
				int runWidth = Math.max(50, font.width(Component.translatable("pantograph.commands.run")) + 12);
				int saveWidth = font.width(Component.translatable("pantograph.commands.save_command")) + 12;
				return panel[0] + panel[2] - 6 - runWidth - 4 - saveWidth / 2;
			});
			click(context, scale, saveX, buttonY);
			context.waitTicks(3);
			context.takeScreenshot("commands-editor");
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_RETURN));
			context.waitTicks(3);
			CommandLibrary.Command saved = context.computeOnClient(client -> Pantograph.library().commands.getLast());
			expect("saved command", "//line 50%stone,50%oak_stairs[facing=east]", saved.command);
			// Named after the command and the pattern, shortened.
			expect("saved name", "Line 50%stone,50%oak_stairs[facing=e…", saved.name);

			// Back on Run; then the Commands and Patterns tabs.
			int commandsTabX = context.computeOnClient(client -> panel[0] + 1
					+ client.font.width(Component.translatable("pantograph.commands.tab.run")) + 16 + 10);
			int patternsTabX = context.computeOnClient(client -> panel[0] + 1
					+ client.font.width(Component.translatable("pantograph.commands.tab.run")) + 16
					+ client.font.width(Component.translatable("pantograph.commands.tab.commands")) + 16 + 10);
			click(context, scale, commandsTabX, panel[1] + 10);
			context.waitTicks(3);
			context.takeScreenshot("commands-panel-commands");
			click(context, scale, patternsTabX, panel[1] + 10);
			context.waitTicks(3);
			context.takeScreenshot("commands-panel-patterns");

			// Replace has a field for the blocks to replace.
			click(context, scale, panel[0] + 15, panel[1] + 10);
			click(context, scale, panel[0] + 20, operationY(context, panel, 1));
			context.waitTicks(3);
			context.takeScreenshot("commands-panel-replace");

			// An error from WorldEdit shows in red.
			context.getInput().typeChars("nope");
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_RETURN));
			context.waitFor(client -> Objects.requireNonNullElse(FakeWorldEdit.lastCommand, "").contains("nope"), 100);
			context.waitTicks(5);
			context.takeScreenshot("commands-error");

			// Esc closes the panel, the next one the map.
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_ESCAPE));
			context.waitTicks(2);
			if (context.computeOnClient(client -> CommandPanel.isOpen())) {
				throw new AssertionError("Esc didn't close the panel");
			}
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_ESCAPE));
			context.waitForScreen(null);

			// Arrow up in chat: the last command run on the map, ready to run again.
			String last = FakeWorldEdit.lastCommand;
			context.getInput().pressKey(options -> options.keyChat);
			context.waitForScreen(ChatScreen.class);
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_UP));
			context.waitTicks(2);
			context.takeScreenshot("commands-chat-history");
			expect("arrow up in chat", "/" + last, context.computeOnClient(client -> client.gui.screen().children().stream()
					.filter(EditBox.class::isInstance).map(child -> ((EditBox) child).getValue()).findFirst().orElseThrow()));
			FakeWorldEdit.lastCommand = null;
			context.getInput().pressKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_RETURN));
			context.waitFor(client -> FakeWorldEdit.lastCommand != null, 100);
			expect("run again from chat", last, FakeWorldEdit.lastCommand);

			context.runOnClient(client -> {
				Pantograph.config().command.addToChatHistory = false;
				Pantograph.saveConfig();
			});
		}
	}

	/** What arrow up in chat goes through, the latest last. */
	private static List<String> chatHistory(ClientGameTestContext context) {
		return context.computeOnClient(client -> List.copyOf(client.gui.hud.getChat().getRecentChat()));
	}

	/** The middle of the n-th command in the Run tab's list (as CommandPanel lays it out). */
	private static int operationY(ClientGameTestContext context, int[] panel, int index) {
		int lineHeight = context.computeOnClient(client -> client.font.lineHeight);
		int bodyTop = panel[1] + TAB_HEIGHT;
		int footerTop = panel[1] + panel[3] - FOOTER;
		int count = com.alpsbte.pantograph.commands.WorldEditOperation.values().length;
		boolean header = footerTop - bodyTop - 16 >= count * OPERATION_HEIGHT;
		int top = header ? bodyTop + 16 : bodyTop + 2;
		int rowHeight = Math.clamp((footerTop - top - 2) / count, lineHeight + 2, OPERATION_HEIGHT);
		return top + index * rowHeight + rowHeight / 2;
	}

	private static void click(ClientGameTestContext context, double scale, int x, int y) {
		context.getInput().setCursorPos(x * scale, y * scale);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	private static void expect(String what, String expected, String actual) {
		if (!expected.equals(actual)) {
			throw new AssertionError(what + ": " + actual + ", expected " + expected);
		}
	}
}
