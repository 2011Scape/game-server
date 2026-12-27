package content.social.trade

import WorldTest
import content.entity.combat.damageDealers
import content.entity.player.effect.skull
import content.social.trade.lend.Loan
import dialogueContinue
import dialogueOption
import equipItem
import interfaceOption
import itemOption
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import playerOption
import world.gregs.voidps.engine.client.ui.open
import world.gregs.voidps.engine.client.variable.PlayerVariables
import world.gregs.voidps.engine.entity.Despawn
import world.gregs.voidps.engine.entity.Spawn
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.entity.item.floor.FloorItems
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.remove
import world.gregs.voidps.engine.timer.epochSeconds
import world.gregs.voidps.engine.timer.setCurrentTime
import world.gregs.voidps.network.client.Client
import world.gregs.voidps.network.client.instruction.EnterInt
import world.gregs.voidps.network.login.protocol.encode.sendVarp
import world.gregs.voidps.type.Tile
import kotlin.test.assertFalse

internal class LendTest : WorldTest() {

    @Test
    fun `Lend whip from one player to another`() {
        val (lender, borrower) = setupTradeWithLend()
        val whip = Item("abyssal_whip")
        lender.interfaceOption("trade_side", "offer", "Lend", item = whip, slot = 0)
        acceptTrade(lender, borrower)
        assertEquals(Item.EMPTY, lender.inventory[0])
        assertEquals(whip, lender.loanReturnedItems[0])
        assertEquals(Item("abyssal_whip_lent"), borrower.inventory[0])
    }

    @Test
    fun `Lending a second item replaces offer`() {
        val (lender, borrower) = setupTradeWithLend()
        val whip = Item("abyssal_whip")
        val claws = Item("dragon_claws")
        lender.interfaceOption("trade_side", "offer", "Lend", item = whip, slot = 0)
        lender.inventory.add("dragon_claws")
        lender.interfaceOption("trade_side", "offer", "Lend", item = claws, slot = 0)
        acceptTrade(lender, borrower)
        assertEquals(whip, lender.inventory[0])
        assertEquals(Item.EMPTY, lender.inventory[1])
        assertEquals(claws, lender.loanReturnedItems[0])
        assertEquals(Item("dragon_claws_lent"), borrower.inventory[0])
    }

    @Test
    fun `Can't lend item if one in collection box`() {
        val (lender, _) = setupTradeWithLend()
        lender.loanReturnedItems.add("abyssal_whip")
        lender.interfaceOption("trade_side", "offer", "Lend", item = Item("abyssal_whip"), slot = 0)
        tick()
        assertEquals(Item.EMPTY, lender.loan[0])
    }

    @Test
    fun `Can't lend item without a lend id`() {
        val (lender, _) = setupTradeWithLend()
        lender.interfaceOption("trade_side", "offer", "Lend", item = Item("tzhaar_ket_om"), slot = 0)
        tick()
        assertEquals(Item.EMPTY, lender.loan[0])
    }

    @Test
    fun `Lent item is returned if lender logs out`() {
        val (lender, borrower) = setupTradeWithLend()
        lender.interfaceOption("trade_side", "offer", "Lend", item = Item("abyssal_whip"), slot = 0)
        acceptTrade(lender, borrower)

        assertTrue(borrower.inventory.contains("abyssal_whip_lent"))
        Despawn.player(lender)
        assertFalse(lender.softTimers.contains("loan_message"))
        assertFalse(borrower.inventory.contains("abyssal_whip_lent"))
    }

    @Test
    fun `Lent item is returned if borrower logs out`() {
        val (lender, borrower) = setupTradeWithLend()
        lender.interfaceOption("trade_side", "offer", "Lend", item = Item("abyssal_whip"), slot = 0)
        acceptTrade(lender, borrower)

        assertTrue(borrower.inventory.contains("abyssal_whip_lent"))
        Despawn.player(borrower)
        assertFalse(lender.softTimers.contains("loan_message"))
        assertFalse(borrower.inventory.contains("abyssal_whip_lent"))
    }

