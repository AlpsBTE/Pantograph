package com.alpsbte.pantograph.protocol;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Messages to and from bytes, as specified in {@code docs/protocol.md}: one type byte, then the
 * fields, big-endian. Bytes after the known fields are ignored, so newer versions can append fields.
 */
public final class MessageCodec {

	private static final int FLAG_TERRA_WORLD = 1;
	private static final int FLAG_TPLL_BOUNDS = 1 << 1;
	private static final int FLAG_PRIMARY = 1;

	private MessageCodec() {}

	public static byte[] encode(Message message) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream(64);
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			switch (message) {
				case Message.Hello hello -> {
					out.writeByte(PantographProtocol.TYPE_HELLO);
					writeVersion(out, hello.minVersion());
					writeVersion(out, hello.maxVersion());
					writeString(out, hello.modVersion());
				}
				case Message.Welcome welcome -> {
					out.writeByte(PantographProtocol.TYPE_WELCOME);
					writeVersion(out, welcome.version());
					writeString(out, welcome.pluginVersion());
					out.writeInt(welcome.features());
				}
				case Message.WorldInfo info -> {
					out.writeByte(PantographProtocol.TYPE_WORLD_INFO);
					writeString(out, info.world());
					int flags = (info.terraWorld() ? FLAG_TERRA_WORLD : 0) | (info.tpllBounds() != null ? FLAG_TPLL_BOUNDS : 0);
					out.writeByte(flags);
					out.writeDouble(info.xOffset());
					out.writeDouble(info.zOffset());
					out.writeInt(info.yOffset());
					if (info.tpllBounds() != null) {
						out.writeDouble(info.tpllBounds().minLat());
						out.writeDouble(info.tpllBounds().maxLat());
						out.writeDouble(info.tpllBounds().minLon());
						out.writeDouble(info.tpllBounds().maxLon());
					}
				}
				case Message.Subscribe subscribe -> {
					out.writeByte(PantographProtocol.TYPE_SUBSCRIBE);
					out.writeInt(subscribe.flags());
				}
				case Message.PlayerPositions positions -> {
					if (positions.players().size() > PantographProtocol.MAX_PLAYERS) {
						throw new IllegalArgumentException("too many players: " + positions.players().size());
					}
					out.writeByte(PantographProtocol.TYPE_PLAYER_POSITIONS);
					out.writeShort(positions.players().size());
					for (Message.PlayerPosition player : positions.players()) {
						out.writeLong(player.id().getMostSignificantBits());
						out.writeLong(player.id().getLeastSignificantBits());
						writeString(out, player.name());
						writeString(out, player.world());
						out.writeDouble(player.x());
						out.writeDouble(player.z());
						out.writeFloat(player.elevation());
					}
				}
				case Message.SelectPosition select -> {
					out.writeByte(PantographProtocol.TYPE_SELECT_POSITION);
					out.writeByte(select.corner());
					out.writeInt(select.x());
					out.writeInt(select.z());
				}
				case Message.PositionSelected selected -> writeCornerResult(out, PantographProtocol.TYPE_POSITION_SELECTED,
						selected.corner(), selected.status(), selected.world(), selected.x(), selected.y(), selected.z());
				case Message.PointRemoved removed -> writeCornerResult(out, PantographProtocol.TYPE_POINT_REMOVED,
						removed.corner(), removed.status(), removed.world(), removed.x(), removed.y(), removed.z());
				case Message.Selection selection -> {
					if (selection.points().size() > PantographProtocol.MAX_SELECTION_POINTS) {
						throw new IllegalArgumentException("too many points: " + selection.points().size());
					}
					if (selection.shape() == Message.Shape.UNKNOWN) {
						throw new IllegalArgumentException("Can't encode an unknown shape");
					}
					out.writeByte(PantographProtocol.TYPE_SELECTION);
					writeString(out, selection.world());
					out.writeByte(selection.shape().code);
					out.writeInt(selection.minY());
					out.writeInt(selection.maxY());
					out.writeShort(selection.points().size());
					for (Message.SelectionPoint point : selection.points()) {
						out.writeByte(point.primary() ? FLAG_PRIMARY : 0);
						out.writeInt(point.x());
						out.writeInt(point.y());
						out.writeInt(point.z());
					}
					out.writeDouble(selection.centerX());
					out.writeDouble(selection.centerZ());
					out.writeDouble(selection.radiusX());
					out.writeDouble(selection.radiusZ());
				}
				case Message.MovePoint move -> {
					if (move.index() < 0 || move.index() > 0xFFFF) {
						throw new IllegalArgumentException("index out of range: " + move.index());
					}
					out.writeByte(PantographProtocol.TYPE_MOVE_POINT);
					out.writeShort(move.index());
					out.writeInt(move.fromX());
					out.writeInt(move.fromZ());
					out.writeInt(move.toX());
					out.writeInt(move.toZ());
				}
				case Message.RemovePoint remove -> {
					if (remove.index() < 0 || remove.index() > 0xFFFF) {
						throw new IllegalArgumentException("index out of range: " + remove.index());
					}
					out.writeByte(PantographProtocol.TYPE_REMOVE_POINT);
					out.writeShort(remove.index());
					out.writeInt(remove.x());
					out.writeInt(remove.z());
				}
				case Message.Unknown unknown -> throw new IllegalArgumentException("Can't encode an unknown message");
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return bytes.toByteArray();
	}

