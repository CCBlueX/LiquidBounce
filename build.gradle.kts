/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2025 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */

import com.github.gradle.node.npm.task.NpmTask
import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask
import groovy.json.JsonOutput
import java.time.Duration
import org.gradle.api.tasks.PathSensitivity
import org.gradle.jvm.tasks.Jar
import org.jetbrains.dokka.gradle.workers.ProcessIsolation
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.fabric.loom)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.gradleGitProperties)
    alias(libs.plugins.detekt)
    alias(libs.plugins.nodeGradle)
    alias(libs.plugins.dokka)
    `maven-publish`
}

base {
    archivesName = project.property("archives_base_name") as String
    version = project.property("mod_version") as String
    group = project.property("maven_group") as String
}

dokka {
    // Dokka Generator runs in its own worker process, so org.gradle.jvmargs does not apply here.
    (dokkaGeneratorIsolation.get() as ProcessIsolation).maxHeapSize = "4g"
}

/** Includes dependency recursively in the JAR file */
val jij = configurations.create("jij")

jij.excludeProvidedLibs()

val hotwire = configurations.create("hotwire") {
    isTransitive = false
}

val hotwireApi = tasks.register<Sync>("hotwireApi") {
    from(zipTree(hotwire.singleFile)) {
        include("META-INF/jars/hotwire-core.jar")
        eachFile { path = name }
    }
    includeEmptyDirs = false
    into(layout.buildDirectory.dir("hotwire"))
}

allprojects {
    repositories {
        mavenCentral()
        mavenLocal()
        maven {
            name = "CCBlueX Releases"
            url = uri("https://maven.ccbluex.net/releases")
        }
        maven {
            name = "CCBlueX Snapshots"
            url = uri("https://maven.ccbluex.net/snapshots")
        }
        maven {
            name = "Fabric"
            url = uri("https://maven.fabricmc.net/")
        }
        maven {
            name = "Jitpack"
            url = uri("https://jitpack.io")
        }
        maven {
            name = "ViaVersion"
            url = uri("https://repo.viaversion.com/")
        }
        maven {
            name = "modrinth"
            url = uri("https://api.modrinth.com/maven")
        }
        maven {
            name = "OpenCollab Snapshots"
            url = uri("https://repo.opencollab.dev/maven-snapshots/")
        }
        maven {
            name = "Lenni0451"
            url = uri("https://maven.lenni0451.net/everything")
        }
        maven {
            url = uri("https://maven.shedaniel.me/")
        }
    }
}

loom {
    accessWidenerPath = file("src/main/resources/liquidbounce.accesswidener")
}

// Client game tests: `src/gametest` is a separate source set/mod, never part of the main jar.
// Run with `./gradlew runClientGameTest`. Headless, SDL needs EGL, since Xvfb has no sRGB GLX visual:
// `SDL_VIDEO_FORCE_EGL=1 xvfb-run -a -s "-screen 0 1280x720x24" ./gradlew runClientGameTest`
// `-PgameTestNavigation=false` skips the slow navigation tests. The client starts without the browser, theme, deep
// learning, LiquidChat, Discord and API requests, which none of its tests need; `-PgameTestFull` starts them too.
//
// A test's class says where it plays. `ServerGameTest`s play on the game test server (https://github.com/CCBlueX/gametest)
// with GAMETEST_API_TOKEN, or on a server of one's own at GAMETEST_SERVER_ADDRESS, against the anticheat in
// GAMETEST_SERVER_ANTICHEAT. Without it, `SingleplayerGameTest`s play on the integrated server and `ClientGameTest`s
// need no world.
// `-PgameTestServerOnly=Harness,Sprint` runs only those tests.
fabricApi {
    configureTests {
        createSourceSet = true
        modId = "liquidbounce-gametest"
        // LiquidBounce is client-only; server game tests would otherwise be wired into `check`.
        enableGameTests = false
        eula = true
    }
}

