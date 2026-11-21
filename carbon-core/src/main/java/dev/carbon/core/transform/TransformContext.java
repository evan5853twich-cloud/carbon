package dev.carbon.core.transform;

/** Context passed to every class transformer. */
public record TransformContext(String className, ClassLoader loader, String gameVersion) {
}
