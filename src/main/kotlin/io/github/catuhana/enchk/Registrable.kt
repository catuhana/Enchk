package io.github.catuhana.enchk

internal interface Registrable {
    fun register()
}

internal fun registerAll(vararg modules: Registrable) =
    modules.forEach(Registrable::register)
