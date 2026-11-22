package dev.carbon.ingame;

import dev.carbon.api.CarbonLogger;
import dev.carbon.core.transform.ClassTransformer;
import dev.carbon.core.transform.TransformContext;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.Set;

/**
 * Installs the minimal modded-server configuration handshake (NeoForge and
 * Fabric API) into the vanilla client. Three small patches are enough:
 *
 * <ol>
 *   <li>{@code CustomPacketPayload.codec} gets Fiber's payload codecs appended,
 *       so inbound handshake payloads decode as typed objects and outbound
 *       payloads can be encoded without a ClassCastException.</li>
 *   <li>{@code ClientConfigurationPacketListenerImpl.handleCustomPayload} calls
 *       the bootstrap, which answers every handshake payload the server sends.</li>
 *   <li>{@code ClientCommonPacketListenerImpl.handlePing} suppresses Fabric's
 *       sentinel pong, which would otherwise make the server continue as if the
 *       client were vanilla. Bad Packets' sentinel pong is intentionally kept:
 *       it is the vanilla-compatible completion of its configuration task.</li>
 * </ol>
 */
public final class FiberHandshakeHook implements ClassTransformer {
    private static final String CODEC_OWNER = "net/minecraft/network/protocol/common/custom/CustomPacketPayload";
    private static final String CONFIG_OWNER = "net/minecraft/client/multiplayer/ClientConfigurationPacketListenerImpl";
    private static final String COMMON_OWNER = "net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl";
    private static final String RECIPE_OWNER = "net/minecraft/network/protocol/game/ClientboundUpdateRecipesPacket";
    private static final String COMMAND_OWNER = "net/minecraft/network/protocol/game/ClientboundCommandsPacket";
    private static final String REGISTRY_LOADER_OWNER = "net/minecraft/resources/RegistryDataLoader";
    private static final String TAG_COLLECTOR_OWNER = "net/minecraft/client/multiplayer/TagCollector";
    private static final String BOOTSTRAP = "dev/carbon/ingame/FiberHandshakeBootstrap";

    private static final String CODEC_DESC =
            "(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$FallbackProvider;"
                    + "Ljava/util/List;)Lnet/minecraft/network/codec/StreamCodec;";
    private static final String HANDLE_DESC =
            "(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V";
    private static final String PACKET_HANDLE_DESC =
            "(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V";
    private static final String DISCONNECT_DESC = "(Lnet/minecraft/network/DisconnectionDetails;)V";
    private static final String PING_DESC = "(Lnet/minecraft/network/protocol/common/ClientboundPingPacket;)V";
    private static final String KEEPALIVE_DESC =
            "(Lnet/minecraft/network/protocol/common/ClientboundKeepAlivePacket;)V";
    private static final String REGISTRY_DESC =
            "(Lnet/minecraft/network/protocol/configuration/ClientboundRegistryDataPacket;)V";
    private static final String TAGS_DESC =
            "(Lnet/minecraft/network/protocol/common/ClientboundUpdateTagsPacket;)V";
    private static final String FEATURES_DESC =
            "(Lnet/minecraft/network/protocol/configuration/ClientboundUpdateEnabledFeaturesPacket;)V";
    private static final String KNOWN_PACKS_DESC =
            "(Lnet/minecraft/network/protocol/configuration/ClientboundSelectKnownPacks;)V";
    private static final String FINISH_DESC =
            "(Lnet/minecraft/network/protocol/configuration/ClientboundFinishConfigurationPacket;)V";
    private static final String RESET_CHAT_DESC =
            "(Lnet/minecraft/network/protocol/configuration/ClientboundResetChatPacket;)V";
    private static final String SEND_DESC = "(Lnet/minecraft/network/protocol/Packet;)V";
    private static final String SHOULD_HANDLE_DESC = "(Lnet/minecraft/network/protocol/Packet;)Z";
    private static final String PACK_PUSH_DESC =
            "(Lnet/minecraft/network/protocol/common/ClientboundResourcePackPushPacket;)V";
    private static final String PACK_POP_DESC =
            "(Lnet/minecraft/network/protocol/common/ClientboundResourcePackPopPacket;)V";
    private static final String TRANSFER_DESC =
            "(Lnet/minecraft/network/protocol/common/ClientboundTransferPacket;)V";
    private static final String DISCONNECT_PACKET_DESC =
            "(Lnet/minecraft/network/protocol/common/ClientboundDisconnectPacket;)V";
    private static final String DEFERRED_FIELD = "deferredPackets";
    private static final String REGISTRY_LOAD_DESC =
            "(Lnet/minecraft/resources/RegistryDataLoader$LoadingFunction;"
                    + "Lnet/minecraft/core/RegistryAccess;"
                    + "Ljava/util/List;)Lnet/minecraft/core/RegistryAccess$Frozen;";
    private static final String APPLY_TAGS_DESC =
            "(Lnet/minecraft/core/RegistryAccess;Ljava/util/function/Predicate;)V";

