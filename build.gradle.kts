import groovy.json.JsonSlurper
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.jar.Manifest
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

plugins {
    id("net.minecraftforge.gradle") version "6.0.54"
    id("org.spongepowered.mixin") version "0.7.38"
    jacoco
}

val minecraftVersion = property("minecraft_version") as String
val forgeVersion = property("forge_version") as String
val modId = property("mod_id") as String
val modName = property("mod_name") as String
val modVersion = property("mod_version") as String

group = "com.goodcontent"
version = modVersion
base { archivesName.set(property("artifact_name") as String) }

java { toolchain.languageVersion.set(JavaLanguageVersion.of(17)); withSourcesJar() }

repositories {
    mavenCentral()
    maven("https://maven.minecraftforge.net")
    maven("https://repo.spongepowered.org/repository/maven-public/")
    maven("https://www.cursemaven.com") { content { includeGroup("curse.maven") } }
}

minecraft {
    mappings("official", minecraftVersion)
    copyIdeResources = true
    jarJar.enable()
    runs {
        configureEach {
            workingDirectory(project.file("run"))
            property("forge.logging.console.level", "info")
            property("mixin.env.remapRefMap", "true")
            property("mixin.env.refMapRemappingFile", file("build/createSrgToMcp/output.srg").absolutePath)
            mods { create(modId) { source(sourceSets.main.get()) } }
        }
        create("client")
        create("server") { arg("--nogui") }
        create("gameTestServer") {
            workingDirectory(project.file("run-gametest"))
            property("forge.enableGameTest", "true")
            property("forge.gameTestServer", "true")
            property("forge.enabledGameTestNamespaces", "$modId,minecraft")
            arg("--nogui")
        }
    }
}

dependencies {
    minecraft("net.minecraftforge:forge:$minecraftVersion-$forgeVersion")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    compileOnly(fg.deobf("curse.maven:realistic-block-physics-375616:6393411"))
    runtimeOnly(fg.deobf("curse.maven:realistic-block-physics-375616:6393411"))
    compileOnly(fg.deobf("curse.maven:realistic-physics-1030082:6026115"))
    runtimeOnly(fg.deobf("curse.maven:realistic-physics-1030082:6026115"))
    compileOnly(fg.deobf("curse.maven:rotavision-1535985:8715474"))
    runtimeOnly(fg.deobf("curse.maven:rotavision-1535985:8715474"))
    annotationProcessor("org.spongepowered:mixin:0.8.5:processor")
    compileOnly(annotationProcessor("io.github.llamalad7:mixinextras-common:0.5.4")!!)
    implementation(jarJar("io.github.llamalad7:mixinextras-forge:[0.5.4,0.6.0)")!!)
}

val runtimeConfig = "block_support_preview.mixins.json"
val runtimeRefmap = "block_support_preview.refmap.json"
val authoredConfig = layout.projectDirectory.file("src/main/resources/$runtimeConfig")
val compiledRefmap = layout.buildDirectory.file("tmp/compileJava/compileJava-refmap.json")
val stagedRuntime = layout.buildDirectory.file("libs/${base.archivesName.get()}-$version.jar")

