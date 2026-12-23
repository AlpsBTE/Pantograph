package com.alpsbte.pantograph.gametest;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import com.alpsbte.pantograph.projection.BteProjection;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.projection.ProjectionSettings;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import java.util.Locale;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

/**
 * Stand-in for TerraPlusMinus' {@code /tpll <lat> <lon>} in the game test's singleplayer world:
 * teleports with the BTE projection and remembers the last coordinates it got.
 */
public final class FakeTpll implements ModInitializer {

	static volatile GeoPos lastTarget = null;

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> dispatcher.register(literal("tpll")
				.then(argument("lat", DoubleArgumentType.doubleArg(-90, 90))
						.then(argument("lon", DoubleArgumentType.doubleArg(-180, 180))
								.executes(context -> {
									GeoPos target = new GeoPos(DoubleArgumentType.getDouble(context, "lat"), DoubleArgumentType.getDouble(context, "lon"));
									double[] xz;
									try {
										xz = new BteProjection(ProjectionSettings.DEFAULT).fromGeo(target);
									} catch (OutOfProjectionBoundsException e) {
										return 0;
									}
									// As the server: the player has no permission for /tp in a world without cheats.
									var server = context.getSource().getServer();
									String player = context.getSource().getPlayerOrException().getStringUUID();
									server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
											String.format(Locale.ROOT, "execute as %s at @s run tp @s %.4f ~ %.4f", player, xz[0], xz[1]));
									lastTarget = target;
									return 1;
								})))));
	}
}
