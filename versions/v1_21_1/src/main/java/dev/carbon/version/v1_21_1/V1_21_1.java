package dev.carbon.version.v1_21_1;

import dev.carbon.version.VersionContribution;
import dev.carbon.version.VersionProfile;

import java.util.List;

/** Primary development target for Carbon. */
public final class V1_21_1 implements VersionContribution {
    @Override
    public VersionProfile profile() {
        return new VersionProfile(
                "1.21.1",
                "Java Edition 1.21.1",
                "1.21.1",
                21,
                "net.minecraft.client.main.Main",
                "net.minecraft.server.Main",
                "mojang:1.21.1",
                List.of(
                        "Primary target",
                        "Mojang official mappings available",
                        "Hotwire native module fully wired for this profile"
                )
        );
    }
}
