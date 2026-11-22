package dev.carbon.core.transform;

import dev.carbon.api.CarbonLogger;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Ordered, target-indexed transformer pipeline. */
public final class TransformerChain {
    private final List<ClassTransformer> transformers = new ArrayList<>();
    private final CarbonLogger logger;

    public TransformerChain(CarbonLogger logger) {
        this.logger = logger;
    }

    public void add(ClassTransformer transformer) {
        transformers.add(transformer);
        logger.info("Registered transformer " + transformer.id()
                + " for " + String.join(", ", transformer.targets()));
    }

    public void addAll(List<ClassTransformer> values) {
        values.forEach(this::add);
    }

    public Set<String> watchedClasses() {
        Set<String> result = new LinkedHashSet<>();
        for (ClassTransformer transformer : transformers) result.addAll(transformer.targets());
        return result;
    }

    public byte[] apply(String className, byte[] bytecode, TransformContext context) {
        String normalized = className.endsWith(".class")
                ? className.substring(0, className.length() - ".class".length()) : className;
        byte[] current = bytecode;
        for (ClassTransformer transformer : transformers) {
            if (!transformer.targets().contains(normalized)) continue;
            try {
                current = transformer.transform(current, context);
            } catch (Throwable failure) {
                logger.error("Transformer " + transformer.id() + " failed on " + className, failure);
            }
        }
        return current;
    }

    public int size() {
        return transformers.size();
    }
}
