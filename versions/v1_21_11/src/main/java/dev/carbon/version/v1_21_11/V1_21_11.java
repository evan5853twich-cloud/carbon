package dev.carbon.version.v1_21_11;

import dev.carbon.version.VersionContribution;
import dev.carbon.version.VersionProfile;

import java.util.List;

/** Newest drop-series profile Carbon tracks. */
public final class V1_21_11 implements VersionContribution {
    @Override
    public VersionProfile profile() {
        return new VersionProfile(
                "1.21.11",
                "Java Edition 1.21.11",
                "1.21.11",
                21,
                "net.minecraft.client.main.Main",
                "net.minecraft.server.Main",
                "mojang:1.21.11",
                List.of(
                        "Forward compatibility target",
                        "Hooks may require updates as Mojang changes internals",
                        "Same Hotwire module, version-specific transformers only"
                )
        );
    }
}
