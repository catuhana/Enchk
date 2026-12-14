package io.github.catuhana.enchk

import io.github.catuhana.enchk.async.ClientTickDispatcher
import io.github.catuhana.enchk.async.EnchkActions
import io.github.catuhana.enchk.async.ServerRoundTrip
import io.github.catuhana.enchk.commands.enchk.Enchk
import io.github.catuhana.enchk.commands.registerCommands
import io.github.catuhana.enchk.enchant.EnchantmentCracker
import io.github.catuhana.enchk.rng.PlayerRng
import io.github.catuhana.enchk.rng.ServerBrand
import net.fabricmc.api.ClientModInitializer
import org.slf4j.Logger
import org.slf4j.LoggerFactory

object Enchk : ClientModInitializer {
    private const val MOD_ID = "enchk"

    val Logger: Logger = LoggerFactory.getLogger(MOD_ID)

    override fun onInitializeClient() {
        ClientTickDispatcher.register()
        EnchkActions.register()
        ServerRoundTrip.register()

        PlayerRng.registerEvents()
        EnchantmentCracker.registerEvents()
        ServerBrand.registerEvents()

        registerCommands(Enchk)
    }
}
