package de.yaacc.mdns;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The records a browser has heard for one service type, with their time to live, and the services that follow from them (RFC 6762 sections 5.2, 10 and RFC 6763).
 * A service is *found* when the PTR record (type to instance), the SRV record (host and port of the instance) and an A record of that host are all there and
 * alive; it is *updated* when the port, the host, the TXT attributes or the set of addresses change; it is *lost* when one of the needed records is gone.
 *
 * <p>Time is given by the caller (milliseconds, any origin), so the class is pure. Not thread safe.
 */
public final class ServiceCache {

    /** A service as the browser reports it. */
    public static final class Service {
        public final DnsName instance;
        public final DnsName host;
        public final int port;
        public final Map<String, String> txt;
        public final List<InetAddress> addresses;

        Service(DnsName instance, DnsName host, int port, Map<String, String> txt, List<InetAddress> addresses) {
            this.instance = instance;
            this.host = host;
            this.port = port;
            this.txt = Collections.unmodifiableMap(txt);
            this.addresses = Collections.unmodifiableList(addresses);
        }

        /** The name of the instance as the user knows it (the first label, for example "Living Room"). */
        public String name() {
            return instance.labels().get(0);
        }

        String signature() {
            StringBuilder s = new StringBuilder();
            s.append(host).append('|').append(port).append('|').append(txt).append('|');
            for (InetAddress a : addresses) s.append(a.getHostAddress()).append(',');
            return s.toString();
        }
    }

    public static final class Event {
        public static final int FOUND = 1;
        public static final int UPDATED = 2;
        public static final int LOST = 3;

        public final int kind;
        public final Service service;

        Event(int kind, Service service) {
            this.kind = kind;
            this.service = service;
        }
    }

    private static final long GOODBYE_MS = 1000;
    private static final int[] STAGES = {80, 85, 90, 95};
    private static final long ASK_GAP_MS = 1000;
    private static final int ASK_LIMIT = 3;
    /** At most this many questions go into one query; the rest waits for the next one, so that a query never outgrows a packet. */
    static final int MAX_QUESTIONS = 12;

    private static final class Entry {
        DnsRecord rec;
        long received;
        long expires;
        int stage;
        boolean goodbye;
    }

    private static final class Asked {
        int count;
        long last;
    }

    private final DnsName type;
    private final int max;
    private final List<Entry> entries = new ArrayList<Entry>();
    private final Map<DnsName, Service> published = new LinkedHashMap<DnsName, Service>();
    private final Map<String, Asked> asked = new HashMap<String, Asked>();
    private long now;

    /** @param type the service type, for example {@code _sendspin._tcp.local}; @param maxRecords how many records are kept at most */
    public ServiceCache(DnsName type, int maxRecords) {
        this.type = type;
        this.max = maxRecords;
    }

    public int size() {
        return entries.size();
    }

    // ------------------------------------------------------------------ input

    public List<Event> add(DnsRecord r, long now) {
        List<DnsRecord> one = new ArrayList<DnsRecord>(1);
        one.add(r);
        return addAll(one, now);
    }

    /** The records of one message. The address records are looked at last, so that an address may come before the SRV record that needs it. */
    public List<Event> addAll(List<DnsRecord> records, long now) {
        this.now = now;
        purge();
        for (DnsRecord r : records) {
            if (r.type() != DnsRecord.TYPE_A) store(r);
        }
        for (DnsRecord r : records) {
            if (r.type() == DnsRecord.TYPE_A && wantsHost(r.name())) store(r);
        }
        return diff();
    }

    /** Takes the records that ran out away and reports what that changes. */
    public List<Event> expire(long now) {
        this.now = now;
        purge();
        return diff();
    }

    private boolean wantsHost(DnsName host) {
        for (Entry e : entries) {
            if (e.rec.type() == DnsRecord.TYPE_SRV && e.rec.target().equals(host)) return true;
        }
        return false;
    }

    private boolean relevant(DnsRecord r) {
        switch (r.type()) {
            case DnsRecord.TYPE_PTR:
                return r.name().equals(type);
            case DnsRecord.TYPE_SRV:
            case DnsRecord.TYPE_TXT:
                return r.name().size() == type.size() + 1 && r.name().endsWith(type);
            case DnsRecord.TYPE_A:
                return true;
            default:
                return false;
        }
    }

