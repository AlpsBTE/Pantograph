package com.alpsbte.pantograph.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** The mouse in the game tests. */
final class TestMouse {

	private TestMouse() {}

	/** A left click at a place in GUI units. */
	static void click(ClientGameTestContext context, double scale, int x, int y) {
		context.getInput().setCursorPos(x * scale, y * scale);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}
}
