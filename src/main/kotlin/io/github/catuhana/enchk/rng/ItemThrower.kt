package io.github.catuhana.enchk.rng

import io.github.catuhana.enchk.Enchk.logger
import io.github.catuhana.enchk.async.ClientTickDispatcher
import io.github.catuhana.enchk.async.ServerRoundTrip
import io.github.catuhana.enchk.interfaces.ICreativeSlot
import io.github.catuhana.enchk.util.Chat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.util.Prediction
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents
import net.minecraft.world.item.enchantment.EnchantmentHelper
import kotlin.math.min

sealed interface ThrowResult {
    data object Success : ThrowResult
    data object Busy : ThrowResult

    sealed interface Failure : ThrowResult {
        fun sendError()
    }

    data object NotEnoughItems : Failure {
        override fun sendError() {
            Chat.sendError("enchk.rng.throw.notEnoughItems")
            Chat.sendHelp("enchk.rng.throw.notEnoughItems.help")
        }
    }

    data object Throttled : Failure {
        override fun sendError() {
            Chat.sendError("enchk.rng.throw.throttled")
            Chat.sendHelp("enchk.rng.throw.throttled.help")
        }
    }
}

sealed interface ThrowOutcome {
    data object Success : ThrowOutcome
    data class Failed(val reason: ThrowResult.Failure) : ThrowOutcome
    data class UnexpectedRng(val callType: RngCallType) : ThrowOutcome
}

object ItemThrower {
    private const val SINGLEPLAYER_THROWS_PER_TICK = 16
    private const val MULTIPLAYER_THROWS_PER_TICK = 1
    private const val LOOK_DOWN_PITCH = 90f

    private var activeSpawnHandler: ((ClientboundAddEntityPacket) -> Unit)? = null

    fun throwsPerTick(minecraft: Minecraft = Minecraft.getInstance()): Int =
        if (minecraft.hasSingleplayerServer()) SINGLEPLAYER_THROWS_PER_TICK else MULTIPLAYER_THROWS_PER_TICK

    @JvmStatic
    fun onAddEntity(packet: ClientboundAddEntityPacket) {
        if (packet.type != EntityTypes.ITEM) return

        val handler = activeSpawnHandler ?: return
        val player = Minecraft.getInstance().player ?: return

        if (player.eyePosition.distanceToSqr(packet.x, packet.y, packet.z) > 1.0) return

        handler(packet)
    }

    suspend fun throwItems(
        count: Int,
        requireCrackedRng: Boolean = true,
        waitForItems: Boolean = false,
        onThrown: (sent: Int, total: Int) -> Unit = { _, _ -> },
        onWaitingForItems: () -> Unit = {},
        onItemSpawn: (ClientboundAddEntityPacket) -> Unit = {}
    ): ThrowOutcome {
        if (count <= 0) return ThrowOutcome.Success

        val initialPlayer = Minecraft.getInstance().player
            ?: throw CancellationException("Disconnected from server")
        lookDown(initialPlayer)

        var sent = 0
        var confirmed = 0
        var isOwnThrow = false
        var unexpectedCall: RngCallType? = null
        var outcome: ThrowOutcome = ThrowOutcome.Success
        val reportedErrors = mutableSetOf<ThrowResult.Failure>()

        coroutineScope {
            var workJob: Job? = null

            val removeRngListener = PlayerRng.addListener { event ->
                if (isOwnThrow && event.type == RngCallType.DROP_ITEM) {
                    if (requireCrackedRng) {
                        event.maintained = true
                    } else {
                        event.maintainedEvenIfUnknown = true
                    }

                    isOwnThrow = false
                } else if (unexpectedCall == null) {
                    unexpectedCall = event.type
                    workJob?.cancel()
                }
            }

            activeSpawnHandler = { packet ->
                confirmed++
                onItemSpawn(packet)
            }

            try {
                workJob = launch {
                    while (sent !in count..confirmed) {
                        val minecraft = Minecraft.getInstance()
                        val connection = minecraft.connection
                            ?: throw CancellationException("Disconnected from server")

                        if (minecraft.isPaused) {
                            ClientTickDispatcher.awaitNextTick()
                            continue
                        }

                        val throwsPerTick = throwsPerTick(minecraft)
                        val batchSize = min(throwsPerTick, count - sent)

                        for (_ in 0 until batchSize) {
                            isOwnThrow = true
                            val result = throwItem(minecraft)
                            isOwnThrow = false

                            if (unexpectedCall != null) {
                                return@launch
                            }

                            when (result) {
                                ThrowResult.Success -> {
                                    onThrown(++sent, count)
                                }

                                ThrowResult.Busy -> break

                                is ThrowResult.NotEnoughItems -> {
                                    if (!waitForItems) {
                                        if (reportedErrors.add(result)) {
                                            result.sendError()
                                        }

                                        outcome = ThrowOutcome.Failed(result)

                                        return@launch
                                    }

                                    onWaitingForItems()
                                    break
                                }

                                is ThrowResult.Throttled -> {
                                    if (reportedErrors.add(result)) {
                                        result.sendError()
                                    }

                                    outcome = ThrowOutcome.Failed(result)

                                    return@launch
                                }
                            }
                        }

                        val shouldReconcile = (sent == count && confirmed < sent)
                                || (throwsPerTick > 1 && sent - confirmed >= throwsPerTick * 2)

                        if (shouldReconcile) {
                            ServerRoundTrip.await(connection)

                            if (confirmed < sent) {
                                val rejected = sent - confirmed

                                logger.info("Server rejected {} item throw(s); rethrowing", rejected)

                                repeat(rejected) {
                                    PlayerRng.unthrowItem()
                                }

                                sent = confirmed
                            }
                        }

                        if (sent !in count..confirmed) {
                            ClientTickDispatcher.awaitNextTick()
                        }
                    }
                }

                workJob.join()
            } finally {
                activeSpawnHandler = null
                removeRngListener()
            }
        }

        return unexpectedCall?.let { ThrowOutcome.UnexpectedRng(it) } ?: outcome
    }

