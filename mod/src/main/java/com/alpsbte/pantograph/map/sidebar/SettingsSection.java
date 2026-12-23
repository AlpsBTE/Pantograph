package com.alpsbte.pantograph.map.sidebar;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** A sidebar section made of setting rows (toggles, steppers, pickers), stacked top to bottom. */
public class SettingsSection extends SidebarSection {

	private static final int PADDING = 3;

	private final List<SettingRow> rows;

	public SettingsSection(String id, Component title, List<SettingRow> rows) {
		super(id, title);
		this.rows = rows;
	}

	public List<SettingRow> rows() {
		return this.rows;
	}

	@Override
	public int contentHeight(Font font, int width) {
		int height = 2 * PADDING;
		for (SettingRow row : this.rows) {
			height += row.height();
		}
		return height;
	}

	@Override
	public void extractContent(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY) {
		int top = y + PADDING;
		for (SettingRow row : this.rows) {
			row.extract(graphics, font, x, top, width, mouseX, mouseY);
			top += row.height();
		}
	}

	@Override
	public void contentClicked(Font font, int x, int y, int width, double mouseX, double mouseY, int button) {
		int top = y + PADDING;
		for (SettingRow row : this.rows) {
			if (mouseY >= top && mouseY < top + row.height()) {
				row.clicked(font, x, top, width, mouseX, mouseY);
				return;
			}
			top += row.height();
		}
	}
}
