package nurgling.localres;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the server says when a localized resource is inspected. The strings are the server's message keys
 * as clients' translation tables list them: {@code Quality: %s} and {@code Will refill in %s days|hours|
 * minutes|seconds|second}. The value is read loosely - a whole number, a decimal, or a range such as
 * "2-3" (a range uses its low end, so the timer is never late).
 */
public final class LocalResNotice {
    public enum Kind {QUALITY, REFILL}

    private static final long SEC = 1000L;
    private static final long MIN = 60 * SEC;
    private static final long HOUR = 60 * MIN;
    private static final long DAY = 24 * HOUR;

    private static final String NUM = "(\\d+(?:[.,]\\d+)?)";
    private static final Pattern QUALITY = Pattern.compile("^\\s*Quality:\\s*" + NUM + "\\s*\\.?\\s*$");
    private static final Pattern REFILL = Pattern.compile(
        "^\\s*Will refill in\\s+" + NUM + "(?:\\s*(?:-|–|to)\\s*" + NUM + ")?\\s*(day|hour|minute|second)s?\\s*\\.?\\s*$",
        Pattern.CASE_INSENSITIVE);

    public final Kind kind;
    /** The quality, for {@link Kind#QUALITY}. */
    public final double quality;
    /** The time to refill in ms, for {@link Kind#REFILL}. */
    public final long refillMs;
    /** The server's line as it came. */
    public final String text;

    private LocalResNotice(Kind kind, double quality, long refillMs, String text) {
        this.kind = kind;
        this.quality = quality;
        this.refillMs = refillMs;
        this.text = text;
    }

    /** The notice, or null when it is neither line. */
    public static LocalResNotice parse(String text) {
        if(text == null)
            return null;
        Matcher q = QUALITY.matcher(text);
        if(q.matches())
            return new LocalResNotice(Kind.QUALITY, num(q.group(1)), 0, text.trim());
        Matcher r = REFILL.matcher(text);
        if(r.matches()) {
            double v = num(r.group(1));
            if(r.group(2) != null)
                v = Math.min(v, num(r.group(2)));
            long ms = Math.round(v * unit(r.group(3)));
            if(ms <= 0)
                return null;
            return new LocalResNotice(Kind.REFILL, 0, ms, text.trim());
        }
        return null;
    }

    private static double num(String s) {
        return Double.parseDouble(s.replace(',', '.'));
    }

    private static long unit(String u) {
        switch(u.toLowerCase(Locale.ROOT)) {
            case "day": return DAY;
            case "hour": return HOUR;
            case "minute": return MIN;
            default: return SEC;
        }
    }
}
