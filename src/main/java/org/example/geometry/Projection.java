package org.example.geometry;

import org.joml.Vector3d;

/**
 * Converts latitude/longitude into world coordinates (metres) using Web Mercator (EPSG:3857).
 * World x = east, world y = north, origin at lat 0, lon 0.
 *
 * World coordinates are large (e.g. ~16.8 million for Sydney), so they are kept in doubles.
 * Rendering is done relative to the camera to avoid float precision loss on the GPU.
 */
public final class Projection {

    public static final double EARTH_RADIUS = 6378137.0;

    private Projection() {
    }

    public static Vector3d toWorld(double lat, double lon) {
        return toWorld(lat, lon, new Vector3d());
    }

    public static Vector3d toWorld(double lat, double lon, Vector3d dest) {
        double x = EARTH_RADIUS * Math.toRadians(lon);
        double y = EARTH_RADIUS * Math.log(Math.tan(Math.PI / 4.0 + Math.toRadians(lat) / 2.0));
        return dest.set(x, y, 0.0);
    }

    public static double toLat(double worldY) {
        return Math.toDegrees(2.0 * Math.atan(Math.exp(worldY / EARTH_RADIUS)) - Math.PI / 2.0);
    }

    public static double toLon(double worldX) {
        return Math.toDegrees(worldX / EARTH_RADIUS);
    }
}
