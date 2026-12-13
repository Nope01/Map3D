package org.example.tiles;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which ways to load: ways with this tag key, either with any value
 * (written "key=*") or with one exact value ("key=value").
 *
 * @param key   OSM tag key, e.g. "highway".
 * @param value Exact value, or null for any value.
 */
public record TagFilter(String key, String value) {

    public static final String ANY = "*";

    public TagFilter {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Tag filter key is empty");
        }
        key = key.trim();
        value = value == null || value.isBlank() || value.trim().equals(ANY) ? null : value.trim();
    }

    public static TagFilter anyValue(String key) {
        return new TagFilter(key, null);
    }

    public boolean matchesAnyValue() {
        return value == null;
    }

    /** True if every way this filter matches is also matched by other (e.g. highway=* covers highway=primary). */
    public boolean isCoveredBy(TagFilter other) {
        return key.equals(other.key) && (other.matchesAnyValue() || other.equals(this));
    }

    /** Parses "key=value" or "key=*". A bare "key" means any value. */
    public static TagFilter parse(String text) {
        int equals = text.indexOf('=');
        return equals < 0
                ? anyValue(text)
                : new TagFilter(text.substring(0, equals), text.substring(equals + 1));
    }

    /** Parses a comma-separated list such as "highway=*,building=*", skipping blanks and duplicates. */
    public static List<TagFilter> parseList(String text) {
        Set<TagFilter> filters = new LinkedHashSet<>();
        if (text != null) {
            for (String part : text.split(",")) {
                if (!part.isBlank()) {
                    filters.add(parse(part.trim()));
                }
            }
        }
        return new ArrayList<>(filters);
    }

    @Override
    public String toString() {
        return key + "=" + (value == null ? ANY : value);
    }
}
