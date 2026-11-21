package dev.carbon.version.v1_20_1;

import dev.carbon.version.VersionContribution;
import dev.carbon.version.VersionProfile;

import java.util.List;

/** Legacy profile with the largest existing mod library. */
public final class V1_20_1 implements VersionContribution {
    @Override
    public VersionProfile profile() {
        return new VersionProfile(
                "1.20.1",
                "Java Edition 1.20.1",
                "1.20.1",
                17,
                "net.minecraft.client.main.Main",
                "net.minecraft.server.Main",
                "mojang:1.20.1",
                List.of(
                        "Legacy compatibility target",
                        "Requires Java 17 or newer",
                        "Fabric and NeoForge adapters share the same core"
                )
        );
    }
}
