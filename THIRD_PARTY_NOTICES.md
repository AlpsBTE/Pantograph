# Third-party notices

## terracore (BTE projection)

The mod jar bundles the unmodified `terracore-geo` library of
[terracore](https://github.com/BTE-France/terracore), a fork of Terra++ / Terra--.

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

## PorkLib

The mod jar bundles the unmodified `binary`, `common` and `unsafe` modules of
[PorkLib](https://github.com/PorkStudios/PorkLib) by DaPorkchop_, which terracore uses. PorkLib is not covered by
Pantograph's MIT license. Its license forbids commercial use:

```
Adapted from the Wizardry License

Copyright (c) 2018-$today.year DaPorkchop_ and contributors

Permission is hereby granted to any persons and/or organizations using this software to copy, modify, merge, publish, and distribute it. Said persons and/or organizations are not allowed to use the software or any derivatives of the work for commercial use or any other means to generate income, nor are they allowed to claim this software as their own.

The persons and/or organizations are also disallowed from sub-licensing and/or trademarking this software without explicit permission from DaPorkchop_.

Any persons and/or organizations using this software must disclose their source code and have it publicly available, include this license, provide sufficient credit to the original authors of the project (IE: DaPorkchop_), as well as provide a link to the original project.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NON INFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
```

## Map tiles

Map tiles are downloaded at runtime from the tile servers of the layers shown and are not part of this mod. The map
screen always shows the credit of every source on screen.

- **OpenStreetMap**: map data © OpenStreetMap contributors, available under the
  [Open Database License](https://www.openstreetmap.org/copyright). Tiles from the OpenStreetMap Foundation's servers,
  subject to its [tile usage policy](https://operations.osmfoundation.org/policies/tiles/).
- **Sentinel-2 cloudless 2025**: by EOX IT Services GmbH (contains modified Copernicus Sentinel data 2025), released
  under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/). Commercial use needs a license from
  [EOX](https://cloudless.eox.at).
- **basemap.at standard map and Orthofoto**: Datenquelle: basemap.at, licensed under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- **basemap.de**: © GeoBasis-DE / [BKG](https://www.bkg.bund.de) (year the tiles were downloaded), licensed under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- **Orthofoto of Germany**, made of the states' orthophotos:
  - Licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/): Bavaria (Bayerische Vermessungsverwaltung –
    www.geodaten.bayern.de), Bremen (Landesamt GeoInformation Bremen), Lower Saxony (© GeoBasis-DE/LGLN),
    Mecklenburg-Vorpommern (© GeoBasis-DE/M-V), Schleswig-Holstein (© GeoBasis-DE/LVermGeo SH) and Thuringia (© GDI-Th).
  - Licensed under the [Data licence Germany – attribution – version 2.0](https://www.govdata.de/dl-de/by-2-0):
    Baden-Württemberg (LGL, www.lgl-bw.de), Berlin and Brandenburg (© GeoBasis-DE/LGB), Hamburg (Freie und Hansestadt
    Hamburg, Landesbetrieb Geoinformation und Vermessung), Rhineland-Palatinate (© GeoBasis-DE / LVermGeoRP,
    www.lvermgeo.rlp.de), Saarland (© GeoBasis DE/LVGL-SL), Saxony (© GeoSN) and Saxony-Anhalt (© GeoBasis-DE/LVermGeo ST).
  - Free to use under the [Data licence Germany – Zero – version 2.0](https://www.govdata.de/dl-de/zero-2-0): Hesse
    (Hessische Verwaltung für Bodenmanagement und Geoinformation) and North Rhine-Westphalia (Geobasis NRW).
  - Far out, Bavaria is a satellite image: Bayerische Vermessungsverwaltung, © Europäische Union, enthält Copernicus
    Sentinel-2 Daten 2018, verarbeitet durch das Bundesamt für Kartographie und Geodäsie (BKG).
- **swisstopo national maps (Landeskarten) and SWISSIMAGE**: © Data: swisstopo, free geodata of the Swiss
  Confederation (no registration; desktop applications count as fair use), subject to the
  [terms of use](https://www.geo.admin.ch/en/general-terms-of-use-fsdi).
- **Ortofoto and Ewidencja gruntów of Poland**: Główny Urząd Geodezji i Kartografii (GUGiK), the cadastre with the
  data of the counties. Free to use if the source is named, subject to the
  [terms of geoportal.gov.pl](https://www.geoportal.gov.pl/pl/o-geoportalu/regulamin/).
- **Orthophoto, Plan IGN and Cadastre of France**: © [IGN](https://www.ign.fr), the sharper photos with its
  partners of the PCRS, the cadastre with the Direction générale des Finances publiques (DGFiP),
  [Licence Ouverte 2.0](https://www.etalab.gouv.fr/licence-ouverte-open-licence/).
- **Ortofoto AGEA of Italy**: © [AGEA](https://geoportale.agea.gov.it) – Agenzia per le Erogazioni in Agricoltura, licensed
  under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- **IGM map of Italy**: © [Istituto Geografico Militare](https://igmi.esercito.difesa.it/servizi/dati-di-elevato-valore/),
  licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- **Catasto of Italy and San Marino**: © Agenzia delle Entrate – Cartografia catastale, licensed under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) (its name, which the server writes into the images, is cut off
  and shown with the credits instead); South Tyrol from the Provincia autonoma di Bolzano – Alto Adige
  ([CC0](https://creativecommons.org/publicdomain/zero/1.0/)); San Marino from its
  [Ufficio Tecnico del Catasto e Cartografia](https://mappeonline.pa.sm), which states no terms.
- **Ortofoto 2026 of San Marino**: © Repubblica di San Marino, Ufficio Tecnico del Catasto e Cartografia, which states no terms.
- **IGN Base and Ortofoto PNOA of Spain**: Mapa Base de España and PNOA máxima actualidad, licensed under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) by [scne.es](https://www.scne.es) (Sistema Cartográfico Nacional).
- **Ortofoto (5–10 cm) of Spain**: © [Institut Cartogràfic i Geològic de Catalunya](https://www.icgc.cat) (ICGC) and
  © Ayuntamiento de Madrid, both licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/); Eusko Jaurlaritza /
  Gobierno Vasco. [geoEuskadi](https://www.geo.euskadi.eus), free to use if the source is named.
- **Ortofoto 2025 of Portugal**: Fonte: [Direção-Geral do Território](https://www.dgterritorio.gov.pt) (DGT), licensed under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Far out, it is a satellite image: Fonte: Direção-Geral do
  Território (DGT), © Airbus DS (2023), which its metadata lets anyone view without restrictions.
- **Ortofoto 2023 of Madeira**: [Direção Regional do Ordenamento do Território](https://www.madeira.gov.pt/drote/) (DROTe), free
  to use without conditions.
- **BEV Kataster (land use)**: © BEV, licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- **Amtliche Vermessung (geodienste.ch)**: © Amtliche Vermessung Schweiz / FL, subject to the
  [terms of geodienste.ch](https://geodienste.ch/terms-of-use) (desktop applications count as fair use) and to those of
  each canton and Liechtenstein.
- **Stadtplan Grundkarte of Vienna**: Datenquelle: Stadt Wien – data.wien.gv.at, subject to the city's
  [open data terms](https://digitales.wien.gv.at/ogd-nutzungsbedingungen/) (CC BY 4.0).
- **Orthofoto of Vorarlberg**: Datenquelle: Land Vorarlberg – data.vorarlberg.gv.at, licensed under
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- **Orthofotos of the canton of Zurich**: © Geographisches Informationssystem des Kantons Zürich (GIS-ZH), subject to
  its [terms of use](https://geo.zh.ch/terms-of-use).
- **Orthofoto of Basel-Stadt**: Quelle: Geodaten Kanton Basel-Stadt, subject to the canton's
  [terms of use](https://www.bs.ch/bvd/grundbuch-und-vermessungsamt/geo/anwendungen/agb) (CC BY 4.0).
- **Orthofoto of the canton of Lucerne**: © Kanton Luzern, subject to the canton's
  [terms of use](https://geoportal.lu.ch/nutzungsbedingungen) ("open-by").
- **Orthofoto of the city of Bern**: © Geoinformation Stadt Bern, subject to the
  [terms of opendata.swiss](https://opendata.swiss/terms-of-use#terms_open) (open use).

## Outlines of countries

The mod jar contains simplified outlines that the countries' layers are cut to:

- Switzerland and Liechtenstein, made from swissBOUNDARIES3D (© swisstopo, same terms as above).
- Italy, its regions and San Marino, made from the Confini delle unità amministrative of 1 January 2026
  ([ISTAT](https://www.istat.it), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)). At sea, they are moved outwards.
- Poland, made from the Państwowy Rejestr Granic (GUGiK, same terms as above). It is moved outwards a little, as the photos
  go further.
- France, made from ADMIN EXPRESS COG 2026 (© IGN, Licence Ouverte 2.0), with Monaco from the country borders below. It is
  moved outwards a little too, more along the coast.
- Spain, derived from the Base de Datos de Divisiones Administrativas de España
  ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) ign.es). It is moved outwards in the same way.
- Mainland Portugal, derived from the Carta Administrativa Oficial de Portugal 2025 (Fonte: Direção-Geral do Território (DGT),
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)). It is moved outwards in the same way, as far as the photos go.

## Outlines of states, cantons and cities

The mod jar contains simplified outlines that the regional layers are cut to:

- Vienna and Vorarlberg, made from the Verwaltungsgrenzen (VGD) of 1 October 2026 (© BEV,
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)).
- The cantons of Zurich (without a part of the lake that has no photos), Basel-Stadt and Lucerne, and the city of
  Bern, made from swissBOUNDARIES3D (© swisstopo, same terms as above).
- Madrid, derived from the same data as Spain and from the city's orthophoto (© Ayuntamiento de Madrid): only where that is new.
- The German states, made from the Verwaltungsgebiete 1:25 000 (© [BKG](https://www.bkg.bund.de) (2026)
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/),
  [data sources](https://sgx.geodatenzentrum.de/web_public/gdz/datenquellen/datenquellen_vg25.pdf)). They are moved a
  little to where both neighbours have photos, and leave out water that has none.

## Country borders

The mod jar contains country borders converted from
[country-coder](https://github.com/rapideditor/country-coder), under the ISC License:

```
Copyright (c) 2026, country-coder contributors

Permission to use, copy, modify, and/or distribute this software for any
purpose with or without fee is hereby granted, provided that the above
copyright notice and this permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH
REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY
AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT,
INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM
LOSS OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR
OTHER TORTIOUS ACTION, ARISING OUT OF OR IN CONNECTION WITH THE USE OR
PERFORMANCE OF THIS SOFTWARE.
```
