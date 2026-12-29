package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.projection.GeoPos;
import com.google.gson.reflect.TypeToken;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The world's countries by their ISO 3166 code ("AT"): where they are, roughly, and what they are called. Borders on
 * land are right to a few hundred metres, and coasts are drawn around the sea in front of them, so this is for finding layers,
 * not for cutting imagery. Thread-safe.
 */
public final class Countries {

	/** The file has whole numbers: this many to a degree. */
	private static final double STEPS = 2000;
	/** The borders aren't exact: this far outside one, in km, may still be inside. */
	private static final double ERROR = 1;

	private static final Map<String, Set<String>> LOCAL_NAMES = new ConcurrentHashMap<>();

	/** Read on first use. */
	private static final class Borders {
		static final Map<String, Outline> ALL = load();
	}

	private Countries() {}

	/** Reads the borders and looks up the names of some countries in the background, so that the first use doesn't have to wait for it. */
	public static void preload(Collection<String> codes) {
		Thread.ofPlatform().name("Pantograph countries").daemon().start(() -> {
			Borders.ALL.size();
			codes.forEach(Countries::localNames);
		});
	}

	/**
	 * From country-coder's borders.json (ISC license), with the parts that have no code of their own in ISO 3166 (such as
	 * the Canary Islands) added to their country, and also France's overseas departments and Atlantic islands, as its maps
	 * have them too. Per country its lines: longitude and latitude of the first point, then the steps to each next one.
	 */
	private static Map<String, Outline> load() {
		Map<String, Outline> countries = new HashMap<>();
		Assets.read("countries.json", new TypeToken<Map<String, int[][]>>() {})
				.forEach((code, lines) -> countries.put(code, new Outline(points(lines))));
		return Map.copyOf(countries);
	}

	private static double[][][] points(int[][] lines) {
		double[][][] points = new double[lines.length][][];
		for (int i = 0; i < lines.length; i++) {
			points[i] = new double[lines[i].length / 2][];
			int x = 0;
			int y = 0;
			for (int j = 0; j < points[i].length; j++) {
				x += lines[i][2 * j];
				y += lines[i][2 * j + 1];
				points[i][j] = new double[] {x / STEPS, y / STEPS};
			}
		}
		return points;
	}

	public static boolean exists(String code) {
		return Borders.ALL.containsKey(code);
	}

	/** How far a place is from a country, in km; 0 inside. */
	public static double distance(String code, GeoPos pos) {
		return Borders.ALL.get(code).distance(pos, Double.POSITIVE_INFINITY);
	}

	/** Whether a place is in a country, or no further from it than a distance in km. */
	public static boolean isWithin(String code, GeoPos pos, double km) {
		return Borders.ALL.get(code).isWithin(pos, km);
	}

	/** Whether a place may be in a country, as far as the borders are right. */
	public static boolean covers(String code, GeoPos pos) {
		return isWithin(code, pos, ERROR);
	}

	/** Whether a country may reach into an area, as far as the borders are right. */
	public static boolean touches(String code, GeoBounds area) {
		return Borders.ALL.get(code).touches(area.grown(ERROR));
	}

	/** The country a place is in, or the nearest one within a distance in km; null if there is none. */
	public static String nearest(GeoPos pos, double within) {
		String nearest = null;
		double best = within;
		for (Map.Entry<String, Outline> country : Borders.ALL.entrySet()) {
			double distance = country.getValue().distance(pos, best);
			if (distance < best) {
				nearest = country.getKey();
				best = distance;
			}
		}
		return nearest;
	}

	/** What a country is called in a language. Java knows them all. */
	public static String name(String code, Locale language) {
		return Locale.of("", code).getDisplayCountry(language);
	}

	/** What a country is called in English and by the people there: "Switzerland", "Schweiz", "Suisse" and so on. */
	public static Set<String> localNames(String code) {
		return LOCAL_NAMES.computeIfAbsent(code, unused -> {
			Set<String> names = new LinkedHashSet<>();
			names.add(name(code, Locale.ENGLISH));
			Locale.availableLocales().filter(locale -> locale.getCountry().equals(code)).forEach(locale -> names.add(name(code, locale)));
			return Collections.unmodifiableSet(names);
		});
	}
}
