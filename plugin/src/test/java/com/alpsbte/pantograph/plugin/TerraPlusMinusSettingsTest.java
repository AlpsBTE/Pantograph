package com.alpsbte.pantograph.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.protocol.Message;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class TerraPlusMinusSettingsTest {

	private static YamlConfiguration yaml(String text) {
		YamlConfiguration config = new YamlConfiguration();
		try {
			config.loadFromString(text);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
		return config;
	}

	/** The config of the local Terra test server: Terra1 (offset 0) and Terra2 (offset -4032), MULTIVERSE. */
	@Test
	void testServerConfig() throws Exception {
		YamlConfiguration config;
		try (var reader = new InputStreamReader(getClass().getResourceAsStream("/terraplusminus-testserver.yml"), StandardCharsets.UTF_8)) {
			config = YamlConfiguration.loadConfiguration(reader);
		}
		TerraPlusMinusSettings settings = TerraPlusMinusSettings.read(config);
		assertEquals(0, settings.xOffset());
		assertEquals(0, settings.zOffset());
		assertEquals(0, settings.yOffsetOf("Terra1"));
		assertEquals(-4032, settings.yOffsetOf("Terra2"));
		assertEquals(-4032, settings.yOffsetOf("terra2"), "TerraPlusMinus compares names ignoring case");
		assertNull(settings.tpllBounds());

		Message.WorldInfo info = settings.worldInfo("Terra2", true);
		assertTrue(info.terraWorld());
		assertEquals(-4032, info.yOffset());

		// Ground above Terra1's top lies in Terra2, below Terra2's bottom in Terra1.
		assertEquals("Terra2", settings.neighbour("terra1", 1).name());
		assertEquals("Terra1", settings.neighbour("Terra2", -1).name());
		assertNull(settings.neighbour("Terra1", -1));
		assertNull(settings.neighbour("Terra2", 1));
		assertNull(settings.neighbour("world", 1));
	}

	@Test
	void offsetsAndBounds() {
		TerraPlusMinusSettings settings = TerraPlusMinusSettings.read(yaml("""
				terrain_offset: {x: -1000, y: 50, z: 2500}
				min_latitude: 46.9
				max_latitude: 55.3
				min_longitude: 1.9
				max_longitude: 15.6
				"""));
		assertEquals(-1000, settings.xOffset());
		assertEquals(2500, settings.zOffset());
		assertEquals(50, settings.yOffsetOf("world"));
		assertEquals(new Message.Bounds(46.9, 55.3, 1.9, 15.6), settings.tpllBounds());
	}

	/** Mirrors TerraPlusMinus: an entry offset of 0, or no entry, falls back to terrain_offset.y. */
	@Test
	void linkedWorldQuirks() {
		TerraPlusMinusSettings settings = TerraPlusMinusSettings.read(yaml("""
				terrain_offset: {x: 0, y: 20, z: 0}
				linked_worlds:
				  enabled: true
				  method: MULTIVERSE
				  worlds:
				  - {name: Low, offset: 0}
				  - {name: High, offset: -2032}
				  - {name: Broken}
				"""));
		assertEquals(20, settings.yOffsetOf("Low"));
		assertEquals(-2032, settings.yOffsetOf("High"));
		assertEquals(20, settings.yOffsetOf("Other"));
		assertEquals(2, settings.linkedWorlds().size(), "the entry without offset is skipped");
	}

	/** SERVER method: each server uses its own terrain_offset.y, the list doesn't apply. */
	@Test
	void serverMethodUsesTerrainOffset() {
		TerraPlusMinusSettings settings = TerraPlusMinusSettings.read(yaml("""
				terrain_offset: {x: 0, y: -2032, z: 0}
				linked_worlds:
				  enabled: true
				  method: SERVER
				  worlds:
				  - {name: terra1, offset: 0}
				  - {name: terra2, offset: -2032}
				"""));
		assertFalse(settings.linkedMultiverse());
		assertTrue(settings.linkedServers());
		assertNull(settings.neighbour("terra1", 1), "other servers' worlds can't be searched");
		assertEquals(-2032, settings.yOffsetOf("world"));
	}
}
