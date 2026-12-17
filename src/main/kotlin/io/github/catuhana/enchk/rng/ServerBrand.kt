package io.github.catuhana.enchk.rng

import io.github.catuhana.enchk.Registrable
import io.github.catuhana.enchk.util.Chat
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft

internal object ServerBrand : Registrable {
    private var warnedThisConnection = false

    private val current: String
        get() = Minecraft.getInstance().connection?.serverBrand() ?: "vanilla"

    private val isVanilla: Boolean
        get() = current == "vanilla"

    override fun register() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            warnedThisConnection = false
        }
    }

    fun warnIfModded() {
        if (!isVanilla && !warnedThisConnection && !Minecraft.getInstance().hasSingleplayerServer()) {
            Chat.sendWarning("enchk.rng.serverBrandWarning")
            warnedThisConnection = true
        }
    }
}
