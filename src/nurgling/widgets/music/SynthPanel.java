package nurgling.widgets.music;

import haven.Button;
import haven.CheckBox;
import haven.Coord;
import haven.Dropbox;
import haven.GOut;
import haven.Label;
import haven.TextEntry;
import haven.UI;
import haven.Widget;
import nurgling.NConfig;
import nurgling.NStyle;
import nurgling.i18n.L10n;
import nurgling.music.Song;
import nurgling.music.acid.AcidKnobs;
import nurgling.music.acid.AcidPattern;
import nurgling.music.acid.AcidPreview;
import nurgling.music.Arranger;
import nurgling.widgets.nsettings.Panel;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings, Music, Synth: the one place for "Play as acid" and the 303 knobs. Changes apply at once (they are heard on
 * your next note, and by Nurgling listeners within a few notes); Test line plays an acid line on this PC.
 */
public class SynthPanel extends Panel {
    private static final Map<String, int[]> BUILT_IN = new LinkedHashMap<>();

    static {
        /* cutoff, resonance, env mod, decay, accent, square */
        BUILT_IN.put("Classic squelch", new int[]{5, 13, 10, 5, 12, 0});
        BUILT_IN.put("Deep", new int[]{2, 9, 6, 9, 8, 0});
        BUILT_IN.put("Screamer", new int[]{7, 15, 14, 3, 15, 0});
        BUILT_IN.put("Soft square", new int[]{6, 6, 5, 8, 6, 1});
    }

    private AcidKnobs knobs = AcidKnobs.current();
    private AcidKnobs drumKnobs = AcidKnobs.drums();
    private Button beatBtn;
    /** Drum kits: tune, kick decay, snap, hat decay, level. */
    static final java.util.Map<String, int[]> KITS = new java.util.LinkedHashMap<>();
    static {
        KITS.put("Classic", new int[]{8, 8, 8, 6, 11});
        KITS.put("Boom", new int[]{4, 14, 6, 9, 12});
        KITS.put("Tight", new int[]{11, 4, 12, 2, 11});
    }
    private final CheckBox acid;
    private final Button waveBtn, testBtn;
    private final TextEntry presetName;
    private final WrapText info;
    private final AcidPreview preview = new AcidPreview();
    private List<String> userPresets = new ArrayList<>();
    private Dropbox<String> userBox;

