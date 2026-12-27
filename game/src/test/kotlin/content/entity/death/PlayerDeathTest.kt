package content.entity.death

import WorldTest
import content.area.wilderness.inWilderness
import content.entity.combat.damageDealers
import content.entity.player.bank.bank
import content.entity.player.effect.skull
import content.entity.player.kept.ItemsKeptOnDeath
import content.skill.prayer.PrayerConfigs
import content.skill.prayer.praying
import content.social.trade.lend.Loan
import content.social.trade.loanReturnedItems
import floorItemOption
import interfaceOption
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import world.gregs.voidps.engine.client.ui.open
import world.gregs.voidps.engine.entity.character.npc.NPCs
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.exp.Experience
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.entity.item.floor.FloorItems
import world.gregs.voidps.engine.inv.*
import world.gregs.voidps.engine.timer.epochSeconds
import world.gregs.voidps.engine.timer.setCurrentTime
import world.gregs.voidps.type.Tile

class PlayerDeathTest : WorldTest() {
    private val wild = Tile(3100, 3600)
    private val original = "abyssal_whip"
    private val copy = "abyssal_whip_lent"

    @ParameterizedTest
    @CsvSource(
        "false, false, off, 3", "true, false, off, 3",
        "false, false, normal, 4", "true, false, normal, 4",
        "false, false, curses, 4", "true, false, curses, 4",
        "false, true, off, 0", "true, true, off, 0",
        "false, true, normal, 1", "true, true, normal, 1",
        "false, true, curses, 1", "true, true, curses, 1",
        "true, false, both, 4",
    )
    fun `Wilderness death keeps the displayed items and only drops the remainder`(pvp: Boolean, skull: Boolean, book: String, count: Int) {
        val player = createPlayer(wild)
        val killer = if (pvp) createPlayer(wild.addY(1)) else createNPC("giant_rat", wild.addY(1))
        assertTrue(player.inWilderness)
        val ranked = listOf("dragon_longsword", "rune_platebody", "rune_platebody", "rune_scimitar", "bronze_dagger")
        player.inventory.add(ranked.reversed().map { Item(it) })
        if (skull) player.skull()
        if (book != "off") {
            player[PrayerConfigs.PRAYERS] = if (book == "curses") book else "normal"
            player.experience.set(Skill.Prayer, Experience.MAXIMUM_EXPERIENCE)
            player.interfaceOption("prayer_list", "regular_prayers", optionIndex = 0, slot = if (book == "curses") 0 else 10)
            tick()
            assertTrue(player.praying("protect_item"))
            if (book == "both") player.addVarbit(PrayerConfigs.ACTIVE_CURSES, "protect_item")
        }
        val saved = ItemsKeptOnDeath.kept(player, ItemsKeptOnDeath.getAllOrdered(player))
        assertEquals(ranked.take(count), saved.map { it.id })
        player.damageDealers[killer] = 100
        player.levels.set(Skill.Constitution, 0)
        tick(10)

        assertEquals(saved, player.inventory.items.filter { it.isNotEmpty() })
        assertEquals(!pvp, NPCs.at(wild).any { it.id.startsWith("gravestone_") })
        val loot = FloorItems.at(wild).filter { it.id != "bones" }
        assertEquals(ranked.drop(count).sorted(), loot.map { it.id }.sorted())
        for (item in loot) {
            assertEquals(if (killer is Player) killer.name else player.name, item.owner)
        }
    }

