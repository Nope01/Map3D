
package org.example.database;

import org.example.config.AppConfig;

import org.example.tiles.TagFilter;

import java.sql.*;
import java.util.*;

public class DbAccess {

    private static final int NODE_BATCH_SIZE = 10000;

    public static Connection connectToDB() {

        try {
            return DriverManager.getConnection(AppConfig.DB_URL, AppConfig.DB_USER, AppConfig.DB_PASSWORD);

        } catch (SQLException e) {
            System.err.println("Connection failed: " + e.getMessage());
        }

        return null;
    }

    /**
     * Gets all ways that intersect a lat/lon rectangle (a tile) and match any of the
     * include filters but none of the exclude filters, with their nodes populated.
     * Safe to call from any thread: each call opens its own connection.
     */
    public static List<Way> getAllWaysInBounds(
            double minLat,
            double minLon,
            double maxLat,
            double maxLon,
            List<TagFilter> include,
            List<TagFilter> exclude
    ) {

        List<Way> ways = new ArrayList<>();
        if (include.isEmpty()) {
            return ways;
        }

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
                    include,
                    exclude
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
            List<TagFilter> include,
            List<TagFilter> exclude
    ) throws SQLException {

        List<String> parameters = new ArrayList<>();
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

            AND %s
            %s

            ORDER BY w.id
            """.formatted(
                tagCondition(include, parameters),
                exclude.isEmpty() ? "" : "AND NOT " + tagCondition(exclude, parameters)
        );

        try (PreparedStatement stmt = connection.prepareStatement(sql)) {

            // ST_MakeEnvelope(xmin, ymin, xmax, ymax): longitude first.
            stmt.setDouble(1, minLon);
            stmt.setDouble(2, minLat);
            stmt.setDouble(3, maxLon);
            stmt.setDouble(4, maxLat);

            for (int i = 0; i < parameters.size(); i++) {
                stmt.setString(5 + i, parameters.get(i));
            }

            return readWays(stmt);
        }
    }

    /**
     * SQL for "the way's tags match any of these filters", e.g.
     * (w.tags ? 'highway' OR w.tags @> {"amenity":"fuel"}). Both operators can use
     * the GIN index on tags. Values are bound as parameters, appended in order.
     */
    private static String tagCondition(List<TagFilter> filters, List<String> parameters) {
        StringJoiner joiner = new StringJoiner(" OR ", "(", ")");
        for (TagFilter filter : filters) {
            if (filter.matchesAnyValue()) {
                // ?? is JDBC's escape for PostgreSQL's ? (has key) operator.
                joiner.add("w.tags ?? ?");
                parameters.add(filter.key());
            } else {
                joiner.add("w.tags @> jsonb_build_object(?::text, ?::text)");
                parameters.add(filter.key());
                parameters.add(filter.value());
            }
        }
        return joiner.toString();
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
}
