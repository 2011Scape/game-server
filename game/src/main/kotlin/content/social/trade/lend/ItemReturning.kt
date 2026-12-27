package content.social.trade.lend

import com.github.michaelbull.logging.InlineLogger
import content.social.trade.lend.Loan.getExpiry
import content.social.trade.lend.Loan.returnLoan
import content.social.trade.loanReturnedItems
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.chat.inventoryFull
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.sendInventory
import world.gregs.voidps.engine.inv.transact.TransactionError
import world.gregs.voidps.engine.inv.transact.operation.MoveItem.moveAll

class ItemReturning : Script {

    val logger = InlineLogger()

    init {
        interfaceOpened("returned_items") {
            refreshLoan(this)
            sendInventory(loanReturnedItems)
        }

        interfaceOption("Reclaim", "returned_items:item") {
            refreshLoan(this)
            if (contains("lend_timeout")) {
                message("Your item will be returned to you ${getExpiry(this, "lend_timeout")}.")
                return@interfaceOption
            }
            if (!contains("lent_item_id")) {
                returnItem(this)
                return@interfaceOption
            }
            if (!contains("lent_to")) {
                logger.warn { "Invalid item lending state; can't force claim an item when target has already logged out." }
                return@interfaceOption
            }

            message("Demanding return of item.")
            val name: String? = get("lent_to")
            val borrower = if (name == null) null else Players.find(name)
            if (borrower == null || borrower["borrowed_from", ""] != this.name) {
                message("There was an issue returning your item.")
                logger.warn { "Unable to find lent item borrower '$name'." }
                return@interfaceOption
            }

            returnLoan(borrower)
            returnItem(this)
            message("Your item has been returned.")
        }
    }

    // The deadline may pass before a timer tick or while the collection box is open.
    private fun refreshLoan(player: Player) {
        if (player.contains("lend_timeout") && Loan.getSecondsRemaining(player, "lend_timeout") == 0) {
            Loan.endLoan(player)
        }
    }

    fun returnItem(player: Player) {
        Loan.removeStrayCopy(player)
        player.loanReturnedItems.transaction {
            moveAll(player.inventory)
        }
        when (player.loanReturnedItems.transaction.error) {
            TransactionError.Invalid -> logger.info { "Return item issue: $player" }
            is TransactionError.Full -> player.inventoryFull()
            else -> player.clear("lent_to")
        }
    }
}
