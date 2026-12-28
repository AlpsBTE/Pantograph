package com.alpsbte.pantograph.map.sidebar;

import com.alpsbte.pantograph.ui.Ui;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The collapsible panel on the right of the map: a scrollable list of accordion sections. It takes
 * every mouse event inside it, so the map underneath doesn't react. GUI units throughout.
 */
public final class Sidebar {

	public static final int WIDTH = 170;

	private static final int HEADER_HEIGHT = 18;
	private static final int PADDING = 6;
	private static final int SCROLL_STEP = 16;

	private static final int BACKGROUND = 0xE6101418;
	private static final int BORDER = 0xFF5A5F66;
	private static final int HEADER = 0xFF1C2127;
	private static final int HEADER_HOVER = 0xFF293039;
	private static final int SEPARATOR = 0xFF33373C;
	private static final int TEXT = 0xFFFFFFFF;
	/** Secondary text: descriptions, statuses. */
	static final int TEXT_DIM = 0xFF8A8F96;
	private static final int SCROLLBAR = 0xFF5A5F66;

	/** Expanded sections, kept while the game runs. At first only the layers. */
	private static final Set<String> EXPANDED = new HashSet<>(Set.of(LayerSection.ID));

	private final Font font;
	private final List<SidebarSection> sections;
	private int x;
	private int y;
	private int width;
	private int height;
	private double scroll = 0;
	/** The section whose content the left mouse button is held on, or null. */
	private SidebarSection pressed = null;

	public Sidebar(Font font, List<SidebarSection> sections) {
		this.font = font;
		this.sections = sections;
	}

	public void setBounds(int x, int y, int width, int height) {
		this.x = x;
		this.y = y;
		this.width = width;
		this.height = Math.max(0, height);
		this.scroll = Math.clamp(this.scroll, 0, this.maxScroll());
	}

	public boolean contains(double mouseX, double mouseY) {
		return mouseX >= this.x && mouseX < this.x + this.width && mouseY >= this.y && mouseY < this.y + this.height;
	}

	public void extract(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		if (this.height <= 2) {
			return;
		}
		graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height, BACKGROUND);
		graphics.outline(this.x, this.y, this.width, this.height, BORDER);

		int innerX = this.x + 1;
		int innerWidth = this.width - 2;
		boolean mouseInside = this.contains(mouseX, mouseY);
		graphics.enableScissor(innerX, this.y + 1, innerX + innerWidth, this.y + this.height - 1);

		int top = this.y + 1 - (int) this.scroll;
		for (SidebarSection section : this.sections) {
			boolean expanded = isExpanded(section);
			boolean hovered = mouseInside && mouseY >= top && mouseY < top + HEADER_HEIGHT;
			graphics.fill(innerX, top, innerX + innerWidth, top + HEADER_HEIGHT, hovered ? HEADER_HOVER : HEADER);
			Ui.arrow(graphics, innerX + PADDING, top + HEADER_HEIGHT / 2, expanded, TEXT);
			graphics.text(this.font, section.title(), innerX + PADDING + 9, top + (HEADER_HEIGHT - this.font.lineHeight) / 2 + 1, TEXT, false);
			graphics.fill(innerX, top + HEADER_HEIGHT - 1, innerX + innerWidth, top + HEADER_HEIGHT, SEPARATOR);
			top += HEADER_HEIGHT;

			if (expanded) {
				int contentHeight = section.contentHeight(this.font, innerWidth);
				section.extractContent(graphics, this.font, innerX, top, innerWidth, mouseInside ? mouseX : -1, mouseInside ? mouseY : -1);
				top += contentHeight;
			}
		}
		graphics.disableScissor();

		if (this.maxScroll() > 0) {
			int track = this.height - 2;
			int thumb = Math.max(10, track * track / this.totalHeight());
			int thumbTop = this.y + 1 + (int) ((track - thumb) * (this.scroll / this.maxScroll()));
			graphics.fill(this.x + this.width - 3, thumbTop, this.x + this.width - 1, thumbTop + thumb, SCROLLBAR);
		}
	}

	/** @return whether the click was inside the sidebar (it is then used up) */
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (!this.contains(mouseX, mouseY)) {
			return false;
		}
		int innerX = this.x + 1;
		int innerWidth = this.width - 2;
		int top = this.y + 1 - (int) this.scroll;
		for (SidebarSection section : this.sections) {
			if (mouseY >= top && mouseY < top + HEADER_HEIGHT) {
				if (!EXPANDED.remove(section.id())) {
					EXPANDED.add(section.id());
				}
				this.scroll = Math.clamp(this.scroll, 0, this.maxScroll());
				return true;
			}
			top += HEADER_HEIGHT;
			if (isExpanded(section)) {
				int contentHeight = section.contentHeight(this.font, innerWidth);
				if (mouseY >= top && mouseY < top + contentHeight) {
					if (button == InputConstants.MOUSE_BUTTON_LEFT) {
						this.pressed = section;
					}
					section.contentClicked(this.font, innerX, top, innerWidth, mouseX, mouseY, button);
					return true;
				}
				top += contentHeight;
			}
		}
		return true;
	}

	/** @return whether the button is held since a click in the sidebar (the movement is then used up) */
	public boolean mouseDragged(double mouseY) {
		if (this.pressed == null) {
			return false;
		}
		int top = this.y + 1 - (int) this.scroll + HEADER_HEIGHT;
		for (SidebarSection section : this.sections) {
			if (section == this.pressed) {
				break;
			}
			top += HEADER_HEIGHT + (isExpanded(section) ? section.contentHeight(this.font, this.width - 2) : 0);
		}
		this.pressed.contentDragged(top, mouseY);
		return true;
	}

	/**
	 * The left mouse button was let go.
	 *
	 * @param cancelled call off what it did, a drag say, instead
	 * @return whether it was held on something in the sidebar
	 */
	public boolean mouseReleased(boolean cancelled) {
		if (this.pressed == null) {
			return false;
		}
		this.pressed.contentReleased(cancelled);
		this.pressed = null;
		return true;
	}

	/** @return whether the mouse was over the sidebar (the scroll is then used up) */
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
		if (!this.contains(mouseX, mouseY)) {
			return false;
		}
		this.scroll = Math.clamp(this.scroll - scrollY * SCROLL_STEP, 0, this.maxScroll());
		return true;
	}

	private int totalHeight() {
		int total = 0;
		for (SidebarSection section : this.sections) {
			total += HEADER_HEIGHT;
			if (isExpanded(section)) {
				total += section.contentHeight(this.font, this.width - 2);
			}
		}
		return total;
	}

	private double maxScroll() {
		return Math.max(0, this.totalHeight() - (this.height - 2));
	}

	private static boolean isExpanded(SidebarSection section) {
		return EXPANDED.contains(section.id());
	}
}