    private void store(DnsRecord r) {
        if (!relevant(r)) return;
        Entry same = null;
        for (Entry e : entries) {
            if (e.rec.sameData(r)) {
                same = e;
                break;
            }
        }
        if (r.isGoodbye()) {
            if (same != null) {
                same.goodbye = true;
                same.expires = Math.min(same.expires, now + GOODBYE_MS);
            }
            return;
        }
        asked.remove(key(r.name(), r.type()));
        if (same != null) {
            same.rec = r;
            same.received = now;
            same.expires = now + r.ttl() * 1000;
            same.stage = 0;
            same.goodbye = false;
        } else {
            if (entries.size() >= max) return;
            Entry e = new Entry();
            e.rec = r;
            e.received = now;
            e.expires = now + r.ttl() * 1000;
            entries.add(e);
        }
        if (r.cacheFlush()) {
            // the records of the same name and type that are older than a second are replaced: they go one second from now (RFC 6762 section 10.2)
            for (Entry e : entries) {
                if (e.rec.type() == r.type() && e.rec.name().equals(r.name()) && !e.rec.sameData(r) && e.received < now - GOODBYE_MS) {
                    e.expires = Math.min(e.expires, now + GOODBYE_MS);
                }
            }
        }
    }

    private void purge() {
        for (Iterator<Entry> it = entries.iterator(); it.hasNext(); ) {
            if (it.next().expires <= now) it.remove();
        }
    }

    // ------------------------------------------------------------------ services

    /** The services that are complete now. */
    public List<Service> services() {
        return resolveAll();
    }

    private List<Service> resolveAll() {
        List<Service> out = new ArrayList<Service>();
        Set<DnsName> instances = new LinkedHashSet<DnsName>();
        for (Entry e : entries) {
            if (e.rec.type() == DnsRecord.TYPE_PTR && e.expires > now) instances.add(e.rec.target());
        }
        for (DnsName instance : instances) {
            Service s = resolve(instance);
            if (s != null) out.add(s);
        }
        return out;
    }

    private Service resolve(DnsName instance) {
        Entry srv = newest(instance, DnsRecord.TYPE_SRV);
        if (srv == null) return null;
        List<InetAddress> addresses = new ArrayList<InetAddress>();
        for (Entry e : entries) {
            if (e.rec.type() == DnsRecord.TYPE_A && e.expires > now && e.rec.name().equals(srv.rec.target())) {
                try {
                    InetAddress a = InetAddress.getByAddress(e.rec.address());
                    if (!addresses.contains(a)) addresses.add(a);
                } catch (UnknownHostException impossible) {
                    // four bytes are always an address
                }
            }
        }
        if (addresses.isEmpty()) return null;
        Entry txt = newest(instance, DnsRecord.TYPE_TXT);
        Map<String, String> attributes = txt == null ? new LinkedHashMap<String, String>() : txt.rec.txtMap();
        return new Service(instance, srv.rec.target(), srv.rec.port(), attributes, addresses);
    }

    private Entry newest(DnsName name, int type) {
        Entry best = null;
        for (Entry e : entries) {
            if (e.rec.type() == type && e.expires > now && e.rec.name().equals(name) && (best == null || e.received >= best.received)) best = e;
        }
        return best;
    }

    private List<Event> diff() {
        List<Event> events = new ArrayList<Event>();
        List<Service> current = resolveAll();
        Set<DnsName> seen = new LinkedHashSet<DnsName>();
        for (Service s : current) {
            seen.add(s.instance);
            Service before = published.get(s.instance);
            if (before == null) {
                events.add(new Event(Event.FOUND, s));
            } else if (!before.signature().equals(s.signature())) {
                events.add(new Event(Event.UPDATED, s));
            }
            published.put(s.instance, s);
        }
        for (Iterator<Map.Entry<DnsName, Service>> it = published.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<DnsName, Service> e = it.next();
            if (!seen.contains(e.getKey())) {
                events.add(new Event(Event.LOST, e.getValue()));
                it.remove();
            }
        }
        return events;
    }

    // ------------------------------------------------------------------ what to ask and what is known

    /** The time at which the first record runs out; {@link Long#MAX_VALUE} if there is none. */
    public long nextDeadline() {
        long t = Long.MAX_VALUE;
        for (Entry e : entries) t = Math.min(t, e.expires);
        return t;
    }

