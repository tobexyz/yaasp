package de.yaacc.mdns;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Looks for the instances of one service type (RFC 6762 section 5, RFC 6763 section 4): sends the PTR query, repeats it with a doubling interval, keeps what is
 * answered in a {@link ServiceCache} and tells the listener which services were found, changed or lost. It asks again for records that are about to run out.
 *
 * <p>Everything runs on the thread of the {@link Scheduler}: {@link #start}, {@link #stop} and {@link #handle} are to be called from there, and the listener is
 * called from there too.
 */
public final class Browser {

    public interface Listener {
        void onFound(ServiceCache.Service service);

        void onUpdated(ServiceCache.Service service);

        void onLost(ServiceCache.Service service);
    }

    static final long FIRST_DELAY_MIN_MS = 20;
    static final long FIRST_DELAY_SPAN_MS = 101; // 20 to 120 ms
    static final long START_INTERVAL_MS = 1000;
    static final long MAX_INTERVAL_MS = 60_000;
    private static final int MAX_QUERY_BYTES = 1400;

    private final DnsName type;
    private final Sender sender;
    private final Scheduler scheduler;
    private final Random random;
    private final Listener listener;
    private final ServiceCache cache;

    private boolean started;
    private long interval;
    private Scheduler.Cancellable queryTask;
    private Scheduler.Cancellable wakeTask;

    public Browser(DnsName type, Sender sender, Scheduler scheduler, Random random, Listener listener) {
        this.type = type;
        this.sender = sender;
        this.scheduler = scheduler;
        this.random = random;
        this.listener = listener;
        this.cache = new ServiceCache(type, 512);
    }

    public void start() {
        if (started) return;
        started = true;
        interval = START_INTERVAL_MS;
        queryTask = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                queryTick();
            }
        }, FIRST_DELAY_MIN_MS + (long) random.nextInt((int) FIRST_DELAY_SPAN_MS));
    }

    /** Stops the queries and forgets what was heard; no event is sent for the services that are gone with it. */
    public void stop() {
        started = false;
        if (queryTask != null) queryTask.cancel();
        if (wakeTask != null) wakeTask.cancel();
        queryTask = null;
        wakeTask = null;
    }

    /** The services that are complete now. */
    public List<ServiceCache.Service> services() {
        return cache.services();
    }

    /** A message from the network (any: queries of others are ignored here). */
    public void handle(DnsMessage m) {
        if (!started || !m.response) return;
        List<DnsRecord> records = new ArrayList<DnsRecord>(m.answers);
        records.addAll(m.additionals);
        dispatch(cache.addAll(records, scheduler.now()));
        scheduleWake();
    }

    // ------------------------------------------------------------------

    private void queryTick() {
        if (!started) return;
        sendQuery(true);
        final long delay = interval;
        interval = Math.min(interval * 2, MAX_INTERVAL_MS);
        queryTask = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                queryTick();
            }
        }, delay);
    }

    private void sendQuery(boolean withType) {
        long now = scheduler.now();
        DnsMessage q = DnsMessage.query();
        if (withType) q.questions.add(new DnsMessage.Question(type, DnsRecord.TYPE_PTR, false));
        q.questions.addAll(cache.questions(now));
        if (q.questions.isEmpty()) return;
        for (DnsMessage.Question question : q.questions) {
            if (question.type == DnsRecord.TYPE_PTR && question.name.equals(type)) {
                q.answers.addAll(cache.knownAnswers(now)); // the PTR records that are still good: the responders need not repeat them (RFC 6762 section 7.1)
                break;
            }
        }
        byte[] packet = q.toBytes();
        while (packet.length > MAX_QUERY_BYTES && !q.answers.isEmpty()) {
            q.answers.remove(q.answers.size() - 1);
            packet = q.toBytes();
        }
        sender.send(packet);
    }

    private void scheduleWake() {
        if (wakeTask != null) wakeTask.cancel();
        wakeTask = null;
        long next = Math.min(cache.nextDeadline(), cache.nextRefresh());
        if (next == Long.MAX_VALUE) return;
        wakeTask = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                wake();
            }
        }, Math.max(0, next - scheduler.now()));
    }

    private void wake() {
        wakeTask = null;
        if (!started) return;
        long now = scheduler.now();
        dispatch(cache.expire(now));
        sendQuery(false);
        scheduleWake();
    }

    private void dispatch(List<ServiceCache.Event> events) {
        for (ServiceCache.Event e : events) {
            if (!started) return;
            switch (e.kind) {
                case ServiceCache.Event.FOUND:
                    listener.onFound(e.service);
                    break;
                case ServiceCache.Event.UPDATED:
                    listener.onUpdated(e.service);
                    break;
                default:
                    listener.onLost(e.service);
                    break;
            }
        }
    }
}
