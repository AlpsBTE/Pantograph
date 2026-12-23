<!--suppress HtmlDeprecatedAttribute -->

<p align="center">
    <img src="docs/logo/pantograph_preview_24x.png" alt="logo" width="160" height="160">
</p>

<h1 align="center">Pantograph</h1>
<p align="center">
An orientation and building utility for the BuildTheEarth project, allowing you to use WorldEdit and execute commands directly ontop of a map
</p>

## About the Project
Pantograph is a feature rich Minecraft Fabric mod, that adds a Map/Minimap that shows your real world position, based on the BuildTheEarth projection.

![The map open with OSM](docs/images/map-osm.png)
![Minimap with Orthophoto in Vaduz](docs/images/minimap.png)

On top of all the basic features like Teleporting, seeing other players on the map, regardless of where they are, switching Map types, Satellite, etc.,
Pantograph adds the ability to make WorldEdit selections, and execute commands quickly, directly on the map, without having to select a position in a browser, run /tpll, and make the selection.
This allows for fast sketching, and marking of features on the ground, like street markings. 

![The map open with Orthophoto and a WorldEdit selection](docs/images/map-selection.png)

WorldEdit patterns and Commands can be saved and configured directly on the map, with the worldedit panel.
Favourited commands are then shown on the right click menu, to be able to quickly run your most used commands, saving you lots of time.

![The map open](docs/images/map-command.png)

Additionally, there is an optional browser extension that lets you, among other things, teleport and, set your pos1/pos2 directly on Google Maps and some regional GIS like swisstopo, geoland.at, and map.geo.llv.li

![Google Maps with the extension](docs/images/extension-gmaps.png)
![Swisstopo with the extension](docs/images/extension-swisstopo.png)
![Geodatenportal Liechtenstein with the extension](docs/images/extension-geodatenportal-li.png)

The extension also lets you sync your ingame position and camera rotation to exactly match Google Street View.

![Google Street View and Minecraft side by side](docs/images/extension-street-view-sync.png)

Btw, the name Pantograph, comes from the machanical duplication tool, as you are "duplicating" features of the real world map, directly onto the Minecraft world.

## Install
1. Create a Minecraft Fabric instance for 26.3 (Fabric Loader 0.19.5 or newer, Java 25)
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) for 26.3 and put it in your mods folder
3. Download the latest release from the [releases page](https://github.com/AlpsBTE/Pantograph/releases) and put it in your mods folder
4. Join a BuildTheEarth server and press N to open up the map (configurable)

Optionally, install [JourneyMap](https://modrinth.com/mod/journeymap) to show JourneyMap's map of the world on top of the real-world one.

## Server Side
Some features like the WorldEdit selections require a serverside Paper plugin to be installed.
The plugin can also be found at the [releases page](https://github.com/AlpsBTE/Pantograph/releases).

## Features
- Display world maps/orthophotos/satellite imagry directly in Minecraft, either as a minimap or dedicated screen
- Show the real world location and altitude of every connected player
- Teleport directly to a point on the map
- Show a block and chunk grid ontop of the real world maps
- Display your journeymap tiles ontop of the real world maps
- Right click on the map to select your WorldEdit pos1 and pos2 directly on the uppermost block at that position.
- Change WorldEdit selection type while the map is open
- Clear WorldEdit selection while the map is open
- Drag to move points of your WorldEdit selection on the map
- Delete your last WorldEdit selection point on the map
- Configure, save, name and favourite WorldEdit patterns per UI on the map.
- Configure, save, name, favourite and run WorldEdit commands per UI on the map.
- Run favourited commands directly with the right click menu
- Display a compass under your minimap, with north pointing to the real world north
- Teleport, and select WorldEdit positions directly in Google Maps in the browser
- Sync your player position and camera rotation to match Google Street View
