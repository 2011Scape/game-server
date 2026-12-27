package content.social.trade.lend

import com.github.michaelbull.logging.InlineLogger
import content.entity.player.bank.bank
import content.social.trade.loanReturnedItems
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.client.ui.chat.plural
import world.gregs.voidps.engine.client.variable.hasClock
import world.gregs.voidps.engine.client.variable.start
import world.gregs.voidps.engine.data.definition.ItemDefinitions
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.event.AuditLog
import world.gregs.voidps.engine.inv.*
import world.gregs.voidps.engine.timer.epochSeconds
import java.util.concurrent.TimeUnit

object Loan {
    private val logger = InlineLogger()

    // Reading the display time must not clear a deadline before its timer runs.
    fun getSecondsRemaining(player: Player, timeKey: String): Int = (player[timeKey, 0] - epochSeconds()).coerceAtLeast(0)

    private fun getMinutesRemaining(player: Player, timeKey: String): Int = TimeUnit.SECONDS.toMinutes(getSecondsRemaining(player, timeKey).toLong()).toInt()

    private fun removeCopy(player: Player, item: String): Boolean = player.inventory.remove(item) || player.equipment.remove(item) || player.bank.remove(item) || player.beastOfBurden.remove(item)

    // A lender could previously pick up the lent variant from a grave. Preserve any genuine incoming loan.
    fun removeStrayCopy(player: Player) {
        val original = player.loanReturnedItems[0]
        if (original.isEmpty() || original.def.lendId == -1) {
            return
        }
        val copy = ItemDefinitions.get(original.def.lendId)
        if (copy.lent && player["borrowed_item", ""] != copy.stringId && removeCopy(player, copy.stringId)) {
            AuditLog.event(player, "returned", copy.stringId, player.name)
        }
    }

    fun returnLoan(player: Player) {
        val item: String = player["borrowed_item"] ?: return
        val name: String? = player["borrowed_from"]
        if (!removeCopy(player, item)) {
            logger.warn { "Player doesn't have lent item to remove $player $item" }
        }
        player.softTimers.clear("borrow_message")
        player.clear("borrowed_item")
        player.clear("borrowed_from")
        player.clear("borrow_timeout")
        AuditLog.event(player, "returned", item, name)

        val lender = Players.find(name ?: return) ?: return
        // Losing or discarding a fixed-term loan does not shorten the agreed duration.
        if (lender["lent_to", ""] == player.name && !lender.hasClock("lend_timeout", epochSeconds())) {
            stopLending(lender)
        }
    }

    fun endLoan(player: Player) {
        val name: String? = player["lent_to"]
        val borrower = name?.let { Players.find(it) }
        if (borrower != null && borrower["borrowed_from", ""] == player.name) {
            returnLoan(borrower)
            borrower.message("The item you borrowed has been returned to its owner.")
        } else {
            stopLending(player)
        }
    }

    // Trade already placed the original in the collection box. Only release the claim.
    private fun stopLending(player: Player) {
        player.softTimers.clear("loan_message")
        player.clear("lend_timeout")
        player.clear("lent_to")
        player.clear("lent_item_id")
        player.clear("lent_item_amount")
        player.message("The item you lent has been returned to your collection box.")
    }

    fun lendItem(borrower: Player, lender: Player, item: String, duration: Int) {
        val def = ItemDefinitions.get(item)
        val lend = ItemDefinitions.get(def.lendId).stringId
        if (!borrower.inventory.add(lend)) {
            logger.error { "Unable to add $lender's loan $item '$lend' for $duration to $borrower" }
            return
        }
        if (duration > 0) {
            val seconds = TimeUnit.HOURS.toSeconds(duration.toLong()).toInt()
            val now = epochSeconds()
            borrower.start("borrow_timeout", seconds, now)
            lender.start("lend_timeout", seconds, now)
        }
        borrower["borrowed_item"] = lend
        borrower["borrowed_from"] = lender.name
        borrower.softTimers.start("borrow_message")

        lender["lent_to"] = borrower.name
        lender["lent_item_id"] = lender.loanReturnedItems[0].def.id
        lender["lent_item_amount"] = lender.loanReturnedItems[0].amount
        lender.softTimers.start("loan_message")
    }

    fun getExpiry(player: Player, key: String): String {
        val remaining = getMinutesRemaining(player, key)
        if (remaining == 0) {
            return "in less than a minute"
        }
        val hours = remaining / 60
        val minutes = remaining.rem(60)
        val hour = if (hours > 0) " $hours ${"hour".plural(hours)}" else ""
        val minute = if (minutes > 0) " $minutes ${"minute".plural(minutes)}" else ""
        return "in$hour$minute"
    }
}
