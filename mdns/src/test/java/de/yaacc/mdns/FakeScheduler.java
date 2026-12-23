package de.yaacc.mdns;

import java.util.ArrayList;
import java.util.List;

/** A clock that is moved by hand; the tasks run in the order of their time (and of their creation), on the thread that calls {@link #advance}. */
final class FakeScheduler implements Scheduler {

    private static final class Task implements Cancellable {
        final long at;
        final long seq;
        final Runnable run;
        boolean cancelled;

        Task(long at, long seq, Runnable run) {
            this.at = at;
            this.seq = seq;
            this.run = run;
        }

        @Override
        public void cancel() {
            cancelled = true;
        }
    }

    private final List<Task> tasks = new ArrayList<Task>();
    private long now;
    private long seq;

    @Override
    public long now() {
        return now;
    }

    @Override
    public Cancellable schedule(Runnable task, long delayMs) {
        Task t = new Task(now + Math.max(0, delayMs), seq++, task);
        tasks.add(t);
        return t;
    }

    /** Moves the time by {@code ms} and runs every task that is due on the way, at its own time. */
    void advance(long ms) {
        long end = now + ms;
        while (true) {
            Task next = null;
            for (Task t : tasks) {
                if (t.cancelled || t.at > end) continue;
                if (next == null || t.at < next.at || (t.at == next.at && t.seq < next.seq)) next = t;
            }
            if (next == null) break;
            tasks.remove(next);
            now = next.at;
            next.run.run();
        }
        now = end;
    }

    int pending() {
        int n = 0;
        for (Task t : tasks) {
            if (!t.cancelled) n++;
        }
        return n;
    }
}
