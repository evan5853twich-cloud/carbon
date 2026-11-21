package dev.carbon.version;

import java.util.List;
import java.util.Objects;

/** Everything the loader needs to know to boot one Minecraft version. */
public final class VersionProfile {
    private final String id;
    private final String displayName;
    private final String manifestId;
    private final int javaVersion;
    private final String clientMain;
    private final String serverMain;
    private final String mappings;
    private final List<String> notes;

    public VersionProfile(String id, String displayName, String manifestId, int javaVersion,
                          String clientMain, String serverMain, String mappings, List<String> notes) {
        this.id = Objects.requireNonNull(id);
        this.displayName = displayName == null ? id : displayName;
        this.manifestId = manifestId == null ? id : manifestId;
        this.javaVersion = javaVersion;
        this.clientMain = clientMain;
        this.serverMain = serverMain;
        this.mappings = mappings;
        this.notes = List.copyOf(notes);
    }

    public String id() { return id; }
    public String displayName() { return displayName; }
    public String manifestId() { return manifestId; }
    public int javaVersion() { return javaVersion; }
    public String clientMain() { return clientMain; }
    public String serverMain() { return serverMain; }
    public String mappings() { return mappings; }
    public List<String> notes() { return notes; }

    @Override
    public String toString() {
        return id + " (Java " + javaVersion + ", manifest " + manifestId + ")";
    }
}