// What LiquidBounce adds to the game test harness is a source set and mod of its own, so it cannot lean on the
// client's tests. Add-ons test with it as well: it is published as `net.ccbluex:liquidbounce-gametest`.
val gametestHarness: SourceSet = sourceSets.create("gametestHarness") {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

// `-PgameTestSchematics=<dir>` runs the client with Litematica, and AutoBuild's schematic test builds every
// .litematic file in that directory
val gameTestSchematics: String? = providers.gradleProperty("gameTestSchematics").orNull

dependencies {
    "gametestHarnessImplementation"(libs.gametest.harness)
    "gametestImplementation"(libs.gametest.harness)
    "gametestCompileOnly"(libs.litematica)
    "gametestCompileOnly"(libs.malilib)
    if (gameTestSchematics != null) {
        "gametestRuntimeOnly"(libs.litematica)
        "gametestRuntimeOnly"(libs.malilib)
    }
}

configurations.named(gametestHarness.compileClasspathConfigurationName) {
    extendsFrom(configurations.compileClasspath.get())
}
configurations.named(gametestHarness.runtimeClasspathConfigurationName) {
    extendsFrom(configurations.runtimeClasspath.get())
}

sourceSets.named("gametest") {
    compileClasspath += gametestHarness.output
    runtimeClasspath += gametestHarness.output
}

loom.mods.register("liquidbounce-gametest-harness") {
    sourceSet(gametestHarness)
}

tasks.named<ProcessResources>(gametestHarness.processResourcesTaskName) {
    val modVersion = providers.gradleProperty("mod_version")
    inputs.property("version", modVersion)

    filesMatching("fabric.mod.json") {
        expand("version" to modVersion.get())
    }
}

// JCEF and the deep learning engine outlive the run directory, which is wiped before every run
val gameTestLibraries = gradle.gradleUserHomeDir.resolve("liquidbounce-gametest")

loom.runs.named("clientGameTest") {
    // Keeps the vanilla screens the test API waits for while -PgameTestFull starts the theme
    systemProperties.put("net.ccbluex.liquidbounce.ui.basicMode", "true")
    systemProperties.put("net.ccbluex.liquidbounce.browser.libraries", gameTestLibraries.resolve("mcef").path)
    systemProperties.put("net.ccbluex.liquidbounce.deeplearning.engines", gameTestLibraries.resolve("djl").path)
    systemProperties.put(
        "net.ccbluex.liquidbounce.gametest.navigation",
        providers.gradleProperty("gameTestNavigation").getOrElse("true"),
    )
    providers.gradleProperty("gameTestServerOnly").orNull?.let {
        systemProperties.put("gametest.only", it)
    }
    gameTestSchematics?.let {
        systemProperties.put("net.ccbluex.liquidbounce.gametest.schematics", file(it).absolutePath)
    }
    // Add-on test runs set none of these and keep the browser and theme
    if (!providers.gradleProperty("gameTestFull").map { it != "false" }.getOrElse(false)) {
        for (part in listOf("browser", "interop", "deeplearning", "chat", "api", "discord")) {
            systemProperties.put("net.ccbluex.liquidbounce.$part.skip", "true")
        }
    }
}

tasks.named("runClientGameTest") {
    // A game that cannot start may wait on an error dialog forever. The server tests wait up to two minutes for
    // a game test server that is restarting, and up to three for a free session. Building schematics takes longer.
    timeout = Duration.ofMinutes(if (gameTestSchematics != null) 120 else 30)
}

dependencies {
    // Minecraft
    minecraft(libs.minecraft)

    // Fabric
    api(libs.fabric.loader)
    api(libs.fabric.api)
    api(libs.fabric.kotlin)

    // Mods the client only needs while developing. They must not reach the published POM - no add-on
    // declares the Modrinth or ViaVersion repository - so they are compileOnly + localRuntime rather
    // than api + runtimeOnly.

    // Mod menu
    compileOnly(libs.modmenu)
    localRuntime(libs.modmenu)

    // Recommended mods (on IDE)
    compileOnly(libs.sodium)
    compileOnly(libs.lithium)
    localRuntime(libs.sodium)
    localRuntime(libs.lithium)
    localRuntime(libs.immediatelyFast)
    localRuntime(libs.iris)

    // ViaFabricPlus
    compileOnly(libs.vfp.api)
    localRuntime(libs.vfp)

    // Exploit Preventer
    compileOnly(libs.exploitPreventer.api)
    localRuntime(libs.exploitPreventer)

    compileOnly(libs.modloader.api)
    hotwire(libs.hotwire)
    compileOnly(files(hotwireApi.map { it.destinationDir.resolve("hotwire-core.jar") }))

    // Minecraft account authentication (Microsoft/Xbox Live/XSTS token chain)
    jij(libs.minecraftauth)

    // LiquidChat protocol client
    jij(libs.axochat.client)

    // TheAltening alt service
    jij(libs.thealtening)

    // Mojang REST APIs
    jij(libs.bundles.retrofit)

    // LWJGL EGL
    jij(libs.lwjgl.egl)

    // Chromium, through the bundled CEF add-on. It depends on the client, so it stays out of the published POM and
    // brings nothing along.
    include(libs.liquidbounce.cef)
    localRuntime(libs.liquidbounce.cef) { isTransitive = false }

    // Minecraft Agent: player simulation and navigation. Its types are part of the client's API, so add-ons get it
    // through the POM.
    api(libs.bundles.minecraft.agent)
    include(libs.bundles.minecraft.agent)

    // Ktor Server
    jij(libs.ktor.server.core)
    jij(libs.ktor.server.cio)
    jij(libs.ktor.server.websockets)
    jij(libs.ktor.server.sse)
    jij(libs.ktor.server.cors)
    jij(libs.ktor.server.compression)
    jij(libs.ktor.server.content.negotiation)
    jij(libs.ktor.server.status.pages)
    jij(libs.ktor.serialization.gson)

    // Machine Learning
    jij(libs.djl.api)
    jij(libs.djl.pytorch)

    // HTTP library
    jij(libs.bundles.okhttp)

    // SOCKS5 & HTTP Proxy Support
    jij(libs.netty.handler.proxy)

    // Update Checker
    jij(libs.semver4j)

    // Name Protect
    jij(libs.ahocorasick)

    // External utils
    compileOnlyApi(libs.fastutil4k.extensionsOnly)
    jij(libs.fastutil4k.moreCollections)
    jij(libs.discord.ipc)

    // Test libraries
    testImplementation(kotlin("test"))
    testImplementation(libs.fabric.loader.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

addResolvedDependencies(jij, "compileOnly", "include", "api")

tasks.processResources {
    dependsOn("buildTheme")

    from("src-theme/dist") {
        into("resources/liquidbounce/themes/liquidbounce")
    }

    val modVersion = providers.gradleProperty("mod_version")
    val modEdition = providers.gradleProperty("mod_edition")
    val minecraftVersion = providers.gradleProperty("mod_mc_version")
    val fabricVersion = libs.versions.fabric.api
    val loaderVersion = libs.versions.fabric.loader
    val minLoaderVersion = libs.versions.fabric.loaderMin
    val fabricKotlinVersion = libs.versions.fabric.kotlin
    val viafabricplusVersion = libs.versions.viafabricplus
    val isGitHubCi = providers.environmentVariable("GITHUB_ACTIONS")
        .map { it.toBoolean() }
        .orElse(false)

    val contributorsJson by lazy {
        if (!isGitHubCi.get()) {
            logger.lifecycle("Skipping contributor fetch outside GitHub CI")
            "[]"
        } else {
            val contributors = getContributors("CCBlueX", "LiquidBounce")
            logger.lifecycle("Fetched ${contributors.size} contributors on GitHub CI")
            JsonOutput.prettyPrint(JsonOutput.toJson(contributors))
        }
    }
    val contributors = provider { contributorsJson }

    inputs.property("version", modVersion)
    inputs.property("edition", modEdition)
    inputs.property("minecraft_version", minecraftVersion)
    inputs.property("fabric_version", fabricVersion)
    inputs.property("loader_version", loaderVersion)
    inputs.property("min_loader_version", minLoaderVersion)
    inputs.property("fabric_kotlin_version", fabricKotlinVersion)
    inputs.property("viafabricplus_version", viafabricplusVersion)
    inputs.property("contributors", contributors)

    filesMatching("fabric.mod.json") {
        expand(
            mapOf(
                "version" to modVersion.get(),
                "edition" to modEdition.get(),
                "minecraft_version" to minecraftVersion.get(),
                "fabric_version" to fabricVersion.get(),
                "loader_version" to loaderVersion.get(),
                "min_loader_version" to minLoaderVersion.get(),
                "contributors" to contributors.get(),
                "fabric_kotlin_version" to fabricKotlinVersion.get(),
                "viafabricplus_version" to viafabricplusVersion.get()
            )
        )
    }
}

// The following code will include the theme into the build

// The plugin uses global tools when download=false, so include their actual versions in the cache key.
val nodeVersion = providers.exec {
    commandLine("node", "--version")
}.standardOutput.asText.map(String::trim)
val npmVersion = providers.exec {
    // On Windows, CreateProcess cannot launch bare "npm" (a .cmd shim); node-gradle uses npm.cmd as well.
    val npmExecutable = if (System.getProperty("os.name").lowercase().contains("windows")) "npm.cmd" else "npm"
    commandLine(npmExecutable, "--version")
}.standardOutput.asText.map(String::trim)

tasks.register<NpmTask>("npmInstallTheme") {
    description = "Installs the locked dependencies for the web theme"
    workingDir = file("src-theme")
    args.set(listOf("ci"))

    inputs.files("src-theme/package.json", "src-theme/package-lock.json")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir("src-theme/node_modules")
}

tasks.register<NpmTask>("buildTheme") {
    description = "Builds the distributable web theme assets"
    dependsOn("npmInstallTheme")
    workingDir = file("src-theme")
    args.set(listOf("run", "build"))

    inputs.property("nodeVersion", nodeVersion)
    inputs.property("npmVersion", npmVersion)
    inputs.files(
        "src-theme/package.json",
        "src-theme/package-lock.json",
        "src-theme/index.html",
        "src-theme/svelte.config.js",
        "src-theme/tsconfig.json",
        "src-theme/tsconfig.node.json",
        "src-theme/vite.config.ts",
    ).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("src-theme/src").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("src-theme/public").withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir("src-theme/dist")
    outputs.cacheIf("Theme output is reproducible for locked dependencies and tool versions") { true }
}

// ensure that the encoding is set to UTF-8, no matter what the system default is
// this fixes some edge cases with special characters not displaying correctly
// see http://yodaconditions.net/blog/fix-for-java-file-encoding-problems-with-gradle.html
tasks.withType<JavaCompile>().configureEach {
    // ensure that the encoding is set to UTF-8, no matter what the system default is
    // this fixes some edge cases with special characters not displaying correctly
    // see http://yodaconditions.net/blog/fix-for-java-file-encoding-problems-with-gradle.html
    // If Javadoc is generated, this must be specified in that task too.
    options.encoding = "UTF-8"

    options.release = libs.versions.jdk.get().toInt()
}

tasks.test {
    useJUnitPlatform()
    // Prevent macOS AWT from starting a native window session during font tests.
    systemProperty("java.awt.headless", "true")
    systemProperty(
        "fabric.debug.disableModIds",
        arrayOf(
            // ImmediatelyFast's platform service requires a fully initialized Fabric game process.
            "immediatelyfast",
            // ViaFabricPlus mixins call its API, which only exists once the mod entrypoint ran.
            "viafabricplus",
            "viafabricplus-api",
            // Avoid loading Fabric Language Kotlin's nested Kotlin runtime alongside Gradle's test runtime.
            "org_jetbrains_kotlin_kotlin-reflect",
            "org_jetbrains_kotlin_kotlin-stdlib",
            "org_jetbrains_kotlin_kotlin-stdlib-jdk7",
            "org_jetbrains_kotlin_kotlin-stdlib-jdk8",
        ).joinToString(","),
    )
    // Let Knot delegate Kotlin Test and the Kotlin runtime to JUnit's parent class loader.
    jvmArgumentProviders.add(
        objects.newInstance<FabricSystemLibrariesArgumentProvider>().apply {
            runtimeClasspath.from(configurations.testRuntimeClasspath)
        }
    )
}

// Detekt check

detekt {
    config.setFrom(file("${rootProject.projectDir}/config/detekt/detekt.yml"))
    buildUponDefaultConfig = true
    baseline = file("${rootProject.projectDir}/config/detekt/baseline.xml")
    // Defaults only cover src/{main,test}/{java,kotlin}.
    source.from("src/gametest/kotlin", "src/gametestHarness/kotlin")
}

val detektTypeResolutionTasks = listOf("detektMain", "detektTest", "detektGametest", "detektGametestHarness")

tasks.withType<Detekt>().matching { it.name in detektTypeResolutionTasks }.configureEach {
    config.setFrom(file("${rootProject.projectDir}/config/detekt/detekt-type-resolution.yml"))
    buildUponDefaultConfig.set(false)
}

tasks.check {
    dependsOn(detektTypeResolutionTasks)
}

tasks.register<DetektCreateBaselineTask>("detektProjectBaseline") {
    description = "Overrides current baseline."
    ignoreFailures.set(true)
    parallel.set(true)
    buildUponDefaultConfig.set(true)
    setSource(files(rootDir))
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    baseline.set(file("$rootDir/config/detekt/baseline.xml"))
    include("**/*.kt", "**/*.kts")
    exclude("**/resources/**", "**/build/**")
}

tasks.register<JavaExec>("liquidInstruction") {
    group = "other"
    description = "Run LiquidInstruction class."

    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("net.ccbluex.liquidbounce.LiquidInstruction")
}

tasks.runClient {
    jvmArgs("-XX:+UseZGC")
}

java {
    // Loom will automatically attach sourcesJar to a RemapSourcesJar task and to the "build" task
    // if it is present.
    // If you remove this line, sources will not be generated.
    withSourcesJar()

    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt()))
    }
}

