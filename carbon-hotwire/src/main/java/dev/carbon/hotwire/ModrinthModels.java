package dev.carbon.hotwire;

import java.util.List;

/** DTOs for the Modrinth v2 API. */
public final class ModrinthModels {
    private ModrinthModels() {}

    public record Project(String slug, String title, String description, String projectId,
                          String projectType, int downloads) {}

    /** A downloadable file. {@code sha1} may be blank for older API responses. */
    public record File(String filename, String url, long size, String sha1) {}

    public record Version(String id, String projectId, String name, String versionNumber,
                          String versionType, List<String> gameVersions, List<String> loaders,
                          List<File> files) {}
}
