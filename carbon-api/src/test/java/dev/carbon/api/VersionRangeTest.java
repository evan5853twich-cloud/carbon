package dev.carbon.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VersionRangeTest {
    @Test
    void exactAndWildcard() {
        assertTrue(new VersionRange("1.21.1").contains("1.21.1"));
        assertFalse(new VersionRange("1.21.1").contains("1.21.2"));
        assertTrue(new VersionRange("*").contains("anything"));
        assertTrue(new VersionRange("1.21.x").contains("1.21.11"));
        assertTrue(new VersionRange("1.21.*").contains("1.21.1"));
        assertFalse(new VersionRange("1.21.x").contains("1.22"));
    }

    @Test
    void comparisonConstraints() {
        VersionRange range = new VersionRange(">=1.20.1 <1.22");
        assertTrue(range.contains("1.20.1"));
        assertTrue(range.contains("1.21.1"));
        assertFalse(range.contains("1.22"));
        assertFalse(range.contains("1.19.4"));
    }

    @Test
    void alternatives() {
        VersionRange range = new VersionRange("1.20.1 || 1.21.1");
        assertTrue(range.contains("1.20.1"));
        assertTrue(range.contains("1.21.1"));
        assertFalse(range.contains("1.21.11"));
    }

    @Test
    void numericOrdering() {
        assertTrue(VersionRange.compare("1.21.11", "1.21.2") > 0);
        assertEquals(0, VersionRange.compare("1.21", "1.21.0"));
    }
}
