package com.alpsbte.pantograph.gametest;

import com.alpsbte.pantograph.map.MapScreen;
import com.alpsbte.pantograph.map.sidebar.SidebarSection;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.chat.Component;

/** The map's sidebar in the game tests, as Sidebar lays it out. The sections above the one asked for have to be collapsed. */
final class TestSidebar {

	/** Below the toolbar (4 + 20 + 4) and the sidebar's border. */
	private static final int TOP = 4 + 20 + 4 + 1;
	private static final int HEADER_HEIGHT = 18;

	private TestSidebar() {}

	/** Expands or collapses a section by its header. */
	static void toggle(ClientGameTestContext context, double scale, String section) {
		int x = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth()) - 90;
		TestMouse.click(context, scale, x, rowsTop(context, section) - 3 - HEADER_HEIGHT / 2);
	}

	/** Where a section's first row starts: below its header, and the padding (3). */
	static int rowsTop(ClientGameTestContext context, String section) {
		if (section.equals("layer")) {
			return TOP + HEADER_HEIGHT + 3;
		}
		List<String> settings = context.computeOnClient(client -> MapScreen.settings(Component::empty).stream().map(SidebarSection::id).toList());
		if (!settings.contains(section)) {
			throw new AssertionError("No section " + section + " in " + settings);
		}
		return TOP + (settings.indexOf(section) + 2) * HEADER_HEIGHT + 3;
	}
}
