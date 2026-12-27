package content.entity.player.effect

import WorldTest
import content.area.wilderness.inWilderness
import content.entity.combat.attackers
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import playerOption
import walk
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.entity.character.mode.combat.CombatApi
import world.gregs.voidps.engine.entity.character.mode.combat.CombatAttack
import world.gregs.voidps.engine.entity.character.player.appearance
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.timer.toTicks
import world.gregs.voidps.type.Tile
import java.util.concurrent.TimeUnit

class WildernessSkullTest : WorldTest() {

    private val wild = Tile(3100, 3527)

    @Test
    fun `retaliating after the first attacker stops does not skull the defender`() {
        val attacker = createPlayer(wild)
        val defender = createPlayer(wild.addX(1))
        assertTrue(attacker.inWilderness)
        attacker.appearance.combatLevel = 90
        defender.appearance.combatLevel = 90
        attacker["auto_retaliate"] = false
        defender["auto_retaliate"] = false
        attacker.playerOption(defender, "Attack")
        tick(6)
        assertTrue(attacker.skulled)
        assertFalse(defender.skulled)

        attacker.walk(wild.addX(-2))
        tick(25)
        assertFalse(defender.attackers.contains(attacker))
        defender.playerOption(attacker, "Attack")
        tick(6)

        assertFalse(defender.skulled)
        assertTrue(attacker.skulled)
    }

    @Test
    fun `retaliation rights are per opponent and do not protect unrelated aggression`() {
        val attacker = createPlayer(wild)
        val defender = createPlayer(wild.addX(1))
        val other = createPlayer(wild.addY(1))
        CombatApi.start(attacker, defender)
        CombatApi.stop(attacker, defender)
        CombatApi.start(defender, attacker)
        assertFalse(defender.skulled)
        CombatApi.start(defender, other)
        assertTrue(defender.skulled)
        assertFalse(other.skulled)
    }

    @Test
    fun `unprovoked actual swing in ongoing combat skulls even without combat start`() {
        val attacker = createPlayer(wild)
        val target = createPlayer(wild.addX(1))
        CombatApi.attack(attacker, CombatAttack(target, 0, "crush", Item.EMPTY, "", false, 0))
        assertTrue(attacker.skulled)
        CombatApi.attack(target, CombatAttack(attacker, 0, "crush", Item.EMPTY, "", false, 0))
        assertFalse(target.skulled)
    }

    @Test
    fun `retaliation rights expire with the existing wilderness skull duration`() {
        val attacker = createPlayer(wild)
        val defender = createPlayer(wild.addX(1))
        CombatApi.start(attacker, defender)
        CombatApi.stop(attacker, defender)
        GameLoop.tick += TimeUnit.MINUTES.toTicks(10)
        CombatApi.start(defender, attacker)
        assertTrue(defender.skulled)
    }

    @Test
    fun `death removes prior retaliation rights`() {
        val attacker = createPlayer(wild)
        val defender = createPlayer(wild.addX(1))
        CombatApi.start(attacker, defender)
        defender.levels.set(Skill.Constitution, 0)
        tick(10)
        defender["in_wilderness"] = true
        CombatApi.start(defender, attacker)
        assertTrue(defender.skulled)
    }

    @Test
    fun `non wilderness combat does not skull`() {
        val attacker = createPlayer(emptyTile)
        val target = createPlayer(emptyTile.addX(1))
        CombatApi.start(attacker, target)
        CombatApi.attack(attacker, CombatAttack(target, 0, "crush", Item.EMPTY, "", false, 0))
        assertFalse(attacker.skulled)
    }
}
