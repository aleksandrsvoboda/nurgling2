package nurgling.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CreatureDamageTest {

    @Test
    void listedCreaturesUseWikiHp() {
        assertEquals(450, CreatureHp.max("gfx/kritter/boar/boar"));
        assertEquals(1250, CreatureHp.max("gfx/kritter/bear/polarbear"));
        assertEquals(150, CreatureHp.max("gfx/kritter/roedeer/roedeer"));
        assertEquals(1800, CreatureHp.max("gfx/kritter/caveangler/caveangler"));
        assertEquals(50, CreatureHp.max("gfx/kritter/ants/ants"));
        assertEquals(120, CreatureHp.max("gfx/kritter/woodgrouse/woodgrouse-m"));
        assertEquals(10, CreatureHp.max("gfx/kritter/woodgrouse/woodgrouse-f"));
    }

    @Test
    void unlistedThingsHaveNoHp() {
        assertEquals(-1, CreatureHp.max(null));
        assertEquals(-1, CreatureHp.max("gfx/borka/body"));
        assertEquals(-1, CreatureHp.max("gfx/kritter/horse/stallion"));
        assertEquals(-1, CreatureHp.max("gfx/kritter/ptarmigan/ptarmigan"));
        assertEquals(-1, CreatureHp.max("gfx/kritter/frog/frog"));
    }

    @Test
    void hitsAddUpPerGob() {
        CreatureDamage d = new CreatureDamage();
        d.hit(1, 30, 0);
        d.hit(1, 12, 5);
        d.hit(2, 7, 5);
        assertEquals(42, d.taken(1, 6));
        assertEquals(7, d.taken(2, 6));
        assertEquals(0, d.taken(3, 6));
    }

    @Test
    void damageIsForgottenAfterQuietTimeOrDeath() {
        CreatureDamage d = new CreatureDamage();
        d.hit(1, 30, 0);
        d.hit(2, 30, 0);
        assertEquals(30, d.taken(1, CreatureDamage.FORGET_AFTER));
        assertEquals(0, d.taken(1, CreatureDamage.FORGET_AFTER + 1));
        d.forget(2);
        assertEquals(0, d.taken(2, 1));
    }

    @Test
    void aNewHitRestartsTheQuietTimer() {
        CreatureDamage d = new CreatureDamage();
        d.hit(1, 30, 0);
        d.hit(1, 5, CreatureDamage.FORGET_AFTER - 10);
        assertEquals(35, d.taken(1, CreatureDamage.FORGET_AFTER + 100));
    }

    @Test
    void estimateSubtractsDamage() {
        CreatureDamage.Estimate e = CreatureDamage.estimate(450, 202);
        assertEquals(248, e.cur);
        assertEquals(450, e.max);
        assertFalse(e.grown);
    }

    @Test
    void estimateGrowsWhenACreatureOutlivesItsListedHp() {
        CreatureDamage.Estimate e = CreatureDamage.estimate(450, 470);
        assertTrue(e.grown);
        assertEquals(45, e.cur);
        assertEquals(515, e.max);
        CreatureDamage.Estimate tiny = CreatureDamage.estimate(1, 3);
        assertEquals(1, tiny.cur);
        assertEquals(4, tiny.max);
    }
}
