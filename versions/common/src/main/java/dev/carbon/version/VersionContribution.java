package dev.carbon.version;

import dev.carbon.core.transform.ClassTransformer;

import java.util.List;

/** Service provider implemented by every {@code versions/vX} module. */
public interface VersionContribution {
    VersionProfile profile();

    /** Bytecode hooks needed for this version. Empty until the hooks are ported. */
    default List<ClassTransformer> transformers() {
        return List.of();
    }
}
