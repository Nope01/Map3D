package org.example.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Project settings, read from a git-ignored .env file in the working directory.
 * A real environment variable with the same name overrides the file.
 *
 * See .env.example for the available settings.
 */
public final class AppConfig {

    private static final Path ENV_FILE = Path.of(".env");
    private static final Map<String, String> FILE_VALUES = loadEnvFile(ENV_FILE);

    // Database
    public static final String DB_URL = get("DB_URL", "jdbc:postgresql://localhost:5432/Australia");
    public static final String DB_USER = get("DB_USER", "postgres");
    public static final String DB_PASSWORD = require("DB_PASSWORD");

    // Starting camera position
    public static final double START_LAT = getDouble("START_LAT", -33.814215364215464);
    public static final double START_LON = getDouble("START_LON", 151.16991217659032);
    public static final double START_ALTITUDE = getDouble("START_ALTITUDE", 4000);

    /** Features loaded at startup, as comma-separated key=value pairs ("*" = any value). */
    public static final String MAP_DEFAULT_TAGS = get("MAP_DEFAULT_TAGS", "highway=*,building=*");

    private AppConfig() {
    }

    public static String get(String name, String defaultValue) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            value = FILE_VALUES.get(name);
        }
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private static String require(String name) {
        String value = get(name, null);
        if (value == null) {
            throw new IllegalStateException(name + " is not set. Copy .env.example to .env and fill it in, "
                    + "or set the " + name + " environment variable.");
        }
        return value;
    }

    private static double getDouble(String name, double defaultValue) {
        String value = get(name, null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new IllegalStateException(name + " must be a number, got: " + value);
        }
    }

    /**
     * Parses KEY=VALUE lines. Blank lines and lines starting with # are skipped,
     * and matching surrounding quotes are removed from values.
     */
    private static Map<String, String> loadEnvFile(Path path) {
        Map<String, String> values = new HashMap<>();
        if (!Files.isRegularFile(path)) {
            return values;
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(path);
        } catch (IOException e) {
            System.err.println("Could not read " + path.toAbsolutePath() + ": " + e.getMessage());
            return values;
        }

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int equals = trimmed.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            String key = trimmed.substring(0, equals).trim();
            String value = trimmed.substring(equals + 1).trim();
            if (value.length() >= 2
                    && (value.startsWith("\"") && value.endsWith("\"")
                    || value.startsWith("'") && value.endsWith("'"))) {
                value = value.substring(1, value.length() - 1);
            }
            values.put(key, value);
        }
        return values;
    }
}