    public SynthPanel() {
        super(L10n.get("music.synth.title"));
        int x = UI.scale(10);
        acid = add(new CheckBox(L10n.get("acid.play_as_acid")), Coord.of(x, UI.scale(40)));
        acid.changed(a -> NConfig.set(NConfig.Key.acidInstruments, a));
        WrapText hint = add(new WrapText(UI.scale(540), L10n.get("music.synth.hint"), new java.awt.Color(150, 150, 150)), acid.pos("bl").add(UI.scale(0, 6)));

        String[] names = {L10n.get("acidseq.cutoff"), L10n.get("acidseq.resonance"), L10n.get("acidseq.envmod"), L10n.get("acidseq.decay"), L10n.get("acidseq.accent")};
        Widget prev = null;
        for (int k = 0; k < AcidKnobs.COUNT; k++) {
            final int knob = k;
            AcidKnob w = new AcidKnob(names[k], () -> knobs.v[knob], v -> {
                knobs.set(knob, v);
                knobs.save();
            });
            prev = add(w, prev == null ? hint.pos("bl").add(UI.scale(0, 16)) : prev.pos("ur").add(UI.scale(18, 0)));
        }
        waveBtn = add(new Button(UI.scale(90), "", () -> {
            knobs.square = !knobs.square;
            knobs.save();
            showWave();
        }), prev.pos("ur").add(UI.scale(20, 6)));
        testBtn = add(new Button(UI.scale(110), L10n.get("music.synth.test"), this::test), waveBtn.pos("ur").add(UI.scale(8, 0)));
        showWave();

        Label pl = add(new Label(L10n.get("music.synth.presets")), Coord.of(x, prev.pos("bl").y + UI.scale(22)));
        Widget b = pl;
        for (Map.Entry<String, int[]> e : BUILT_IN.entrySet()) {
            int[] v = e.getValue();
            b = add(new Button(UI.scale(120), e.getKey(), () -> apply(v)), b == pl ? pl.pos("bl").add(UI.scale(0, 6)) : b.pos("ur").add(UI.scale(6, 0)));
        }
        Label ul = add(new Label(L10n.get("music.synth.yours")), Coord.of(x, b.pos("bl").y + UI.scale(14)));
        userBox = add(new Dropbox<String>(UI.scale(200), 10, UI.scale(18)) {
            @Override protected String listitem(int i) { return userPresets.get(i); }
            @Override protected int listitems() { return userPresets.size(); }
            @Override protected void drawitem(GOut g, String item, int i) { g.text(item, Coord.of(UI.scale(3), UI.scale(1))); }
            @Override public void change(String item) {
                super.change(item);
                if (item != null) {
                    AcidKnobs k = userPreset(item);
                    if (k != null) {
                        knobs = k;
                        knobs.save();
                        showWave();
                    }
                }
            }
        }, ul.pos("bl").add(UI.scale(0, 6)));
        Button del = add(new Button(UI.scale(80), L10n.get("music.delete"), this::deletePreset), userBox.pos("ur").add(UI.scale(6, -3)));
        presetName = add(new TextEntry(UI.scale(200), ""), userBox.pos("bl").add(UI.scale(0, 12)));
        add(new Button(UI.scale(130), L10n.get("music.synth.save_preset"), this::savePreset), presetName.pos("ur").add(UI.scale(6, -3)));

        /* The drum machine: what a Drum sounds like, played as acid. */
        Label dl = add(new Label(L10n.get("music.drums.title")), presetName.pos("bl").add(UI.scale(0, 22)));
        String[] dn = {L10n.get("music.drums.tune"), L10n.get("music.drums.kick_decay"), L10n.get("music.drums.snap"),
                L10n.get("music.drums.hat_decay"), L10n.get("music.drums.level")};
        Widget dp = null;
        for (int k = 0; k < AcidKnobs.COUNT; k++) {
            final int knob = k;
            AcidKnob w = new AcidKnob(dn[k], () -> drumKnobs.v[knob], v -> {
                drumKnobs.set(knob, v);
                drumKnobs.saveDrums();
            });
            dp = add(w, dp == null ? dl.pos("bl").add(UI.scale(0, 8)) : dp.pos("ur").add(UI.scale(18, 0)));
        }
        beatBtn = add(new Button(UI.scale(110), L10n.get("music.drums.test"), this::testBeat), dp.pos("ur").add(UI.scale(20, 6)));
        Label kl = add(new Label(L10n.get("music.drums.kits")), dp.pos("bl").add(UI.scale(0, 14)));
        Widget kb = beatBtn;
        for (java.util.Map.Entry<String, int[]> e : KITS.entrySet()) {
            int[] v = e.getValue();
            kb = add(new Button(UI.scale(84), e.getKey(), () -> {
                for (int i = 0; i < AcidKnobs.COUNT; i++)
                    drumKnobs.set(i, v[i]);
                drumKnobs.saveDrums();
            }), kb == beatBtn ? Coord.of(kl.pos("ur").x + UI.scale(8), kl.c.y - UI.scale(3)) : kb.pos("ur").add(UI.scale(4, 0)));
        }
        info = add(new WrapText(UI.scale(540), "", NStyle.border), kl.pos("bl").add(UI.scale(0, 16)));
        loadPresets();
    }

    private void showWave() {
        waveBtn.change(L10n.get(knobs.square ? "acidseq.square" : "acidseq.saw"));
    }

    private void apply(int[] v) {
        for (int i = 0; i < AcidKnobs.COUNT; i++)
            knobs.set(i, v[i]);
        knobs.square = v[AcidKnobs.COUNT] != 0;
        knobs.save();
        showWave();
    }

