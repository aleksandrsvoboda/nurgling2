package nurgling.tasks;

import java.util.function.BooleanSupplier;

/** Waits until a wall-clock time (seconds, as System.currentTimeMillis()/1000), or until {@code keepWaiting} turns false. */
public class WaitUntilTime extends NTask {
    private final double until;
    private final BooleanSupplier keepWaiting;

    public WaitUntilTime(double until, BooleanSupplier keepWaiting) {
        this.until = until;
        this.keepWaiting = keepWaiting;
        this.infinite = true;
    }

    @Override
    public boolean check() {
        return System.currentTimeMillis() / 1000.0 >= until || !keepWaiting.getAsBoolean();
    }
}
