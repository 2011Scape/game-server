package content.entity.player.kept

import content.area.wilderness.inFullPvp
import content.area.wilderness.inWilderness
import content.entity.player.effect.skulled
import content.entity.player.inv.item.tradeable
import content.skill.prayer.praying
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.data.definition.EnumDefinitions
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.entity.item.ItemKept
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import java.util.*

object ItemsKeptOnDeath {

    fun getAllOrdered(player: Player): List<Item> = player.inventory.items
        .plus(player.equipment.items)
        .filter { it.isNotEmpty() && (!it.def.lent || it.id == player["borrowed_item", ""]) }
        .sortedByDescending { if (it.def.lent) Int.MAX_VALUE else it.def.cost }

    fun protectedCount(player: Player): Int {
        // Dangerous-arena deaths use skull-equivalent drop rules without applying the visible skull.
        val skullRules = player.skulled || player.tile in Areas["clan_wars_ffa_dangerous_arena"]
        var save = if (skullRules) 0 else 3
        if (player.praying("protect_item")) {
            save++
        }
        return save
    }

    fun kept(player: Player, items: List<Item>, save: Int = protectedCount(player)): List<Item> {
        if (items.isEmpty()) {
            return emptyList()
        }
        val queue = LinkedList(items)
        val kept = mutableListOf<Item>()
        val alwaysLost = EnumDefinitions.get("items_lost_on_death").map!!
        var count = 0
        while (count < save) {
            val item = queue.peek() ?: break
            // A borrowed item consumes the first available protection slot.
            if (item.def.lent) {
                kept.add(queue.pop())
                count++
                continue
            }
            if (alwaysLost.getOrDefault(item.def.id, 0) == 1) {
                queue.pop()
                continue
            }
            when (val type = item.def["kept", ItemKept.Wilderness]) {
                ItemKept.Never, ItemKept.Vanish -> {
                    queue.pop()
                    continue
                }
                ItemKept.Always, ItemKept.Reclaim, ItemKept.Wilderness -> {
                    // Ordinary gear shares the Wilderness default with explicitly tagged special items.
                    val ordinary = player.inWilderness && (item.tradeable || !item.def.contains("kept"))
                    if (type == ItemKept.Wilderness && player.inFullPvp && !ordinary) {
                        queue.pop()
                        continue
                    }
                    if (item.amount == 1) {
                        kept.add(queue.pop())
                    } else if (item.amount > 1) {
                        queue.pop()
                        queue.add(0, item.copy(amount = item.amount - 1))
                        kept.add(item.copy(amount = 1))
                    }
                }
            }
            count++
        }
        return kept
    }
}