    /** Two bars of the demo acid line, on this PC, with the knobs as they are. */
    private void test() {
        if (preview.playing()) {
            preview.stop();
            return;
        }
        AcidPattern p = AcidPattern.demo();
        List<Song.Note> notes = new ArrayList<>();
        for (Arranger.PlayNote n : p.bar(125)) {
            double off = n.tieNext ? n.off + 0.02 : n.off;
            notes.add(new Song.Note(n.key + Arranger.LOW_PITCH, n.on, off, n.accent ? 115 : 90));
        }
        List<Song.Part> parts = new ArrayList<>();
        parts.add(new Song.Part("test", 81, false, notes));
        preview.play(parts, p.barLength(125), 2, knobs.copy());
    }

    /** Two bars of a house beat on the drum machine, with its knobs as they are. */
    private void testBeat() {
        if (preview.playing()) {
            preview.stop();
            return;
        }
        double step = 60.0 / 125 / 4;
        List<Song.Note> notes = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            double t = i * step;
            java.util.function.IntConsumer hit = gm -> notes.add(new Song.Note(gm, t, t + step / 2, 90));
            if (i % 4 == 0) hit.accept(36);
            if (i % 4 == 2) hit.accept(46);
            else hit.accept(42);
            if (i % 8 == 4) hit.accept(39);
            if (i == 30) hit.accept(38);
            if (i == 31) { hit.accept(38); hit.accept(50); }
            if (i == 0) hit.accept(49);
        }
        List<Song.Part> parts = new ArrayList<>();
        parts.add(new Song.Part("beat", 116, true, notes));
        preview.play(parts, step * 32, 2, knobs.copy(), drumKnobs.copy());
    }

    private void loadPresets() {
        userPresets = new ArrayList<>();
        for (int i = 0; i < presets().length(); i++) {
            JSONObject o = presets().optJSONObject(i);
            if (o != null)
                userPresets.add(o.optString("name", "?"));
        }
    }

    private JSONArray presets() {
        Object raw = NConfig.get(NConfig.Key.acidPresets);
        if (raw instanceof String && !((String) raw).isEmpty()) {
            try {
                return new JSONArray((String) raw);
            } catch (JSONException e) {
                System.out.println("[Music] bad saved synth presets: " + e.getMessage());
            }
        }
        return new JSONArray();
    }

    private AcidKnobs userPreset(String name) {
        JSONArray a = presets();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && name.equals(o.optString("name")))
                return AcidKnobs.fromJson(o.optJSONObject("knobs") != null ? o.optJSONObject("knobs") : new JSONObject());
        }
        return null;
    }

    private void savePreset() {
        String name = presetName.text().trim();
        if (name.isEmpty()) {
            info.settext(L10n.get("music.synth.name_first"));
            return;
        }
        JSONArray a = presets();
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && !name.equals(o.optString("name")))
                out.put(o);
        }
        JSONObject o = new JSONObject();
        o.put("name", name);
        o.put("knobs", knobs.toJson());
        out.put(o);
        NConfig.set(NConfig.Key.acidPresets, out.toString());
        loadPresets();
        userBox.sel = name;
        info.settext(L10n.get("music.synth.saved", name));
    }

    private void deletePreset() {
        String name = userBox.sel;
        if (name == null)
            return;
        JSONArray a = presets();
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && !name.equals(o.optString("name")))
                out.put(o);
        }
        NConfig.set(NConfig.Key.acidPresets, out.toString());
        userBox.sel = null;
        loadPresets();
    }

    @Override
    public void load() {
        knobs = AcidKnobs.current();
        drumKnobs = AcidKnobs.drums();
        acid.a = Boolean.TRUE.equals(NConfig.get(NConfig.Key.acidInstruments));
        showWave();
        loadPresets();
    }

    @Override
    public void tick(double dt) {
        super.tick(dt);
        String t = L10n.get(preview.playing() ? "bard.stop_preview" : "music.synth.test");
        if (!t.equals(testBtn.text.text))
            testBtn.change(t);
        if (preview.error() != null && !preview.error().equals(info.texts))
            info.settext(preview.error());
    }

    @Override
    public void hide() {
        preview.stop();
        super.hide();
    }
}
