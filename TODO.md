# TODO

- [x] refactor OSMWayRenderer and PolygonTriangulator to consolidate geometry calculations
- [x] moving the camera adds new tiles to the list of ways to be rendered
- [x] add ImGui to the project, with a main panel for adding UI elements
- [x] move the tagKeys stored in TileLoader so that TileLoader gets tags from user input in the GUI
- [x] have dropdown lists for key-tag pairs, so when you select from the keys in the first dropdown, only tags that 
 could be paired with the key are displayed
- [x] when a key-tag pair is selected in the GUI and submitted, update the tile loader to add these new features
 to the existing and future tiles
- [x] create a better system for colour coding all the possibilities within OSM way tags that can be referenced statically
