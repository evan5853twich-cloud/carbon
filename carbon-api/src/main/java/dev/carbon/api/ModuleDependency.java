package dev.carbon.api;

import java.util.Objects;

/** A declared dependency on another module or on a built-in capability. */
public final class ModuleDependency {
    public enum Ordering {
        /** Must load before this module. */
        BEFORE,
        /** Must load after this module (an optional soft sort hint). */
        AFTER,
        /** No ordering requirement. */
        NONE
    }

    private final String id;
    private final VersionRange range;
    private final boolean mandatory;
    private final Ordering ordering;

    public ModuleDependency(String id, VersionRange range, boolean mandatory, Ordering ordering) {
        this.id = Objects.requireNonNull(id, "id");
        this.range = range == null ? VersionRange.ALL : range;
        this.mandatory = mandatory;
        this.ordering = ordering == null ? Ordering.BEFORE : ordering;
    }

    public static ModuleDependency mandatory(String id, String range) {
        return new ModuleDependency(id, new VersionRange(range), true, Ordering.BEFORE);
    }

    public static ModuleDependency optional(String id, String range) {
        return new ModuleDependency(id, new VersionRange(range), false, Ordering.BEFORE);
    }

    public String id() {
        return id;
    }

    public VersionRange range() {
        return range;
    }

    public boolean mandatory() {
        return mandatory;
    }

    public Ordering ordering() {
        return ordering;
    }

    @Override
    public String toString() {
        return id + " " + range + (mandatory ? "" : " (optional)");
    }
}
