package dev.carbon.core.transform;

/** A bytecode transform applied as classes are defined into the game loader. */
public interface ClassTransformer {
    /** Stable identifier, used for logging and conflict detection. */
    String id();

    /** Class names (internal form, e.g. {@code net/minecraft/client/Minecraft}). */
    java.util.Set<String> targets();

    byte[] transform(byte[] bytecode, TransformContext context);
}