// Neither ForgeGradle's in-place plain nor JarJar product owns the canonical staged filename.
tasks.named<Jar>("jar") {
    destinationDirectory.set(layout.buildDirectory.dir("plainJar"))
    finalizedBy("reobfJar")
}
tasks.named<Jar>("jarJar") { destinationDirectory.set(layout.buildDirectory.dir("jarJar")) }
tasks.named<JavaCompile>("compileJava") {
    outputs.file(compiledRefmap)
    options.isIncremental = false
}
val stageRuntimeJar by tasks.registering(DefaultTask::class) {
    val reobfuscation = tasks.named<net.minecraftforge.gradle.userdev.tasks.RenameJarInPlace>("reobfJarJar")
    val producer = reobfuscation.flatMap { it.input }
    dependsOn(reobfuscation)
    inputs.files(producer, compiledRefmap, authoredConfig)
    outputs.file(stagedRuntime)
    doLast {
        val target = stagedRuntime.get().asFile.toPath()
        Files.createDirectories(target.parent)
        val temporary = Files.createTempFile(target.parent, ".stage-runtime-", ".jar")
        try {
            Files.copy(producer.get().asFile.toPath(), temporary, REPLACE_EXISTING)
            checkRuntimeArchive(temporary.toFile())
            Files.move(temporary, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

fun checkRuntimeArchive(candidate: File) {
    ZipFile(candidate).use { zip ->
        val names = zip.entries().toList().groupBy { it.name }
        fun file(name: String) = names[name]?.singleOrNull()?.takeUnless { it.isDirectory }
            ?: error("Missing or duplicate runtime entry: $name")
        fun bytes(name: String) = zip.getInputStream(file(name)).use { it.readBytes() }
        fun json(data: ByteArray) = JsonSlurper().parse(data) as Map<*, *>
        fun nested(metadata: ByteArray, group: String, artifact: String): Map<*, *> =
            (json(metadata)["jars"] as List<*>).filterIsInstance<Map<*, *>>().single {
                val id = it["identifier"] as? Map<*, *>
                id?.get("group") == group && id["artifact"] == artifact
            }
        fun entries(archive: ByteArray, required: Set<String>): Map<String, ByteArray> =
            ZipInputStream(archive.inputStream()).use { stream ->
                val matched = generateSequence { stream.nextEntry }
                    .filter { !it.isDirectory && it.name in required }.map { it.name to stream.readBytes() }.toList()
                check(matched.map { it.first }.toSet() == required && matched.size == required.size) {
                    "Missing or duplicate nested MixinExtras files: $required"
                }
                matched.toMap()
            }
        file("META-INF/mods.toml")
        val manifest = Manifest(bytes("META-INF/MANIFEST.MF").inputStream())
        check(manifest.mainAttributes.getValue("MixinConfigs")?.split(',')?.map(String::trim)
            ?.count { it == runtimeConfig } == 1) { "Runtime manifest must register $runtimeConfig" }
        val configBytes = bytes(runtimeConfig)
        check(configBytes.contentEquals(authoredConfig.asFile.readBytes())) { "Stale or incomplete staged mixin config" }
        val config = json(configBytes)
        check(config["refmap"] == runtimeRefmap)
        val refs = bytes(runtimeRefmap)
        check(refs.contentEquals(compiledRefmap.get().asFile.readBytes())) { "Stale runtime refmap" }
        val ghost = (json(refs)["mappings"] as? Map<*, *>)
            ?.get("com/goodcontent/blocksupportpreview/mixin/rotavision/GhostRendererMixin") as? Map<*, *>
        check(!ghost.isNullOrEmpty()) { "Missing GhostRenderer production mappings" }
        val prefix = (config["package"] as String).replace('.', '/')
        (config["plugin"] as? String)?.let { file(it.replace('.', '/') + ".class") }
        for (side in listOf("mixins", "client", "server")) {
            for (type in (config[side] as? List<*>) ?: emptyList<Any>()) file("$prefix/${(type as String).replace('.', '/')}.class")
        }
        check((config["client"] as? List<*>)?.any { (it as String).endsWith("TintedVertexConsumerMixin") } == true)
        val metadata = "META-INF/jarjar/metadata.json"
        val forge = nested(bytes(metadata), "io.github.llamalad7", "mixinextras-forge")
        val forgePath = forge["path"] as String
        val payload = "META-INF/jars/MixinExtras-${(forge["version"] as Map<*, *>)["artifactVersion"]}.jar"
        val init = "mixinextras.init.mixins.json"
        val forgeFiles = entries(bytes(forgePath), setOf("META-INF/MANIFEST.MF", metadata, payload, init,
            "com/llamalad7/mixinextras/platform/forge/MixinExtrasConfigPlugin.class"))
        check(Manifest(forgeFiles.getValue("META-INF/MANIFEST.MF").inputStream())
            .mainAttributes.getValue("MixinConfigs")?.split(',')?.map(String::trim)?.contains(init) == true)
        val core = nested(forgeFiles.getValue(metadata), "com.github.LlamaLad7", "MixinExtras")
        check(core["path"] == payload && (core["version"] as Map<*, *>)["artifactVersion"] ==
            (forge["version"] as Map<*, *>)["artifactVersion"]) { "Wrong MixinExtras core payload" }
        entries(forgeFiles.getValue(payload), setOf("com/llamalad7/mixinextras/injector/wrapoperation/WrapOperation.class"))
    }
}

val verifyRuntimeJar by tasks.registering {
    group = "verification"
    description = "Inspects the exact staged archive; the separate native fixture runs from source."
    dependsOn(stageRuntimeJar)
    val exactStage = stageRuntimeJar.map { it.outputs.files.singleFile }
    inputs.files(exactStage, compiledRefmap, authoredConfig)
    doLast { checkRuntimeArchive(exactStage.get()) }
}
tasks.named("assemble") { dependsOn(stageRuntimeJar) }
tasks.processResources {
    val props = mapOf("mod_id" to modId, "mod_name" to modName, "mod_version" to modVersion, "minecraft_version" to minecraftVersion, "forge_version" to forgeVersion)
    inputs.properties(props)
    filesMatching(listOf("META-INF/mods.toml", "pack.mcmeta")) { expand(props) }
}
tasks.withType<Test>().configureEach { useJUnitPlatform(); finalizedBy("jacocoTestReport") }
jacoco { toolVersion = "0.8.12" }
tasks.jacocoTestReport { dependsOn(tasks.test); reports { xml.required.set(true); html.required.set(true) } }
tasks.register("headlessGameTest") { group = "verification"; dependsOn(tasks.named("runGameTestServer")) }
val syncGameTestStructures by tasks.registering(Copy::class) { from("src/main/resources/gameteststructures"); into("run-gametest/gameteststructures") }
tasks.matching { it.name.startsWith("prepareRunGameTestServer") }.configureEach { dependsOn(syncGameTestStructures) }
tasks.register("verifyFast") { group = "verification"; dependsOn(tasks.named("check")) }
tasks.register("verifyFull") {
    group = "verification"
    dependsOn(tasks.named("verifyFast"), tasks.named("headlessGameTest"), verifyRuntimeJar)
}
tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

mixin { add(sourceSets.main.get(), "block_support_preview.refmap.json"); config("block_support_preview.mixins.json") }

apply(from = "gradle/native-gametest-fixture.gradle")
