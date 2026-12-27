package com.alpsbte.pantograph.map.sidebar;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * One collapsible group of the sidebar: a header with the title, and content below it while expanded.
 * Content coordinates are GUI units; {@code x}/{@code y} is the content's top left corner.
 */
public abstract class SidebarSection {

	private final String id;
	private final Component title;

	protected SidebarSection(String id, Component title) {
		this.id = id;
		this.title = title;
	}

	/** Stable id, used to remember whether the section is expanded. */
	public final String id() {
		return this.id;
	}

	public final Component title() {
		return this.title;
	}

	public abstract int contentHeight(Font font, int width);

	public abstract void extractContent(GuiGraphicsExtractor graphics, Font font, int x, int y, int width, int mouseX, int mouseY);

	/** A click inside the content. */
	public abstract void contentClicked(Font font, int x, int y, int width, double mouseX, double mouseY, int button);

	/** The mouse moved, anywhere, with the left button held since a click inside the content. */
	public void contentDragged(int y, double mouseY) {}

	/** The left button was let go after a click inside the content, or what it did is called off. */
	public void contentReleased(boolean cancelled) {}
}
