package dev.carbon.ingame;

import dev.carbon.api.CarbonLogger;
import dev.carbon.fiber.FiberEngine;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Reflection-only bridge called from injected bytecode in Minecraft's title
 * screen. Lives on Carbon's classloader (parent of the game loader) so it can
 * see both {@link FiberEngine} and, reflectively, Minecraft classes.
 */
public final class FiberScreenBootstrap {
    private static final CarbonLogger LOG = CarbonLogger.of("Fiber/UI");

    private FiberScreenBootstrap() {}

    /**
     * Called by the transformer every time the title screen rebuilds its
     * widgets, so the Fiber button is always restored after a resize.
     * Takes no arguments because the verifier has chopped locals at the
     * end of TitleScreen.init(); the active screen is resolved via Minecraft.
     */
    public static void addFiberButton() {
        try {
            ClassLoader game = gameLoader();
            Class<?> minecraftClass = Class.forName("net.minecraft.client.Minecraft", true, game);
            java.lang.reflect.Field instanceField = minecraftClass.getDeclaredField("instance");
            instanceField.setAccessible(true);
            Object minecraft = instanceField.get(null);
            Object titleScreen = minecraftClass.getField("screen").get(minecraft);
            if (titleScreen == null) return;

            Class<?> buttonClass = Class.forName(
                    "net.minecraft.client.gui.components.Button", true, game);
            Class<?> builderClass = Class.forName(
                    "net.minecraft.client.gui.components.Button$Builder", true, game);
            Class<?> componentClass = Class.forName(
                    "net.minecraft.network.chat.Component", true, game);
            Class<?> screenClass = Class.forName(
                    "net.minecraft.client.gui.screens.Screen", true, game);

            Object text = componentClass.getMethod("literal", String.class)
                    .invoke(null, "Carbon");

            // Button.builder(Component, onPress) — onPress is a functional interface.
            Class<?> onPress = Class.forName(
                    "net.minecraft.client.gui.components.Button$OnPress", true, game);
            Object press = java.lang.reflect.Proxy.newProxyInstance(game,
                    new Class<?>[]{onPress}, (proxy, method, args) -> {
                        if (method.getName().equals("onPress")) openScreen(titleScreen);
                        return null;
                    });

            Object builder = buttonClass.getMethod("builder", componentClass, onPress)
                    .invoke(null, text, press);
            builderClass.getMethod("pos", int.class, int.class).invoke(builder, 10, 10);
            builderClass.getMethod("size", int.class, int.class).invoke(builder, 100, 20);
            Object button = builderClass.getMethod("build").invoke(builder);

            Class<?> listener = Class.forName(
                    "net.minecraft.client.gui.components.events.GuiEventListener", true, game);
            Method addWidget = screenClass.getDeclaredMethod("addRenderableWidget", listener);
            addWidget.setAccessible(true);
            addWidget.invoke(titleScreen, button);
            LOG.info("Carbon menu button added to the title screen");
        } catch (Throwable failure) {
            LOG.warn("Could not add Carbon title-screen button: " + failure);
        }
    }

    /** The launcher installs the game loader as the context loader before handoff. */
    private static ClassLoader gameLoader() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        return loader != null ? loader : FiberScreenBootstrap.class.getClassLoader();
    }

    /** Invoked from Screen.keyPressed; returns true when the H key was consumed. */
    public static boolean onKeyPress(Object screen, int keyCode) {
        if (keyCode != 72) return false; // GLFW_KEY_H
        if (screen == null) return false;
        try {
            ClassLoader game = screen.getClass().getClassLoader();
            // Never steal the key while the player is typing in a text field.
            Class<?> screenClass = Class.forName(
                    "net.minecraft.client.gui.screens.Screen", true, game);
            Object focused = screenClass.getMethod("getFocused").invoke(screen);
            if (focused != null) {
                String name = focused.getClass().getName();
                if (name.contains("EditBox") || name.contains("TextField")) return false;
            }
            openScreen(screen);
            return true;
        } catch (Throwable failure) {
            LOG.warn("Could not handle Carbon menu key: " + failure);
            return false;
        }
    }

    private static void openScreen(Object currentScreen) {
        try {
            ClassLoader game = currentScreen.getClass().getClassLoader();
            Class<?> minecraftClass = Class.forName("net.minecraft.client.Minecraft", true, game);
            Field instanceField = minecraftClass.getDeclaredField("instance");
            instanceField.setAccessible(true);
            Object minecraft = instanceField.get(null);

            Class<?> screenClass = Class.forName("dev.carbon.ingame.FiberListScreen", true, game);
            Constructor<?> constructor = screenClass.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object screen = constructor.newInstance();
            invokeFiberInit(screen, game);

            Method setScreen = minecraftClass.getMethod("setScreen",
                    Class.forName("net.minecraft.client.gui.screens.Screen", true, game));
            setScreen.invoke(minecraft, screen);
        } catch (Throwable failure) {
            LOG.warn("Could not open Carbon menu: " + failure);
            Throwable cause = failure;
            while (cause.getCause() != null) cause = cause.getCause();
            cause.printStackTrace();
        }
    }

    private static void invokeFiberInit(Object screen, ClassLoader game) throws Exception {
        Method init = screen.getClass().getMethod("initFromService");
        init.setAccessible(true);
        init.invoke(screen);
    }
}
