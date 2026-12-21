package nurgling.tasks;

import java.util.function.BooleanSupplier;

/** Waits until {@code done} turns true, checking once a tick. */
public class WaitCondition extends NTask {
    private final BooleanSupplier done;

    public WaitCondition(BooleanSupplier done) {
        this.done = done;
        this.infinite = true;
    }

    @Override
    public boolean check() {
        return done.getAsBoolean();
    }
}
