
package org.example.database;

import org.example.geometry.Projection;

import org.joml.Vector3d;

public class Node {

    public String id;
    public double lat;
    public double lon;

    // World position in metres (Web Mercator), at real lat/lon.
    public Vector3d coords = new Vector3d();

    public Node(String nodeID, double latitude, double longitude) {
        id = nodeID;
        lat = latitude;
        lon = longitude;

        updateCoords();
    }

    private void updateCoords() {
        Projection.toWorld(lat, lon, coords);
    }

    @Override
    public String toString() {
        return id + " - " + lat + ", " + lon;
    }
}