	public static Message decode(byte[] data) throws MalformedMessageException {
		ByteBuffer in = ByteBuffer.wrap(data);
		try {
			int type = Byte.toUnsignedInt(in.get());
			return switch (type) {
				case PantographProtocol.TYPE_HELLO -> new Message.Hello(readVersion(in), readVersion(in), readString(in));
				case PantographProtocol.TYPE_WELCOME -> {
					int version = readVersion(in);
					String pluginVersion = readString(in);
					// Appended in version 3; older plugins end here.
					int features = in.remaining() >= Integer.BYTES ? in.getInt() : 0;
					yield new Message.Welcome(version, pluginVersion, features);
				}
				case PantographProtocol.TYPE_WORLD_INFO -> {
					String world = readString(in);
					int flags = Byte.toUnsignedInt(in.get());
					double xOffset = readFinite(in, "xOffset");
					double zOffset = readFinite(in, "zOffset");
					int yOffset = in.getInt();
					Message.Bounds bounds = null;
					if ((flags & FLAG_TPLL_BOUNDS) != 0) {
						bounds = new Message.Bounds(readFinite(in, "minLat"), readFinite(in, "maxLat"),
								readFinite(in, "minLon"), readFinite(in, "maxLon"));
					}
					yield new Message.WorldInfo(world, (flags & FLAG_TERRA_WORLD) != 0, xOffset, zOffset, yOffset, bounds);
				}
				case PantographProtocol.TYPE_SUBSCRIBE -> new Message.Subscribe(in.getInt());
				case PantographProtocol.TYPE_PLAYER_POSITIONS -> {
					int count = Short.toUnsignedInt(in.getShort());
					if (count > PantographProtocol.MAX_PLAYERS) {
						throw new MalformedMessageException(count + " players");
					}
					java.util.List<Message.PlayerPosition> players = new java.util.ArrayList<>(count);
					for (int i = 0; i < count; i++) {
						java.util.UUID id = new java.util.UUID(in.getLong(), in.getLong());
						String name = readString(in);
						String world = readString(in);
						double x = readFinite(in, "x");
						double z = readFinite(in, "z");
						float elevation = in.getFloat();
						if (!Float.isFinite(elevation)) {
							throw new MalformedMessageException("elevation is not finite");
						}
						players.add(new Message.PlayerPosition(id, name, world, x, z, elevation));
					}
					yield new Message.PlayerPositions(players);
				}
				case PantographProtocol.TYPE_SELECT_POSITION -> {
					int corner = Byte.toUnsignedInt(in.get());
					if (corner != Message.SelectPosition.PRIMARY && corner != Message.SelectPosition.SECONDARY) {
						throw new MalformedMessageException("corner " + corner);
					}
					yield new Message.SelectPosition(corner, in.getInt(), in.getInt());
				}
				case PantographProtocol.TYPE_POSITION_SELECTED -> new Message.PositionSelected(Byte.toUnsignedInt(in.get()),
						Message.Status.of(Byte.toUnsignedInt(in.get())), readString(in), in.getInt(), in.getInt(), in.getInt());
				case PantographProtocol.TYPE_SELECTION -> {
					String world = readString(in);
					Message.Shape shape = Message.Shape.of(Byte.toUnsignedInt(in.get()));
					int minY = in.getInt();
					int maxY = in.getInt();
					int count = Short.toUnsignedInt(in.getShort());
					if (count > PantographProtocol.MAX_SELECTION_POINTS) {
						throw new MalformedMessageException(count + " points");
					}
					java.util.List<Message.SelectionPoint> points = new java.util.ArrayList<>(count);
					for (int i = 0; i < count; i++) {
						boolean primary = (in.get() & FLAG_PRIMARY) != 0;
						points.add(new Message.SelectionPoint(primary, in.getInt(), in.getInt(), in.getInt()));
					}
					yield new Message.Selection(world, shape, minY, maxY, points, readFinite(in, "centerX"),
							readFinite(in, "centerZ"), readFinite(in, "radiusX"), readFinite(in, "radiusZ"));
				}
				case PantographProtocol.TYPE_MOVE_POINT -> new Message.MovePoint(Short.toUnsignedInt(in.getShort()),
						in.getInt(), in.getInt(), in.getInt(), in.getInt());
				case PantographProtocol.TYPE_REMOVE_POINT -> new Message.RemovePoint(Short.toUnsignedInt(in.getShort()),
						in.getInt(), in.getInt());
				case PantographProtocol.TYPE_POINT_REMOVED -> new Message.PointRemoved(Byte.toUnsignedInt(in.get()),
						Message.Status.of(Byte.toUnsignedInt(in.get())), readString(in), in.getInt(), in.getInt(), in.getInt());
				default -> new Message.Unknown(type);
			};
		} catch (BufferUnderflowException e) {
			throw new MalformedMessageException("message ends early (" + data.length + " bytes)");
		}
	}

