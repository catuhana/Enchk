plugins {
    alias(libs.plugins.fabric.loom)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.minotaur)
}

val modVersion = "2026.12.14"
val javaVersion = libs.versions.java.get()

version = modVersion

kotlin {
    jvmToolchain(javaVersion.toInt())
}

val codeGen = sourceSets.create("codeGen")

val includedLibrary = configurations.create("includedLibrary")

configurations.named("implementation") {
    extendsFrom(includedLibrary)
}

repositories {
    maven("https://maven.latticg.com") {
        content {
            includeGroup("com.seedfinding")
        }
    }
}

dependencies {
    minecraft(libs.minecraft)

    implementation(libs.fabric.api)
    implementation(libs.fabric.language.kotlin)
    implementation(libs.fabric.loader)

    compileOnly(libs.mcdev.annotations)

    includedLibrary(variantOf(libs.latticg) { classifier("rt") })

    listOf(
        libs.latticg,
        libs.jspecify,
        sourceSets["main"].output
    ).forEach {
        add("codeGenImplementation", it)
    }
}

loom {
    accessWidenerPath = file("src/main/resources/enchk.classtweaker")

    runs {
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

    syncBodyFrom.set(rootProject.file("README.md").readText())

    dependencies {
        required.project(libs.fabric.api.get().module.name)
        required.project(libs.fabric.language.kotlin.get().module.name)
    }
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release = javaVersion.toInt()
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

    jar {
        archiveVersion.set("${project.version}+${libs.versions.minecraft.get()}")

        from(provider {
            includedLibrary.map { if (it.isDirectory) it else zipTree(it) }
        }) {
            include("com/seedfinding/**")
        }

        from("LICENCE")
    }

    register<JavaExec>("codeGenTask") {
        description = "`CCrackRngGen` codegen"

        enableAssertions = true

        classpath = codeGen.runtimeClasspath
        mainClass = "io.github.catuhana.enchk.codegen.CodeGenerator"

        args(file("src/main/java").absolutePath)
    }

    named("modrinth") {
        dependsOn(modrinthSyncBody)
    }
}
