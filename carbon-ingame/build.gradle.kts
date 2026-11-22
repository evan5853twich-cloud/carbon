/**
 * carbon-ingame compiles against Mojang-named Minecraft classes. Instead of
 * requiring a jar left in /tmp, the build prepares that jar from official
 * Mojang files into build/prepared-game using the shared installer module.
 */
val minecraftVersion = "1.21.1"
val preparedGame = layout.buildDirectory.dir("prepared-game")
val preparedGameJar = preparedGame.map { it.file("versions/$minecraftVersion/$minecraftVersion-named.jar") }

val installerRuntime by configurations.creating

repositories {
    // Mojang's library repository hosts brigadier and the LWJGL/native jars.
    maven { url = uri("https://libraries.minecraft.net/") }
}

dependencies {
    installerRuntime(project(":minecraft-installer"))

    // Compile-only helpers used by the handshake code. These come from Maven
    // Central, not a developer's local game folder.
    compileOnly("com.mojang:brigadier:1.3.10")
    compileOnly("io.netty:netty-buffer:4.1.97.Final")
    compileOnly("io.netty:netty-common:4.1.97.Final")

    implementation(project(":carbon-api"))
    implementation(project(":carbon-core"))
    implementation(project(":carbon-fiber"))
    implementation("org.ow2.asm:asm:9.7.1")
    implementation("org.ow2.asm:asm-tree:9.7.1")
}

val prepareGame by tasks.registering(JavaExec::class) {
    group = "build setup"
    description = "Downloads and remaps the official Minecraft client for compileOnly."
    classpath = installerRuntime
    mainClass.set("dev.carbon.installer.MinecraftInstaller")
    args(minecraftVersion, preparedGame.get().asFile.absolutePath)
    inputs.property("minecraftVersion", minecraftVersion)
    outputs.dir(preparedGame)
}

dependencies {
    compileOnly(files(preparedGameJar))
}

tasks.named<JavaCompile>("compileJava") {
    dependsOn(prepareGame)
}