	/** PositionSelected and PointRemoved: type, corner, status, world, x, y, z. */
	private static void writeCornerResult(DataOutputStream out, int type, int corner, Message.Status status, String world,
			int x, int y, int z) throws IOException {
		out.writeByte(type);
		out.writeByte(corner);
		out.writeByte(status.code);
		writeString(out, world);
		out.writeInt(x);
		out.writeInt(y);
		out.writeInt(z);
	}

	private static void writeVersion(DataOutputStream out, int version) throws IOException {
		if (version < 0 || version > 0xFFFF) {
			throw new IllegalArgumentException("version out of range: " + version);
		}
		out.writeShort(version);
	}

	private static int readVersion(ByteBuffer in) {
		return Short.toUnsignedInt(in.getShort());
	}

	/** Unsigned 16-bit length, then UTF-8. Longer strings are cut at a character boundary. */
	private static void writeString(DataOutputStream out, String value) throws IOException {
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
		if (bytes.length > PantographProtocol.MAX_STRING_BYTES) {
			int end = PantographProtocol.MAX_STRING_BYTES;
			while (end > 0 && (bytes[end] & 0xC0) == 0x80) {
				end--;
			}
			byte[] cut = new byte[end];
			System.arraycopy(bytes, 0, cut, 0, end);
			bytes = cut;
		}
		out.writeShort(bytes.length);
		out.write(bytes);
	}

	private static String readString(ByteBuffer in) throws MalformedMessageException {
		int length = Short.toUnsignedInt(in.getShort());
		if (length > PantographProtocol.MAX_STRING_BYTES) {
			throw new MalformedMessageException("string of " + length + " bytes");
		}
		byte[] bytes = new byte[length];
		in.get(bytes);
		try {
			return StandardCharsets.UTF_8.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(bytes))
					.toString();
		} catch (CharacterCodingException e) {
			throw new MalformedMessageException("invalid UTF-8");
		}
	}

	private static double readFinite(ByteBuffer in, String field) throws MalformedMessageException {
		double value = in.getDouble();
		if (!Double.isFinite(value)) {
			throw new MalformedMessageException(field + " is not finite");
		}
		return value;
	}
}
