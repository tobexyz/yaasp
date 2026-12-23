package de.yaacc.mdns;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/** The real {@link Scheduler}: one daemon thread runs every task, in the order of their time. */
public final class ThreadScheduler implements Scheduler {

    /** Told about a task that threw; the thread goes on. */
    public interface ErrorHandler {
        void onError(Throwable t);
    }

    private final ScheduledThreadPoolExecutor executor;
    private final ErrorHandler errors;

    public ThreadScheduler(final String threadName, ErrorHandler errors) {
        this.errors = errors;
        executor = new ScheduledThreadPoolExecutor(1, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, threadName);
                t.setDaemon(true);
                return t;
            }
        });
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        executor.setRemoveOnCancelPolicy(false);
    }

    @Override
    public long now() {
        return System.nanoTime() / 1_000_000L;
    }

    @Override
    public Cancellable schedule(final Runnable task, long delayMs) {
        Runnable guarded = new Runnable() {
            @Override
            public void run() {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    if (errors != null) errors.onError(e);
                }
            }
        };
        try {
            final ScheduledFuture<?> f = executor.schedule(guarded, Math.max(0, delayMs), TimeUnit.MILLISECONDS);
            return new Cancellable() {
                @Override
                public void cancel() {
                    f.cancel(false);
                }
            };
        } catch (RejectedExecutionException afterShutdown) {
            return new Cancellable() {
                @Override
                public void cancel() {}
            };
        }
    }

    /** Ends the thread; tasks that are still waiting are dropped. */
    public void shutdown() {
        executor.shutdownNow();
    }
}
