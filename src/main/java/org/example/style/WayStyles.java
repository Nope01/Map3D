package org.example.style;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Static colour, layer and line-width rules for every OSM tag combination.
 *
 * A key=value pair is styled by, in order:
 *   1. an exact rule for key=value (e.g. highway=motorway),
 *   2. a rule for the key (e.g. highway=*),
 *   3. a stable colour generated from key=value, so every possible tag has a colour.
 *
 * A way with several tags uses the tag whose key comes first in KEY_PRIORITY.
 * Common styles are public constants so they can be referenced directly.
 */
public final class WayStyles {

    // Layers, bottom to top.
    public static final int LAYER_GROUND = 0;
    public static final int LAYER_WATER = 1;
    public static final int LAYER_LINE = 2;
    public static final int LAYER_BUILDING = 3;

    // Width used if a way with an area style turns out to be an open line (e.g. a coastline).
    private static final float AREA = 2.0f;
    private static final float DEFAULT_LINE_WIDTH = 4.0f;

    // ---- Buildings ----
    public static final WayStyle BUILDING = style(0.55f, 0.12f, 0.12f, LAYER_BUILDING, AREA);
    public static final WayStyle BUILDING_COMMERCIAL = style(0.55f, 0.20f, 0.35f, LAYER_BUILDING, AREA);
    public static final WayStyle BUILDING_INDUSTRIAL = style(0.45f, 0.30f, 0.30f, LAYER_BUILDING, AREA);
    public static final WayStyle BUILDING_EDUCATION = style(0.60f, 0.35f, 0.15f, LAYER_BUILDING, AREA);
    public static final WayStyle BUILDING_RELIGIOUS = style(0.50f, 0.25f, 0.50f, LAYER_BUILDING, AREA);

    // ---- Roads (widths in metres) ----
    public static final WayStyle HIGHWAY = style(0.30f, 0.30f, 0.30f, LAYER_LINE, 5.0f);
    public static final WayStyle HIGHWAY_MOTORWAY = style(0.85f, 0.45f, 0.20f, LAYER_LINE, 14.0f);
    public static final WayStyle HIGHWAY_TRUNK = style(0.85f, 0.60f, 0.25f, LAYER_LINE, 12.0f);
    public static final WayStyle HIGHWAY_PRIMARY = style(0.90f, 0.75f, 0.35f, LAYER_LINE, 10.0f);
    public static final WayStyle HIGHWAY_SECONDARY = style(0.80f, 0.80f, 0.45f, LAYER_LINE, 9.0f);
    public static final WayStyle HIGHWAY_TERTIARY = style(0.70f, 0.70f, 0.60f, LAYER_LINE, 8.0f);
    public static final WayStyle HIGHWAY_RESIDENTIAL = style(0.45f, 0.45f, 0.45f, LAYER_LINE, 6.0f);
    public static final WayStyle HIGHWAY_SERVICE = style(0.35f, 0.35f, 0.35f, LAYER_LINE, 4.0f);
    public static final WayStyle HIGHWAY_PATH = style(0.55f, 0.50f, 0.40f, LAYER_LINE, 2.0f);

    // ---- Other lines ----
    public static final WayStyle RAILWAY = style(0.50f, 0.50f, 0.60f, LAYER_LINE, 3.0f);
    public static final WayStyle WATERWAY = style(0.20f, 0.40f, 0.75f, LAYER_WATER, 3.0f);
    public static final WayStyle WATERWAY_RIVER = style(0.20f, 0.40f, 0.75f, LAYER_WATER, 12.0f);
    public static final WayStyle AEROWAY = style(0.40f, 0.40f, 0.50f, LAYER_LINE, 30.0f);

