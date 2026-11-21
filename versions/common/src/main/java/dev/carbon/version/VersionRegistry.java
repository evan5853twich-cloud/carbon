package dev.carbon.version;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

/** Discovers all compiled version profiles on the classpath. */
public final class VersionRegistry {
    private static final Map<String, VersionContribution> CONTRIBUTIONS = new LinkedHashMap<>();

    static {
        for (VersionContribution contribution : ServiceLoader.load(VersionContribution.class)) {
            CONTRIBUTIONS.putIfAbsent(contribution.profile().id(), contribution);
        }
    }

    private VersionRegistry() {}

    public static Map<String, VersionProfile> all() {
        Map<String, VersionProfile> result = new LinkedHashMap<>();
        CONTRIBUTIONS.forEach((id, contribution) -> result.put(id, contribution.profile()));
        return result;
    }

    public static Optional<VersionProfile> get(String id) {
        VersionContribution contribution = CONTRIBUTIONS.get(id);
        return Optional.ofNullable(contribution).map(VersionContribution::profile);
    }

    public static Optional<VersionContribution> contribution(String id) {
        return Optional.ofNullable(CONTRIBUTIONS.get(id));
    }

    public static String defaultVersion() {
        return CONTRIBUTIONS.containsKey("1.21.1") ? "1.21.1"
                : CONTRIBUTIONS.keySet().stream().findFirst().orElse("");
    }
}