    private final CarbonLogger logger;

    public FiberHandshakeHook(CarbonLogger logger) {
        this.logger = logger;
    }

    @Override
    public String id() {
        return "fiber-modded-handshake";
    }

    @Override
    public Set<String> targets() {
        return Set.of(CODEC_OWNER, CONFIG_OWNER, COMMON_OWNER, RECIPE_OWNER, COMMAND_OWNER,
                REGISTRY_LOADER_OWNER, TAG_COLLECTOR_OWNER);
    }

    @Override
    public byte[] transform(byte[] bytecode, TransformContext context) {
        ClassReader reader = new ClassReader(bytecode);
        ClassNode node = new ClassNode();
        reader.accept(node, 0);

        InsnList injection = new InsnList();
        if (CODEC_OWNER.equals(node.name)) {
            MethodNode method = find(node, "codec", CODEC_DESC);
            if (method == null) {
                logger.warn("CustomPacketPayload.codec not found — NeoForge handshake disabled");
                return bytecode;
            }
            // Replace the immutable codec list with a mutable copy that includes ours.
            injection.add(new VarInsnNode(Opcodes.ALOAD, 1));
            injection.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                    "withCodecs", "(Ljava/util/List;)Ljava/util/List;", false));
            injection.add(new VarInsnNode(Opcodes.ASTORE, 1));
            method.instructions.insert(injection);
            logger.info("Registered Fiber custom-payload codecs for NeoForge handshake");
        } else if (COMMON_OWNER.equals(node.name)) {
            MethodNode method = find(node, "handleCustomPayload", PACKET_HANDLE_DESC);
            if (method == null) {
                logger.warn("Common payload handler not found — custom payload logging disabled");
                return bytecode;
            }
            injection.add(new VarInsnNode(Opcodes.ALOAD, 1));
            injection.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                    "onCustomPayloadPacket",
                    "(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V",
                    false));
            method.instructions.insert(injection);
            logger.info("Injected custom payload logging into common payload handler");

            MethodNode ping = find(node, "handlePing", PING_DESC);
            if (ping != null) {
                InsnList skipPong = new InsnList();
                LabelNode continueVanilla = new LabelNode();
                skipPong.add(new VarInsnNode(Opcodes.ALOAD, 1));
                skipPong.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                        "shouldIgnorePing",
                        "(Lnet/minecraft/network/protocol/common/ClientboundPingPacket;)Z", false));
                skipPong.add(new JumpInsnNode(Opcodes.IFEQ, continueVanilla));
                skipPong.add(new InsnNode(Opcodes.RETURN));
                skipPong.add(continueVanilla);
                // The branch target needs an explicit frame; COMPUTE_MAXS alone
                // does not rebuild stack maps for injected control flow.
                skipPong.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
                ping.instructions.insert(skipPong);
                logger.info("Injected Bad Packets sentinel-pong suppression");
            } else {
                logger.warn("ClientCommonPacketListenerImpl.handlePing not found — Bad Packets task race remains");
            }
            traceArgument(ping, "Inbound ping");
            traceArgument(find(node, "handleKeepAlive", KEEPALIVE_DESC), "Inbound keepalive");
            traceArgument(find(node, "shouldHandleMessage", SHOULD_HANDLE_DESC), "Inbound packet");
            traceDeferred(find(node, "sendDeferredPackets", "()V"));

            MethodNode disconnect = find(node, "onDisconnect", DISCONNECT_DESC);
            if (disconnect != null) {
                InsnList retry = new InsnList();
                retry.add(new VarInsnNode(Opcodes.ALOAD, 0));
                retry.add(new VarInsnNode(Opcodes.ALOAD, 1));
                retry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                        "onDisconnect",
                        "(Lnet/minecraft/client/multiplayer/ClientCommonPacketListenerImpl;"
                                + "Lnet/minecraft/network/DisconnectionDetails;)V",
                        false));
                disconnect.instructions.insert(retry);
                logger.info("Injected quick-play reconnect on early disconnect");
            }

            MethodNode send = find(node, "send", SEND_DESC);
            if (send != null) {
                InsnList outbound = new InsnList();
                outbound.add(new VarInsnNode(Opcodes.ALOAD, 1));
                outbound.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                        "tracePacket", "(Ljava/lang/Object;)V", false));
                send.instructions.insert(outbound);
                logger.info("Injected outbound packet trace");
            }

            trace(node, "handleResourcePackPush", PACK_PUSH_DESC, "Configuration stage: resource pack push");
            trace(node, "handleResourcePackPop", PACK_POP_DESC, "Configuration stage: resource pack pop");
            trace(node, "handleTransfer", TRANSFER_DESC, "Configuration stage: transfer");
            trace(node, "handleDisconnect", DISCONNECT_PACKET_DESC, "Configuration stage: disconnect packet");
        } else if (CONFIG_OWNER.equals(node.name)) {
            MethodNode method = find(node, "handleCustomPayload", HANDLE_DESC);
            if (method == null) {
                logger.warn("Configuration payload handler not found — NeoForge handshake disabled");
                return bytecode;
            }
            injection.add(new VarInsnNode(Opcodes.ALOAD, 1));
            injection.add(new VarInsnNode(Opcodes.ALOAD, 0));
            injection.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                    "onCustomPayload",
                    "(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;"
                            + "Lnet/minecraft/client/multiplayer/ClientCommonPacketListenerImpl;)V",
                    false));
            method.instructions.insert(injection);
            logger.info("Injected NeoForge handshake replies into configuration payload handler");

            // Diagnostic trace: CONFIGURATION has no per-packet log for vanilla
            // packets, so record the stages that decide whether the server can
            // move on to JoinWorldTask.
            trace(node, "handleRegistryData", REGISTRY_DESC, "Configuration stage: registry data");
            trace(node, "handleUpdateTags", TAGS_DESC, "Configuration stage: tags");
            trace(node, "handleEnabledFeatures", FEATURES_DESC, "Configuration stage: enabled features");
            trace(node, "handleSelectKnownPacks", KNOWN_PACKS_DESC, "Configuration stage: known packs");
            trace(node, "handleResetChat", RESET_CHAT_DESC, "Configuration stage: reset chat");
            trace(node, "handleConfigurationFinished", FINISH_DESC, "Configuration stage: FINISH");
        } else if (RECIPE_OWNER.equals(node.name)) {
            if (!installOptionalCodec(node, RECIPE_OWNER, "installRecipeCodec")) return bytecode;
        } else if (COMMAND_OWNER.equals(node.name)) {
            if (!installOptionalCodec(node, COMMAND_OWNER, "installCommandCodec")) return bytecode;
        } else if (REGISTRY_LOADER_OWNER.equals(node.name)) {
            installRegistryErrorTolerance(node);
        } else if (TAG_COLLECTOR_OWNER.equals(node.name)) {
            installTagFilter(node);
        }

        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private void installTagFilter(ClassNode node) {
        MethodNode apply = find(node, "applyTags", APPLY_TAGS_DESC);
        if (apply == null) {
            logger.warn("TagCollector.applyTags not found — modded tag groups remain fatal");
            return;
        }
        InsnList sanitize = new InsnList();
        sanitize.add(new VarInsnNode(Opcodes.ALOAD, 0));
        sanitize.add(new FieldInsnNode(Opcodes.GETFIELD, TAG_COLLECTOR_OWNER, "tags", "Ljava/util/Map;"));
        sanitize.add(new VarInsnNode(Opcodes.ALOAD, 1));
        sanitize.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                "sanitizeTags", "(Ljava/util/Map;Lnet/minecraft/core/RegistryAccess;)V", false));
        apply.instructions.insert(sanitize);
        logger.info("Installed tolerant modded tag loading");
    }

    private void installRegistryErrorTolerance(ClassNode node) {
        MethodNode load = find(node, "load", REGISTRY_LOAD_DESC);
        if (load == null) {
            logger.warn("RegistryDataLoader.load not found — strict modded registry errors remain");
            return;
        }
        for (AbstractInsnNode insn : load.instructions) {
            if (insn instanceof MethodInsnNode call
                    && call.getOpcode() == Opcodes.INVOKEINTERFACE
                    && "java/util/Map".equals(call.owner)
                    && "isEmpty".equals(call.name)
                    && "()Z".equals(call.desc)) {
                InsnList sanitize = new InsnList();
                sanitize.add(new VarInsnNode(Opcodes.ALOAD, 3));
                sanitize.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                        "sanitizeRegistryErrors", "(Ljava/util/Map;)V", false));
                load.instructions.insertBefore(insn, sanitize);
                logger.info("Installed tolerant modded registry loading");
                return;
            }
        }
        logger.warn("Registry error check not found — strict modded registry errors remain");
    }

    private boolean installOptionalCodec(ClassNode node, String owner, String bootstrapMethod) {
        MethodNode clinit = find(node, "<clinit>", "()V");
        FieldInsnNode putCodec = null;
        if (clinit != null) {
            for (AbstractInsnNode insn : clinit.instructions) {
                if (insn instanceof FieldInsnNode field
                        && field.getOpcode() == Opcodes.PUTSTATIC
                        && owner.equals(field.owner)
                        && "STREAM_CODEC".equals(field.name)) {
                    putCodec = field;
                    break;
                }
            }
        }
        if (putCodec == null) {
            logger.warn("Optional codec not found in " + owner + " — strict decoding remains");
            return false;
        }
        clinit.instructions.insertBefore(putCodec, new MethodInsnNode(Opcodes.INVOKESTATIC,
                BOOTSTRAP, bootstrapMethod,
                "(Lnet/minecraft/network/codec/StreamCodec;)Lnet/minecraft/network/codec/StreamCodec;",
                false));
        logger.info("Installed optional codec in " + owner);
        return true;
    }

    private static void trace(ClassNode node, String name, String desc, String message) {
        MethodNode method = find(node, name, desc);
        if (method == null) return;
        InsnList trace = new InsnList();
        trace.add(new LdcInsnNode(message));
        trace.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                "trace", "(Ljava/lang/String;)V", false));
        method.instructions.insert(trace);
    }

    private static void traceArgument(MethodNode method, String message) {
        if (method == null) return;
        InsnList trace = new InsnList();
        trace.add(new LdcInsnNode(message));
        trace.add(new VarInsnNode(Opcodes.ALOAD, 1));
        trace.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                "traceInbound", "(Ljava/lang/String;Ljava/lang/Object;)V", false));
        method.instructions.insert(trace);
    }

    private static void traceDeferred(MethodNode method) {
        if (method == null) return;
        InsnList trace = new InsnList();
        trace.add(new VarInsnNode(Opcodes.ALOAD, 0));
        trace.add(new FieldInsnNode(Opcodes.GETFIELD, COMMON_OWNER, DEFERRED_FIELD, "Ljava/util/List;"));
        trace.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BOOTSTRAP,
                "traceDeferred", "(Ljava/util/List;)V", false));
        method.instructions.insert(trace);
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        return node.methods.stream()
                .filter(method -> method.name.equals(name) && method.desc.equals(desc))
                .findFirst().orElse(null);
    }
}
