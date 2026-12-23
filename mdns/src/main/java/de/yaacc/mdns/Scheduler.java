package de.yaacc.mdns;

/**
 * The time and the timers of the module. The real one runs every task on one thread; the tests use a clock that they move by hand. All the classes of the module
 * are used from that one thread only.
 */
public interface Scheduler {

    /** The time in milliseconds (any origin, never going back). */
    long now();

    /** Runs the task once after the delay (0 or less: as soon as possible, after the task that runs now). */
    Cancellable schedule(Runnable task, long delayMs);

    interface Cancellable {
        /** Does nothing if the task has run already. */
        void cancel();
    }
}
