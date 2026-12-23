package com.alpsbte.pantograph.projection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import org.junit.jupiter.api.Test;

class BteProjectionTest {

	private static final BteProjection DEFAULT = new BteProjection(ProjectionSettings.DEFAULT);

	/** {lon, lat} ↔ {x, z} pairs from terracore's ProjectionTest (the BTE projection JSON). */
	private static final double[][] GEOS = {
		{2.350987d, 48.856667d},
		{-74.005974d, 40.714268d},
		{-0.166670d, 51.500000d},
		{116.397230d, 39.907500d},
		{-122.332070, 47.606210d},
		{151.208666d, -33.875113d},
		{2.295026d, 48.87378100000001d},
		{2.236214, 48.8926507},
		{2.349270d, 48.853474d},
		{2.348969d, 48.853065d}
	};
	private static final double[][] MCS = {
		{2851660.278582057, -5049718.243628887},
		{-8526456.75523275, -6021812.714103152},
		{2774758.1546624764, -5411708.236500686},
		{11571988.173618957, -6472387.375809908},
		{-12410431.110669583, -6894851.702710003},
		{20001061.636216827, -2223355.8371363534},
		{2848192.3338641203, -5053053.018157968},
		{2844585.5271490104, -5056657.959395678},
		{2851410.680220599, -5049403.7778784195},
		{2851372.726732094, -5049365.549214174}
	};

	@Test
	void matchesTerracoreVectors() throws OutOfProjectionBoundsException {
		for (int i = 0; i < GEOS.length; i++) {
			GeoPos geo = DEFAULT.toGeo(MCS[i][0], MCS[i][1]);
			assertEquals(GEOS[i][0], geo.lon(), 1e-6, "lon of #" + i);
			assertEquals(GEOS[i][1], geo.lat(), 1e-6, "lat of #" + i);

			double[] xz = DEFAULT.fromGeo(new GeoPos(GEOS[i][1], GEOS[i][0]));
			assertEquals(MCS[i][0], xz[0], 0.1, "x of #" + i);
			assertEquals(MCS[i][1], xz[1], 0.1, "z of #" + i);
		}
	}

	/** {@code /tpll 48.2082 16.3738} (Stephansplatz, Vienna) on the testserver lands at 3889647.9 / -4676653.2. */
	@Test
	void matchesTerraPlusMinusTpll() throws OutOfProjectionBoundsException {
		double[] xz = DEFAULT.fromGeo(new GeoPos(48.2082, 16.3738));
		assertEquals(3889647.9, xz[0], 0.5);
		assertEquals(-4676653.2, xz[1], 0.5);
	}

	@Test
	void offsetShiftsMinecraftCoordinates() throws OutOfProjectionBoundsException {
		BteProjection shifted = new BteProjection(new ProjectionSettings(-1000, 2500));
		GeoPos vienna = new GeoPos(48.2082, 16.3738);

		double[] plain = DEFAULT.fromGeo(vienna);
		double[] xz = shifted.fromGeo(vienna);
		assertEquals(plain[0] - 1000, xz[0], 1e-6);
		assertEquals(plain[1] + 2500, xz[1], 1e-6);

		GeoPos back = shifted.toGeo(xz[0], xz[1]);
		assertEquals(vienna.lat(), back.lat(), 1e-7);
		assertEquals(vienna.lon(), back.lon(), 1e-7);
	}

	@Test
	void roundTripsAtBlockPrecision() throws OutOfProjectionBoundsException {
		for (double[] mc : MCS) {
			GeoPos geo = DEFAULT.toGeo(mc[0], mc[1]);
			double[] xz = DEFAULT.fromGeo(geo);
			assertEquals(mc[0], xz[0], 0.05);
			assertEquals(mc[1], xz[1], 0.05);
		}
	}

	@Test
	void outsideTheMapThrows() {
		assertThrows(OutOfProjectionBoundsException.class, () -> DEFAULT.toGeo(1e9, 1e9));
		assertThrows(OutOfProjectionBoundsException.class, () -> DEFAULT.fromGeo(new GeoPos(91, 0)));
		assertThrows(OutOfProjectionBoundsException.class, () -> DEFAULT.fromGeo(new GeoPos(Double.NaN, 0)));
	}
}
