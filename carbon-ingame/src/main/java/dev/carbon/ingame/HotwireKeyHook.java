package dev.carbon.ingame;

import dev.carbon.api.CarbonLogger;
import dev.carbon.core.transform.ClassTransformer;
import dev.carbon.core.transform.TransformContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.Set;

/**
 * Opens the Hotwire manager when the player presses H on any screen.
 *
 * <p>Patches the start of {@code Screen.keyPressed(III)Z}. The bootstrap
 * decides whether to swallow the key (e.g. never while typing in a text field).
 */
public final class HotwireKeyHook implements ClassTransformer {
    private static final String TARGET = "net/minecraft/client/gui/screens/Screen";
    private static final String HOOK_OWNER = "dev/carbon/ingame/HotwireScreenBootstrap";
    private final CarbonLogger logger;

    public HotwireKeyHook(CarbonLogger logger) {
        this.logger = logger;
    }

    @Override
    public String id() {
        return "hotwire-keybinding";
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

        MethodNode keyPressed = node.methods.stream()
                .filter(m -> m.name.equals("keyPressed") && m.desc.equals("(III)Z"))
                .findFirst().orElse(null);
        if (keyPressed == null) {
            logger.warn("Screen.keyPressed() not found — Hotwire H key not installed");
            return bytecode;
        }

        LabelNode continueVanilla = new LabelNode();
        InsnList injection = new InsnList();
        injection.add(new VarInsnNode(Opcodes.ALOAD, 0));
        injection.add(new VarInsnNode(Opcodes.ILOAD, 1));
        injection.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOK_OWNER,
                "onKeyPress", "(Ljava/lang/Object;I)Z", false));
        injection.add(new JumpInsnNode(Opcodes.IFEQ, continueVanilla));
        injection.add(new InsnNode(Opcodes.ICONST_1));
        injection.add(new InsnNode(Opcodes.IRETURN));
        injection.add(continueVanilla);
        // Branch targets need an explicit frame; our code leaves the stack and
        // locals identical to method entry, so F_SAME is correct here.
        injection.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        keyPressed.instructions.insert(injection);

        // COMPUTE_MAXS only: the injected branch jumps to the original entry
        // frame, so existing stack-map frames remain valid. COMPUTE_FRAMES
        // would make ASM resolve game classes through its own loader.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        logger.info("Injected Hotwire H key into " + TARGET + ".keyPressed()");
        return writer.toByteArray();
    }
}
