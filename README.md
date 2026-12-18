<h1 align="center">Pantograph</h1>

<p align="center">
  <b>A full-screen real-world map for BuildTheEarth servers.</b>
</p>

Pantograph is a client-only Fabric mod. It shows where you are on Earth while you build on a
[BuildTheEarth](https://buildtheearth.net) server running [TerraPlusMinus](https://github.com/BTE-Germany/TerraPlusMinus).
Press a key and an OpenStreetMap opens, centered on your real-world location, with a marker showing your position and
the direction you are facing.

It doesn't draw the Minecraft world at all, so it is not a minimap. Use it alongside JourneyMap, Xaero's maps or
others.

![The map open on Stephansplatz, Vienna](docs/images/map-vienna.png)

## Requirements

| | Version |
|---|---|
| Minecraft | 26.3 |
| Fabric Loader | 0.19.5 or newer |
| Fabric API | any version for 26.3 |
| Java | 25 |

The server needs nothing: Pantograph uses the same projection as TerraPlusMinus (the BTE conformal Dymaxion
projection, about 1 block = 1 m), so it works on any TerraPlusMinus server with the standard settings. Servers can
add the optional [Pantograph plugin](#server-plugin) to tell the mod their actual settings.

## Usage

| | |
|---|---|
| **N** | Open or close the map (rebindable under *Controls → Pantograph*) |
| Drag | Move the map; it stops following you |
| Scroll, **+** / **−** (keys or buttons on the left) | Zoom (around the cursor once you've moved the map) |
| **C** or the target button on the left | Center the map on your position (it keeps following you until you drag it) |
| Double-click | Zoom in at the cursor |
| Right-click | Menu for the clicked spot: **Teleport** runs `/tpll <lat> <lon>` there (greyed out if the server doesn't offer you `/tpll`); **Set pos1** / **Set pos2** set a corner of your WorldEdit selection there ([below](#worldedit-selections-from-the-map)) |
| ☰ (top right) | Open or close the sidebar (map layers, minimap settings) |
| Esc or **×** (top right) | Close |

The bottom left shows a scale bar, the bottom right the credit of the map sources on screen. `/pantograph` prints
your coordinates, elevation and the server's settings.

`/pantograph` prints your real-world coordinates (click to copy, the same format `/tpll` takes), your elevation, whether
the server has the Pantograph plugin, the projection offsets and where they came from, and tile statistics. Use it to compare with the server's `/where`.
`/pantograph map` opens the map, and `/pantograph reload` reads the config file again.

## WorldEdit selections from the map

Right-click a spot on the map, then **Set pos1** or **Set pos2**: the server sets that corner of your WorldEdit
selection to the ground there, exactly as if you had `/tpll`'d there, looked down and clicked the block under your feet
with the wand, but without teleporting. Two right-clicks select an area, however far apart its corners are.

- The height is the server's: the highest block of the column (the one `/tpll` puts you on, including anything built
  there). Ungenerated chunks are generated first, if you may generate chunks (TerraPlusMinus'
  `t+-.tpll.ungenerated-chunks`).
- With stacked worlds (TerraPlusMinus `linked_worlds`, e.g. Terra1/Terra2) the corner goes into the world the ground is
  in, as `/tpll` would take you there: a mountain top clicked from Terra1 lands in Terra2. As with the wand, a corner
  in another world replaces a selection in the old one.
- The map shows the outcome at the top ("Pos1 set to x, y, z"), or why it wasn't set. WorldEdit prints its usual
  message in chat, and WorldEdit CUI updates as usual.

This needs the [Pantograph plugin](#server-plugin) and WorldEdit or FastAsyncWorldEdit on the server, and WorldEdit's
`worldedit.selection.pos` permission. Otherwise the entries are greyed out, with the reason as tooltip.

### The selection on the map

Your WorldEdit selection is shown on the map and the minimap, however you made it: from the map, with the wand, or
with commands like `//pos1`, `//expand` or `//sel`. Changes appear within half a second.

- **Cuboid**: the selected blocks, outlined and tinted, with markers for pos1 (the square in the selection's colour)
  and pos2 (white).
- **Poly** (`//sel poly`): the polygon through pos1 and every pos2, in order, each with a marker.
- **Sphere, ellipsoid, cylinder**: the circle or ellipse around the centre (pos1).
- **Convex** (`//sel convex`): the outline around all its points.
- Other selection types (e.g. FastAsyncWorldEdit's own) show as their bounding box.

Hover a marker on the map for its block coordinates. **Drag a marker** to move that point: it lands on the ground of
the block you drop it on, as if you had set it there, and the rest of the selection stays. That's one corner of a
cuboid, one point of a poly or convex selection, or, for a sphere, ellipsoid or cylinder, its centre, which moves the
whole shape at the same size. The shape follows the mouse while you drag; Esc cancels. Dragging needs the same as
Set pos1/pos2. A point can't be dragged onto ground in another linked world (a selection lies in one world). A selection in a linked world above or below yours (e.g. in Terra2
while you're in Terra1) is drawn faded. The outline follows the BTE projection, so a cuboid is usually turned and long
edges bend slightly, as the real blocks do.

Two buttons in the top left run WorldEdit's commands without leaving the map:
**selection type** (the shapes icon) opens a menu of the types (cuboid, extend, poly, ellipsoid, sphere, cylinder,
convex) and runs `//sel <type>`; **clear selection** runs `//sel`. They're greyed out where you can't use `//sel`.
These work without the Pantograph plugin too (only the selection on the map needs it).

The **Selection** section of the sidebar:

| Setting | |
|---|---|
| Show selection | On the map. Default on |
| Color | Orange (default), red, yellow, green, cyan, magenta, white |
| Tint the area | Fill the selected area lightly, not only outline it. Default on |
| Show on minimap | Default on |

The server only sends your selection while it's shown on the map or the minimap.

## Minimap

A small map in a corner of the screen while you play, showing the selected map layer around you. It hides while the
full map or the debug screen (F3) is open, and with the HUD (F1). Its settings are in the sidebar's **Minimap**
section and are saved:

| Setting | |
|---|---|
| Show minimap | On by default. There is also a *Toggle Minimap* key (unbound by default, under *Controls → Pantograph*) |
| Position | Screen corner, top left by default |
| Size | 64–256 GUI pixels |
| Zoom | Independent of the full map's zoom |
| Rotate with player | Turns the map so the direction you face is up; a red **N** marks north |
| Show coordinates | Your coordinates below the minimap |

The minimap shows a short credit of its sources in its corner, as their licenses require.

![The minimap in the top left corner](docs/images/minimap.png)

## Players

The map shows the other players on the server, with the front of their head (skin and outer layer). Hover a head for
the player's name, elevation and, for stacked worlds, the layer they are in. Settings in the sidebar's **Players**
section:

| Setting | |
|---|---|
| Show players | On by default |
| Show names | Names below the heads on the full map |
| Show on minimap | Smaller heads on the minimap, without names |
| Head size | 8–24 GUI pixels on the full map; rounded so every skin pixel stays sharp |

Players within render distance are always shown, with their live position. With the
[Pantograph plugin](#server-plugin) the map shows everyone on the server (in TerraPlusMinus worlds), updated about
once a second; the mod only asks the server for positions while *Show players* is on.

## Grid

The sidebar's **Grid** section overlays the Minecraft block or chunk grid on the map. The BTE projection turns and
stretches Minecraft's axes differently in every region, so the grid is usually at an angle to the map; it follows the
real block positions (a player standing on a chunk corner is on a grid crossing).

| Setting | |
|---|---|
| Show grid | Off by default |
| Grid | *Chunks*, or *Blocks* (block lines, with stronger chunk lines) |
| Color | *Contrast* (a light line with dark edges, visible on maps and imagery), or white, black, red, yellow, cyan |
| Opacity | 10–100 % |
| Line width | 1–3 screen pixels |
| Show on minimap | Off by default |

Lines are only drawn where they are far enough apart to be useful: chunks from about zoom 15, blocks from about zoom 19
(at mid latitudes).

## Map layers

The ☰ button (top right) opens the sidebar. Its **Map layer** section switches what the map shows, and the
choice is saved:

| Layer | Source | Coverage |
|---|---|---|
| OpenStreetMap | [openstreetmap.org](https://www.openstreetmap.org/copyright) | World |
| Map Austria | [basemap.at](https://basemap.at) standard map (CC BY 4.0) | Austria, OpenStreetMap around it |
| Map Switzerland | [swisstopo](https://www.swisstopo.admin.ch) national maps (Landeskarten) | Switzerland and its border regions, OpenStreetMap around it |
| Satellite | [EOX Sentinel-2 cloudless](https://s2maps.eu) 2025 (CC BY-NC-SA 4.0), 10 m per pixel | World |
| Orthophoto Austria | [basemap.at](https://basemap.at) Orthofoto (CC BY 4.0) | Austria, Sentinel-2 around it |
| Orthophoto Switzerland | [swisstopo](https://www.swisstopo.admin.ch) SWISSIMAGE | Switzerland, Sentinel-2 around it |

The global satellite layer is openly licensed, but at 10 m per pixel it only shows streets and fields, not
buildings. There is no openly licensed global imagery sharper than that; building-level imagery comes from official
national orthophotos (built in for Austria and Switzerland, others can be added, see
[custom layers](#custom-layers)). Outside their country, or where they have no imagery, the national layers show
Sentinel-2 underneath, and they only request tiles inside their coverage. The national maps work the same way, with OpenStreetMap around them. The credit of every source on screen is
shown bottom right.

![Orthophoto Austria at the western border, with Sentinel-2 around it](docs/images/layer-austria-border.png)

The sidebar's sections can be collapsed by clicking their header. More sections will follow.

## Configuration

`config/pantograph.json` is created on first start:

```json
{
  "layer": "osm",
  "downloads": {
    "maxConcurrentDownloads": 2
  },
  "map": {
    "defaultZoom": 16.0,
    "maxZoom": 21.0,
    "maxLoadedTiles": 256
  },
  "minimap": {
    "enabled": true,
    "corner": "TOP_LEFT",
    "size": 112,
    "zoom": 16.0,
    "rotate": false,
    "showCoordinates": false
  },
  "projection": {
    "override": null,
    "servers": {}
  },
  "customLayers": []
}
```

| Key | |
|---|---|
| `layer` | Selected map layer: `osm`, `basemap-at-map`, `swisstopo-map`, `sentinel-2-cloudless`, `basemap-at-orthofoto`, `swisstopo-swissimage` or a custom layer's id |
| `downloads.maxConcurrentDownloads` | Parallel downloads per tile server (1–8). OSM's policy allows at most 2 |
| `map.defaultZoom` | Zoom the map opens at the first time. After that, it reopens at the zoom you left it at |
| `map.maxZoom` | Closest zoom allowed |
| `map.maxLoadedTiles` | Tiles kept in memory per layer. Each takes 256 KiB of RAM and 256 KiB of video memory |
| `players.*`, `grid.*`, `selection.*` | The player, grid and selection settings from the sidebar |
| `minimap.*` | The minimap settings from the sidebar. `corner` is `TOP_LEFT`, `TOP_RIGHT`, `BOTTOM_LEFT` or `BOTTOM_RIGHT` |
| `projection.override` | `{"x": …, "z": …}`: offset used on every server |
| `projection.servers` | Offset per server address as typed in the server list, e.g. `{"play.example.net": {"x": 0, "z": -1000}}` |
| `customLayers` | Extra layers, see below |

### Custom layers

Built-in layers are defined in the code (`MapLayers.BUILT_IN`), so updates can fix or add them. Any other tile server
can be added in the config under `customLayers`, and it then shows up in the sidebar after `/pantograph reload`.
A custom layer with a built-in layer's id replaces it.

The server has to offer tiles in the usual web map grid: 256 px tiles in Web Mercator (EPSG:3857), addressed by
zoom, column and row. Most national mapping agencies do, often as a WMTS with a tile matrix set called
`GoogleMapsCompatible`, `PM`, `3857` or similar; the URL then contains `{z}`, `{x}` (column) and `{y}` (row) in
place of the tile matrix, column and row. PNG is decoded by Minecraft, other formats (JPEG) through ImageIO.

Example: the open orthophotos of Bavaria and France, both with Sentinel-2 outside their area:

```json
"customLayers": [
  {
    "id": "bayern-dop",
    "name": "Orthophoto Bavaria",
    "description": "geodaten.bayern.de",
    "url": "https://wmtsod1.bayernwolke.de/wmts/by_dop/smerc/{z}/{x}/{y}",
    "maxZoom": 19,
    "attribution": "Datenquelle: Bayerische Vermessungsverwaltung – www.geodaten.bayern.de",
    "bounds": [47.27, 8.97, 50.57, 13.84],
    "fallback": "sentinel-2-cloudless"
  },
  {
    "id": "ign-orthophotos",
    "name": "Orthophoto France",
    "description": "IGN",
    "url": "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&TILEMATRIXSET=PM&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&FORMAT=image/jpeg",
    "maxZoom": 19,
    "attribution": "© IGN",
    "bounds": [41.3, -5.2, 51.1, 9.6],
    "fallback": "sentinel-2-cloudless"
  }
]
```

| Key | |
|---|---|
| `id`, `url` | Required. The id is stored as the selected layer |
| `name`, `description` | The two lines in the layer list |
| `maxZoom` | Deepest zoom the server has. Closer zoom scales these tiles up |
| `attribution` | Credit shown on the map whenever this layer is on screen. Use what the source's license asks for |
| `shortAttribution` | Shorter credit for the minimap; the full one if not set |
| `bounds` | `[minLat, minLon, maxLat, maxLon]`. No tiles are requested outside it |
| `fallback` | Id of a layer shown where this one has no imagery: outside `bounds`, missing tiles (404), and with `whiteIsNoData` |
| `whiteIsNoData` | Treat near-white pixels as "no imagery", so the fallback shows through. National orthophotos often pad the area outside their country with white at low zoom |
| `whiteTileIsMissing` | Treat a completely white tile as missing, so the fallback shows there. For maps that answer with white tiles outside their area; unlike `whiteIsNoData`, white inside a tile (paper, glaciers) stays |

Transparent pixels in PNG tiles always let the fallback show through.

Check the terms of a tile server before adding it. Official open data (like the examples above) is usually fine with
the credit shown. Commercial imagery (Esri, Google, Bing, Mapbox, ...) generally needs an account or key and allows
it only under their terms.

### Projection offsets

TerraPlusMinus can shift the whole projection with `terrain_offset.x` / `terrain_offset.z` in its config. Servers
with the [Pantograph plugin](#server-plugin) tell the mod. On other servers Pantograph assumes no offset; if such a
server does use one, enter the same values under `projection.servers` (or `projection.override`) and run
`/pantograph reload`.

## Server plugin

The optional Pantograph plugin for Paper 26.3 (`plugin/`) tells the mod the TerraPlusMinus settings of the world a
player is in, read from TerraPlusMinus' config. With it, the mod:

- uses the server's horizontal offset (`terrain_offset.x/z`),
- shows your real elevation, with each world's vertical offset (`terrain_offset.y`, and `linked_worlds` with
  `MULTIVERSE`, e.g. stacked worlds like Terra1/Terra2),
- knows which worlds TerraPlusMinus generates. In other worlds (hubs, plot worlds) the map says the world has no
  real-world position, instead of showing a meaningless place,
- greys out Teleport outside the area `/tpll` is limited to (`min/max_latitude/longitude`),
- shows all players on the server instead of only those within render distance,
- shows your WorldEdit selection on the map, and sets it from the map (needs WorldEdit or FastAsyncWorldEdit on that
  server).

Without the plugin all of this falls back to the defaults above, and everything else works the same. `/pantograph`
shows whether the server has the plugin.

The plugin has no commands. Its `config.yml`:

```yaml
player-positions:
  enabled: true        # share player positions with mod users (vanished players and spectators never)
  interval-ticks: 20   # how often (20 = once per second)
selection:
  enabled: true        # show mod users their WorldEdit selection on the map, and let them set pos1/pos2 from it
  interval-ticks: 10   # how often selections are checked for changes (only of players who show them)
  # needed to set a position in a chunk that isn't generated yet (it gets generated); empty = anyone
  generate-chunks-permission: t+-.tpll.ungenerated-chunks
```
 Put `pantograph-plugin-<version>.jar` into `plugins/` of every Paper
server behind the proxy, including servers without TerraPlusMinus (it reports their worlds as having no real-world
position). TerraPlusMinus is optional. Players without the mod are not affected.

Mod and plugin talk over the `pantograph:main` channel, specified in [docs/protocol.md](docs/protocol.md). Both
announce which protocol versions they speak, so newer and older versions of either side still work together or fall
back to the defaults.

## Tiles and the OSM tile usage policy

The OpenStreetMap layer's tiles come from the OpenStreetMap Foundation's tile servers. They are run by volunteers, and the
[tile usage policy](https://operations.osmfoundation.org/policies/tiles/) applies. Pantograph follows it:

- It sends a User-Agent that identifies it (`Pantograph/<version> (+<repository>) Minecraft/<version>`).
- It uses at most 2 connections.
- It only loads tiles that are on screen. Requests for tiles you scrolled away from are dropped before they are sent.
- It caches tiles on disk in `.minecraft/cache/pantograph/tiles/` for at least 7 days, or longer if the server allows.
  After that it revalidates them with `If-None-Match` / `If-Modified-Since` and shows the cached copy in the meantime.
- It backs off when the server answers with errors or rate limits.
- It always shows the attribution.

For heavy use, such as a whole server network, consider running your own tile server or using a commercial provider,
and add it as a custom layer.

## Building

```
./gradlew build                   # mod jar in mod/build/libs/, plugin jar in plugin/build/libs/, runs the unit tests
./gradlew test                    # protocol codec, plugin's TerraPlusMinus config reading, projection (against terracore's
                                  # and TerraPlusMinus' reference points), map math, tile cache, layers
./gradlew :mod:runClient          # dev client, game dir in mod/run/
./gradlew :mod:runClientGameTest  # opens a real client: teleports to Vienna, opens the map with N, waits for the tiles,
                                  # uses zoom, drag, the right-click Teleport (against a stand-in /tpll), the layer and
                                  # minimap settings; screenshots in mod/build/run/clientGameTest/screenshots/
```

With a running network that has the plugin (like the local test network), the game test also checks the plugin end
to end: it joins, expects the hub to report no real-world position, switches to `terra` and checks Terra1's and
(through RCON) Terra2's offsets. With a companion bot (`~/testservers/bot/pantograph-companion.js`, a Mineflayer bot
"MapBot") it also checks player positions: MapBot 300 blocks away (beyond render distance, so only the plugin can
report it) and in the other layer, with heads, tooltip and minimap in the screenshots. In Vienna (in creative mode, with
temporary WorldEdit permissions through LuckPerms) it sets pos1 directly and pos2 through the map's menu, and checks
both against the client's own height map. It also sets pos1 on Mont Blanc from Terra1, which lands in Terra2, and in
Vienna from Terra2, which lands in Terra1. Then it draws a cuboid, a poly (pos1 and three pos2s, after `//sel poly`)
and a sphere from the map (switching to poly through the selection type button), drags a point of each with the mouse
onto a given block, clears the selection with the clear button, and checks what the plugin reports back each time,
with screenshots:

```
PANTOGRAPH_GAMETEST_SERVER=localhost:25565 PANTOGRAPH_GAMETEST_RCON=~/testservers/rcon.py \
  PANTOGRAPH_GAMETEST_BOT=~/testservers/bot/pantograph-companion.js ./gradlew :mod:runClientGameTest
```

Gradle picks a Java 25 toolchain by itself (`gradle/gradle-daemon-jvm.properties`).

### Layout

```
protocol/                   the channel's messages and codec, shared by mod and plugin (plain Java)
plugin/                     the Paper plugin
  PantographPlugin.java     channel registration, WorldInfo per world, player positions, selections
  ClientChannel.java        handshake, WorldInfo on join and world change, requests from the mod
  TerraPlusMinusSettings    TerraPlusMinus' config, read like TerraPlusMinus applies it
  GroundFinder.java         the ground of a column, through linked worlds, like /tpll
  WorldEditSelections.java  sets selection corners like the wand, reads selections for the map (only loaded with WorldEdit)
mod/src/main/java/com/alpsbte/pantograph/
  Pantograph.java   entry point: config, key binding, connection events, tile lifecycle
  server/           the client side of the channel, and selections set through it
  projection/       BTE projection, Minecraft X/Z ↔ lat/lon (pure Java, ported from terracore)
  location/         real-world context of the current world, player position, heading and elevation
  tiles/            map layers, tile sources, disk cache, background downloader, GPU textures
  map/              Web Mercator view math (pure Java), tile drawing, the map screen, its right-click menu and sidebar
  minimap/          the HUD minimap and its sidebar section
  players/          other players (server positions + players in view) and their sidebar section
  grid/             block/chunk grid: its placement on the map (pure math) and drawing, and its sidebar section
  selection/        the WorldEdit selection: its outline (pure math), drawing on map and minimap, sidebar section
  config/           config/pantograph.json
  command/          /pantograph
mod/src/gametest/   client game tests
docs/protocol.md    channel specification
```

The marker's arrow points along your true heading. The BTE projection rotates differently in every region, so
in-game north (−Z) is generally not real-world north. Pantograph projects a point a few blocks ahead of you to find
the real direction.

## License

[MIT](LICENSE). The BTE projection code is ported from [terracore](https://github.com/BTE-France/terracore) (MIT),
see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Map data © OpenStreetMap contributors.
