
package org.example.database;

import org.example.Projection;
import org.joml.Vector3d;

import java.sql.*;
import java.util.*;

public class DbAccess {

    public static String url =
            "jdbc:postgresql://localhost:5432/Australia";

    public static String user = "postgres";
    public static String password = "nope";

    private static final int NODE_BATCH_SIZE = 10000;

    public static Connection connectToDB() {

        try {
            return DriverManager.getConnection(url, user, password);

        } catch (SQLException e) {
            System.err.println("Connection failed: " + e.getMessage());
        }

        return null;
    }

    public static List<Node> getNodesFromWay(String id) {

        String sql = "SELECT nodes FROM ways WHERE id = ?";

        try (Connection connection = connectToDB()) {

            if (connection == null) return new ArrayList<>();

            try (PreparedStatement stmt = connection.prepareStatement(sql)) {

                stmt.setLong(1, Long.parseLong(id));

                try (ResultSet rs = stmt.executeQuery()) {

                    if (rs.next()) {
                        return sqlStringToNodeList(
                                rs.getString("nodes")
                        );
                    }
                }
            }

        } catch (SQLException e) {
            System.err.println(e.getMessage());
        }

        return new ArrayList<>();
    }


    public static List<Tag> getTagsFromWay(String id) {

        String sql = """
        SELECT key, value
        FROM ways,
        LATERAL jsonb_each_text(tags)
        WHERE id = ?
        """;

        List<Tag> tags = new ArrayList<>();

        try (Connection connection = connectToDB()) {

            if (connection == null) return tags;

            try (PreparedStatement stmt = connection.prepareStatement(sql)) {

                stmt.setLong(1, Long.parseLong(id));

                try (ResultSet rs = stmt.executeQuery()) {

                    while (rs.next()) {
                        tags.add(new Tag(
                                rs.getString("key"),
                                rs.getString("value")
                        ));
                    }
                }
            }

        } catch (SQLException e) {
            System.err.println(e.getMessage());
        }

        return tags;
    }


    public static double[] getLatLonFromNode(String id) {

        String sql = "SELECT lat, lon FROM nodes WHERE id = ?";

        try (Connection connection = connectToDB()) {

            if (connection == null) {
                return new double[]{-999, -999};
            }

            try (PreparedStatement stmt = connection.prepareStatement(sql)) {

                stmt.setLong(1, Long.parseLong(id));

                try (ResultSet rs = stmt.executeQuery()) {

                    if (rs.next()) {
                        return new double[]{
                                rs.getDouble("lat"),
                                rs.getDouble("lon")
                        };
                    }
                }
            }

        } catch (SQLException e) {
            System.err.println(e.getMessage());
        }

        return new double[]{-999, -999};
    }




    public static List<Way> getAllWaysAroundAPoint(
            double lat,
            double lon
    ) {
        return getAllWaysAroundAPoint(
                lat,
                lon,
                1000,
                List.of("highway")
        );
    }


    /**
     * Gets all ways inside a square centred on a point.
     *
     * @param halfSize Distance in world metres (Web Mercator) from the point to each edge.
     */
    public static List<Way> getAllWaysAroundAPoint(
            double lat,
            double lon,
            double halfSize,
            List<String> tagKeys
    ) {
        Vector3d centre = Projection.toWorld(lat, lon);

        return getAllWaysInBounds(
                Projection.toLat(centre.y - halfSize),
                Projection.toLon(centre.x - halfSize),
                Projection.toLat(centre.y + halfSize),
                Projection.toLon(centre.x + halfSize),
                tagKeys
        );
    }


    /**
     * Gets all ways that intersect a lat/lon rectangle (a tile), with their nodes populated.
     * Safe to call from any thread: each call opens its own connection.
     */
    public static List<Way> getAllWaysInBounds(
            double minLat,
            double minLon,
            double maxLat,
            double maxLon,
            List<String> tagKeys
    ) {

        List<Way> ways = new ArrayList<>();

        try (Connection connection = connectToDB()) {

            if (connection == null) {
                return ways;
            }

            //Get ways intersecting the rectangle
            ways = getWaysInBounds(
                    connection,
                    minLat,
                    minLon,
                    maxLat,
                    maxLon,
                    tagKeys
            );

            attachNodes(connection, ways);
            return ways;

        } catch (SQLException e) {

            System.err.println(
                    "Error retrieving ways in bounds: " + e.getMessage()
            );

            return new ArrayList<>();
        }
    }


    /**
     * Gets one way by its OSM ID, with tags and nodes populated, or null if not found.
     * Safe to call from any thread.
     */
    public static Way getWayById(String id) {

        String sql = """
            SELECT
                w.id,
                w.nodes,
                t.key AS tag_key,
                t.value AS tag_value

            FROM ways w

            LEFT JOIN LATERAL
                jsonb_each_text(w.tags) AS t(key, value)
                ON TRUE

            WHERE w.id = ?
            """;

        try (Connection connection = connectToDB()) {

            if (connection == null) {
                return null;
            }

            List<Way> ways;
            try (PreparedStatement stmt = connection.prepareStatement(sql)) {
                stmt.setLong(1, Long.parseLong(id));
                ways = readWays(stmt);
            }

            if (ways.isEmpty()) {
                return null;
            }

            attachNodes(connection, ways);
            return ways.getFirst();

        } catch (SQLException e) {
            System.err.println("Error retrieving way " + id + ": " + e.getMessage());
            return null;
        }
    }


