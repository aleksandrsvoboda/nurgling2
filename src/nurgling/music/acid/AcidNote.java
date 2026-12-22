package nurgling.music.acid;

import haven.Message;
import haven.Resource;
import haven.Sprite;

/**
 * Stands in for the game's note overlay when the player is acid: it makes no sound itself, it tells the player's
 * {@link AcidVoice} when the note ends (the server sends the end later, as an update).
 */
public final class AcidNote extends Sprite implements Sprite.CUpd {
    private final AcidVoice voice;
    private final int key;
    public final double ns;
    /** The end, once the server sent it; 0 before. */
    public volatile double ne = 0;

    AcidNote(Sprite.Owner owner, Resource res, AcidVoice voice, int key, double ns) {
        super(owner, res);
        this.voice = voice;
        this.key = key;
        this.ns = ns;
    }

    void end(double ne) {
        if (ne <= 0 || this.ne > 0)
            return;
        this.ne = ne;
        if (voice != null)
            voice.noteOff(key, ne);
    }

    @Override
    public void update(Message sdt) {
        sdt.uint8();
        sdt.int32();
        sdt.float32();
        if (!sdt.eom())
            end(sdt.float32());
    }
}
