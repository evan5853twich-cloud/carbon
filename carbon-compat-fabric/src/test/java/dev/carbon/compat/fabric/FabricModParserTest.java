package dev.carbon.compat.fabric;

import dev.carbon.api.CarbonEnvironment;
import dev.carbon.api.ModLoaderType;
import dev.carbon.api.ModuleMetadata;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class FabricModParserTest {
    @Test
    void translatesModJson() throws Exception {
        String json = """
                {
                  "schemaVersion": 1,
                  "id": "demo_fabric",
                  "name": "Demo Fabric",
                  "version": "2.1.0",
                  "environment": "client",
                  "entrypoints": { "main": ["com.example.DemoMod"] },
                  "depends": {
                    "minecraft": ">=1.21.1",
                    "fabricloader": ">=0.16",
                    "other_mod": "*"
                  }
                }
                """;

        ModuleMetadata metadata = FabricModParser.parse(
                new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));

        assertEquals("demo_fabric", metadata.id());
        assertEquals("2.1.0", metadata.version());
        assertEquals(CarbonEnvironment.CLIENT, metadata.environment());
        assertEquals(ModLoaderType.FABRIC, metadata.sourceLoader());
        assertEquals("com.example.DemoMod", metadata.entrypoint("main"));
        assertEquals(">=1.21.1", metadata.gameVersions().raw());
        assertEquals(1, metadata.dependencies().size());
        assertEquals("other_mod", metadata.dependencies().get(0).id());
    }
}
