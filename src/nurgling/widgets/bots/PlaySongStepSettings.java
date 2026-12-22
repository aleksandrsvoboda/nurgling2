package nurgling.widgets.bots;

import haven.Coord;
import haven.GOut;
import haven.Label;
import haven.TextEntry;
import haven.UI;
import haven.Widget;
import nurgling.i18n.L10n;
import nurgling.music.Instruments;
import nurgling.music.SongLibrary;
import nurgling.scenarios.BotStep;
import nurgling.widgets.NDropbox;

import java.util.ArrayList;
import java.util.List;

/** The "Play song" scenario step's settings: song, instrument, tempo and how many times. */
public class PlaySongStepSettings extends Widget {
    public PlaySongStepSettings(BotStep step) {
        super(UI.scale(new Coord(320, 200)));
        List<String> songs = SongLibrary.list();
        List<String> insts = new ArrayList<>();
        insts.add(Instruments.ANY);
        insts.addAll(Instruments.NAMES);

        Widget prev = add(new Label(L10n.get("bard.songs")), Coord.z);
        NDropbox<String> songBox = add(new NDropbox<String>(UI.scale(280), Math.max(1, Math.min(12, songs.size())), UI.scale(22)) {
            @Override protected String listitem(int i) { return songs.get(i); }
            @Override protected int listitems() { return songs.size(); }
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item.replaceFirst("(?i)\\.(midi?|abc)$", ""), Coord.z); }
            @Override public void change(String item) {
                super.change(item);
                if (item != null)
                    step.setSetting("song", item);
            }
        }, prev.pos("bl").add(UI.scale(0, 4)));
        Object cur = step.getSetting("song");
        if (cur instanceof String && songs.contains(cur))
            songBox.change(songs.get(songs.indexOf(cur)));

        prev = add(new Label(L10n.get("bard.instrument")), songBox.pos("bl").add(UI.scale(0, 10)));
        NDropbox<String> instBox = add(new NDropbox<String>(UI.scale(180), insts.size(), UI.scale(22)) {
            @Override protected String listitem(int i) { return insts.get(i); }
            @Override protected int listitems() { return insts.size(); }
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.z); }
            @Override public void change(String item) {
                super.change(item);
                if (item != null)
                    step.setSetting("instrument", item);
            }
        }, prev.pos("bl").add(UI.scale(0, 4)));
        Object ci = step.getSetting("instrument");
        instBox.change(insts.get(Math.max(0, insts.indexOf(ci instanceof String ? ci : Instruments.ANY))));

        prev = add(new Label(L10n.get("bard.tempo")), instBox.pos("bl").add(UI.scale(0, 10)));
        Object ct = step.getSetting("tempo");
        add(new TextEntry(UI.scale(50), String.valueOf(ct instanceof Number ? ((Number) ct).intValue() : 100)) {
            @Override protected void changed() {
                super.changed();
                try {
                    step.setSetting("tempo", Integer.parseInt(text().trim()));
                } catch (NumberFormatException ignored) {
                }
            }
        }, prev.pos("ur").add(UI.scale(8, 0)));
        prev = add(new Label(L10n.get("step.play_song.times")), prev.pos("bl").add(UI.scale(0, 12)));
        Object cn = step.getSetting("times");
        add(new TextEntry(UI.scale(50), String.valueOf(cn instanceof Number ? ((Number) cn).intValue() : 1)) {
            @Override protected void changed() {
                super.changed();
                try {
                    step.setSetting("times", Integer.parseInt(text().trim()));
                } catch (NumberFormatException ignored) {
                }
            }
        }, prev.pos("ur").add(UI.scale(8, 0)));
        add(new Label(L10n.get("step.play_song.hint"), UI.scale(300)), prev.pos("bl").add(UI.scale(0, 12)));
        pack();
    }
}