    // ---- Areas ----
    public static final WayStyle WATER = style(0.15f, 0.30f, 0.60f, LAYER_WATER, AREA);
    public static final WayStyle NATURAL = style(0.25f, 0.30f, 0.20f, LAYER_GROUND, AREA);
    public static final WayStyle WOOD = style(0.12f, 0.30f, 0.15f, LAYER_GROUND, AREA);
    public static final WayStyle GRASS = style(0.20f, 0.40f, 0.20f, LAYER_GROUND, AREA);
    public static final WayStyle PARK = style(0.15f, 0.40f, 0.20f, LAYER_GROUND, AREA);
    public static final WayStyle PITCH = style(0.20f, 0.45f, 0.30f, LAYER_GROUND, AREA);
    public static final WayStyle LEISURE = style(0.20f, 0.35f, 0.25f, LAYER_GROUND, AREA);
    public static final WayStyle LANDUSE = style(0.20f, 0.22f, 0.20f, LAYER_GROUND, AREA);
    public static final WayStyle LANDUSE_RESIDENTIAL = style(0.18f, 0.18f, 0.20f, LAYER_GROUND, AREA);
    public static final WayStyle LANDUSE_COMMERCIAL = style(0.25f, 0.20f, 0.22f, LAYER_GROUND, AREA);
    public static final WayStyle LANDUSE_INDUSTRIAL = style(0.25f, 0.20f, 0.25f, LAYER_GROUND, AREA);
    public static final WayStyle CEMETERY = style(0.20f, 0.30f, 0.25f, LAYER_GROUND, AREA);
    public static final WayStyle AMENITY = style(0.85f, 0.45f, 0.20f, LAYER_GROUND, AREA);
    public static final WayStyle AMENITY_EDUCATION = style(0.50f, 0.40f, 0.20f, LAYER_GROUND, AREA);
    public static final WayStyle AMENITY_PARKING = style(0.30f, 0.30f, 0.35f, LAYER_GROUND, AREA);
    public static final WayStyle AMENITY_FUEL = style(0.00f, 0.40f, 0.20f, LAYER_GROUND, AREA);
    public static final WayStyle SHOP = style(0.60f, 0.30f, 0.50f, LAYER_GROUND, AREA);
    public static final WayStyle TOURISM = style(0.50f, 0.30f, 0.55f, LAYER_GROUND, AREA);

    /** Which tag decides a way's style when it has several, highest priority first. */
    public static final List<String> KEY_PRIORITY = List.of(
            "building", "highway", "railway", "waterway", "aeroway",
            "natural", "leisure", "amenity", "shop", "tourism", "landuse"
    );

    private static final Map<String, WayStyle> BY_KEY_VALUE = new HashMap<>();
    private static final Map<String, WayStyle> BY_KEY = new HashMap<>();

    static {
        BY_KEY.put("building", BUILDING);
        exact("building", BUILDING_COMMERCIAL, "commercial", "retail", "office", "supermarket");
        exact("building", BUILDING_INDUSTRIAL, "industrial", "warehouse", "factory", "shed");
        exact("building", BUILDING_EDUCATION, "school", "university", "college", "kindergarten");
        exact("building", BUILDING_RELIGIOUS, "church", "chapel", "mosque", "temple", "synagogue", "cathedral");

        BY_KEY.put("highway", HIGHWAY);
        exact("highway", HIGHWAY_MOTORWAY, "motorway", "motorway_link");
        exact("highway", HIGHWAY_TRUNK, "trunk", "trunk_link");
        exact("highway", HIGHWAY_PRIMARY, "primary", "primary_link");
        exact("highway", HIGHWAY_SECONDARY, "secondary", "secondary_link");
        exact("highway", HIGHWAY_TERTIARY, "tertiary", "tertiary_link");
        exact("highway", HIGHWAY_RESIDENTIAL, "residential", "unclassified", "living_street", "road");
        exact("highway", HIGHWAY_SERVICE, "service", "track");
        exact("highway", HIGHWAY_PATH, "footway", "path", "pedestrian", "steps", "cycleway", "bridleway",
                "corridor");

        BY_KEY.put("railway", RAILWAY);
        BY_KEY.put("waterway", WATERWAY);
        exact("waterway", WATERWAY_RIVER, "river", "canal");
        BY_KEY.put("aeroway", AEROWAY);

        BY_KEY.put("natural", NATURAL);
        exact("natural", WATER, "water", "bay", "wetland");
        exact("natural", WOOD, "wood", "scrub", "heath");
        exact("natural", GRASS, "grassland");

        BY_KEY.put("leisure", LEISURE);
        exact("leisure", PARK, "park", "garden", "nature_reserve", "golf_course", "playground");
        exact("leisure", PITCH, "pitch", "sports_centre", "stadium", "track");
        exact("leisure", WATER, "swimming_pool");

        BY_KEY.put("landuse", LANDUSE);
        exact("landuse", LANDUSE_RESIDENTIAL, "residential");
        exact("landuse", LANDUSE_COMMERCIAL, "commercial", "retail");
        exact("landuse", LANDUSE_INDUSTRIAL, "industrial", "railway");
        exact("landuse", GRASS, "grass", "meadow", "recreation_ground", "village_green", "farmland");
        exact("landuse", WOOD, "forest");
        exact("landuse", CEMETERY, "cemetery");
        exact("landuse", WATER, "reservoir", "basin");

        BY_KEY.put("amenity", AMENITY);
        exact("amenity", AMENITY_EDUCATION, "school", "university", "college", "kindergarten");
        exact("amenity", AMENITY_PARKING, "parking", "parking_space", "bicycle_parking");
        exact("amenity", AMENITY_FUEL, "fuel");

        BY_KEY.put("shop", SHOP);
        BY_KEY.put("tourism", TOURISM);
        BY_KEY.put("water", WATER);
    }

