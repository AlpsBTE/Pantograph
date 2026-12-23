package com.alpsbte.pantograph.protocol;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class MessageCodecTest {

	private static Message roundTrip(Message message) throws MalformedMessageException {
		return MessageCodec.decode(MessageCodec.encode(message));
	}

	@Test
	void roundTrips() throws MalformedMessageException {
		Message hello = new Message.Hello(1, 3, "0.1.0");
		Message welcome = new Message.Welcome(1, "0.1.0");
		Message terra2 = new Message.WorldInfo("Terra2", true, 0, 0, -4032, null);
		Message bounded = new Message.WorldInfo("Terra1", true, -1000.5, 2500, 0, new Message.Bounds(46.9, 55.3, 1.9, 15.7));
		Message hub = new Message.WorldInfo("world", false, 0, 0, 0, null);
		for (Message message : new Message[] {hello, welcome, terra2, bounded, hub}) {
			assertEquals(message, roundTrip(message));
		}
	}

	/** The byte layouts from docs/protocol.md. */
	@Test
	void matchesTheSpecExamples() {
		assertEquals("0100010001000530 2e312e30".replace(" ", ""),
				HexFormat.of().formatHex(MessageCodec.encode(new Message.Hello(1, 1, "0.1.0"))));
		assertEquals("020001000530 2e312e30 00000000".replace(" ", ""),
				HexFormat.of().formatHex(MessageCodec.encode(new Message.Welcome(1, "0.1.0"))));
		assertEquals("03000654657272613201 0000000000000000 0000000000000000 fffff040".replace(" ", ""),
				HexFormat.of().formatHex(MessageCodec.encode(new Message.WorldInfo("Terra2", true, 0, 0, -4032, null))));
	}

	@Test
	void unknownTypesAndExtraBytesAreTolerated() throws MalformedMessageException {
		assertEquals(new Message.Unknown(200), MessageCodec.decode(new byte[] {(byte) 200, 1, 2, 3}));

		byte[] welcome = MessageCodec.encode(new Message.Welcome(1, "x"));
		byte[] longer = Arrays.copyOf(welcome, welcome.length + 5);
		assertEquals(new Message.Welcome(1, "x"), MessageCodec.decode(longer));
	}

	@Test
	void malformedMessagesAreRejected() {
		byte[] info = MessageCodec.encode(new Message.WorldInfo("Terra1", true, 0, 0, 0, null));
		assertThrows(MalformedMessageException.class, () -> MessageCodec.decode(Arrays.copyOf(info, info.length - 1)));
		assertThrows(MalformedMessageException.class, () -> MessageCodec.decode(new byte[0]));
		// NaN offset
		byte[] nan = MessageCodec.encode(new Message.WorldInfo("w", true, Double.NaN, 0, 0, null));
		assertThrows(MalformedMessageException.class, () -> MessageCodec.decode(nan));
	}

	@Test
	void longStringsAreCutAtACharacterBoundary() throws MalformedMessageException {
		String name = "ä".repeat(200); // 400 bytes
		Message.Welcome decoded = (Message.Welcome) roundTrip(new Message.Welcome(1, name));
		assertEquals(127, decoded.pluginVersion().length());
	}

	@Test
	void playerMessagesRoundTrip() throws MalformedMessageException {
		Message subscribe = new Message.Subscribe(PantographProtocol.SUBSCRIBE_PLAYER_POSITIONS);
		assertEquals(subscribe, roundTrip(subscribe));
		assertTrue(((Message.Subscribe) roundTrip(subscribe)).playerPositions());
		assertFalse(new Message.Subscribe(0).playerPositions());

		Message positions = new Message.PlayerPositions(java.util.List.of(
				new Message.PlayerPosition(java.util.UUID.fromString("2654e3c3-150d-3857-a426-0b141796a4e0"), "Player0", "Terra2",
						3083476.5, -4601093.5, 4808.25f),
				new Message.PlayerPosition(java.util.UUID.randomUUID(), "Bob", "Terra1", -1.5, 2.5, -12f)));
		assertEquals(positions, roundTrip(positions));
		assertEquals(new Message.PlayerPositions(java.util.List.of()), roundTrip(new Message.PlayerPositions(java.util.List.of())));
	}

	/** Byte layouts of the version 2 messages from docs/protocol.md. */
	@Test
	void matchesTheVersion2SpecExamples() {
		assertEquals("0400000001", HexFormat.of().formatHex(MessageCodec.encode(new Message.Subscribe(1))));
		Message one = new Message.PlayerPositions(java.util.List.of(new Message.PlayerPosition(
				new java.util.UUID(0x0123456789abcdefL, 0x0fedcba987654321L), "Bob", "Terra1", 0, 0, 172f)));
		assertEquals(("05 0001 0123456789abcdef 0fedcba987654321 0003 426f62 0006 546572726131"
				+ " 0000000000000000 0000000000000000 432c0000").replace(" ", ""),
				HexFormat.of().formatHex(MessageCodec.encode(one)));
	}

	@Test
	void selectionMessagesRoundTrip() throws MalformedMessageException {
		Message welcome = new Message.Welcome(3, "0.2.0", PantographProtocol.FEATURE_SELECTION);
		assertEquals(welcome, roundTrip(welcome));
		assertTrue(((Message.Welcome) roundTrip(welcome)).offers(PantographProtocol.FEATURE_SELECTION));

		Message select = new Message.SelectPosition(Message.SelectPosition.SECONDARY, 3889647, -4676654);
		assertEquals(select, roundTrip(select));
		Message ok = new Message.PositionSelected(1, Message.Status.OK, "Terra2", 3889647, 1870, -4676654);
		assertEquals(ok, roundTrip(ok));
		for (Message.Status status : Message.Status.values()) {
			assertEquals(status, ((Message.PositionSelected) roundTrip(Message.PositionSelected.failed(2, status))).status());
		}
	}

	/** A version 2 plugin's Welcome has no features; a newer server's status codes are failures to us. */
	@Test
	void selectionCompatibility() throws MalformedMessageException {
		byte[] version2Welcome = HexFormat.of().parseHex("020002000530 2e312e30".replace(" ", ""));
		assertEquals(new Message.Welcome(2, "0.1.0", 0), MessageCodec.decode(version2Welcome));
		byte[] futureStatus = HexFormat.of().parseHex("07 01 63 0000 00000000 00000000 00000000".replace(" ", ""));
		assertEquals(Message.Status.FAILED, ((Message.PositionSelected) MessageCodec.decode(futureStatus)).status());
		assertThrows(MalformedMessageException.class, () -> MessageCodec.decode(HexFormat.of().parseHex("0603" + "00".repeat(8))));
	}

	/** Byte layouts of the version 3 messages from docs/protocol.md. */
	@Test
	void matchesTheVersion3SpecExamples() {
		assertEquals("020003000530 2e322e30 00000001".replace(" ", ""),
				HexFormat.of().formatHex(MessageCodec.encode(new Message.Welcome(3, "0.2.0", 1))));
		assertEquals("06 01 003b5a2f ffb8a3d2".replace(" ", ""),
				HexFormat.of().formatHex(MessageCodec.encode(new Message.SelectPosition(1, 3889711, -4676654))));
		assertEquals("07 01 00 0006 546572726131 003b5a2f 000000b1 ffb8a3d2".replace(" ", ""),
				HexFormat.of().formatHex(MessageCodec.encode(
						new Message.PositionSelected(1, Message.Status.OK, "Terra1", 3889711, 177, -4676654))));
	}

	@Test
	void selectionsRoundTrip() throws MalformedMessageException {
		Message cuboid = new Message.Selection("Terra1", Message.Shape.CUBOID, 160, 190, java.util.List.of(
				new Message.SelectionPoint(true, 3889671, 171, -4676671), new Message.SelectionPoint(false, 3888984, 188, -4676313)),
				0, 0, 0, 0);
		Message polygon = new Message.Selection("Terra2", Message.Shape.POLYGON, -100, 50, java.util.List.of(
				new Message.SelectionPoint(true, 0, -100, 0), new Message.SelectionPoint(false, 10, -100, 0),
				new Message.SelectionPoint(false, 10, -100, 10), new Message.SelectionPoint(false, -3, -100, 12)), 0, 0, 0, 0);
		Message cylinder = new Message.Selection("Terra1", Message.Shape.CYLINDER, 0, 10,
				java.util.List.of(new Message.SelectionPoint(true, 5, 0, 5)), 5.5, 5.5, 8.5, 4.5);
		for (Message message : new Message[] {cuboid, polygon, cylinder, Message.Selection.NONE}) {
			assertEquals(message, roundTrip(message));
		}
		assertTrue(new Message.Subscribe(PantographProtocol.SUBSCRIBE_SELECTION).selection());
		assertFalse(new Message.Subscribe(PantographProtocol.SUBSCRIBE_PLAYER_POSITIONS).selection());

		// A shape from a newer server: only its points can be shown.
		byte[] future = MessageCodec.encode(cylinder);
		future[1 + 2 + 6] = 42;
		assertEquals(Message.Shape.UNKNOWN, ((Message.Selection) MessageCodec.decode(future)).shape());
	}

	/** Byte layout of the version 4 message from docs/protocol.md. */
	@Test
	void matchesTheVersion4SpecExample() {
		Message one = new Message.Selection("Terra1", Message.Shape.CUBOID, 171, 171,
				java.util.List.of(new Message.SelectionPoint(true, 3889711, 171, -4676654)), 0, 0, 0, 0);
		assertEquals(("08 0006 546572726131 01 000000ab 000000ab 0001 01 003b5a2f 000000ab ffb8a3d2"
				+ " 0000000000000000 0000000000000000 0000000000000000 0000000000000000").replace(" ", ""),
				HexFormat.of().formatHex(MessageCodec.encode(one)));
	}

	@Test
	void movePoint() throws MalformedMessageException {
		Message move = new Message.MovePoint(3, 3889578, -4676654, 3889600, -4676700);
		assertEquals(move, roundTrip(move));
		assertEquals("09 0003 003b59aa ffb8a3d2 003b59c0 ffb8a3a4".replace(" ", ""), HexFormat.of().formatHex(MessageCodec.encode(move)));
		Message otherWorld = new Message.PositionSelected(2, Message.Status.OTHER_WORLD, "Terra2", 0, 0, 0);
		assertEquals(otherWorld, roundTrip(otherWorld));
	}

	@Test
	void removePoint() throws MalformedMessageException {
		Message remove = new Message.RemovePoint(3, 3889578, -4676654);
		assertEquals(remove, roundTrip(remove));
		assertEquals("0a 0003 003b59aa ffb8a3d2".replace(" ", ""), HexFormat.of().formatHex(MessageCodec.encode(remove)));
		Message removed = new Message.PointRemoved(2, Message.Status.OK, "Terra1", 3889578, 171, -4676654);
		assertEquals(removed, roundTrip(removed));
		assertEquals("0b 02 00 0006 546572726131 003b59aa 000000ab ffb8a3d2".replace(" ", ""),
				HexFormat.of().formatHex(MessageCodec.encode(removed)));
		Message changed = Message.PointRemoved.failed(1, Message.Status.CHANGED);
		assertEquals(changed, roundTrip(changed));
	}

	@Test
	void negotiation() {
		assertEquals(2, PantographProtocol.negotiate(1, 2, 1, 2));
		assertEquals(1, PantographProtocol.negotiate(1, 1, 1, 2), "a version 1 peer gets version 1");
		assertEquals(1, PantographProtocol.negotiate(1, 1, 1, 1));
		assertEquals(2, PantographProtocol.negotiate(1, 3, 1, 2));
		assertEquals(PantographProtocol.NO_VERSION, PantographProtocol.negotiate(3, 4, 1, 2));
		assertTrue(PantographProtocol.speaks(1));
		assertTrue(PantographProtocol.speaks(2));
		assertFalse(PantographProtocol.speaks(0));
	}

	@Test
	void bounds() {
		Message.Bounds bounds = new Message.Bounds(46, 49, 9, 17);
		assertTrue(bounds.contains(48.2, 16.37));
		assertFalse(bounds.contains(52.5, 13.4));
		Message.WorldInfo info = new Message.WorldInfo("w", false, 0, 0, 0, null);
		assertNull(info.tpllBounds());
		assertArrayEquals(MessageCodec.encode(info), MessageCodec.encode(info));
	}
}
