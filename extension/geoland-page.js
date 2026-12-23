// Runs in geoland.at's own page context ("world": "MAIN"), where the map is: the content script geoland.js can't see
// it. When the map is pressed with the right mouse button, works out the spot's latitude and longitude and hands them
// to geoland.js as a DOM event, before the site opens its right-click menu (on the button's release). Nothing else is
// done here, and nothing of the extension is exposed to the page.
//
// The site is WebGIS (E.S.T.), which keeps its maps in webgis.maps; each wraps a Leaflet map (frameworkElement), whose
// positions are WGS 84 whatever projection it shows.
(() => {
  addEventListener('mousedown', (event) => {
    const maps = globalThis.webgis?.maps;
    if (event.button !== 2 || !maps || !(event.target instanceof Element)) {
      return;
    }
    for (const map of Object.values(maps)) {
      const leaflet = map?.frameworkElement;
      if (!map?.elem?.contains(event.target) || typeof leaflet?.mouseEventToLatLng !== 'function') {
        continue;
      }
      // Not on the zoom buttons and other controls over the map.
      if (event.target.closest('.leaflet-control')) {
        return;
      }
      const latLng = leaflet.mouseEventToLatLng(event).wrap();
      document.dispatchEvent(new CustomEvent('pantograph-geoland-spot', {
        // A string: objects don't pass between the page's and the extension's worlds in every browser.
        detail: JSON.stringify({ lat: latLng.lat, lon: latLng.lng }),
      }));
      return;
    }
  }, true);
})();