kotlin {
    compilerOptions {
        suppressWarnings = true
        jvmToolchain(libs.versions.jdk.get().toInt())
        freeCompilerArgs.add("-Xcollection-literals")
        freeCompilerArgs.add("-Xcompanion-blocks-and-extensions")
    }

    // Game tests check internals, as unit tests do
    target.compilations.named("gametest") {
        associateWith(target.compilations.getByName("main"))
    }

    // Add-ons are compiled against these; `./gradlew updateKotlinAbi` records a deliberate change.
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {
        filters {
            include {
                annotatedWith.add("net.ccbluex.liquidbounce.features.addon.AddonApi")
            }
        }
    }
}

tasks.jar {
    val archivesBaseName = providers.gradleProperty("archives_base_name")
    val modVersion = providers.gradleProperty("mod_version")
    val mavenGroup = providers.gradleProperty("maven_group")

    inputs.property("archives_base_name", archivesBaseName)
    inputs.property("mod_version", modVersion)
    inputs.property("maven_group", mavenGroup)

    manifest {
        attributes["Main-Class"] = "net.ccbluex.liquidbounce.LiquidInstruction"
        attributes["Implementation-Title"] = archivesBaseName.get()
        attributes["Implementation-Version"] = modVersion.get()
        attributes["Implementation-Vendor"] = mavenGroup.get()
    }

    // Rename the project's license file to LICENSE_<project_name> to avoid conflicts
    from("LICENSE") {
        rename {
            "${it}_${archivesBaseName.get()}"
        }
    }
}