    @Test
    fun `Lent item is returned after timeout`() {
        val (lender, borrower) = setupTradeWithLend()
        lender.interfaceOption("trade_side", "offer", "Lend", item = Item("abyssal_whip"), slot = 0)
        lender.interfaceOption("trade_main", "loan_time", option = "Specify")
        lender.instructions.trySend(EnterInt(1))
        acceptTrade(lender, borrower)
        assertTrue(borrower.inventory.contains("abyssal_whip_lent"))
        assertTrue(borrower.softTimers.contains("borrow_message"))

        borrower["borrow_timeout"] = epochSeconds()
        lender["lend_timeout"] = epochSeconds()
        tick(100)

        assertFalse(lender.softTimers.contains("loan_message"))
        assertFalse(borrower.inventory.contains("abyssal_whip_lent"))
    }

    @Test
    fun `Lent item is returned when offline lender logs back in`() {
        val (lender, borrower) = setupTradeWithLend()
        lender.interfaceOption("trade_side", "offer", "Lend", item = Item("abyssal_whip"), slot = 0)
        lender.interfaceOption("trade_main", "loan_time", option = "Specify")
        lender.instructions.trySend(EnterInt(1))
        acceptTrade(lender, borrower)
        assertTrue(borrower.inventory.contains("abyssal_whip_lent"))
        assertTrue(borrower.softTimers.contains("borrow_message"))

        logout(lender)
        assertTrue(lender.contains("lent_to"))
        assertTrue(lender.contains("lent_item_id"))
        lender.clear("lent_to") // not persistent

        lender["lend_timeout"] = epochSeconds()
        borrower.softTimers.stop("borrow_message")

        assertFalse(borrower.inventory.contains("abyssal_whip_lent"))

        login(lender)

        assertFalse(lender.contains("lent_to"))
        assertFalse(lender.contains("lent_item_id"))
    }

    @Test
    fun `Lent item is removed after timeout borrower offline`() {
        val (lender, borrower) = setupTradeWithLend()
        lender.interfaceOption("trade_side", "offer", "Lend", item = Item("abyssal_whip"), slot = 0)
        lender.interfaceOption("trade_main", "loan_time", option = "Specify")
        lender.instructions.trySend(EnterInt(1))
        acceptTrade(lender, borrower)
        assertTrue(borrower.inventory.contains("abyssal_whip_lent"))
        assertTrue(borrower.softTimers.contains("borrow_message"))

        logout(borrower)
        assertTrue(lender.contains("lent_to"))
        assertTrue(lender.contains("lent_item_id"))
        borrower["borrow_timeout"] = epochSeconds()
        lender["lend_timeout"] = epochSeconds()
        tick(100)
        lender.softTimers.stop("loan_message")
        assertFalse(lender.contains("lent_to"))
        assertFalse(lender.contains("lent_item_id"))
        assertTrue(borrower.inventory.contains("abyssal_whip_lent"))

        login(borrower)
        assertFalse(borrower.inventory.contains("abyssal_whip_lent"))
    }

    @Test
    fun `Demanding an until logout loan makes it available before collecting`() {
        val (lender, borrower) = setupTradeWithLend()
        val item = Item("abyssal_whip")
        lender.interfaceOption("trade_side", "offer", "Lend", item = item, slot = 0)
        acceptTrade(lender, borrower)
        borrower.experience.set(Skill.Attack, Level.experience(75))
        borrower.equipItem("abyssal_whip_lent")
        assertTrue(borrower.equipment.contains("abyssal_whip_lent"))
        assertTrue(lender.contains("lent_item_id"))

        lender.open("returned_items")
        val client = mockk<Client>(relaxed = true)
        val variables = lender.variables as PlayerVariables
        variables.client = client
        mockkStatic("world.gregs.voidps.network.login.protocol.encode.VarpEncoderKt")
        try {
            lender.interfaceOption("returned_items", "item", "Reclaim", item = item) // Demand
            // The client receives the Available state while the original stays in the box.
            verify(exactly = 1) { client.sendVarp(1267, -1) }
            verify(exactly = 1) { client.sendVarp(1269, 0) }
        } finally {
            variables.client = null
            unmockkStatic("world.gregs.voidps.network.login.protocol.encode.VarpEncoderKt")
        }

        assertEquals(item, lender.loanReturnedItems[0])
        assertFalse(lender.inventory.contains("abyssal_whip"))
        assertFalse(lender.contains("lent_item_id"))
        assertFalse(lender.contains("lent_item_amount"))
        assertFalse(lender.contains("lent_to"))
        assertFalse(lender.softTimers.contains("loan_message"))
        assertFalse(borrower.equipment.contains("abyssal_whip_lent"))
        assertFalse(borrower.contains("borrowed_item"))

        lender.interfaceOption("returned_items", "item", "Reclaim", item = item)
        assertEquals(1, lender.inventory.count("abyssal_whip"))
        assertTrue(lender.loanReturnedItems.isEmpty())
        lender.interfaceOption("returned_items", "item", "Reclaim", item = item)
        assertEquals(1, lender.inventory.count("abyssal_whip"))
    }

