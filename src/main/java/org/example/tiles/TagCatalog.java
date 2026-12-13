package org.example.tiles;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The common tag keys and the values used with each, read from the generated
 * resources/tags/tag-catalog.tsv (see TagCatalogGenerator). Feeds the GUI dropdowns.
 */
public final class TagCatalog {

    public static final String RESOURCE = "/tags/tag-catalog.tsv";

    /** A value and the number of ways using it. */
    public record ValueCount(String value, long count) {
    }

    // Keys sorted alphabetically; values most common first, as in the file.
    private final Map<String, List<ValueCount>> valuesByKey;
    private final List<String> keys;

    private TagCatalog(Map<String, List<ValueCount>> valuesByKey) {
        this.valuesByKey = valuesByKey;
        this.keys = List.copyOf(valuesByKey.keySet());
    }

    /** Loads the catalog from the classpath. Empty if the file is missing. */
    public static TagCatalog load() {
        Map<String, List<ValueCount>> values = new TreeMap<>();
        try (InputStream in = TagCatalog.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                System.err.println("Tag catalog " + RESOURCE + " not found; run gradlew generateTagCatalog");
                return new TagCatalog(values);
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] columns = line.split("\t");
                if (columns.length < 3) {
                    continue;
                }
                long count;
                try {
                    count = Long.parseLong(columns[2].trim());
                } catch (NumberFormatException e) {
                    continue;
                }
                values.computeIfAbsent(columns[0], key -> new ArrayList<>())
                        .add(new ValueCount(columns[1], count));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + RESOURCE, e);
        }
        values.replaceAll((key, list) -> List.copyOf(list));
        return new TagCatalog(values);
    }

    /** All keys, alphabetically. */
    public List<String> keys() {
        return keys;
    }

    /** The values seen with a key, most common first. Empty for unknown keys. */
    public List<ValueCount> values(String key) {
        return valuesByKey.getOrDefault(key, Collections.emptyList());
    }

    /** Total number of ways in the catalog with this key (sum of its listed values). */
    public long keyCount(String key) {
        long total = 0;
        for (ValueCount value : values(key)) {
            total += value.count();
        }
        return total;
    }
}
