plugins {
    alias(libs.plugins.fabric.loom)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.minotaur)
}

val javaVersion = libs.versions.java.get()
val minecraftVersion = libs.versions.minecraft.get()

val gitMetadata = run {
    fun git(vararg args: String) = providers.exec {
        commandLine("git", *args)
        isIgnoreExitValue = true
    }.run {
        if (result.get().exitValue == 0)
            standardOutput.asText.get().trim()
        else
            ""
    }

    val hash = git("rev-parse", "--short", "HEAD").ifEmpty { return@run "nogit" }
    if (git("status", "--porcelain").isNotEmpty())
        "$hash-dirty"
    else
        hash
}

val modVersion = "27.1.0+${minecraftVersion}.${gitMetadata}"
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
            jvmArguments.addAll(
                javaToolchains.launcherFor(java.toolchain).map { launcher ->
                    if (launcher.metadata.vendor.contains("JetBrains", ignoreCase = true)) {
                        listOf("-XX:+AllowEnhancedClassRedefinition")
                    } else {
                        emptyList()
                    }
                }
            )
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

    register("exportJarPath") {
        val jarFile = jar.flatMap { it.archiveFile }
        val projectDir = layout.projectDirectory.asFile

        doLast {
            val path = jarFile.get().asFile.relativeTo(projectDir).invariantSeparatorsPath

            System.getenv("GITHUB_OUTPUT")?.takeIf { it.isNotBlank() }?.let { out ->
                File(out).appendText("jar-path=${path}\n")
            } ?: println(path)
        }
    }
}