    /** The time at which the next record is due for a refresh question; {@link Long#MAX_VALUE} if there is none. */
    public long nextRefresh() {
        long t = Long.MAX_VALUE;
        for (Entry e : entries) {
            if (e.goodbye || e.stage >= STAGES.length) continue;
            t = Math.min(t, e.received + e.rec.ttl() * 10L * STAGES[e.stage]);
        }
        return t;
    }

    /**
     * The questions to send now (RFC 6762 section 5.2): a record is asked for again at 80, 85, 90 and 95 percent of its life, and the records that a PTR record
     * promises but that are not there (the SRV and TXT records of the instance, the address of the host) are asked for, a record at most three times, one second
     * apart.
     */
    public List<DnsMessage.Question> questions(long at) {
        long saved = now;
        now = at; // the helpers below read the time from the field; the time of the last change (add, expire) is put back, so that services() stays what it was
        try {
            return questionsNow();
        } finally {
            now = saved;
        }
    }

    private List<DnsMessage.Question> questionsNow() {
        List<DnsMessage.Question> out = new ArrayList<DnsMessage.Question>();
        Set<String> keys = new LinkedHashSet<String>();
        for (Entry e : entries) {
            if (e.goodbye || e.expires <= now) continue;
            long elapsed = now - e.received;
            int reached = 0;
            for (int i = 0; i < STAGES.length; i++) {
                if (elapsed * 100 >= e.rec.ttl() * 1000L * STAGES[i]) reached = i + 1;
            }
            if (reached > e.stage && out.size() < MAX_QUESTIONS) {
                e.stage = reached;
                ask(out, keys, e.rec.type() == DnsRecord.TYPE_PTR ? type : e.rec.name(), e.rec.type() == DnsRecord.TYPE_PTR ? DnsRecord.TYPE_PTR : e.rec.type());
            }
        }
        Set<DnsName> instances = new LinkedHashSet<DnsName>();
        for (Entry e : entries) {
            if (e.rec.type() == DnsRecord.TYPE_PTR && e.expires > now && !e.goodbye) instances.add(e.rec.target());
        }
        for (DnsName instance : instances) {
            Entry srv = newest(instance, DnsRecord.TYPE_SRV);
            if (srv == null) {
                askMissing(out, keys, instance, DnsRecord.TYPE_SRV);
                askMissing(out, keys, instance, DnsRecord.TYPE_TXT);
            } else if (!hasAddress(srv.rec.target())) {
                askMissing(out, keys, srv.rec.target(), DnsRecord.TYPE_A);
            }
        }
        return out;
    }

    private boolean hasAddress(DnsName host) {
        for (Entry e : entries) {
            if (e.rec.type() == DnsRecord.TYPE_A && e.expires > now && e.rec.name().equals(host)) return true;
        }
        return false;
    }

    private void askMissing(List<DnsMessage.Question> out, Set<String> keys, DnsName name, int type) {
        if (out.size() >= MAX_QUESTIONS) return;
        String k = key(name, type);
        Asked a = asked.get(k);
        if (a != null && (a.count >= ASK_LIMIT || now - a.last < ASK_GAP_MS)) return;
        if (a == null) {
            a = new Asked();
            asked.put(k, a);
        }
        a.count++;
        a.last = now;
        ask(out, keys, name, type);
    }

    private static void ask(List<DnsMessage.Question> out, Set<String> keys, DnsName name, int type) {
        if (keys.add(key(name, type))) out.add(new DnsMessage.Question(name, type, false));
    }

    private static String key(DnsName name, int type) {
        return name.suffixKey(0) + "/" + type;
    }

    /** The PTR records that have more than half of their life left, to put into a query so that the responders do not repeat them (known-answer suppression). */
    public List<DnsRecord> knownAnswers(long at) {
        long now = at;
        List<DnsRecord> out = new ArrayList<DnsRecord>();
        for (Entry e : entries) {
            if (e.rec.type() != DnsRecord.TYPE_PTR || e.goodbye || e.expires <= now) continue;
            long total = e.expires - e.received;
            long left = e.expires - now;
            if (left * 2 > total) out.add(e.rec.withTtl(left / 1000));
        }
        return out;
    }
}
