package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.Pantograph;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.KeyMapping;

/** Key bindings of the test client. */
final class TestKeys {

	/**
	 * The keypad's + and - zoom the map. The map zooms by the key's character in the keyboard layout; these are the
	 * only + and - keys whose character is the same in every layout.
	 */
	static final InputConstants.Key KEYPAD_PLUS = InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_ADD);
	/** SDL scancode 86: InputConstants only names the keypad's plus. */
	static final InputConstants.Key KEYPAD_MINUS = InputConstants.Type.KEYBOARD.getOrCreate(86);

	private TestKeys() {}

	/**
	 * Unbinds other mods' keys on the open-map key (N), as a player would in the controls settings: JourneyMap opens
	 * its waypoints on N by default, which would take the key presses meant for the map.
	 */
	static void freeMapKey(ClientGameTestContext context) {
		context.runOnClient(client -> {
			KeyMapping map = Pantograph.openMapKey();
			boolean changed = false;
			for (KeyMapping mapping : client.options.keyMappings) {
				if (mapping != map && !mapping.isUnbound() && mapping.same(map)) {
					Pantograph.LOGGER.info("Game test: unbinding {} from the map key", mapping.getName());
					mapping.setKey(InputConstants.UNKNOWN);
					changed = true;
				}
			}
			if (changed) {
				KeyMapping.resetMapping();
				client.options.save();
			}
		});
	}
}
