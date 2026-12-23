package com.alpsbte.pantograph.gametest;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

/**
 * Stand-in for WorldEdit's commands in the game test's singleplayer world: {@code //set}, {@code //line} and the
 * others as commands called "/set", "/line", ..., with a greedy argument the server completes (so the client asks
 * the server, as it does for WorldEdit). Each answers like WorldEdit, and remembers what it got.
 */
public final class FakeWorldEdit implements ModInitializer {

	/** The last command run, as the server got it (e.g. "/line orange"). */
	static volatile String lastCommand = null;

	private static final List<String> SPECIAL = List.of("#clipboard", "#simplex[", "#existing", "##wool", "##logs");

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> {
			for (String verb : List.of("set", "replace", "line", "curve", "walls", "faces", "overlay", "center")) {
				dispatcher.register(withPattern("/" + verb));
			}
			for (String verb : List.of("undo", "redo", "sel")) {
				dispatcher.register(literal("/" + verb).executes(context -> {
					lastCommand = "/" + verb;
					context.getSource().sendSuccess(() -> Component.literal(verb.equals("sel") ? "Selection cleared." : "Undid 1 available edit."), false);
					return 1;
				}).then(argument("args", StringArgumentType.greedyString()).executes(context -> {
					lastCommand = "/" + verb + " " + StringArgumentType.getString(context, "args");
					return 1;
				})));
			}
		});
	}

	private static LiteralArgumentBuilder<CommandSourceStack> withPattern(String name) {
		return literal(name).then(argument("args", StringArgumentType.greedyString())
				.suggests((context, builder) -> {
					// Like FastAsyncWorldEdit: the whole last word, its last element completed ("50%stone,50%gra" gives
					// "50%stone,50%granite", ...).
					String remaining = builder.getRemaining();
					int wordStart = remaining.lastIndexOf(' ') + 1;
					String word = remaining.substring(wordStart);
					int elementStart = Math.max(word.lastIndexOf(','), word.lastIndexOf('%')) + 1;
					String before = word.substring(0, elementStart);
					String typed = word.substring(elementStart).toLowerCase(java.util.Locale.ROOT);
					var completions = builder.createOffset(builder.getStart() + wordStart);
					for (String special : SPECIAL) {
						if (special.startsWith(typed)) {
							completions.suggest(before + special);
						}
					}
					BuiltInRegistries.BLOCK.keySet().stream().map(key -> key.getPath()).filter(id -> id.startsWith(typed)).sorted()
							.limit(40).forEach(id -> completions.suggest(before + id));
					if (typed.startsWith("oak_stairs")) {
						completions.suggest(before + "oak_stairs[facing=east]");
						completions.suggest(before + "oak_stairs[facing=north]");
					}
					return completions.buildFuture();
				})
				.executes(context -> {
					String args = StringArgumentType.getString(context, "args");
					lastCommand = name + " " + args;
					if (args.contains("nope")) {
						context.getSource().sendFailure(Component.literal("Does not match a valid block type: 'nope'"));
						return 0;
					}
					context.getSource().sendSuccess(() -> Component.literal("§d\ue130 §lOperation§r§d completed (42 blocks affected)."), false);
					return 1;
				}));
	}
}
