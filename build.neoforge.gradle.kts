import dev.kikugie.stonecutter.controller.task.StonecutterTaskMutexService

plugins {
    id("build.common")
    // https://plugins.gradle.org/plugin/net.neoforged.moddev
    id("net.neoforged.moddev") version "2.0.151"
}

version = "${sc.properties["mod.version"]}-${sc.current.version}"

if (sc.properties["dev.snapshot"].toBoolean()) {
    version = "$version-SNAPSHOT"
}

base.archivesName = "${sc.properties["mod.id"]}-neoforge"

sourceSets.main {
    resources.srcDir("src/main/resources")
    resources.srcDir("src/main/generated")
    resources.exclude("**/.cache")
}

val distributionJar: Provider<RegularFile> = tasks.shadowJar.flatMap { it.archiveFile }

val requiredJava = when {
    sc.current.parsed >= "26.1" -> JavaVersion.VERSION_25
    sc.current.parsed >= "1.20.5" -> JavaVersion.VERSION_21
    sc.current.parsed >= "1.18" -> JavaVersion.VERSION_17
    sc.current.parsed >= "1.17" -> JavaVersion.VERSION_16
    else -> JavaVersion.VERSION_1_8
}

java {
    withJavadocJar()
    withSourcesJar()
    targetCompatibility = requiredJava
    sourceCompatibility = requiredJava

    toolchain {
        vendor = JvmVendorSpec.ADOPTIUM
        languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
    }
}

neoForge {
    version = sc.properties["deps.neoforge_loader"]

    validateAccessTransformers = true

    mods {
        register(sc.properties["mod.id"]) {
            sourceSet(sourceSets.main.get())
        }
    }

    runs {
        configureEach {
            gameDirectory = file("../../run/")
            systemProperty("forge.logging.markers", "REGISTRIES")
            logLevel = org.slf4j.event.Level.DEBUG
        }

        register("client") {
            client()
            gameDirectory = file("../../runClient/")
            programArgument("--username=${sc.properties["dev.username"]}")
            programArgument("--uuid=${sc.properties["dev.uuid"]}")
        }

        register("server") {
            server()
            programArgument("--nogui")
        }

        register("data") {
            if (sc.current.parsed < "1.21.4") {
                data()
            } else {
                clientData()
            }

            programArguments.addAll(
                "--mod", property("mod.id") as String,
                "--all",
                "--output", file("src/main/generated").absolutePath,
                "--existing", file("src/main/resources").absolutePath
            )
        }
    }

    unitTest {
        enable()
        testedMod.set(mods.getByName(sc.properties["mod.id"]))
    }
}

dependencies {

}

tasks {
    register<Copy>("buildAndCollect") {
        group = "custom"
        description = "Builds mod jars and copies results to `build/libs/{mod version}/`"

        dependsOn(build)

        inputs.property("version", sc.properties["mod.version"])

        from(distributionJar)

        into(rootProject.layout.buildDirectory.file("libs/${sc.properties["mod.version"]}"))
    }

    processResources {
        fun MutableMap<String, String>.register(key: String, property: String) {
            val value: String = sc.properties[property]
            inputs.property(key, value)
            set(key, value)
        }

        val props = buildMap {
            register("id", "mod.id")
            register("name", "mod.name")
            register("version", "mod.version")
            register("minecraft", "mod.mc_compat")
            register("description", "mod.description")
            register("author", "mod.author")
            register("contact_homepage", "mod.contact_homepage")
            register("contact_sources", "mod.contact_sources")
            register("contact_issues", "mod.contact_issues")
            register("license", "mod.license")
            register("neoforge_loader", "deps.neoforge_loader")
        }

        filesMatching("META-INF/neoforge.mods.toml") { expand(props) }

        val mixinJava = "JAVA_${requiredJava.majorVersion}"
        filesMatching("*.mixins.json") { expand("java" to mixinJava) }

        from(rootProject.file("LICENSE.md")) { into("") }

        exclude("fabric.mod.json", "*.ct", "*.classtweaker")
    }

    named("createMinecraftArtifacts") {
        dependsOn("stonecutterGenerate")
        usesService(StonecutterTaskMutexService.create(gradle, name))
    }
}

afterEvaluate {
    publishing {
        publications {
            named<MavenPublication>("mavenJava") {
                artifact(distributionJar) {
                    classifier = ""
                }
            }
        }
    }
}

publishMods {
    file.set(distributionJar)
    displayName.set("${sc.properties["mod.name"]} NeoForge ${sc.properties["mod.version"]} for ${sc.properties["publish.start"]}")
    modLoaders.add("neoforge")

    curseforge {
        javaVersions.add(requiredJava)
    }
}
