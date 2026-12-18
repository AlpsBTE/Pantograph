package com.alpsbte.pantograph.location;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.protocol.Message;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ProjectionContextTest {

	@AfterEach
	void reset() {
		ProjectionContext.reset();
	}

	@Test
	void serverWorldInfoIsApplied() {
		ProjectionContext.applyFromServer(new Message.WorldInfo("Terra2", true, -1000, 2500, -4032,
				new Message.Bounds(46, 49, 9, 17)));
		assertTrue(ProjectionContext.available());
		assertEquals(-4032, ProjectionContext.yOffset());
		assertEquals(-1000, ProjectionContext.settings().xOffset());
		assertEquals(2500, ProjectionContext.settings().zOffset());
		assertEquals("Terra2", ProjectionContext.world());
		assertEquals(ProjectionContext.Source.SERVER, ProjectionContext.source());
		assertEquals(new Message.Bounds(46, 49, 9, 17), ProjectionContext.tpllBounds());
	}

	@Test
	void worldWithoutPositionHasNoFix() {
		ProjectionContext.applyFromServer(new Message.WorldInfo("world", false, 0, 0, 0, null));
		assertFalse(ProjectionContext.available());
		assertEquals("world", ProjectionContext.world());
	}

	@Test
	void resetRestoresTheDefaults() {
		ProjectionContext.applyFromServer(new Message.WorldInfo("world", false, 0, 0, 0, null));
		ProjectionContext.reset();
		assertTrue(ProjectionContext.available());
		assertEquals(0, ProjectionContext.yOffset());
		assertNull(ProjectionContext.world());
		assertEquals(ProjectionContext.Source.DEFAULT, ProjectionContext.source());
	}
}
