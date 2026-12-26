plugins {
    id("miehex_revolution.minecraft")
}

architectury {
    common("fabric", "forge")
}

dependencies {
    implementation(libs.kotlin.stdlib)
    implementation(kotlin("reflect"))

    // We depend on fabric loader here to use the fabric @Environment annotations and get the mixin dependencies
    // Do NOT use other classes from fabric loader
    modImplementation(libs.fabric.loader)
    modImplementation(libs.paucal.common)
    modApi(libs.architectury)

    modApi(libs.hexcasting.common)

    modApi(libs.mielib.common) { isTransitive = false }
    modApi(libs.ideawork.common) { isTransitive = false }
    modCompileOnly(libs.inline.fabric) { isTransitive = false }
    modCompileOnly(libs.patchouli.fabric) { isTransitive = false }
    modCompileOnly(libs.immersiveCinematics.fabric) { isTransitive = false }
    // Keeps Loom-remapped ImmersiveCinematics on :common's testRuntimeClasspath without exporting to consumers
    modLocalRuntime(libs.immersiveCinematics.fabric) { isTransitive = false }

    modApi(libs.clothConfig.common)

    modApi(libs.hexparse.fabric)

    libs.mixinExtras.common.also {
        implementation(it)
        annotationProcessor(it)
    }

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlin.stdlib)
}

configurations.named("testCompileClasspath") {
    extendsFrom(configurations.getByName("compileClasspath"))
}

tasks.test {
    useJUnitPlatform()
}
