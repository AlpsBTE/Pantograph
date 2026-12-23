package com.alpsbte.pantograph.commands;

import com.alpsbte.pantograph.protocol.Message;
import java.util.Locale;

/**
 * The WorldEdit commands the command panel builds: each changes the selection with a pattern. Pure Java.
 */
public enum WorldEditOperation {
	/** {@code //set <pattern>}: fill the selection. */
	SET("set"),
	/** {@code //replace [from] <pattern>}: replace blocks (all non-air ones if no mask is given). */
	REPLACE("replace"),
	/** {@code //line <pattern> [thickness]}: a line from pos1 to pos2 of a cuboid selection. */
	LINE("line"),
	/** {@code //curve <pattern> [thickness]}: a spline through the points of a convex selection. */
	CURVE("curve"),
	/** {@code //walls <pattern>}: the selection's sides. */
	WALLS("walls"),
	/** {@code //faces <pattern>}: the selection's sides, top and bottom (WorldEdit's {@code //outline}). */
	FACES("faces"),
	/** {@code //overlay <pattern>}: on top of the selection's top blocks. */
	OVERLAY("overlay"),
	/** {@code //center <pattern>}: the selection's centre block(s). */
	CENTER("center");

	public static final int MAX_THICKNESS = 10;

	/** The command without slashes, e.g. "line". */
	private final String verb;

	WorldEditOperation(String verb) {
		this.verb = verb;
	}

	/** The node in the client's command tree: WorldEdit's {@code //set} is a command called "/set". */
	public String node() {
		return "/" + this.verb;
	}

	public String translationKey() {
		return "pantograph.commands.op." + this.name().toLowerCase(Locale.ROOT);
	}

	/** Whether it takes a mask of the blocks to change (only {@code //replace}). */
	public boolean hasMask() {
		return this == REPLACE;
	}

	/** Whether it takes a thickness ({@code //line}, {@code //curve}). */
	public boolean hasThickness() {
		return this == LINE || this == CURVE;
	}

	/**
	 * The selection shape it needs, or null if any does. {@code //line} only works on cuboid selections,
	 * {@code //curve} only on convex ones.
	 */
	public Message.Shape requiredShape() {
		return switch (this) {
			case LINE -> Message.Shape.CUBOID;
			case CURVE -> Message.Shape.CONVEX;
			default -> null;
		};
	}

	/**
	 * The command as typed in chat, e.g. {@code //line orange 2}.
	 *
	 * @param mask      only for {@link #REPLACE}; blank for WorldEdit's default (non-air blocks)
	 * @param thickness only for {@link #LINE} and {@link #CURVE}; 0 is WorldEdit's default
	 */
	public String command(String mask, String pattern, int thickness) {
		StringBuilder command = new StringBuilder("//").append(this.verb);
		if (this.hasMask() && mask != null && !mask.isBlank()) {
			command.append(' ').append(mask.strip());
		}
		command.append(' ').append(pattern == null ? "" : pattern.strip());
		if (this.hasThickness() && thickness > 0) {
			command.append(' ').append(thickness);
		}
		return command.toString();
	}
}
