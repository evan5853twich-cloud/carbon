package dev.carbon.compat.neoforge;

import dev.carbon.api.ModuleMetadata;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class NeoForgeModParserTest {
    @Test
    void translatesModsToml() throws Exception {
        String toml = """
                modLoader = "javafml"
                loaderVersion = "[4,)"
                license = "MIT"

                [[mods]]
                modId = "demo_neoforge"
                version = "3.0.0"
                displayName = "Demo NeoForge"

                [[dependencies.demo_neoforge]]
                modId = "minecraft"
                mandatory = true
                versionRange = "[1.21.1,1.22)"

                [[dependencies.demo_neoforge]]
                modId = "other_mod"
                mandatory = false
                versionRange = "[1.0,)"
                """;

        ModuleMetadata metadata = NeoForgeModParser.parse(
                new ByteArrayInputStream(toml.getBytes(StandardCharsets.UTF_8)));

        assertEquals("demo_neoforge", metadata.id());
        assertEquals("3.0.0", metadata.version());
        assertEquals("Demo NeoForge", metadata.name());
        assertEquals(">=1.21.1 <1.22", metadata.gameVersions().raw());
        assertEquals(1, metadata.dependencies().size());
        assertEquals("other_mod", metadata.dependencies().get(0).id());
        assertFalse(metadata.dependencies().get(0).mandatory());
    }

    @Test
    void convertsMavenRanges() {
        assertEquals(">=1.20.1 <1.21", NeoForgeModParser.neoForgeRangeToCarbon("[1.20.1,1.21)"));
        assertEquals(">1.20.1 <=1.21", NeoForgeModParser.neoForgeRangeToCarbon("(1.20.1,1.21]"));
        assertEquals("1.21.1", NeoForgeModParser.neoForgeRangeToCarbon("1.21.1"));
    }
}
