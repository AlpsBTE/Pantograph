// Ported from terracore (https://github.com/BTE-France/terracore), geo module (GeoMaths), MIT License,
// Copyright (c) 2020 BuildTheEarth.net. See THIRD_PARTY_NOTICES.md.
// Only the functions the Dymaxion projections need.
package com.alpsbte.pantograph.projection;

/** Spherical and geographic helpers for the Dymaxion projections. */
final class GeoMath {

	static final double ROOT3 = Math.sqrt(3);

	private GeoMath() {}

	/** {longitude, latitude} in degrees → {longitude, colatitude} in radians. */
	static double[] geo2Spherical(double[] geo) {
		double lambda = Math.toRadians(geo[0]);
		double phi = Math.toRadians(90 - geo[1]);
		return new double[] {lambda, phi};
	}

	/** {longitude, colatitude} in radians → {longitude, latitude} in degrees. */
	static double[] spherical2Geo(double[] spherical) {
		double lon = Math.toDegrees(spherical[0]);
		double lat = 90 - Math.toDegrees(spherical[1]);
		return new double[] {lon, lat};
	}

	/** {longitude, colatitude} in radians → {x, y, z} on the unit sphere. */
	static double[] spherical2Cartesian(double[] spherical) {
		double sinphi = Math.sin(spherical[1]);
		double x = sinphi * Math.cos(spherical[0]);
		double y = sinphi * Math.sin(spherical[0]);
		double z = Math.cos(spherical[1]);
		return new double[] {x, y, z};
	}

	/** {x, y, z} → {longitude, colatitude} in radians of the normalized vector. */
	static double[] cartesian2Spherical(double[] cartesian) {
		double lambda = Math.atan2(cartesian[1], cartesian[0]);
		double phi = Math.atan2(Math.sqrt(cartesian[0] * cartesian[0] + cartesian[1] * cartesian[1]), cartesian[2]);
		return new double[] {lambda, phi};
	}

	/** Rotation matrix of a Z-Y-Z Euler rotation by {@code a}, {@code b}, {@code c} radians. */
	static double[][] produceZYZRotationMatrix(double a, double b, double c) {
		double sina = Math.sin(a);
		double cosa = Math.cos(a);
		double sinb = Math.sin(b);
		double cosb = Math.cos(b);
		double sinc = Math.sin(c);
		double cosc = Math.cos(c);

		double[][] mat = new double[3][3];
		mat[0][0] = cosa * cosb * cosc - sinc * sina;
		mat[0][1] = -sina * cosb * cosc - sinc * cosa;
		mat[0][2] = cosc * sinb;

		mat[1][0] = sinc * cosb * cosa + cosc * sina;
		mat[1][1] = cosc * cosa - sinc * cosb * sina;
		mat[1][2] = sinc * sinb;

		mat[2][0] = -sinb * cosa;
		mat[2][1] = sinb * sina;
		mat[2][2] = cosb;

		return mat;
	}

	/** Square matrix times vector. */
	static double[] matVecProdD(double[][] matrix, double[] vector) {
		double[] result = new double[vector.length];
		for (int i = 0; i < result.length; i++) {
			for (int j = 0; j < matrix[i].length; j++) {
				result[i] += matrix[i][j] * vector[j];
			}
		}
		return result;
	}
}
