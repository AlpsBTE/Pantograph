package com.alpsbte.pantograph.protocol;

/**
 * Constants of the {@code pantograph:main} plugin channel between the Pantograph mod and the Pantograph
 * server plugin. The wire format is specified in {@code docs/protocol.md}.
 */
public final class PantographProtocol {

	public static final String CHANNEL = "pantograph:main";

	/** Protocol versions this build speaks. Each side announces its range; the highest common one is used. */
	public static final int MIN_VERSION = 1;
	public static final int MAX_VERSION = 6;
	/** First version with {@link Message.Subscribe} and {@link Message.PlayerPositions}. */
	public static final int VERSION_PLAYER_POSITIONS = 2;
	/** First version with {@link Message.SelectPosition} and {@link Message.PositionSelected}. */
	public static final int VERSION_SELECTION = 3;
	/** First version with {@link Message.Selection} and {@link #SUBSCRIBE_SELECTION}. */
	public static final int VERSION_SHOW_SELECTION = 4;
	/** First version with {@link Message.MovePoint}. */
	public static final int VERSION_MOVE_POINT = 5;
	/** First version with {@link Message.RemovePoint} and {@link Message.PointRemoved}. */
	public static final int VERSION_REMOVE_POINT = 6;
	/** {@link Message.Welcome#version()} when the two sides have no version in common. */
	public static final int NO_VERSION = 0;

	public static final int TYPE_HELLO = 1;
	public static final int TYPE_WELCOME = 2;
	public static final int TYPE_WORLD_INFO = 3;
	public static final int TYPE_SUBSCRIBE = 4;
	public static final int TYPE_PLAYER_POSITIONS = 5;
	public static final int TYPE_SELECT_POSITION = 6;
	public static final int TYPE_POSITION_SELECTED = 7;
	public static final int TYPE_SELECTION = 8;
	public static final int TYPE_MOVE_POINT = 9;
	public static final int TYPE_REMOVE_POINT = 10;
	public static final int TYPE_POINT_REMOVED = 11;

	/** {@link Message.Welcome#features()} flag: the server can set WorldEdit selections ({@link Message.SelectPosition}). */
	public static final int FEATURE_SELECTION = 1;

	/** {@link Message.Subscribe} flag: send {@link Message.PlayerPositions}. */
	public static final int SUBSCRIBE_PLAYER_POSITIONS = 1;
	/** {@link Message.Subscribe} flag (version 4): send {@link Message.Selection} whenever the player's selection changes. */
	public static final int SUBSCRIBE_SELECTION = 2;

	/** Most players in one {@link Message.PlayerPositions}. */
	public static final int MAX_PLAYERS = 4096;
	/** Most points in one {@link Message.Selection}. */
	public static final int MAX_SELECTION_POINTS = 4096;

	/** Longest string on the wire, in UTF-8 bytes. */
	public static final int MAX_STRING_BYTES = 255;

	private PantographProtocol() {}

	/** The highest version both ranges contain, or {@link #NO_VERSION}. */
	public static int negotiate(int theirMin, int theirMax, int ourMin, int ourMax) {
		int highest = Math.min(theirMax, ourMax);
		return highest >= Math.max(theirMin, ourMin) && highest > NO_VERSION ? highest : NO_VERSION;
	}

	/** Whether this build can speak {@code version}. */
	public static boolean speaks(int version) {
		return version >= MIN_VERSION && version <= MAX_VERSION;
	}
}
