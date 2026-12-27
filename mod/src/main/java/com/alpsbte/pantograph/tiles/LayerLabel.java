package com.alpsbte.pantograph.tiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * What a layer is called in the lists. Its own name is always there, as only that says which dataset it is: "Sentinel-2
 * cloudless", not just "satellite image". Where it is comes first, unless the heading above says it already.
 *
 * @param title      first line
 * @param shortTitle the same for where that doesn't fit
 * @param details    second line, the most important first; the last ones can be left out
 */
public record LayerLabel(String title, String shortTitle, List<String> details) {

	public static final String SEPARATOR = " · ";

	/** @param underPlace whether it is listed under its country, or under "Worldwide" */
	public static LayerLabel of(MapLayer layer, boolean underPlace, LayerNames names) {
		LayerPlace place = layer.place();
		List<String> details = new ArrayList<>();
		String title;
		String shortTitle;
		if (place.area() != null) {
			title = shortTitle = place.area();
			details.add(layer.name());
		} else if (underPlace || place.countries().isEmpty()) {
			title = shortTitle = layer.name();
		} else {
			List<String> countries = place.countries().stream().map(names::country).toList();
			title = String.join(", ", countries);
			// "Switzerland, LI"
			List<String> shorter = new ArrayList<>(place.countries());
			shorter.set(0, countries.getFirst());
			shortTitle = String.join(", ", shorter);
			details.add(layer.name());
		}
		String kind = names.kind(layer.category());
		if (!saysKind(layer, kind)) {
			details.add(kind);
		}
		details.add(layer.description());
		details.removeIf(String::isBlank);
		return new LayerLabel(title, shortTitle, List.copyOf(details));
	}

	/** Whether the name says what the layer shows, as a word of its own ("OpenStreetMap" doesn't), or if there is nothing to say. */
	private static boolean saysKind(MapLayer layer, String kind) {
		return layer.category() == LayerCategory.OTHER
				|| Pattern.compile("\\b" + Pattern.quote(spelling(kind)) + "\\b", Pattern.UNICODE_CHARACTER_CLASS).matcher(spelling(layer.name())).find();
	}

	/** So that an "Orthofoto" or "Ortofoto" is an orthophoto too. */
	private static String spelling(String text) {
		return text.toLowerCase(Locale.ROOT).replace("ph", "f").replace("th", "t");
	}

	public String detail() {
		return String.join(SEPARATOR, this.details);
	}
}
