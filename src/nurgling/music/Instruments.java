package nurgling.music;

import java.util.List;

/** The game's instruments, by in-game name (tooltip of gfx/invobjs/...). */
public final class Instruments {
    public static final String ANY = "Any";

    /** In-game names, and the General MIDI program used to preview each one. */
    public static final List<String> NAMES = List.of(
            "Flute", "Lute", "Drum & Sticks", "Fiddle & Bow", "Bagpipe", "Harmonica", "Clay Cuckoo", "Wildgoat Lur");
    private static final int[] PREVIEW_PROGRAM = {73, 24, 116, 40, 109, 22, 79, 60};

    private Instruments() {
    }

    public static boolean isInstrument(String name) {
        return name != null && NAMES.contains(name);
    }

    public static int previewProgram(String name) {
        int i = NAMES.indexOf(name);
        return i < 0 ? 73 : PREVIEW_PROGRAM[i];
    }

    /** How many notes to assume at once before the keyboard is open and says. The wiki lists only the Lute as playing chords. */
    public static int assumedPoly(String name) {
        return "Lute".equals(name) ? 3 : 1;
    }
}
