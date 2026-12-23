package com.alpsbte.pantograph.protocol;

/** The messages of the channel. See {@code docs/protocol.md}. */
public sealed interface Message {

	/**
	 * Client to server, first message: the protocol versions the mod speaks.
	 *
	 * @param modVersion for logs only
	 */
	record Hello(int minVersion, int maxVersion, String modVersion) implements Message {}

	/**
	 * Server to client, answer to {@link Hello}.
	 *
	 * @param version       the version used from now on, or {@link PantographProtocol#NO_VERSION} if none is common
	 * @param pluginVersion for display and logs
	 * @param features      what the server offers, {@code PantographProtocol.FEATURE_*} flags (version 3; 0 before)
	 */
	record Welcome(int version, String pluginVersion, int features) implements Message {

		public Welcome(int version, String pluginVersion) {
			this(version, pluginVersion, 0);
		}

		public boolean offers(int feature) {
			return (this.features & feature) != 0;
		}
	}

	/**
	 * Server to client: the real-world context of the world the player is in. Sent after
	 * {@link Welcome} and whenever the player changes worlds.
	 *
	 * @param world      the world's name on the server
	 * @param terraWorld whether TerraPlusMinus generates this world, i.e. whether it has a real-world position at all
	 * @param xOffset    TerraPlusMinus {@code terrain_offset.x}: Minecraft X of the projection origin
	 * @param zOffset    TerraPlusMinus {@code terrain_offset.z}
	 * @param yOffset    vertical offset of this world: real height = Minecraft Y − yOffset
	 * @param tpllBounds the area {@code /tpll} is limited to on this server, or null if unlimited
	 */
	record WorldInfo(String world, boolean terraWorld, double xOffset, double zOffset, int yOffset, Bounds tpllBounds)
			implements Message {}

	/**
	 * Client to server (version 2): which updates the client wants. Replaces the previous subscription;
	 * nothing is subscribed until the first one.
	 *
	 * @param flags {@link PantographProtocol#SUBSCRIBE_PLAYER_POSITIONS}, {@link PantographProtocol#SUBSCRIBE_SELECTION};
	 *              unknown bits are ignored
	 */
	record Subscribe(int flags) implements Message {

		public boolean playerPositions() {
			return (this.flags & PantographProtocol.SUBSCRIBE_PLAYER_POSITIONS) != 0;
		}

		public boolean selection() {
			return (this.flags & PantographProtocol.SUBSCRIBE_SELECTION) != 0;
		}
	}

	/**
	 * Server to client (version 2), repeatedly while subscribed: where the other players on this server
	 * are. Only players in worlds with a real-world position. Replaces the previous list.
	 */
	record PlayerPositions(java.util.List<PlayerPosition> players) implements Message {

		public PlayerPositions {
			players = java.util.List.copyOf(players);
		}
	}

	/**
	 * @param world     the world's name on the server
	 * @param x, z      Minecraft coordinates; the world has the same horizontal offsets as all TerraPlusMinus worlds
	 * @param elevation real-world height in metres (Minecraft Y minus the world's offset)
	 */
	record PlayerPosition(java.util.UUID id, String name, String world, double x, double z, float elevation) {}

	/**
	 * Client to server (version 3): set a corner of the player's WorldEdit selection to the ground block
	 * of a column, as if the player stood on it and clicked it with the wand. The server picks the
	 * height (the highest block, like {@code /tpll}) and the world (a linked world, if the ground lies
	 * there), and answers with {@link PositionSelected}.
	 *
	 * @param corner {@link #PRIMARY} (pos1) or {@link #SECONDARY} (pos2)
	 * @param x, z   block coordinates of the column, in the player's world
	 */
	record SelectPosition(int corner, int x, int z) implements Message {

		public static final int PRIMARY = 1;
		public static final int SECONDARY = 2;

		public SelectPosition {
			if (corner != PRIMARY && corner != SECONDARY) {
				throw new IllegalArgumentException("corner " + corner);
			}
		}
	}

	/**
	 * Client to server (version 5): move a point of the player's selection to the ground of another column,
	 * keeping the selection's type and its other points. The server answers with {@link PositionSelected}
	 * (corner 1 for pos1, else 2) and sends the changed {@link Selection}.
	 *
	 * @param index        the point's index in the last {@link Selection}
	 * @param fromX, fromZ where the client saw that point; if it isn't there anymore, the server refuses
	 *                     ({@link Status#CHANGED})
	 * @param toX, toZ     the new column, in the selection's world
	 */
	record MovePoint(int index, int fromX, int fromZ, int toX, int toZ) implements Message {}

	/**
	 * Client to server (version 6): remove one point of the player's selection, keeping its type and its other points.
	 * The server answers with {@link PointRemoved} and sends the changed {@link Selection}.
	 *
	 * @param index the point's index in the last {@link Selection}
	 * @param x, z  where the client saw that point; if it isn't there anymore, the server refuses ({@link Status#CHANGED})
	 */
	record RemovePoint(int index, int x, int z) implements Message {}

	/**
	 * Server to client (version 3): the answer to {@link SelectPosition} (and from version 5 to {@link MovePoint}).
	 *
	 * @param corner  as requested
	 * @param status  {@link Status}
	 * @param world   the world the position was set in (empty unless {@link Status#OK}; for {@link Status#OTHER_WORLD}
	 *                the world the ground is in)
	 * @param x, y, z the block that was selected (0 unless {@link Status#OK})
	 */
	record PositionSelected(int corner, Status status, String world, int x, int y, int z) implements Message {