    @Test
    fun `Demand succeeds with a full inventory without collecting the original`() {
        val (lender, borrower) = setupTradeWithLend()
        val item = Item("abyssal_whip")
        lender.interfaceOption("trade_side", "offer", "Lend", item = item, slot = 0)
        acceptTrade(lender, borrower)
        assertTrue(lender.inventory.add("lobster", 28))
        assertTrue(lender.inventory.isFull())

        lender.open("returned_items")
        lender.interfaceOption("returned_items", "item", "Reclaim", item = item)
        assertFalse(lender.contains("lent_item_id"))
        assertFalse(borrower.inventory.contains("abyssal_whip_lent"))
        assertEquals(item, lender.loanReturnedItems[0])
        assertFalse(lender.inventory.contains("abyssal_whip"))

        lender.interfaceOption("returned_items", "item", "Reclaim", item = item)
        assertEquals(item, lender.loanReturnedItems[0])
        assertFalse(lender.inventory.contains("abyssal_whip"))
        lender.inventory.remove("lobster")
        lender.interfaceOption("returned_items", "item", "Reclaim", item = item)
        assertEquals(1, lender.inventory.count("abyssal_whip"))
        assertTrue(lender.loanReturnedItems.isEmpty())
    }

    @Test
    fun `Lent items can't be collected before timeout`() {
        val (lender, borrower) = setupTradeWithLend()
        val item = Item("abyssal_whip")
        lender.interfaceOption("trade_side", "offer", "Lend", item = item, slot = 0)
        lender.interfaceOption("trade_main", "loan_time", option = "Specify")
        lender.instructions.trySend(EnterInt(1))
        acceptTrade(lender, borrower)
        assertTrue(borrower.inventory.contains("abyssal_whip_lent"))

        lender.open("returned_items")
        lender.interfaceOption("returned_items", "item", "Reclaim", item = item) // Demand

        assertFalse(lender.inventory.contains("abyssal_whip"))
        assertTrue(borrower.inventory.contains("abyssal_whip_lent"))
    }

    @Test
    fun `Lent items can be collected after logout`() {
        val (lender, borrower) = setupTradeWithLend()
        val item = Item("abyssal_whip")
        lender.interfaceOption("trade_side", "offer", "Lend", item = item, slot = 0)
        acceptTrade(lender, borrower)
        logout(borrower)

        lender.open("returned_items")
        lender.interfaceOption("returned_items", "item", "Reclaim", item = item)

        assertTrue(lender.inventory.contains("abyssal_whip"))
        assertFalse(borrower.equipment.contains("abyssal_whip_lent"))
    }

    @Test
    fun `Lent items can be collected after timeout`() {
        val (lender, borrower) = setupTradeWithLend()
        val item = Item("abyssal_whip")
        lender.interfaceOption("trade_side", "offer", "Lend", item = item, slot = 0)
        lender.interfaceOption("trade_main", "loan_time", option = "Specify")
        lender.instructions.trySend(EnterInt(1))
        acceptTrade(lender, borrower)
        borrower["borrow_timeout"] = epochSeconds()
        lender["lend_timeout"] = epochSeconds()
        tick(100)

        lender.open("returned_items")
        lender.interfaceOption("returned_items", "item", "Reclaim", item = item)

        assertTrue(lender.inventory.contains("abyssal_whip"))
        assertFalse(borrower.equipment.contains("abyssal_whip_lent"))
    }

