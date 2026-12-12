plugins {
    application
}

dependencies {
    implementation("com.formdev:flatlaf:3.8")

    implementation(project(":carbon-api"))
    implementation(project(":carbon-core"))
    implementation(project(":carbon-fiber"))
    implementation(project(":carbon-auth"))
    implementation(project(":minecraft-installer"))
    implementation(project(":carbon-ingame"))
    implementation(project(":carbon-compat-fabric"))
    implementation(project(":carbon-compat-neoforge"))
    implementation(project(":versions:common"))
    implementation(project(":versions:v1_20_1"))
    implementation(project(":versions:v1_21_1"))
    implementation(project(":versions:v1_21_11"))
}

application {
    mainClass.set("dev.carbon.launcher.CarbonLauncher")
}
