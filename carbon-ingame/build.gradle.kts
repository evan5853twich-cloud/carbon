val gameJar = providers.fileContents(
    layout.projectDirectory.file("../.tools/mc/carbon-game-jar.path")
).asText.orNull?.trim()

dependencies {
    compileOnly(files(gameJar))
    compileOnly(files("/tmp/opencode/carbon-game/libs/com/mojang/brigadier/1.3.10/brigadier-1.3.10.jar"))
    compileOnly(files(
        "/tmp/opencode/carbon-game/libs/io/netty/netty-buffer/4.1.97.Final/netty-buffer-4.1.97.Final.jar",
        "/tmp/opencode/carbon-game/libs/io/netty/netty-common/4.1.97.Final/netty-common-4.1.97.Final.jar"))
    implementation(project(":carbon-api"))
    implementation(project(":carbon-core"))
    implementation(project(":carbon-fiber"))
    implementation("org.ow2.asm:asm:9.7.1")
    implementation("org.ow2.asm:asm-tree:9.7.1")
}