    private fun lookDown(player: LocalPlayer) {
        player.snapTo(player.position(), player.yRot, LOOK_DOWN_PITCH)
        player.connection.send(
            ServerboundMovePlayerPacket.Rot(
                player.yRot,
                LOOK_DOWN_PITCH,
                player.onGround(),
                player.horizontalCollision
            )
        )
    }

    private fun throwItem(minecraft: Minecraft): ThrowResult {
        val player = minecraft.player ?: return ThrowResult.NotEnoughItems
        val gameMode = minecraft.gameMode ?: return ThrowResult.NotEnoughItems

        if (!player.canDropItems()) {
            return ThrowResult.Throttled
        }

        val isInContainer = minecraft.gui.screen() is AbstractContainerScreen<*>
                && minecraft.gui.screen() !is CreativeModeInventoryScreen
        if (player.hasInfiniteMaterials() && !isInContainer) {
            val stackToDrop = ItemStack(Items.COBBLESTONE)

            player.drop(stackToDrop, true, Prediction.PREDICTED)
            gameMode.handleCreativeModeItemDrop(stackToDrop)

            return ThrowResult.Success
        }

        if (!player.containerMenu.carried.isEmpty) {
            return ThrowResult.Busy
        }

        val slot = findBestThrowSlot(player, player.containerMenu.slots) ?: return ThrowResult.NotEnoughItems
        gameMode.handleContainerInput(
            player.containerMenu.containerId,
            slot.index,
            0,
            ContainerInput.THROW,
            player
        )

        return ThrowResult.Success
    }

    private fun findBestThrowSlot(player: LocalPlayer, slots: List<Slot>): Slot? {
        val eligible = slots.filter { slot ->
            slot.hasItem()
                    && slot !is ICreativeSlot
                    && slot.allowModification(player)
                    && !EnchantmentHelper.has(slot.item, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)
                    && slot.item.item != Items.CHORUS_FRUIT
        }

        if (eligible.isEmpty()) return null

        val countsByItem = mutableMapOf<Item, Int>()

        for (slot in eligible) {
            val item = slot.item.item

            countsByItem[item] = (countsByItem[item] ?: 0) + slot.item.count
        }

        val preferredItem = countsByItem.entries.maxWith(
            compareBy<Map.Entry<Item, Int>> { it.key.defaultMaxStackSize }.thenBy { it.value }
        ).key

        return eligible.first { it.item.item == preferredItem }
    }
}
