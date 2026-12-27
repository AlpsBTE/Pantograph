package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.projection.GeoPos;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The layers there are, by place and the nearest first, for the menu that adds them. */
public final class LayerGroups {

	/** A place this close, in km, counts as here: near a border both sides matter, and the borders aren't exact. */
	private static final double NEAR = 10;

	public enum Kind {
		FAVORITES,
		/** A country's layers that have imagery here. The one the place is in comes first, even without any. */
		NEAR,
		/** Custom layers that don't say where they are. */
		CUSTOM,
		WORLDWIDE,
		/** Layers of other parts of a country that is near. */
		ELSEWHERE,
		/** All of a country that isn't near. */
		COUNTRY;

		/** Whether it is only listed by its title until it is opened. */
		public boolean folded() {
			return this == ELSEWHERE || this == COUNTRY;
		}
	}

	/**
	 * @param country  its ISO 3166 code, or null
	 * @param distance how far the country is, in km; 0 for the one the place is in
	 */
	public record Group(Kind kind, String country, double distance, List<MapLayer> layers) {

		public boolean isHere() {
			return this.kind == Kind.NEAR && this.distance == 0;
		}

		/** "Here" or "4 km" for a country that is near, else nothing. */
		public String away(LayerNames names) {
			return this.kind != Kind.NEAR ? "" : this.isHere() ? names.text("here") : Math.max(1, Math.round(this.distance)) + " km";
		}

		public String title(LayerNames names) {
			return switch (this.kind) {
				case FAVORITES -> names.text("favorites");
				case CUSTOM -> names.text("custom");
				case WORLDWIDE -> names.text("worldwide");
				case ELSEWHERE -> names.text("elsewhere", names.country(this.country));
				case NEAR, COUNTRY -> names.country(this.country);
			};
		}

		/** Whether its layers needn't say where they are. */
		public boolean saysPlace() {
			return this.kind != Kind.FAVORITES && this.kind != Kind.CUSTOM;
		}

		/** The countries its layers are found by: just the one they are listed under, or else all of their own. */
		private List<String> countriesOf(MapLayer layer) {
			return this.country == null ? layer.place().countries() : List.of(this.country);
		}

		/** Tells it from the others. */
		public String key() {
			return this.kind + (this.country == null ? "" : " " + this.country);
		}
	}

	private LayerGroups() {}

	/** @param favorites ids of the layers listed at the top too */
	public static List<Group> around(GeoPos center, Collection<MapLayer> layers, Collection<String> favorites) {
		// One that covers several countries is under each of them.
		Map<String, List<MapLayer>> byCountry = new HashMap<>();
		layers.forEach(layer -> layer.place().countries().forEach(country ->
				byCountry.computeIfAbsent(country, unused -> new ArrayList<>()).add(layer)));
		Map<String, Double> distances = new HashMap<>();
		byCountry.forEach((country, its) -> distances.put(country,
				// Not to an island far from what its layers show, if they say what that is.
				Math.max(Countries.distance(country, center), its.stream().mapToDouble(layer -> layer.limitsDistance(center)).min().orElse(0))));
		String here = Countries.nearest(center, NEAR);
		if (here != null) {
			// Even without layers; and on the coast, or away from its layers, it may seem not to be here.
			distances.put(here, 0.0);
		}

		List<Group> groups = new ArrayList<>();
		add(groups, Kind.FAVORITES, null, 0, layers.stream().filter(layer -> favorites.contains(layer.id())).toList());
		List<Group> later = new ArrayList<>();
		for (String country : distances.keySet().stream().sorted(Comparator.<String>comparingDouble(distances::get)
				.thenComparing(Comparator.naturalOrder())).toList()) {
			double distance = distances.get(country);
			List<MapLayer> all = byCountry.getOrDefault(country, List.of());
			List<MapLayer> near = distance > NEAR ? List.of() : all.stream().filter(layer -> layer.isWithin(center, NEAR))
					// The city's or state's own first, they are usually better.
					.sorted(Comparator.comparing(layer -> layer.place().area() == null)).toList();
			boolean isNear = !near.isEmpty() || country.equals(here);
			if (isNear) {
				groups.add(new Group(Kind.NEAR, country, distance, near));
			}
			add(later, isNear ? Kind.ELSEWHERE : Kind.COUNTRY, country, distance, all.stream().filter(layer -> !near.contains(layer)).toList());
		}
		add(groups, Kind.CUSTOM, null, 0, layers.stream().filter(layer -> layer.place().equals(LayerPlace.UNKNOWN)).toList());
		add(groups, Kind.WORLDWIDE, null, 0, layers.stream().filter(layer -> layer.place().worldwide()).toList());
		groups.addAll(later);
		return groups;
	}

	private static void add(List<Group> groups, Kind kind, String country, double distance, List<MapLayer> layers) {
		if (!layers.isEmpty()) {
			groups.add(new Group(kind, country, distance, layers));
		}
	}

	/**
	 * What a search finds, by place as well: every word of it is in the layer's texts or its place's name.
	 *
	 * @param category the only one to list, or null for all
	 */
	public static List<Group> find(List<Group> groups, String search, LayerCategory category, LayerNames names) {
		if (search.isBlank() && category == null) {
			return groups;
		}
		List<String> words = search.isBlank() ? List.of() : List.of(simplify(search).strip().split("\\s+"));
		List<Group> result = new ArrayList<>();
		for (Group group : groups) {
			add(result, group.kind(), group.country(), group.distance(), group.layers().stream()
					.filter(layer -> category == null || layer.category() == category)
					.filter(layer -> words.isEmpty() || hasAll(words, searchText(layer, names) + " " + placeText(group.countriesOf(layer), names)))
					.toList());
		}
		return result;
	}

	private static boolean hasAll(List<String> words, String text) {
		return words.stream().allMatch(text::contains);
	}

	/** What a layer is found by, besides its place. */
	public static String searchText(MapLayer layer, LayerNames names) {
		LayerPlace place = layer.place();
		return simplify(String.join(" ", layer.name(), place.area() == null ? "" : place.area(), layer.description(),
				names.kind(layer.category()), names.category(layer.category()), place.worldwide() ? names.text("worldwide") : ""));
	}

	/** The countries' names in the game's language, in English and in their own. */
	public static String placeText(List<String> countries, LayerNames names) {
		StringBuilder text = new StringBuilder();
		for (String country : countries) {
			text.append(names.country(country)).append(' ').append(String.join(" ", Countries.localNames(country))).append(' ');
		}
		return simplify(text.toString());
	}

	/** In lower case and without accents, as the page's layers.js does it too: "osterreich" finds "Österreich". */
	private static String simplify(String text) {
		return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
	}
}
