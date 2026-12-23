package de.yaacc.mdns;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Announces one service (RFC 6762 sections 8 and 9, RFC 6763): probes the instance name and the host name, takes another name if somebody has them, announces the
 * records twice, answers the questions for them and says goodbye on stop.
 *
 * <p>Answers go to the multicast group also when the question asked for a unicast answer (allowed by RFC 6762 section 5.4). Questions with the truncated
 * bit are answered as they are. Everything runs on the thread of the {@link Scheduler}; the listener is called from there.
 */
public final class Advertiser {

    public interface Listener {
        /** The name is free and the service is announced; called again after a rename. {@code instanceName} is the name that is used. */
        void onRegistered(String instanceName);

        /** Too many conflicts: the advertiser has stopped. */
        void onFailed();
    }

    static final long TTL_SERVICE = 4500;
    static final long TTL_HOST = 120;
    static final int PROBES = 3;
    static final long PROBE_GAP_MS = 250;
    static final long ANNOUNCE_GAP_MS = 1000;
    static final long ANSWER_DELAY_MIN_MS = 20;
    static final long ANSWER_DELAY_SPAN_MS = 101; // 20 to 120 ms
    static final long RATE_LIMIT_MS = 1000;
    static final long TIE_WAIT_MS = 1000;
    static final int MAX_RENAMES = 15;

    private static final DnsName ENUMERATION = DnsName.of("_services._dns-sd._udp.local");

    private enum State { IDLE, PROBING, REGISTERED }

    private static final class Pending {
        final List<DnsRecord> answers;
        final List<DnsRecord> additionals;
        Scheduler.Cancellable task;

        Pending(List<DnsRecord> answers, List<DnsRecord> additionals) {
            this.answers = answers;
            this.additionals = additionals;
        }
    }

    private final DnsName type;
    private final byte[] ip;
    private final int port;
    private final List<String> txt;
    private final Sender sender;
    private final Scheduler scheduler;
    private final Random random;
    private final Listener listener;

    private String instanceName;
    private String hostLabel;
    private DnsName instance;
    private DnsName host;
    private State state = State.IDLE;
    private int probeCount;
    private int renames;
    private boolean announced;
    private boolean waitingAfterTie;
    private Scheduler.Cancellable timer;
    private Scheduler.Cancellable announceTimer;
    private final List<Pending> pending = new ArrayList<Pending>();
    private final Map<String, Long> lastSent = new HashMap<String, Long>();

    public Advertiser(String instanceName, DnsName type, String hostLabel, byte[] ipv4, int port, List<String> txt, Sender sender, Scheduler scheduler, Random random, Listener listener) {
        if (ipv4.length != 4) throw new IllegalArgumentException("an IPv4 address has four bytes");
        this.type = type;
        this.ip = ipv4.clone();
        this.port = port;
        this.txt = new ArrayList<String>(txt);
        this.sender = sender;
        this.scheduler = scheduler;
        this.random = random;
        this.listener = listener;
        this.instanceName = instanceName;
        this.hostLabel = hostLabel;
        names();
        DnsRecord.txt(instance, TTL_SERVICE, true, this.txt); // refuses a text that is too long now rather than later
    }

    private void names() {
        List<String> labels = new ArrayList<String>();
        labels.add(instanceName);
        labels.addAll(type.labels());
        instance = DnsName.ofLabels(labels.toArray(new String[0]));
        host = DnsName.ofLabels(hostLabel, "local");
    }

    // ------------------------------------------------------------------ life

    public void start() {
        if (state != State.IDLE) return;
        renames = 0;
        lastSent.clear();
        beginProbing((long) random.nextInt((int) (PROBE_GAP_MS + 1)));
    }

    /** Sends the goodbye if the service was announced, and stops all timers. */
    public void stop() {
        if (state == State.IDLE) return;
        cancelAll();
        if (announced) {
            DnsMessage bye = DnsMessage.response();
            bye.answers.add(ptr().withTtl(0));
            bye.answers.add(srv().withTtl(0));
            bye.answers.add(txtRecord().withTtl(0));
            bye.answers.add(a().withTtl(0));
            sender.send(bye.toBytes());
        }
        announced = false;
        state = State.IDLE;
    }

    private void cancelAll() {
        if (timer != null) timer.cancel();
        if (announceTimer != null) announceTimer.cancel();
        timer = null;
        announceTimer = null;
        for (Pending p : pending) {
            if (p.task != null) p.task.cancel();
        }
        pending.clear();
    }

    // ------------------------------------------------------------------ probing and announcing

