package com.alpsbte.pantograph.browser;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WebJourneyMapTest {

	@Test
	void scalesRegions(@TempDir Path folder) throws Exception {
		BufferedImage region = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 512; y++) {
			for (int x = 0; x < 256; x++) {
				region.setRGB(x, y, 0xFF204060);
			}
		}
		Path file = folder.resolve("0,0.png");
		ImageIO.write(region, "png", file.toFile());

		assertArrayEquals(Files.readAllBytes(file), WebJourneyMap.image(file, 512));
		BufferedImage small = ImageIO.read(new ByteArrayInputStream(WebJourneyMap.image(file, 32)));
		assertEquals(32, small.getWidth());
		assertEquals(0xFF204060, small.getRGB(15, 31));
		assertEquals(0, small.getRGB(16, 0) >>> 24);

		ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", file.toFile());
		assertNull(WebJourneyMap.image(file, 32));
	}
}
