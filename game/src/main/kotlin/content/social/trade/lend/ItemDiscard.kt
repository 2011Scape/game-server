package content.social.trade.lend

import com.github.michaelbull.logging.InlineLogger
import content.entity.player.dialogue.type.choice
import content.entity.player.dialogue.type.item
import content.social.trade.lend.Loan.getExpiry
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.data.definition.ItemDefinitions
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.remove

class ItemDiscard : Script {

    val logger = InlineLogger()

    init {
        itemOption("Discard") { (item, slot) ->
            if (!item.def.lent) {
                return@itemOption
            }
            if (get("borrowed_item", "") != item.id) {
                if (inventory.remove(slot, item.id)) {
                    logger.info { "$this discarded un-borrowed item $item" }
                }
                return@itemOption
            }
            val loan = ItemDefinitions.get(item.def.lendId).stringId
            item(
                loan,
                """
                <col=00007f>~ Loan expires ${getExpiryMessage(this)} ~</col>
                If you discard this item, it will disappear.
                You won't be able to pick it up again.
            """,
            )

            choice("Really discard item?") {
                option("Yes, discard it. I won't need it again.") {
                    if (get("borrowed_item", "") == item.id && inventory[slot].id == item.id) {
                        Loan.returnLoan(this)
                        message("You discard the borrowed item.")
                    }
                }
                option("No, I'll keep hold of it.")
            }
        }
    }

    /**
     * Lent item discarding
     */

    fun getExpiryMessage(player: Player): String = if (player.contains("borrow_timeout")) {
        getExpiry(player, "borrow_timeout")
    } else {
        "after logout"
    }
}
