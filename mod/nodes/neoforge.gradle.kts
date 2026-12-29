// NeoForge node buildscript (mojmap). The shared client source lives in mod/src/ (Stonecutter
// processes it with fabric=false -> the //? if !fabric mojmap branches) + common/. Loader entry
// points for the OTHER loaders are excluded.
plugins {
    id("net.neoforged.moddev") version "2.0.150"
}

base { archivesName = "etmc-neoforge-${stonecutter.current.version}" }

val javaVersion = (property("java_version") as String).toInt()

repositories {
    mavenCentral()
}

sourceSets {
    named("main") {
        java {
            srcDir(rootProject.file("common/src/main/java"))
            // This is the NeoForge node: drop the Fabric (EtmcClient, EtmcModMenu) + Forge entry points.
            exclude("**/EtmcClient.java", "**/EtmcModMenu.java", "**/forge/**")
        }
        resources {
            srcDir(rootProject.file("common/src/main/resources"))
            srcDir(rootProject.file("mod/src/neoforge/resources"))
        }
    }
}

// CI's launch test (-Petmc.launchProbe=true): see nodes/launch-probe.gradle.
apply(from = rootProject.file("mod/nodes/launch-probe.gradle"))
val launchProbeResult = extra["launchProbeResult"] as String?

neoForge {
    version = property("deps.neoforge") as String
    runs {
        create("client") {
            client()
            if (launchProbeResult != null) systemProperty("etmc.launchProbe", launchProbeResult)
        }
    }
    mods {
        create("etmc") { sourceSet(sourceSets["main"]) }
    }
}

dependencies {
    // FFM is used on Java 21+, so JNA is compile-only here (not bundled).
    compileOnly("net.java.dev.jna:jna:${property("jna_version")}")
    // Lombok generates the accessors; compile-time only, so nothing lands in the jar.
    compileOnly("org.projectlombok:lombok:${property("lombok_version")}")
    annotationProcessor("org.projectlombok:lombok:${property("lombok_version")}")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = javaVersion
    options.encoding = "UTF-8"
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(javaVersion) }
}

tasks.processResources {
    // Mixin compatibilityLevel must not exceed the runtime Java (see fabric build); match the toolchain.
    val mixinCompat = if (javaVersion <= 17) "JAVA_17" else "JAVA_21"
    // mods.toml version ranges are per node: pin Minecraft to this node's exact version, and floor the
    // NeoForge dependency at the version this node builds against (a single hardcoded range only fit the
    // original 1.21.10 target and rejected every other node — incl. 26.2 — at load).
    val minecraftRange = "[${project.property("deps.minecraft")}]"
    val neoforgeRange = "[${project.property("deps.neoforge")},)"
    inputs.property("version", project.version)
    inputs.property("compatibility_level", mixinCompat)
    inputs.property("minecraft_range", minecraftRange)
    inputs.property("neoforge_range", neoforgeRange)
    // NeoForge read META-INF/mods.toml until 20.5 renamed it to neoforge.mods.toml; under the new name
    // the 1.20.4 loader never saw etmc at all (CI's launch test caught it). The contents are the same.
    val neoforgeVer = project.property("deps.neoforge") as String
    val tomlName = if (neoforgeVer.startsWith("20.4.")) "mods.toml" else "neoforge.mods.toml"
    // NeoForge 26.3 deprecated logoFile in favour of iconFile/bannerFile; in dev, logoFile triggers a
    // warning screen (which also hits an NPE in 26.4.0.2-beta). Older NeoForge only reads logoFile.
    val mcParts = (project.property("deps.minecraft") as String).split(".").mapNotNull { it.toIntOrNull() }
    val mcMajor = mcParts.getOrElse(0) { 0 }
    val mcMinor = mcParts.getOrElse(1) { 0 }
    val logoKey = if (mcMajor > 26 || (mcMajor == 26 && mcMinor >= 3)) "iconFile" else "logoFile"
    inputs.property("toml_name", tomlName)
    inputs.property("logo_key", logoKey)
    filesMatching("META-INF/neoforge.mods.toml") {
        expand("version" to project.version, "minecraft_range" to minecraftRange,
                "neoforge_range" to neoforgeRange, "logo_key" to logoKey)
        name = tomlName
    }
    filesMatching("etmc.mixins.json") {
        expand("compatibility_level" to mixinCompat)
    }
}
