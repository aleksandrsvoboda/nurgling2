package nurgling.combat;

import java.util.HashMap;
import java.util.Map;

/**
 * Hit points per creature, from the Ring of Brodgar creatures table. The server never sends a
 * creature's health, so the fight overlay's HP bar is this number minus the red damage numbers
 * seen on the creature.
 *
 * Keys are full resource names (what {@code gob.ngob.name} reports), each checked against the
 * res server. Wiki values written "~N" use N. Ranged entries use the top of the range. Creatures
 * the wiki gives no HP for, or lists as unknown, are left out on purpose: they get no bar.
 */
public final class CreatureHp {
    private static final Map<String, Integer> MAX = new HashMap<>();

    private static void put(int hp, String... resNames) {
        for (String res : resNames)
            MAX.put("gfx/kritter/" + res, hp);
    }

    static {
        put(70, "adder/adder");
        put(50, "ants/ants", "ants/redants");
        /* Wild aurochs. Domestic cattle share this resource, but livestock are slaughtered from a
         * menu, not fought, so anything in the fight list under this name is an aurochs. */
        put(350, "cattle/cattle");
        put(250, "badger/badger");
        put(90, "bat/bat");
        put(850, "bear/bear");
        put(1250, "bear/polarbear");
        put(100, "beaver/beaver");
        put(450, "boar/boar");
        put(1, "bogturtle/bogturtle");
        put(1200, "boreworm/boreworm");
        put(50000, "spermwhale/spermwhale");
        put(1800, "caveangler/caveangler");          // wiki: 1200-1800
        put(1000, "cavelouse/cavelouse");
        put(120, "rat/caverat");
        put(20000, "chasmconch/chasmconch");
        put(10, "chicken/rooster", "chicken/hen");
        put(180, "eagleowl/eagleowl");
        put(110, "fox/fox");
        put(200, "goat/billy", "goat/nanny");
        put(250, "goldeneagle/goldeneagle");
        put(500, "ooze/greenooze");                  // wiki: 60-500, by mine level
        put(320, "greyseal/greyseal");
        put(40, "hedgehog/hedgehog");
        put(400, "lynx/lynx");
        put(10, "mallard/mallard-m", "mallard/mallard-f");
        put(4000, "mammoth/mammoth");
        put(30, "mole/mole");
        put(800, "moose/moose");
        put(200, "sheep/sheep");                     // mouflon and sheep, both 200
        put(20000, "orca/orca");
        put(100, "otter/otter");
        put(130, "pelican/pelican");
        put(150, "pig/hog", "pig/sow");
        put(10, "quail/quail");
        put(30, "rabbit/rabbit");
        put(200, "reddeer/reddeer");
        put(150, "roedeer/roedeer");
        put(200, "reindeer/reindeer");
        put(10, "rockdove/rockdove");
        put(10, "seagull/seagull");
        put(10, "squirrel/squirrel");
        put(90, "stoat/stoat");
        put(150, "swan/swan");
        put(1000, "troll/troll");                    // wiki: 1000+
        put(900, "walrus/walrus");
        put(50, "wildbees/beeswarm");                // wild bees
        put(300, "goat/wildgoat");
        put(320, "horse/horse");                     // wild horse; domestic stallion/mare unknown
        put(500, "wolf/wolf");
        put(300, "wolverine/wolverine");
        put(120, "woodgrouse/woodgrouse-m");
        put(10, "woodgrouse/woodgrouse-f");
    }

    /** Maximum hit points for a creature resource, or -1 when it has no known HP. */
    public static int max(String resName) {
        if (resName == null)
            return -1;
        Integer hp = MAX.get(resName);
        return (hp == null) ? -1 : hp;
    }

    private CreatureHp() {
    }
}
