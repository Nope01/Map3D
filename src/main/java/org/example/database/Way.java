
package org.example.database;

import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

public class Way {

    public String id;
    public List<Node> nodes;
    public List<String> nodeIDs;
    public List<Tag> tags;

    public Way(String wayID, List<String> nodeIDs, List<Tag> tags) {
        this.id = wayID;
        this.nodes = new ArrayList<>();
        this.nodeIDs = nodeIDs;
        this.tags = tags;
    }

    public List<Vector3d> wayVectors() {
        List<Vector3d> vertices = new ArrayList<>();

        for (Node node : nodes) {
            vertices.add(node.coords);
        }

        return vertices;
    }

    @Override
    public String toString() {
        StringBuilder stringBuilder = new StringBuilder();
        String newLine = System.lineSeparator();

        for (int i = 0; i < nodes.size(); i++) {
            stringBuilder.append("Node ")
                    .append(i)
                    .append(": ");

            stringBuilder.append(nodes.get(i).toString());
            stringBuilder.append(newLine);
        }

        stringBuilder.append(newLine);

        for (Tag tag : tags) {
            stringBuilder.append(tag.toString());
            stringBuilder.append(newLine);
        }

        return stringBuilder.toString();
    }
}
