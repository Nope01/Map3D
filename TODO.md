# TODO

- [x] refactor OSMWayRenderer and PolygonTriangulator to consolidate geometry calculations
- [ ] refactor node and way to contain OSM data, wayType and a Polygon. Ways will be rendered IF they have valid geometry
- [ ] way will always try to make a polygon to store
- [ ] update camera position based on centre point of query
- [ ] get centre point of queried features
- [x] moving the camera adds new tiles to the list of ways to be rendered
- [ ] add ImGui to have interactability
- [ ] add queries for map features and post codes to start with
- [ ] improve way to colour code features statically
- [ ] add toString methods to node, way, tag, and sceneobject
