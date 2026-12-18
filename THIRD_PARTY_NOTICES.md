# Third-party notices

## terracore (BTE projection)

The classes in `src/main/java/com/alpsbte/pantograph/projection/` named `DymaxionProjection`,
`ConformalDymaxionProjection`, `BteDymaxionProjection` and `GeoMath`, and the data file
`src/main/resources/com/alpsbte/pantograph/projection/conformal.gz`, are ported from the `geo` module of
[terracore](https://github.com/BTE-France/terracore) (master as of 2026-12-17), which is a fork of
Terra++ / Terra--. Changes: package names, the PorkLib/netty/Jackson dependencies were removed (the vector
field is read with `DataInputStream`), and methods Pantograph doesn't use were dropped. The projection math
is unchanged.

```
MIT License

Copyright (c) 2020 BuildTheEarth.net

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Map tiles

Map tiles are downloaded at runtime from the selected layer's tile server and are not part of this mod. The map
screen always shows the credit of every source on screen.

- **OpenStreetMap**: map data © OpenStreetMap contributors, available under the
  [Open Database License](https://www.openstreetmap.org/copyright). Tiles from the OpenStreetMap Foundation's servers,
  subject to its [tile usage policy](https://operations.osmfoundation.org/policies/tiles/).
- **Sentinel-2 cloudless 2025**: by EOX IT Services GmbH (contains modified Copernicus Sentinel data 2025), released
  under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/). Commercial use needs a license from
  [EOX](https://cloudless.eox.at).
- **basemap.at standard map and Orthofoto**: Datenquelle: basemap.at, licensed under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- **swisstopo national maps (Landeskarten) and SWISSIMAGE**: © Data: swisstopo, free geodata of the Swiss
  Confederation (no registration; desktop applications count as fair use), subject to the
  [terms of use](https://www.geo.admin.ch/en/general-terms-of-use-fsdi).
