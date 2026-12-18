plugins {
    alias(libs.plugins.fabric.loom)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.minotaur)
}

val javaVersion = libs.versions.java.get()
val minecraftVersion = libs.versions.minecraft.get()

val modVersion = "2026.12.18+${minecraftVersion}"
version = modVersion

kotlin {
    jvmToolchain(javaVersion.toInt())
}

dependencies {
    minecraft(libs.minecraft)

    implementation(libs.fabric.api)
    implementation(libs.fabric.language.kotlin)
    implementation(libs.fabric.loader)
}

loom {
    accessWidenerPath.set(file("src/main/resources/enchk.classtweaker"))

    runs {
        named("client") {
            mixinAgent.set(true)
            jvmArguments.add("-XX:+AllowEnhancedClassRedefinition")
        }

        remove(getByName("server"))
    }

    mods {
        register("enchk") {
            sourceSet("main")
        }
    }
}

modrinth {
    token.set(
        providers.gradleProperty("modrinthAccessToken")
            .orElse(providers.environmentVariable("MODRINTH_ACCESS_TOKEN"))
    )
    projectId.set("JvWlx11x")

    changelog.set(rootProject.file("CHANGELOG.md").readText())
    uploadFile.set(tasks.jar)

    versionNumber.set(modVersion)
    versionType.set("release")

    environment.set("client_only")
    gameVersions.addAll(minecraftVersion, "${minecraftVersion}.1")

    syncBodyFrom.set(rootProject.file("README.md").readText())

    dependencies {
        required.project(libs.fabric.api.get().module.name)
        required.project(libs.fabric.language.kotlin.get().module.name)
    }
}

tasks {
    jar {
        from("LICENCE")
    }

    processResources {
        val properties = mapOf(
            "mod_version" to modVersion,
            "minecraft_version" to libs.versions.minecraft.get(),
            "java_version" to javaVersion,
            "loader_version" to libs.versions.fabric.loader.get(),
            "fabric_kotlin_version" to libs.versions.fabric.language.kotlin.get()
        )

        inputs.properties(properties)

        filesMatching("fabric.mod.json") {
            expand(properties)
        }
    }

    named("modrinth") {
        dependsOn(modrinthSyncBody)
    }
}
