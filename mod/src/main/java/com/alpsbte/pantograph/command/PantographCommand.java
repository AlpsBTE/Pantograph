package com.alpsbte.pantograph.command;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.browser.BrowserBridge;
import com.alpsbte.pantograph.location.PlayerLocator;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.MapActions;
import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.server.ServerChannel;
import com.alpsbte.pantograph.projection.ProjectionSettings;
import com.alpsbte.pantograph.tiles.TileTextures;
import com.mojang.brigadier.CommandDispatcher;
import java.net.URI;
import java.util.Collection;
import java.util.Locale;
import java.util.Optional;
import java.util.function.ToIntFunction;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * {@code /pantograph}: the player's real-world position and the projection in use, to compare with
 * the server's {@code /where}. {@code /pantograph map} opens the map, {@code /pantograph web} the one in the browser, {@code /pantograph reload}
 * reads the config again.
 */
public final class PantographCommand {

	private PantographCommand() {}

	public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(literal("pantograph")
				.executes(context -> status(context.getSource()))
				.then(literal("map").executes(context -> {
					// Opening a screen from chat: wait until the chat screen has closed.
					context.getSource().getClient().schedule(() -> Pantograph.openMap(context.getSource().getClient()));
					return 1;
				}))
				.then(literal("web").executes(context -> {
					URI uri = BrowserBridge.mapUri();
					if (uri == null) {
						context.getSource().sendError(Component.translatable("pantograph.web.unavailable"));
						return 0;
					}
					MapActions.browser.accept(uri);
					return 1;
				}))
				.then(literal("reload").executes(context -> {
					Pantograph.reloadConfig(context.getSource().getClient());
					context.getSource().sendFeedback(prefix().append(Component.translatable("pantograph.command.reloaded")));
					return status(context.getSource());
				})));
	}

	private static int status(FabricClientCommandSource source) {
		Optional<PlayerLocator.Fix> fix = PlayerLocator.locate(source.getPlayer(), 1f);
		if (fix.isPresent()) {
			String coords = fix.get().pos().format();
			MutableComponent copy = Component.literal(coords).withStyle(style -> style
					.withColor(ChatFormatting.AQUA)
					.withClickEvent(new ClickEvent.CopyToClipboard(coords))
					.withHoverEvent(new HoverEvent.ShowText(Component.translatable("pantograph.command.copy"))));
			MutableComponent line = prefix().append(Component.translatable("pantograph.command.location", copy));
			if (!Double.isNaN(fix.get().heading())) {
				line.append(Component.literal(String.format(Locale.ROOT, "  %.0f°", fix.get().heading())).withStyle(ChatFormatting.GRAY));
			}
			source.sendFeedback(line);
			source.sendFeedback(prefix().append(Component.translatable("pantograph.command.elevation",
					String.format(Locale.ROOT, "%.1f", fix.get().elevation()))));
		} else {
			source.sendFeedback(prefix().append(MapScreen.unavailableMessage(true).copy().withStyle(ChatFormatting.YELLOW)));
		}

		ServerChannel.ServerPlugin plugin = ServerChannel.serverPlugin();
		Component pluginLine;
		if (plugin == null) {
			pluginLine = Component.translatable("pantograph.command.no_plugin");
		} else if (!plugin.usable()) {
			pluginLine = Component.translatable("pantograph.command.plugin_incompatible", plugin.version());
		} else {
			pluginLine = Component.translatable("pantograph.command.plugin", plugin.version(), plugin.protocol(),
					ProjectionContext.world() == null ? "-" : ProjectionContext.world());
		}
		source.sendFeedback(prefix().append(pluginLine.copy().withStyle(ChatFormatting.GRAY)));

		ProjectionSettings settings = ProjectionContext.settings();
		String server = ProjectionContext.serverKey() == null ? "-" : ProjectionContext.serverKey();
		source.sendFeedback(prefix().append(Component.translatable("pantograph.command.offset",
				fmt(settings.xOffset()), Integer.toString(ProjectionContext.yOffset()), fmt(settings.zOffset()),
				Component.translatable("pantograph.source." + ProjectionContext.source().name().toLowerCase(Locale.ROOT)),
				server).withStyle(ChatFormatting.GRAY)));

		BrowserBridge.State bridge = BrowserBridge.state();
		Component bridgeLine = !bridge.enabled() ? Component.translatable("pantograph.command.browser.off")
				: bridge.running() ? Component.translatable("pantograph.command.browser.running", Integer.toString(bridge.port()))
				: Component.translatable("pantograph.command.browser.failed", Integer.toString(bridge.port()));
		source.sendFeedback(prefix().append(bridgeLine.copy().withStyle(ChatFormatting.GRAY)));

		Collection<TileTextures> tiles = Pantograph.loadedTiles();
		if (!tiles.isEmpty()) {
			source.sendFeedback(prefix().append(Component.translatable("pantograph.command.tiles", sum(tiles, TileTextures::loadedCount),
					sum(tiles, TileTextures::queuedDownloads), sum(tiles, TileTextures::downloads), sum(tiles, TileTextures::cacheHits))
					.withStyle(ChatFormatting.GRAY)));
		}
		return 1;
	}

	private static int sum(Collection<TileTextures> tiles, ToIntFunction<TileTextures> count) {
		return tiles.stream().mapToInt(count).sum();
	}

	private static MutableComponent prefix() {
		return Component.literal("[Pantograph] ").withStyle(ChatFormatting.DARK_GREEN);
	}

	private static String fmt(double value) {
		return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.2f", value);
	}
}