val publishVersion: String = providers.gradleProperty("publish.version").orNull ?: run {
    val base = "${providers.gradleProperty("mod_version").get()}+${libs.versions.minecraft.asProvider().get()}"
    val isRelease = providers.environmentVariable("GITHUB_EVENT_NAME").orNull == "release"

    if (isRelease) base else "$base-SNAPSHOT"
}

val gametestHarnessJar = tasks.register<Jar>("gametestHarnessJar") {
    archiveBaseName = "liquidbounce-gametest"
    from(gametestHarness.output)
    from("LICENSE") {
        rename { "${it}_liquidbounce-gametest" }
    }
}

val gametestHarnessSourcesJar = tasks.register<Jar>("gametestHarnessSourcesJar") {
    archiveBaseName = "liquidbounce-gametest"
    archiveClassifier = "sources"
    from(gametestHarness.allSource)
}

fun MavenPom.liquidBounceProject() {
    url = "https://liquidbounce.net/"

    licenses {
        license {
            name = "GNU General Public License v3.0"
            url = "https://www.gnu.org/licenses/gpl-3.0.txt"
        }
    }

    scm {
        url = "https://github.com/CCBlueX/LiquidBounce"
        connection = "scm:git:https://github.com/CCBlueX/LiquidBounce.git"
    }
}

