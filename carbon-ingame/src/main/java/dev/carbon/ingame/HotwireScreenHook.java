package dev.carbon.ingame;

import dev.carbon.api.CarbonLogger;
import dev.carbon.core.transform.ClassTransformer;
import dev.carbon.core.transform.TransformContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.Set;

/**
 * Adds a "Hotwire" button to Minecraft's title screen by patching
 * {@code TitleScreen.init} just before it returns.
 *
 * <p>The injected call targets a bootstrap class on Carbon's own classloader
 * (the parent of the game loader), so no Carbon class ever links directly
 * against Minecraft's obfuscated or mapped types at compile time.
 */
public final class HotwireScreenHook implements ClassTransformer {
    private static final String TARGET = "net/minecraft/client/gui/screens/TitleScreen";
    private static final String HOOK_OWNER = "dev/carbon/ingame/HotwireScreenBootstrap";
    private final CarbonLogger logger;

    public HotwireScreenHook(CarbonLogger logger) {
        this.logger = logger;
    }

    @Override
    public String id() {
        return "hotwire-title-screen";
    }

    @Override
    public Set<String> targets() {
        return Set.of(TARGET);
    }

    @Override
    public byte[] transform(byte[] bytecode, TransformContext context) {
        ClassReader reader = new ClassReader(bytecode);
        ClassNode node = new ClassNode();
        reader.accept(node, 0);

        MethodNode init = node.methods.stream()
                .filter(m -> m.name.equals("init") && m.desc.equals("()V"))
                .findFirst().orElse(null);
        if (init == null) {
            logger.warn("TitleScreen.init() not found — Hotwire button not injected");
            return bytecode;
        }

        InsnList injection = new InsnList();
        // No-arg call: at the end of init() the verifier has chopped locals,
        // so loading `this` here would be invalid. The bootstrap resolves the
        // active screen through Minecraft.getInstance().screen instead.
        injection.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK_OWNER,
                "addHotwireButton", "()V", false));

        // Insert before every RETURN (init normally has one, but be safe).
        for (AbstractInsnNode insn : init.instructions.toArray()) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                init.instructions.insertBefore(insn, injection);
            }
        }

        // COMPUTE_MAXS only: our injection adds no locals or branches, so the
        // original stack-map frames stay valid. COMPUTE_FRAMES would make ASM
        // resolve game classes through its own loader, which cannot see them.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        logger.info("Injected Hotwire button into " + TARGET + ".init()");
        return writer.toByteArray();
    }
}
