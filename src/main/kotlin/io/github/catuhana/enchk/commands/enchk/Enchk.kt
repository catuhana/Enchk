package io.github.catuhana.enchk.commands.enchk

import io.github.catuhana.enchk.commands.Command
import io.github.catuhana.enchk.commands.enchk.enchant.Enchant
import io.github.catuhana.enchk.commands.enchk.enchant.Simulate

object Enchk : Command("enchk") {
    override val subcommands: List<Command> = listOf(Sync, Enchant, Simulate, Cancel, Reset)
}
