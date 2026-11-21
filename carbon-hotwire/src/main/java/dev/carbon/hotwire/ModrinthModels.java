package dev.carbon.hotwire;

import java.util.List;

/** DTOs for the Modrinth v2 API. */
public final class ModrinthModels {
    private ModrinthModels() {}

    public record Project(String slug, String title, String description, String projectId,
                          String projectType, int downloads) {}

    public record File(String filename, String url, long size) {}

    public record Version(String id, String projectId, String name, String versionNumber,
                          String versionType, List<String> gameVersions, List<String> loaders,
                          List<File> files) {}
}
