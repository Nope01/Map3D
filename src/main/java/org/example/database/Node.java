
package org.example.database;

import org.joml.Vector3f;

public class Node {

    public static final int COORD_MULTIPLIER = 10000;

    public static double ORIGIN_LAT = -33.814;
    public static double ORIGIN_LON = 151.169;

    public String id;
    public double lat;
    public double lon;

    public Vector3f coords = new Vector3f();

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

        double earthRadius = 6378137.0;

        double metresPerDegree = earthRadius * Math.PI / 180.0;

        coords.x = (float) (
                (lon - ORIGIN_LON) *
                        metresPerDegree *
                        Math.cos(Math.toRadians(ORIGIN_LAT))
        );

        coords.y = (float) (
                (lat - ORIGIN_LAT) *
                        metresPerDegree
        );

    }

    @Override
    public String toString() {
        return id + " - " + lat + ", " + lon;
    }
}
