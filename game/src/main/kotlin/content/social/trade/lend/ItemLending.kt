package content.social.trade.lend

import content.social.trade.lend.Loan.endLoan
import content.social.trade.lend.Loan.returnLoan
import content.social.trade.loanReturnedItems
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.client.variable.remaining
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.timer.*
import java.util.concurrent.TimeUnit

/**
 * Reschedule timers on player login
 * On logout return items borrowed or lent until logout
 */

class ItemLending : Script {

    init {
        playerSpawn {
            checkBorrowComplete(this)
            checkLoanComplete(this)
        }

        playerDespawn {
            checkBorrowUntilLogout(this)
            checkLoanUntilLogout(this)
        }

        timerStart("borrow_message") { nextCheck(this, "borrow_timeout") }
        timerStart("loan_message") { nextCheck(this, "lend_timeout") }

        timerTick("borrow_message", ::checkExpiry)
        timerTick("loan_message") {
            if (contains("lend_timeout") && remaining("lend_timeout", epochSeconds()) <= 0) Timer.CANCEL else nextCheck(this, "lend_timeout")
        }

        timerStop("loan_message") { logout ->
            if (!logout) {
                endLoan(this)
            }
        }

        timerStop("borrow_message") { logout ->
            if (!logout) {
                returnLoan(this)
            }
        }
    }

    private fun nextCheck(player: Player, key: String): Int {
        val expiry: Int = player[key] ?: return TimeUnit.MINUTES.toTicks(1)
        return TimeUnit.SECONDS.toTicks((expiry - epochSeconds()).coerceIn(1, 60))
    }

    fun checkExpiry(player: Player): Int {
        if (!player.contains("borrow_timeout")) {
            return Timer.CONTINUE
        }
        val remaining = player.remaining("borrow_timeout", epochSeconds())
        if (remaining <= 0) {
            player.message("Your loan has expired; the item you borrowed will now be returned to its owner.")
            return Timer.CANCEL
        } else if (remaining == 60) {
            player.message("The item you borrowed will be returned to its owner in a minute.")
        }
        return nextCheck(player, "borrow_timeout")
    }

    fun checkBorrowComplete(player: Player) {
        if (!player.contains("borrowed_item")) {
            return
        }
        val remaining = player.remaining("borrow_timeout", epochSeconds())
        if (remaining <= 0) {
            player.message("The item you borrowed has been returned to its owner.")
            returnLoan(player)
        } else {
            player.softTimers.start("borrow_message", true)
        }
    }

    fun checkLoanComplete(player: Player) {
        if (!player.loanReturnedItems.isFull()) {
            return
        }
        val remaining = player.remaining("lend_timeout", epochSeconds())
        if (remaining <= 0) {
            endLoan(player)
        } else {
            player["lent_item_id"] = player.loanReturnedItems[0].def.id
            player["lent_item_amount"] = player.loanReturnedItems[0].amount
            player.softTimers.start("loan_message", true)
        }
    }

    fun checkBorrowUntilLogout(player: Player) {
        if (!player.contains("borrow_timeout") && player.contains("borrowed_item")) {
            returnLoan(player)
        }
    }

    fun checkLoanUntilLogout(player: Player) {
        if (!player.contains("lend_timeout") && player.loanReturnedItems.isFull() && player.contains("lent_to")) {
            endLoan(player)
        }
    }
}