publishing {
    publications {
        create<MavenPublication>("mod") {
            // Add-ons compile against the client, so they need its dependency metadata. Minecraft
            // itself is not part of the outgoing variants, so it stays out of the POM.
            from(components["java"])

            groupId = providers.gradleProperty("maven_group").get()
            artifactId = providers.gradleProperty("archives_base_name").get()
            version = publishVersion

            pom {
                name = "LiquidBounce"
                description = "A free mixin-based injection hacked-client for Minecraft " +
                    "using the Fabric modding toolchain."
                liquidBounceProject()
            }
        }

        create<MavenPublication>("gametest") {
            // Only the harness: none of the client's own game tests and none of their entrypoints
            artifact(gametestHarnessJar)
            artifact(gametestHarnessSourcesJar)

            val clientGroup = providers.gradleProperty("maven_group").get()
            val clientName = providers.gradleProperty("archives_base_name").get()
            val clientVersion = publishVersion
            val harness = libs.gametest.harness.get()
            val harnessGroup = harness.group
            val harnessName = harness.name
            val harnessVersion = harness.version!!

            groupId = clientGroup
            artifactId = "liquidbounce-gametest"
            version = clientVersion

            pom {
                name = "LiquidBounce Game Test Harness"
                description = "Game tests of LiquidBounce and its add-ons on the game test server."
                liquidBounceProject()

                // Compiled against the client it was built with, on top of the game test harness
                withXml {
                    val dependencies = asNode().appendNode("dependencies")
                    fun dependency(group: String, name: String, version: String) =
                        dependencies.appendNode("dependency").apply {
                            appendNode("groupId", group)
                            appendNode("artifactId", name)
                            appendNode("version", version)
                            appendNode("scope", "compile")
                        }
                    dependency(clientGroup, clientName, clientVersion)
                    dependency(harnessGroup, harnessName, harnessVersion)
                }
            }
        }
    }

    repositories {
        maven {
            name = "CCBlueX"
            val channel = if (publishVersion.endsWith("-SNAPSHOT")) "snapshots" else "releases"
            url = uri("https://maven.ccbluex.net/$channel")

            credentials {
                username = providers.environmentVariable("MAVEN_USERNAME").orNull
                password = providers.environmentVariable("MAVEN_PASSWORD").orNull
            }
        }
    }
}

tasks.register<Copy>("copyZipInclude") {
    from("zip_include/")
    into("build/libs/zip")
}

tasks.named<Jar>("sourcesJar") {
    dependsOn("buildTheme", "generateGitProperties")
    from("src-theme/dist") {
        into("resources/liquidbounce/themes/liquidbounce")
    }
}

tasks.named("build") {
    dependsOn("copyZipInclude")
}