    @ParameterizedTest
    @CsvSource("false, false, 2", "true, false, 0", "true, true, 0")
    fun `one hour loan crossing death and expiry is collectible exactly once`(skull: Boolean, protect: Boolean, ordinary: Int) {
        val lender = createPlayer(wild.addY(1))
        val borrower = createPlayer(wild)
        lender.loanReturnedItems.add(original)
        Loan.lendItem(borrower, lender, original, 1)
        val expiry = epochSeconds() + 3600
        assertEquals(expiry, borrower["borrow_timeout", 0])
        setCurrentTime { (expiry - 10L) * 1000 }
        borrower.inventory.add("dragon_longsword", "rune_platebody", "rune_scimitar")
        if (skull) borrower.skull()
        if (protect) borrower.addVarbit(PrayerConfigs.ACTIVE_PRAYERS, "protect_item")
        borrower.damageDealers[lender] = 100
        borrower.levels.set(Skill.Constitution, 0)
        tick(10)

        val kept = !skull || protect
        assertEquals(kept, borrower.inventory.contains(copy))
        assertEquals(kept, borrower.softTimers.contains("borrow_message"))
        assertEquals(ordinary, borrower.inventory.items.count { it.isNotEmpty() && it.id != copy })
        assertTrue(FloorItems.at(wild).none { it.id in setOf(copy, original, "coins") })
        reclaim(lender)
        assertEquals(Item(original), lender.loanReturnedItems[0])
        assertFalse(lender.inventory.contains(original))

        setCurrentTime { expiry * 1000L }
        tick(100)
        assertFalse(borrower.contains("borrowed_item"))
        assertFalse(borrower.contains("borrowed_from"))
        assertFalse(borrower.contains("borrow_timeout"))
        assertFalse(borrower.softTimers.contains("borrow_message"))
        assertFalse(lender.softTimers.contains("loan_message"))
        assertFalse(lender.contains("lend_timeout"))
        assertFalse(lender.contains("lent_item_id"))
        assertFalse(borrower.inventory.contains(copy))
        assertEquals(Item(original), lender.loanReturnedItems[0])
        reclaim(lender)
        reclaim(lender)
        tick(100)
        assertTrue(lender.loanReturnedItems.isEmpty())
        assertEquals(1, lender.inventory.count(original))
        assertTrue(FloorItems.at(wild).none { it.id == copy || it.id == original })
    }

    @ParameterizedTest
    @ValueSource(strings = ["equipment", "familiar", "bank"])
    fun `storage never creates transferable copies on death or demand`(storage: String) {
        val lender = createPlayer(wild.addY(1))
        val borrower = createPlayer(wild)
        lender.loanReturnedItems.add(original)
        Loan.lendItem(borrower, lender, original, 0)
        borrower.inventory.remove(copy)
        when (storage) {
            "equipment" -> borrower.equipment.set(3, copy)
            "familiar" -> borrower.beastOfBurden.set(0, copy)
            "bank" -> borrower.bank.set(0, copy)
        }
        borrower.levels.set(Skill.Constitution, 0)
        tick(10)
        assertTrue(FloorItems.at(wild).none { it.id == copy || it.id == original })
        tick(100)
        if (storage == "equipment") assertTrue(borrower.inventory.contains(copy))
        if (storage == "bank") assertTrue(borrower.bank.contains(copy))
        val activeLoan = lender.contains("lent_item_id")
        reclaim(lender)
        if (activeLoan) {
            // Demand returns an active loan to the collection box, not the inventory.
            assertEquals(Item(original), lender.loanReturnedItems[0])
            assertEquals(0, lender.inventory.count(original))
            assertFalse(lender.contains("lent_item_id"))
            assertFalse(borrower.contains("borrowed_item"))
            reclaim(lender)
        }
        assertEquals(1, lender.inventory.count(original))
        assertFalse(borrower.contains("borrowed_item"))
        assertTrue(listOf(borrower.inventory, borrower.equipment, borrower.bank, borrower.beastOfBurden).none { it.contains(copy) })
        assertTrue(FloorItems.at(wild).none { it.id == copy || it.id == original })
    }

