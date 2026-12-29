<!--suppress HtmlDeprecatedAttribute -->

<p align="center">
    <img src="docs/logo/pantograph_preview_24x.png" alt="logo" width="160" height="160">
</p>

<h1 align="center">Pantograph</h1>
<p align="center">
An orientation and building utility for the BuildTheEarth project, allowing you to use WorldEdit and run commands directly on top of a map
</p>

## About the Project
Pantograph is a Minecraft Fabric mod that adds a map and minimap showing your real world position on BuildTheEarth servers.

![The map open with OSM](docs/images/map-osm.png)
![Minimap with Orthophoto in Vaduz](docs/images/minimap.png)

You can teleport, see other players and switch between map types like satellite images.
You can also make WorldEdit selections and run commands directly on the map, without having to look up a position in the browser and use /tpll first.
This makes it quick to sketch things on the ground, like street markings.

![The map open with Orthophoto and a WorldEdit selection](docs/images/map-selection.png)

WorldEdit patterns and commands can be saved in the WorldEdit panel on the map.
Your favourite commands also show up in the right click menu.

![The map open](docs/images/map-command.png)

If you have a second screen, you can also open the map in your browser with the button on the map.

## Browser Extension
The optional browser extension lets you teleport and set your pos1/pos2 directly on Google Maps, swisstopo, geoland.at and map.geo.llv.li.

- **Chrome**: [Chrome Web Store](https://chromewebstore.google.com/detail/mnamioapbejcpnjldaealmmkmglkmkfn)
- **Firefox**: [Firefox Add-ons](https://addons.mozilla.org/en-US/firefox/addon/pantograph-browser-bridge/)

![Google Maps with the extension](docs/images/extension-gmaps.png)
![Swisstopo with the extension](docs/images/extension-swisstopo.png)
![Geodatenportal Liechtenstein with the extension](docs/images/extension-geodatenportal-li.png)

It can also sync your ingame position and camera with Google Street View.

![Google Street View and Minecraft side by side](docs/images/extension-street-view-sync.png)

## Install
1. Create a Minecraft Fabric instance for 26.3 (Fabric Loader 0.19.5 or newer, Java 25)
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) for 26.3 and put it in your mods folder
3. Download `pantograph-<version>.jar` from the [releases page](https://github.com/AlpsBTE/Pantograph/releases) and put it in your mods folder
4. Join a BuildTheEarth server and press N to open the map (you can change the key in the controls)

Optionally, install [JourneyMap](https://modrinth.com/mod/journeymap) to show JourneyMap's map of the world on top of the real-world one.

## Server Side
Some features, like the WorldEdit selections, only work if the server has the Pantograph plugin installed.
Server owners can download `pantograph-plugin-<version>.jar` from the [releases page](https://github.com/AlpsBTE/Pantograph/releases) and put it in the plugins folder of their Paper server.

## Features
- Show street maps and satellite images in Minecraft, as a minimap or full screen
- Stack several map layers, like different orthophotos and maps, in any order
- Find the maps and orthophotos for where you are, or search them by country
- See where other players are in the real world, and how high up
- Teleport to any point on the map
- Set, move and clear your WorldEdit selection on the map
- Save your favourite WorldEdit commands and patterns, and run them from the map
- Show a block and chunk grid on the map
- Show your JourneyMap map on top of the real world map
- Show a compass below the minimap that points to the real north
- Open the map in your browser
- Teleport and set WorldEdit positions from Google Maps
- Sync your position and camera with Google Street View

## About the Name
The name comes from the mechanical tool to copy drawings.
The idea is that you are "drawing" onto the map/orthophotos, and have it be reflected onto the Minecraft world.