    @ParameterizedTest
    @CsvSource("true, false", "true, true", "false, false", "false, true")
    fun `blue partyhat can be reclaimed once at the one hour boundary after Wilderness death`(skulled: Boolean, offline: Boolean) {
        val hat = Item("blue_partyhat")
        val copy = "blue_partyhat_lent"
        val (lender, borrower) = setupTradeWithLend(hat.id, Tile(3104, 3528))
        val pile = borrower.tile
        lender.interfaceOption("trade_side", "offer", "Lend", item = hat, slot = 0)
        lender.interfaceOption("trade_main", "loan_time", option = "Specify")
        lender.instructions.trySend(EnterInt(1))
        acceptTrade(lender, borrower)
        val deadline = epochSeconds() + 3600
        assertEquals(deadline, borrower["borrow_timeout", 0])
        assertEquals(deadline, lender["lend_timeout", 0])
        assertEquals(hat, lender.loanReturnedItems[0])
        assertEquals(0, lender.inventory.count(hat.id))
        assertEquals(1, borrower.inventory.count(copy))

        // Distinguish a separately owned partyhat from the borrowed variant.
        val owned = listOf("dragon_claws", "christmas_cracker", hat.id, "red_partyhat", "purple_partyhat")
        assertTrue(borrower.inventory.add(owned.map { Item(it) }))
        // All four real holiday items have cost 1. The cracker comes first in inventory order.
        val saved = if (skulled) emptyList() else listOf(copy, "dragon_claws", "christmas_cracker")
        if (skulled) borrower.skull()
        setCurrentTime { (deadline - 1L) * 1000 }
        borrower.damageDealers[createNPC("skeleton_shield", pile.addX(1))] = 100
        borrower.levels.set(Skill.Constitution, 0)
        tick(10)
        assertEquals(saved, borrower.inventory.items.filter { it.isNotEmpty() }.map { it.id })
        val drops = FloorItems.at(pile).filter { it.id != "bones" }
        assertEquals((owned - saved.toSet()).sorted(), drops.map { it.id }.sorted())
        assertTrue(drops.none { it.id == copy })
        if (offline) {
            logout(borrower)
            // The test reuses the Player instance. A fresh login only restores persistent fields.
            borrower.softTimers.stopAll()
            borrower.clear("gravestone_tile")
            borrower.clear("gravestone_time")
            borrower.clear("borrowed_from")
        }

        lender.open("returned_items")
        fun reclaim() {
            lender.interfaceOption("returned_items", "item", "Reclaim", item = hat)
        }

        reclaim()
        assertEquals(hat, lender.loanReturnedItems[0])
        assertEquals(0, lender.inventory.count(hat.id))
        assertEquals(deadline, lender["lend_timeout", 0])

        // Reclaim before the next periodic check, including when the borrower is offline.
        setCurrentTime { deadline * 1000L }
        reclaim()
        assertEquals(1, lender.inventory.count(hat.id))
        assertTrue(lender.loanReturnedItems.isEmpty())
        assertFalse(lender.contains("lend_timeout"))
        if (offline) login(borrower)
        assertFalse(borrower.contains("borrowed_item"))
        assertFalse(borrower.inventory.contains(copy))
        assertFalse(borrower.equipment.contains(copy))
        repeat(2) { reclaim() }
        tick(110)
        assertEquals(1, lender.inventory.count(hat.id))
        assertTrue(lender.loanReturnedItems.isEmpty())
        assertFalse(lender.inventory.contains(copy))
        assertEquals(1, borrower.inventory.count(hat.id) + FloorItems.at(pile).sumOf { if (it.id == hat.id) it.amount else 0 })
        assertTrue(FloorItems.at(pile).none { it.id == copy })
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `opening Returned Items at expiry retires only an untracked matching copy`(incoming: Boolean) {
        val lender = createPlayer(emptyTile)
        val borrower = createPlayer(emptyTile.addY(1))
        val hat = Item("blue_partyhat")
        val copy = "blue_partyhat_lent"
        lender.loanReturnedItems.add(hat.id)
        Loan.lendItem(borrower, lender, hat.id, 1)
        lender.inventory.add(hat.id)
        if (incoming) {
            val other = createPlayer(emptyTile.addX(1))
            other.loanReturnedItems.add(hat.id)
            Loan.lendItem(lender, other, hat.id, 2)
        } else {
            // Reproduce the old grave bug where the lender picked up the borrowed copy.
            borrower.inventory.remove(copy)
            lender.inventory.add(copy)
        }
        val deadline = lender["lend_timeout", 0]
        setCurrentTime { (deadline - 1L) * 1000 }
        assertEquals("in less than a minute", Loan.getExpiry(lender, "lend_timeout"))
        setCurrentTime { deadline * 1000L }
        lender.open("returned_items")
        assertFalse(lender.contains("lent_item_id"))
        assertFalse(lender.contains("lend_timeout"))
        assertEquals(hat, lender.loanReturnedItems[0])
        repeat(2) { lender.interfaceOption("returned_items", "item", "Reclaim", item = hat) }
        assertEquals(2, lender.inventory.count(hat.id))
        assertEquals(incoming, lender.inventory.contains(copy))
        assertEquals(incoming, lender.contains("borrowed_item"))
        assertTrue(lender.loanReturnedItems.isEmpty())
        assertFalse(borrower.inventory.contains(copy))
        assertFalse(borrower.contains("borrowed_item"))
    }

    @Test
    fun `discard after collection only removes the stray lent variant`() {
        val lender = createPlayer(emptyTile)
        lender.inventory.add("blue_partyhat", "blue_partyhat_lent", "blue_partyhat")
        lender.itemOption("Discard", "blue_partyhat_lent")
        tick()
        assertEquals(2, lender.inventory.count("blue_partyhat"))
        assertFalse(lender.inventory.contains("blue_partyhat_lent"))
        assertTrue(lender.loanReturnedItems.isEmpty())
    }

    @Test
    fun `discarding an active loan does not release the original early`() {
        val lender = createPlayer(emptyTile)
        val borrower = createPlayer(emptyTile.addY(1))
        lender.loanReturnedItems.add("blue_partyhat")
        Loan.lendItem(borrower, lender, "blue_partyhat", 1)
        borrower.itemOption("Discard", "blue_partyhat_lent")
        tick()
        borrower.dialogueContinue()
        borrower.dialogueOption(1)
        tick()
        assertFalse(borrower.inventory.contains("blue_partyhat_lent"))
        assertFalse(borrower.contains("borrowed_item"))
        assertTrue(lender.contains("lent_item_id"))
        assertEquals(epochSeconds() + 3600, lender["lend_timeout", 0])
        assertEquals(1, lender.loanReturnedItems.count("blue_partyhat"))
    }

    private fun login(lender: Player) {
        Players.add(lender)
        Spawn.player(lender)
    }

    private fun logout(borrower: Player) {
        Despawn.player(borrower)
        Players.remove(borrower)
    }

    private fun acceptTrade(sender: Player, receiver: Player) {
        sender.interfaceOption("trade_main", "accept", "Accept")
        receiver.interfaceOption("trade_main", "accept", "Accept")
        tick()
        sender.interfaceOption("trade_confirm", "accept", "Accept")
        receiver.interfaceOption("trade_confirm", "accept", "Accept")
        tick()
    }

    private fun setupTradeWithLend(id: String = "abyssal_whip", tile: Tile = emptyTile): Pair<Player, Player> {
        val lender = createPlayer(tile, "lender")
        val borrower = createPlayer(tile.addY(1), "borrower")
        lender.inventory.add(id)
        lender.playerOption(borrower, "Trade with")
        borrower.playerOption(lender, "Trade with")
        tick()
        return Pair(lender, borrower)
    }
}
