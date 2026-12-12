
package org.example.database;

import org.example.Projection;
import org.joml.Vector3d;

public class Node {

    public static final int COORD_MULTIPLIER = 10000;

    public String id;
    public double lat;
    public double lon;

    // World position in metres (Web Mercator), at real lat/lon.
    public Vector3d coords = new Vector3d();

    public Node(String nodeID) {
        id = nodeID;

        double[] latLon = DbAccess.getLatLonFromNode(id);

        lat = latLon[0];
        lon = latLon[1];

        updateCoords();
    }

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
