package content.entity.player.effect

import content.area.wilderness.inWilderness
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.entity.character.Character
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.appearance
import world.gregs.voidps.engine.entity.character.player.flagAppearance
import world.gregs.voidps.engine.timer.*
import java.util.concurrent.TimeUnit

private const val WILDERNESS_SKULL_MINUTES = 10

val Player.skulled: Boolean get() = skullCounter > 0

var Player.skullCounter: Int
    get() = get("skull_duration", 0)
    set(value) = set("skull_duration", value)

fun Player.skull(minutes: Int = WILDERNESS_SKULL_MINUTES, type: Int = 0) {
    set("skull", type)
    skullCounter = TimeUnit.MINUTES.toTicks(minutes) / 50
    softTimers.start("skull")
}

fun Player.unskull() {
    clear("skull")
    skullCounter = 0
    softTimers.stop("skull")
}

class Skull : Script {

    init {
        playerSpawn {
            if (skulled) {
                softTimers.restart("skull")
            }
        }

        combatStart { target ->
            recordWildernessAttack(target, newCombat = true)
        }

        // CombatStart is not emitted for another attacker while the target is under attack.
        combatAttack { (target) ->
            recordWildernessAttack(target, newCombat = false)
        }

        playerDeath {
            clearWildernessAggression()
        }

        timerStart("skull") {
            appearance.skull = this["skull", 0]
            flagAppearance()
            50
        }

        timerTick("skull") {
            if (--skullCounter <= 0) Timer.CANCEL else Timer.CONTINUE
        }

        timerStop("skull") {
            clear("skull")
            clear("skull_duration")
            appearance.skull = -1
            flagAppearance()
        }
    }
}

/** A PvP relationship outlives the current combat movement and is keyed by account. */
private data class WildernessAggression(val expiresAt: Int, val initiated: Boolean)

private fun Player.recentWildernessAggression(): MutableMap<String, WildernessAggression> {
    val history = getOrPut<MutableMap<String, WildernessAggression>>("wilderness_aggression") { mutableMapOf() }
    history.entries.removeIf { it.value.expiresAt <= GameLoop.tick }
    return history
}

private fun Player.recordWildernessAttack(target: Character, newCombat: Boolean) {
    if (!inWilderness || target !is Player || target === this) {
        return
    }
    val history = recentWildernessAggression()
    val otherHistory = target.recentWildernessAggression()
    // An opponent who started the fight grants a retaliation right, not the reverse.
    // The counterpart can still remember the relationship if one player has reconnected.
    val previous = history[target.accountName]
        ?: otherHistory[accountName]?.let { it.copy(initiated = !it.initiated) }
    if (previous != null && !previous.initiated) {
        history[target.accountName] = previous
        otherHistory[accountName] = previous.copy(initiated = true)
        return
    }
    if (newCombat || previous == null || !skulled) {
        skull()
    }
    val expiresAt = GameLoop.tick + TimeUnit.MINUTES.toTicks(WILDERNESS_SKULL_MINUTES)
    history[target.accountName] = WildernessAggression(expiresAt, initiated = true)
    otherHistory[accountName] = WildernessAggression(expiresAt, initiated = false)
}

private fun Player.clearWildernessAggression() {
    val history = get<MutableMap<String, WildernessAggression>>("wilderness_aggression") ?: return
    for (opponent in history.keys) {
        Players.findByAccount(opponent)?.get<MutableMap<String, WildernessAggression>>("wilderness_aggression")?.remove(accountName)
    }
    clear("wilderness_aggression")
}