		public static PositionSelected failed(int corner, Status status) {
			return new PositionSelected(corner, status, "", 0, 0, 0);
		}
	}

	/**
	 * Server to client (version 6): the answer to {@link RemovePoint}.
	 *
	 * @param corner  1 if the point was pos1, else 2
	 * @param status  {@link Status}
	 * @param world   the selection's world (empty unless {@link Status#OK})
	 * @param x, y, z the removed block (0 unless {@link Status#OK})
	 */
	record PointRemoved(int corner, Status status, String world, int x, int y, int z) implements Message {

		public static PointRemoved failed(int corner, Status status) {
			return new PointRemoved(corner, status, "", 0, 0, 0);
		}
	}

	/** Outcome of a {@link SelectPosition}. Unknown codes from newer servers decode as {@link #FAILED}. */
	enum Status {
		/** Selected. */
		OK(0),
		/** Something went wrong on the server (logged there). */
		FAILED(1),
		/** The server has no WorldEdit, or selections are turned off. */
		UNSUPPORTED(2),
		/** The player may not set WorldEdit positions. */
		NO_PERMISSION(3),
		/** The player's world has no real-world position. */
		NOT_TERRA_WORLD(4),
		/** Outside the world border. */
		OUTSIDE_WORLD(5),
		/** The chunk isn't generated yet, and the player may not generate chunks. */
		UNGENERATED(6),
		/** The ground there lies in a world on another server (linked worlds over a proxy). */
		OTHER_SERVER(7),
		/** No ground found in any linked world (e.g. misconfigured offsets). */
		NO_GROUND(8),
		/** The previous request for this corner is still being processed. */
		BUSY(9),
		/** WorldEdit refused the position (e.g. a selection limit). */
		REFUSED(10),
		/** {@link MovePoint}, {@link RemovePoint}: the selection changed since the client saw it. */
		CHANGED(11),
		/**
		 * {@link MovePoint}: the ground there lies in another (linked) world than the selection;
		 * {@link PositionSelected#world()} names it.
		 */
		OTHER_WORLD(12);

		public final int code;

		Status(int code) {
			this.code = code;
		}

		public static Status of(int code) {
			for (Status status : values()) {
				if (status.code == code) {
					return status;
				}
			}
			return FAILED;
		}
	}

	/**
	 * Server to client (version 4), while subscribed: the player's WorldEdit selection, whenever it changes.
	 * Block coordinates; all TerraPlusMinus worlds share the horizontal offsets of WorldInfo.
	 *
	 * @param world   the world the selection is in; empty (with {@link Shape#NONE}) when there is none to show
	 * @param shape   how the selection is outlined
	 * @param minY    lowest block Y of the selection
	 * @param maxY    highest block Y
	 * @param points  the positions that define it, in WorldEdit's order: for a cuboid pos1 and pos2 (either may be
	 *                missing while incomplete), for a polygon or convex selection pos1 and then every pos2, for an
	 *                ellipsoid or cylinder the centre
	 * @param centerX for {@link Shape#ELLIPSOID} and {@link Shape#CYLINDER}: the outline's centre in block
	 *                coordinates (a block's centre is x + 0.5); else 0
	 * @param centerZ see centerX
	 * @param radiusX the outline's radius along X, in blocks, measured to the edge of the outermost blocks; else 0
	 * @param radiusZ along Z
	 */
	record Selection(String world, Shape shape, int minY, int maxY, java.util.List<SelectionPoint> points,
			double centerX, double centerZ, double radiusX, double radiusZ) implements Message {

		public static final Selection NONE = new Selection("", Shape.NONE, 0, 0, java.util.List.of(), 0, 0, 0, 0);

		public Selection {
			points = java.util.List.copyOf(points);
		}

		public boolean empty() {
			return this.shape == Shape.NONE;
		}
	}

	/** A position of a {@link Selection}: pos1 ({@code primary}) or a pos2. */
	record SelectionPoint(boolean primary, int x, int y, int z) {

		/** {@link SelectPosition#PRIMARY} for pos1, else {@link SelectPosition#SECONDARY}. */
		public int corner() {
			return this.primary ? SelectPosition.PRIMARY : SelectPosition.SECONDARY;
		}
	}

	/**
	 * Outline of a {@link Selection}. Codes from newer servers decode as {@link #UNKNOWN}, of which only the
	 * points can be shown.
	 */
	enum Shape {
		NONE(0),
		/** The box spanned by pos1 and pos2. */
		CUBOID(1),
		/** The polygon through the points, in order (block centres), from minY to maxY. */
		POLYGON(2),
		/** Ellipse (sphere, ellipsoid): centre and radii. */
		ELLIPSOID(3),
		/** Cylinder: centre and radii, from minY to maxY. */
		CYLINDER(4),
		/** Convex polyhedron: the hull of the points (block centres). */
		CONVEX(5),
		/** A selection type without a specific outline: the points are the corners of its bounding box. */
		BOX(6),
		UNKNOWN(255);

		public final int code;

		Shape(int code) {
			this.code = code;
		}

		public static Shape of(int code) {
			for (Shape shape : values()) {
				if (shape.code == code) {
					return shape;
				}
			}
			return UNKNOWN;
		}
	}

	/** A latitude/longitude rectangle in degrees. */
	record Bounds(double minLat, double maxLat, double minLon, double maxLon) {

		public boolean contains(double lat, double lon) {
			return lat >= this.minLat && lat <= this.maxLat && lon >= this.minLon && lon <= this.maxLon;
		}
	}

	/** A message of a type this build doesn't know (sent by a newer version). To be ignored. */
	record Unknown(int type) implements Message {}
}