    private void beginProbing(long delay) {
        cancelAll();
        state = State.PROBING;
        waitingAfterTie = false;
        probeCount = 0;
        timer = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                probeTick();
            }
        }, delay);
    }

    private void probeTick() {
        timer = null;
        if (state != State.PROBING) return;
        if (probeCount < PROBES) {
            DnsMessage probe = DnsMessage.query();
            probe.questions.add(new DnsMessage.Question(instance, DnsRecord.TYPE_ANY, true));
            probe.questions.add(new DnsMessage.Question(host, DnsRecord.TYPE_ANY, true));
            probe.authorities.add(srv().withTtl(TTL_SERVICE));
            probe.authorities.add(a());
            sender.send(probe.toBytes());
            probeCount++;
            timer = scheduler.schedule(new Runnable() {
                @Override
                public void run() {
                    probeTick();
                }
            }, PROBE_GAP_MS);
        } else {
            register();
        }
    }

    private void register() {
        state = State.REGISTERED;
        announced = true;
        announce();
        announceTimer = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                announceTimer = null;
                if (state == State.REGISTERED) announce();
            }
        }, ANNOUNCE_GAP_MS);
        listener.onRegistered(instanceName);
    }

    private void announce() {
        DnsMessage m = DnsMessage.response();
        m.answers.add(ptr());
        m.answers.add(srv());
        m.answers.add(txtRecord());
        m.answers.add(a());
        sendResponse(m);
    }

    private void sendResponse(DnsMessage m) {
        long now = scheduler.now();
        for (DnsRecord r : m.answers) lastSent.put(key(r), now);
        sender.send(m.toBytes());
    }

    // ------------------------------------------------------------------ the records

    private DnsRecord ptr() {
        return DnsRecord.ptr(type, TTL_SERVICE, false, instance);
    }

    private DnsRecord enumeration() {
        return DnsRecord.ptr(ENUMERATION, TTL_SERVICE, false, type);
    }

    private DnsRecord srv() {
        return DnsRecord.srv(instance, TTL_SERVICE, true, 0, 0, port, host);
    }

    private DnsRecord txtRecord() {
        return DnsRecord.txt(instance, TTL_SERVICE, true, txt);
    }

    private DnsRecord a() {
        return DnsRecord.a(host, TTL_HOST, true, ip);
    }

    private static String key(DnsRecord r) {
        return r.name().toString().toLowerCase(java.util.Locale.ROOT) + "/" + r.type() + "/" + (r.type() == DnsRecord.TYPE_PTR ? r.target().toString().toLowerCase(java.util.Locale.ROOT) : "");
    }

    // ------------------------------------------------------------------ input

    /** A message from the network. Our own packets that come back are harmless: they have our data. */
    public void handle(DnsMessage m) {
        if (state == State.IDLE) return;
        if (m.response) {
            handleResponse(m);
        } else if (state == State.PROBING) {
            handleProbe(m);
        } else {
            answer(m);
        }
    }

    private void handleResponse(DnsMessage m) {
        List<DnsRecord> seen = new ArrayList<DnsRecord>(m.answers);
        seen.addAll(m.additionals);
        seen.addAll(m.authorities);
        boolean instanceConflict = false;
        boolean hostConflict = false;
        for (DnsRecord r : seen) {
            if (r.isGoodbye()) continue;
            if (r.name().equals(instance)) {
                DnsRecord ours = r.type() == DnsRecord.TYPE_SRV ? srv() : r.type() == DnsRecord.TYPE_TXT ? txtRecord() : null;
                if (ours == null || !ours.sameData(r)) instanceConflict = true;
            } else if (r.name().equals(host)) {
                if (r.type() != DnsRecord.TYPE_A || !a().sameData(r)) hostConflict = true;
            }
        }
        if (instanceConflict || hostConflict) {
            rename(instanceConflict, hostConflict);
            return;
        }
        // somebody else has sent what we were going to send: ours is not needed (RFC 6762 section 7.4)
        for (Iterator<Pending> it = pending.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            for (Iterator<DnsRecord> ai = p.answers.iterator(); ai.hasNext(); ) {
                DnsRecord ours = ai.next();
                for (DnsRecord theirs : m.answers) {
                    if (ours.sameData(theirs) && theirs.ttl() * 2 >= ours.ttl()) {
                        ai.remove();
                        break;
                    }
                }
            }
            if (p.answers.isEmpty()) {
                if (p.task != null) p.task.cancel();
                it.remove();
            }
        }
    }

    private void rename(boolean instanceConflict, boolean hostConflict) {
        cancelAll();
        announced = false;
        if (++renames > MAX_RENAMES) {
            state = State.IDLE;
            listener.onFailed();
            return;
        }
        if (instanceConflict) instanceName = nextInstanceName(instanceName);
        if (hostConflict) hostLabel = nextHostLabel(hostLabel);
        names();
        lastSent.clear();
        beginProbing((long) random.nextInt((int) (PROBE_GAP_MS + 1)));
    }

    /** Another host probes for names while we do: the greater data wins; the loser waits a second and tries again (RFC 6762 section 8.2). */
    private void handleProbe(DnsMessage m) {
        if (waitingAfterTie) return; // the wait of a second is not made longer by the next probe
        for (DnsRecord theirs : m.authorities) {
            DnsRecord ours = theirs.name().equals(instance) && theirs.type() == DnsRecord.TYPE_SRV ? srv() : theirs.name().equals(host) && theirs.type() == DnsRecord.TYPE_A ? a() : null;
            if (ours != null && !ours.sameData(theirs) && theirs.compareData(ours) > 0) {
                cancelAll();
                timer = scheduler.schedule(new Runnable() {
                    @Override
                    public void run() {
                        beginProbing(0);
                    }
                }, TIE_WAIT_MS);
                waitingAfterTie = true;
                return;
            }
        }
    }

    // ------------------------------------------------------------------ answering

    private void answer(DnsMessage m) {
        List<DnsRecord> answers = new ArrayList<DnsRecord>();
        for (DnsMessage.Question q : m.questions) {
            boolean any = q.type == DnsRecord.TYPE_ANY;
            if (q.name.equals(type)) {
                if (any || q.type == DnsRecord.TYPE_PTR) add(answers, ptr());
            } else if (q.name.equals(ENUMERATION)) {
                if (any || q.type == DnsRecord.TYPE_PTR) add(answers, enumeration());
            } else if (q.name.equals(instance)) {
                if (any || q.type == DnsRecord.TYPE_SRV) add(answers, srv());
                if (any || q.type == DnsRecord.TYPE_TXT) add(answers, txtRecord());
            } else if (q.name.equals(host)) {
                if (any || q.type == DnsRecord.TYPE_A) add(answers, a());
            }
        }
        for (Iterator<DnsRecord> it = answers.iterator(); it.hasNext(); ) {
            DnsRecord ours = it.next();
            for (DnsRecord known : m.answers) {
                if (known.sameData(ours) && known.ttl() * 2 >= ours.ttl()) {
                    it.remove();
                    break;
                }
            }
        }
        if (answers.isEmpty()) return;
        List<DnsRecord> additionals = new ArrayList<DnsRecord>();
        boolean shared = false;
        for (DnsRecord r : answers) {
            if (r.type() == DnsRecord.TYPE_PTR) {
                shared = true;
                if (r.name().equals(type)) {
                    add(additionals, srv());
                    add(additionals, txtRecord());
                    add(additionals, a());
                }
            } else if (r.type() == DnsRecord.TYPE_SRV) {
                add(additionals, a());
            }
        }
        for (Iterator<DnsRecord> it = additionals.iterator(); it.hasNext(); ) {
            DnsRecord extra = it.next();
            for (DnsRecord r : answers) {
                if (r.sameData(extra)) {
                    it.remove();
                    break;
                }
            }
        }
        final Pending p = new Pending(answers, additionals);
        if (!shared) {
            send(p);
            return;
        }
        pending.add(p);
        p.task = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                pending.remove(p);
                send(p);
            }
        }, ANSWER_DELAY_MIN_MS + (long) random.nextInt((int) ANSWER_DELAY_SPAN_MS));
    }

    private static void add(List<DnsRecord> list, DnsRecord r) {
        for (DnsRecord x : list) {
            if (x.sameData(r)) return;
        }
        list.add(r);
    }

    private void send(Pending p) {
        long now = scheduler.now();
        for (Iterator<DnsRecord> it = p.answers.iterator(); it.hasNext(); ) {
            Long last = lastSent.get(key(it.next()));
            if (last != null && now - last < RATE_LIMIT_MS) it.remove();
        }
        if (p.answers.isEmpty()) return;
        DnsMessage r = DnsMessage.response();
        r.answers.addAll(p.answers);
        r.additionals.addAll(p.additionals);
        sendResponse(r);
    }

    // ------------------------------------------------------------------ names

    /** "Name" becomes "Name (2)", "Name (2)" becomes "Name (3)" (RFC 6763 appendix D); the label stays within 63 bytes. */
    static String nextInstanceName(String name) {
        String base = name;
        int n = 2;
        if (name.endsWith(")")) {
            int open = name.lastIndexOf(" (");
            if (open >= 0 && allDigits(name.substring(open + 2, name.length() - 1))) {
                base = name.substring(0, open);
                n = Integer.parseInt(name.substring(open + 2, name.length() - 1)) + 1;
            }
        }
        return fit(base, " (" + n + ")");
    }

    /** "phone" becomes "phone-2", "phone-2" becomes "phone-3". */
    static String nextHostLabel(String label) {
        String base = label;
        int n = 2;
        int dash = label.lastIndexOf('-');
        if (dash > 0 && allDigits(label.substring(dash + 1))) {
            base = label.substring(0, dash);
            n = Integer.parseInt(label.substring(dash + 1)) + 1;
        }
        return fit(base, "-" + n);
    }

    private static boolean allDigits(String s) {
        if (s.isEmpty() || s.length() > 9) return false;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        }
        return true;
    }

    private static String fit(String base, String suffix) {
        String b = base;
        while ((b + suffix).getBytes(StandardCharsets.UTF_8).length > DnsName.MAX_LABEL && !b.isEmpty()) {
            b = b.substring(0, b.length() - 1);
            if (!b.isEmpty() && Character.isHighSurrogate(b.charAt(b.length() - 1))) b = b.substring(0, b.length() - 1);
        }
        return b + suffix;
    }
}
