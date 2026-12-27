package com.alpsbte.pantograph.tiles;

import java.util.Locale;

/** What a layer shows. The menu that adds layers can list just one of them, offered in this order. */
public enum LayerCategory {
	MAP,
	ORTHOPHOTO,
	SATELLITE,
	/** Custom layers that don't say what they are. */
	OTHER;

	/** In the keys of its texts. */
	public String key() {
		return this.name().toLowerCase(Locale.ROOT);
	}
}
