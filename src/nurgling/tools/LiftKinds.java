package nurgling.tools;

import nurgling.i18n.L10n;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The kinds of liftable objects the Carrier window offers as icon buttons, and the filter that turns a
 * pick into a test on a gob's resource name.
 *
 * <p>Each kind matches exact resource names (a Wooden Chest is not a Large Chest), except logs, which
 * use Chopper's rule, and boulders, which match a prefix. Objects lifted by hand that no kind covers
 * are remembered by {@link LiftSeen} and picked as {@code seen:<res name>}.
 */
public final class LiftKinds {
    public static final String SEEN = "seen:";

    public static final class Kind {
        public final String id;
        /** The resource the button's icon comes from. */
        public final String icon;
        private final Predicate<String> test;

        Kind(String id, String icon, Predicate<String> test) {
            this.id = id;
            this.icon = icon;
            this.test = test;
        }

        public boolean matches(String resName) {
            return resName != null && test.test(resName);
        }

        public String label() {
            return L10n.get("lift.kind." + id);
        }
    }

    public static final class Group {
        public final String id;
        public final List<Kind> kinds;

        Group(String id, List<Kind> kinds) {
            this.id = id;
            this.kinds = kinds;
        }

        public String title() {
            return L10n.get("lift.group." + id);
        }
    }

    public static final List<Group> GROUPS = List.of(
        new Group("storage", List.of(
            exact("chest", "paginae/bld/chest", "chest"),
            exact("largechest", "paginae/bld/largechest", "largechest"),
            exact("exquisitechest", "paginae/bld/exquisitechest", "exquisitechest"),
            exact("coffer", "paginae/bld/coffer", "coffer"),
            exact("crate", "paginae/bld/crate", "crate"),
            exact("linencrate", "paginae/bld/linencrate", "linencrate"),
            exact("cupboard", "paginae/bld/cupboard", "cupboard"),
            exact("barrel", "paginae/bld/barrel", "barrel"),
            exact("baskets", "paginae/bld/wbasket",
                "wbasket", "strawbasket", "birchbasket", "leatherbasket", "thatchbasket"))),
        new Group("farm", List.of(
            exact("gardenpot", "gfx/invobjs/gardenpot", "gardenpot"),
            exact("trough", "paginae/bld/trough", "trough"),
            exact("beehive", "paginae/bld/beehive", "beehive"),
            exact("chickencoop", "paginae/bld/chickencoop", "chickencoop"),
            exact("rabbithutch", "paginae/bld/rabbithutch", "rabbithutch"),
            exact("dreca", "paginae/bld/dreca", "dreca"),
            exact("ttub", "paginae/bld/ttub", "ttub"))),
        new Group("raw", List.of(
            // Same rule as Chopper: every tree's log, never the tree or its stump
            new Kind("logs", "gfx/invobjs/wblock-oak",
                n -> n.startsWith("gfx/terobjs/trees/") && n.endsWith("log")),
            new Kind("boulders", "gfx/invobjs/granite", n -> n.startsWith("gfx/terobjs/bumlings/")))));

    private LiftKinds() {
    }

    private static Kind exact(String id, String icon, String... terobjs) {
        Set<String> names = new java.util.HashSet<>();
        for (String t : terobjs)
            names.add("gfx/terobjs/" + t);
        return new Kind(id, icon, names::contains);
    }

    public static List<Kind> all() {
        List<Kind> res = new ArrayList<>();
        for (Group g : GROUPS)
            res.addAll(g.kinds);
        return res;
    }

    public static Kind kind(String id) {
        for (Group g : GROUPS)
            for (Kind k : g.kinds)
                if (k.id.equals(id))
                    return k;
        return null;
    }

    /** The kind that covers this resource name, or null. */
    public static Kind kindOf(String resName) {
        for (Group g : GROUPS)
            for (Kind k : g.kinds)
                if (k.matches(resName))
                    return k;
        return null;
    }

    /**
     * A test on resource names for this pick: any picked kind, any picked seen-lifted name, or the
     * typed text as a substring, as the old text box matched. With nothing picked, the typed text alone
     * decides, and empty text matches everything, as before.
     */
    public static Predicate<String> filter(Collection<String> picked, String other) {
        List<Predicate<String>> parts = new ArrayList<>();
        if (picked != null) {
            for (String id : picked) {
                if (id.startsWith(SEEN)) {
                    String res = id.substring(SEEN.length());
                    parts.add(res::equals);
                } else {
                    Kind k = kind(id);
                    if (k != null)
                        parts.add(k::matches);
                }
            }
        }
        String text = other == null ? "" : other;
        if (parts.isEmpty() || !text.trim().isEmpty()) {
            NAlias alias = new NAlias(text);
            parts.add(alias::matches);
        }
        return n -> {
            if (n == null)
                return false;
            for (Predicate<String> p : parts)
                if (p.test(n))
                    return true;
            return false;
        };
    }

    /** What the pick means, for messages: "Wooden Chest, Logs, Sled". */
    public static String describe(Collection<String> picked, String other) {
        return String.join(", ", labels(picked, other));
    }

    /** One label per picked button, then the typed text in quotes. */
    public static List<String> labels(Collection<String> picked, String other) {
        List<String> names = new ArrayList<>();
        if (picked != null) {
            for (String id : picked) {
                if (id.startsWith(SEEN)) {
                    names.add(seenLabel(id.substring(SEEN.length())));
                } else {
                    Kind k = kind(id);
                    if (k != null)
                        names.add(k.label());
                }
            }
        }
        if (other != null && !other.trim().isEmpty())
            names.add("\"" + other.trim() + "\"");
        return names;
    }

    /** "gfx/terobjs/vehicle/rowboat" -> "rowboat". */
    public static String baseName(String resName) {
        int i = resName.lastIndexOf('/');
        return i < 0 ? resName : resName.substring(i + 1);
    }

    /** A seen-lifted object's label: its base name, capitalised. */
    public static String seenLabel(String resName) {
        String b = baseName(resName);
        return b.isEmpty() ? resName : Character.toUpperCase(b.charAt(0)) + b.substring(1);
    }
}
