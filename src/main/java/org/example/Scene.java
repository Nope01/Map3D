package org.example;

import org.example.database.DbAccess;
import org.example.database.Tag;
import org.example.database.Way;
import org.example.shapes.Triangle;

import java.util.ArrayList;
import java.util.List;

public class Scene {

    ShaderProgramCache shaderProgramCache;
    long window;
    Camera camera;
    List<Polygon> objects = new ArrayList<>();

    public Scene(int width, int height, ShaderProgramCache shaderProgramCache, long window) {
        this.shaderProgramCache = shaderProgramCache;
        this.window = window;
        setupScene(width, height);
    }

    private void setupScene(int width, int height) {
        camera = new Camera(width, height, window);
        //7 digits for x (lon), 6 digits for y (lat)
        //camera.setPosition(1511588, -338141, 300);
        camera.setPosition(0, 0, 4000);

        List<Way> ways = DbAccess.getAllWaysAroundAPoint(
                -33.814215364215464,
                151.16991217659032,
                2000,
                List.of("highway", "building", "amenity", "waterway")
        );
        for (Way way : ways) {
            //System.out.println(way.toString());

            Polygon polygon = new Polygon(shaderProgramCache, way);
            for (Tag tag : way.tags) {
                if (tag.key.equals("building")) {
                    polygon.setColor(0.5f, 0.0f, 0.0f);
                }
                if (tag.tag.equals("fuel")) {
                    polygon.setColor(0.0f, 0.4f, 0.2f);
                }
                if (tag.key.equals("highway")) {
                    polygon.setColor(0.3f, 0.3f, 0.3f);
                }
                if (tag.key.equals("waterway")) {
                    polygon.setColor(0.0f, 0.0f, 0.6f);
                }
            }
            objects.add(polygon);
        }

        
        System.out.println("all objects added");

//        OSMWayRenderer.WayGeometry geometry = new OSMWayRenderer().createGeometry(new Way("1577105508").wayVectors(), true);
//        Polygon polygon = new Polygon(shaderProgramCache, geometry.vertices, geometry.indices);
//        objects.add(polygon);
    }

    public void update(float deltaTime) {
        camera.update(deltaTime);
        for (Polygon polygon : objects) {
            polygon.update();
        }
    }

    public void render() {
        for (Polygon polygon : objects) {
            polygon.render();
        }
    }

    public Camera getCamera() {
        return camera;
    } 

}
