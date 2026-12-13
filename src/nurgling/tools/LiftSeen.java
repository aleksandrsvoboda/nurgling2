package nurgling.tools;

import nurgling.NConfig;

import java.util.ArrayList;
import java.util.List;

/**
 * Objects the player has lifted that no {@link LiftKinds} kind covers, kept in the config so the
 * Carrier window can offer them as buttons ("Seen lifted"). Shared by every character.
 */
public final class LiftSeen {
    private LiftSeen() {
    }

    /** The remembered resource names, oldest first. */
    public static List<String> names() {
        List<String> res = new ArrayList<>();
        Object v = NConfig.get(NConfig.Key.liftSeen);
        if (v instanceof List<?>) {
            for (Object o : (List<?>) v)
                if (o instanceof String && !res.contains(o))
                    res.add((String) o);
        }
        return res;
    }

    /** Called when the player is seen carrying an object with this resource name. */
    public static synchronized void note(String resName) {
        if (resName == null || !resName.startsWith("gfx/terobjs/") || LiftKinds.kindOf(resName) != null)
            return;
        List<String> cur = names();
        if (cur.contains(resName))
            return;
        cur.add(resName);
        NConfig.set(NConfig.Key.liftSeen, new ArrayList<Object>(cur));
    }

    public static synchronized void forget(String resName) {
        List<String> cur = names();
        if (cur.remove(resName))
            NConfig.set(NConfig.Key.liftSeen, new ArrayList<Object>(cur));
    }
}