    private WayStyles() {
    }

    /**
     * Style for one key=value pair. Always returns a style: unlisted pairs get a
     * stable generated colour.
     */
    public static WayStyle of(String key, String value) {
        WayStyle exact = BY_KEY_VALUE.get(key + "=" + value);
        if (exact != null) {
            return exact;
        }
        WayStyle forKey = BY_KEY.get(key);
        if (forKey != null) {
            return forKey;
        }
        return generated(key, value);
    }

    /** Style for a whole way, using the tag with the highest-priority key. */
    public static WayStyle forTags(Map<String, String> tags) {
        for (String key : KEY_PRIORITY) {
            String value = tags.get(key);
            if (value != null) {
                return of(key, value);
            }
        }
        // No well-known key: use the alphabetically first tag so the result is stable.
        return tags.keySet().stream()
                .sorted()
                .findFirst()
                .map(key -> of(key, tags.get(key)))
                .orElse(generated("", ""));
    }

    /**
     * A stable colour for any key=value: hue from a hash of the text, with fixed
     * saturation and brightness so it stays readable on the dark background.
     */
    private static WayStyle generated(String key, String value) {
        int hash = (key + "=" + value).hashCode();
        float hue = ((hash >>> 8) & 0xFFFF) / 65536.0f;
        float[] rgb = hsvToRgb(hue, 0.55f, 0.75f);
        return style(rgb[0], rgb[1], rgb[2], LAYER_GROUND, DEFAULT_LINE_WIDTH);
    }

    private static float[] hsvToRgb(float hue, float saturation, float value) {
        float h = hue * 6.0f;
        int sector = (int) Math.floor(h) % 6;
        float f = h - (float) Math.floor(h);
        float p = value * (1 - saturation);
        float q = value * (1 - saturation * f);
        float t = value * (1 - saturation * (1 - f));
        return switch (sector) {
            case 0 -> new float[]{value, t, p};
            case 1 -> new float[]{q, value, p};
            case 2 -> new float[]{p, value, t};
            case 3 -> new float[]{p, q, value};
            case 4 -> new float[]{t, p, value};
            default -> new float[]{value, p, q};
        };
    }

    private static void exact(String key, WayStyle style, String... values) {
        for (String value : values) {
            BY_KEY_VALUE.put(key + "=" + value, style);
        }
    }

    private static WayStyle style(float r, float g, float b, int layer, float lineWidth) {
        return new WayStyle(r, g, b, layer, lineWidth);
    }
}