    @Test
    fun `ordinary Wilderness tags and charged equipment retain their values`() {
        val player = createPlayer(wild)
        player.equipment.set(5, "dragonfire_shield_charged", 20)
        player.inventory.add("bronze_dagger")
        player.inventory.add("coins", 10)
        player.damageDealers[createNPC("giant_rat", wild.addY(1))] = 100
        player.levels.set(Skill.Constitution, 0)
        tick(10)

        assertEquals(Item("dragonfire_shield_charged", 20), player.inventory[0])
        assertTrue(player.inventory.contains("bronze_dagger"))
        assertEquals(1, player.inventory.count("coins"))
        assertEquals(9, FloorItems.first(wild, "coins").amount)
        assertTrue(FloorItems.at(wild).none { it.id.startsWith("dragonfire_shield") || it.id == "bronze_dagger" })
    }

    @Test
    fun `expiry during the death animation cannot restore a stale loan`() {
        val lender = createPlayer(wild.addY(1))
        val borrower = createPlayer(wild)
        lender.loanReturnedItems.add(original)
        Loan.lendItem(borrower, lender, original, 1)
        val expiry = epochSeconds() + 3600L
        tick(97)
        borrower.levels.set(Skill.Constitution, 0)
        setCurrentTime { expiry * 1000 }
        tick(10)
        reclaim(lender)
        assertEquals(1, lender.inventory.count(original))
        assertFalse(borrower.inventory.contains(copy))
        assertFalse(borrower.contains("borrowed_item"))
        assertTrue(FloorItems.at(wild).none { it.id == copy || it.id == original })
    }

    @Test
    fun `a borrowed partyhat outranks ordinary gear and separately owned rares`() {
        val borrower = createPlayer(wild)
        val lender = createPlayer(wild.addY(1))
        borrower.inventory.add("bronze_hatchet", "tinderbox", "small_fishing_net", "shrimps", "bucket", "empty_pot", "bread")
        borrower.inventory.add("bronze_pickaxe", "bronze_dagger", "bronze_sword", "wooden_shield", "shortbow")
        borrower.inventory.add("bronze_arrow", "air_rune", amount = 25)
        borrower.inventory.add("mind_rune", 15)
        borrower.inventory.add("water_rune", 6)
        borrower.inventory.add("earth_rune", 4)
        borrower.inventory.add("body_rune", 2)
        lender.loanReturnedItems.add("blue_partyhat")
        Loan.lendItem(borrower, lender, "blue_partyhat", 1)
        borrower.inventory.add("dragon_claws", "christmas_cracker", "blue_partyhat", "red_partyhat", "purple_partyhat")
        borrower.damageDealers[createNPC("skeleton_shield", wild.addY(2))] = 100
        borrower.levels.set(Skill.Constitution, 0)
        tick(10)
        val kept = borrower.inventory.items.filter { it.isNotEmpty() }.map { it.id }
        assertEquals(listOf("blue_partyhat_lent", "dragon_claws", "shortbow"), kept)
        assertTrue(FloorItems.at(wild).none { it.id in kept })
        assertEquals(1, FloorItems.at(wild).count { it.id == "blue_partyhat" })
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `lost dragon claws can be taken after a grave reveal or by the PvP killer`(pvp: Boolean) {
        val pile = Tile(3104, 3529)
        val player = createPlayer(pile)
        val other = createPlayer(pile.addY(-1))
        player.inventory.add("dragon_claws")
        player.skull()
        player.damageDealers[if (pvp) other else createNPC("skeleton_shield", pile.addX(1))] = 100
        player.levels.set(Skill.Constitution, 0)
        tick(10)
        val claws = FloorItems.first(pile, "dragon_claws")
        assertEquals(if (pvp) other.name else player.name, claws.owner)
        if (!pvp) {
            tick(660)
            assertNull(claws.owner)
        }
        other.floorItemOption(claws, "Take")
        tick(5)
        assertEquals(1, other.inventory.count("dragon_claws"))
        assertNull(FloorItems.firstOrNull(pile, "dragon_claws"))
    }

    private fun reclaim(lender: Player) {
        lender.open("returned_items")
        lender.interfaceOption("returned_items", "item", "Reclaim", item = Item(original))
    }
}
