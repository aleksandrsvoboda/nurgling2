package nurgling.iteminfo;

import haven.*;
import nurgling.NCore;
import nurgling.NGItem;
import nurgling.NStyle;
import nurgling.db.dao.ItemRecordDao;
import nurgling.db.service.ItemRecordService;
import nurgling.i18n.L10n;
import nurgling.styles.TooltipStyle;

import java.awt.image.BufferedImage;

/**
 * "Best seen: q200 (Karasique, 2 h ago)" on an item's tooltip: the best quality of that item any
 * villager's client has seen (item_records). Nothing when there is no record.
 */
public class NBestSeenInfo extends ItemInfo.Tip {
    private static Text.Foundry fnd = null;

    public NBestSeenInfo(Owner owner) {
        super(owner);
    }

    static ItemRecordDao.Record current(NGItem item) {
        ItemRecordService records = NCore.databaseManager == null ? null : NCore.databaseManager.getItemRecordService();
        return records == null ? null : records.best(item.name());
    }

    /** Whether the record changed since the tooltip was built, so it must be built again. */
    public static boolean stale(NGItem item) {
        return current(item) != item.bestTipShown;
    }

    @Override
    public int order() {
        return 250;
    }

    @Override
    public BufferedImage tipimg() {
        if (!(owner instanceof NGItem))
            return null;
        NGItem item = (NGItem) owner;
        ItemRecordDao.Record r = current(item);
        item.bestTipShown = r;
        if (r == null)
            return null;
        if (fnd == null)
            fnd = TooltipStyle.createFoundry(false, TooltipStyle.FONT_SIZE_BODY, NStyle.questDim);
        return fnd.render(line(r)).img;
    }

    /** "Best seen: q200 (Karasique, 2 h ago)", also used by the Storage window. */
    public static String line(ItemRecordDao.Record r) {
        return L10n.get("records.tip", Utils.odformat2(r.quality, 2), who(r), ago(r.seenAt));
    }

    /** The character that saw it, or where it came from for records without one. */
    public static String who(ItemRecordDao.Record r) {
        return r.seenBy != null ? r.seenBy : L10n.get("records.from_storage");
    }

    public static String ago(long at) {
        long min = Math.max(0, (System.currentTimeMillis() - at) / 60_000);
        if (min < 1)
            return L10n.get("records.just_now");
        if (min < 60)
            return L10n.get("records.ago_min", min);
        if (min < 48 * 60)
            return L10n.get("records.ago_h", min / 60);
        return L10n.get("records.ago_d", min / (24 * 60));
    }
}