    /**
     * Fetches node coordinates for all the ways in one batched query and adds
     * them to each way in its original node order.
     */
    private static void attachNodes(Connection connection, List<Way> ways) throws SQLException {

        if (ways.isEmpty()) {
            return;
        }

        Map<String, Node> nodes = getNodesForWays(connection, ways);

        for (Way way : ways) {
            for (String nodeID : way.nodeIDs) {
                Node node = nodes.get(nodeID);
                if (node != null) {
                    way.nodes.add(node);
                }
            }
        }
    }


    private static List<Way> getWaysInBounds(
            Connection connection,
            double minLat,
            double minLon,
            double maxLat,
            double maxLon,
            List<String> tagKeys
    ) throws SQLException {

        String sql = """
            SELECT
                w.id,
                w.nodes,
                t.key AS tag_key,
                t.value AS tag_value

            FROM ways w

            LEFT JOIN LATERAL
                jsonb_each_text(w.tags) AS t(key, value)
                ON TRUE

            WHERE w.geom IS NOT NULL

            AND ST_Intersects(
                w.geom,
                ST_MakeEnvelope(?, ?, ?, ?, 4326)
            )

            AND w.tags ??| ?

            ORDER BY w.id
            """;

        try (PreparedStatement stmt = connection.prepareStatement(sql)) {

            // ST_MakeEnvelope(xmin, ymin, xmax, ymax): longitude first.
            stmt.setDouble(1, minLon);
            stmt.setDouble(2, minLat);
            stmt.setDouble(3, maxLon);
            stmt.setDouble(4, maxLat);

            // Example: {"highway":"tertiary"}
            stmt.setArray(5, connection.createArrayOf("text", tagKeys.toArray(new String[0])));

            return readWays(stmt);
        }
    }


    /**
     * Builds Way objects from rows of (id, nodes, tag_key, tag_value).
     * Each way appears once per tag, so rows are grouped by way id.
     */
    private static List<Way> readWays(PreparedStatement stmt) throws SQLException {

        // LinkedHashMap maintains the order of retrieved ways.
        Map<String, Way> wayMap = new LinkedHashMap<>();

        try (ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {

                String wayID = rs.getString("id");

                Way way = wayMap.get(wayID);

                // Only construct the Way once.
                if (way == null) {

                    Array sqlNodes = rs.getArray("nodes");

                    List<String> nodeIDs = new ArrayList<>();

                    try {

                        Object[] nodeArray =
                                (Object[]) sqlNodes.getArray();

                        for (Object nodeID : nodeArray) {
                            nodeIDs.add(
                                    String.valueOf(nodeID)
                            );
                        }

                    } finally {
                        sqlNodes.free();
                    }

                    way = new Way(
                            wayID,
                            nodeIDs,
                            new ArrayList<>()
                    );

                    wayMap.put(wayID, way);
                }

                // Each way can have multiple tags.
                String tagKey = rs.getString("tag_key");
                String tagValue = rs.getString("tag_value");

                if (tagKey != null) {
                    way.tags.add(new Tag(tagKey, tagValue));
                }
            }
        }

        return new ArrayList<>(wayMap.values());
    }



    private static Map<String, Node> getNodesForWays(
            Connection connection,
            List<Way> ways
    ) throws SQLException {

        Map<String, Node> nodes = new HashMap<>();

        // Collect all unique node IDs.
        Set<String> uniqueNodeIDs = new HashSet<>();

        for (Way way : ways) {
            uniqueNodeIDs.addAll(way.nodeIDs);
        }

        if (uniqueNodeIDs.isEmpty()) {
            return nodes;
        }

        List<String> nodeIDList = new ArrayList<>(uniqueNodeIDs);

        String sql = """
            SELECT
                id,
                lat,
                lon
            FROM nodes
            WHERE id = ANY(?)
            """;

        // Split large requests into batches.
        for (
                int i = 0;
                i < nodeIDList.size();
                i += NODE_BATCH_SIZE
        ) {

            List<String> batch = nodeIDList.subList(
                    i,
                    Math.min(i + NODE_BATCH_SIZE, nodeIDList.size())
            );

            Long[] ids = batch.stream()
                    .map(Long::valueOf)
                    .toArray(Long[]::new);

            Array sqlArray = connection.createArrayOf(
                    "bigint",
                    ids
            );

            try (PreparedStatement stmt =
                         connection.prepareStatement(sql)) {

                stmt.setArray(1, sqlArray);

                try (ResultSet rs = stmt.executeQuery()) {

                    while (rs.next()) {

                        String id = rs.getString("id");

                        double lat = rs.getDouble("lat");
                        double lon = rs.getDouble("lon");

                        // Uses the preloaded-coordinate constructor.
                        Node node = new Node(id, lat, lon);

                        nodes.put(id, node);
                    }
                }

            } finally {
                sqlArray.free();
            }
        }

        return nodes;
    }



    private static List<Node> sqlStringToNodeList(String ids) {

        String[] stringNodes =
                ids.substring(1, ids.length() - 1).split(",");

        List<Node> nodesList = new ArrayList<>();

        for (String nodeID : stringNodes) {
            nodesList.add(new Node(nodeID));
        }

        return nodesList;
    }


    private static List<Tag> sqlStringToTagList(String tags) {

        List<Tag> tagsList = new ArrayList<>();

        if (tags == null || tags.equals("{}")) {
            return tagsList;
        }

        return tagsList;
    }
}
