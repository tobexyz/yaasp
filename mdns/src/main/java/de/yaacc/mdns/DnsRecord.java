package de.yaacc.mdns;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One resource record of the types DNS-SD needs: A, AAAA, PTR, SRV and TXT. */
public final class DnsRecord {

    public static final int TYPE_A = 1;
    public static final int TYPE_PTR = 12;
    public static final int TYPE_TXT = 16;
    public static final int TYPE_AAAA = 28;
    public static final int TYPE_SRV = 33;
    public static final int TYPE_ANY = 255;

    private final int type;
    private final DnsName name;
    private final long ttl;
    private final boolean cacheFlush;
    private final byte[] address; // A, AAAA
    private final DnsName target; // PTR, SRV
    private final int priority, weight, port; // SRV
    private final List<byte[]> txt; // TXT (the strings; none for an empty TXT)

    private DnsRecord(int type, DnsName name, long ttl, boolean cacheFlush, byte[] address, DnsName target, int priority, int weight, int port, List<byte[]> txt) {
        this.type = type;
        this.name = name;
        this.ttl = ttl;
        this.cacheFlush = cacheFlush;
        this.address = address;
        this.target = target;
        this.priority = priority;
        this.weight = weight;
        this.port = port;
        this.txt = txt;
    }

    public static DnsRecord a(DnsName name, long ttl, boolean cacheFlush, byte[] address) {
        if (address.length != 4) throw new IllegalArgumentException("an A record holds 4 bytes");
        return new DnsRecord(TYPE_A, name, ttl, cacheFlush, address.clone(), null, 0, 0, 0, null);
    }

    public static DnsRecord aaaa(DnsName name, long ttl, boolean cacheFlush, byte[] address) {
        if (address.length != 16) throw new IllegalArgumentException("an AAAA record holds 16 bytes");
        return new DnsRecord(TYPE_AAAA, name, ttl, cacheFlush, address.clone(), null, 0, 0, 0, null);
    }

    public static DnsRecord ptr(DnsName name, long ttl, boolean cacheFlush, DnsName target) {
        return new DnsRecord(TYPE_PTR, name, ttl, cacheFlush, null, target, 0, 0, 0, null);
    }

    public static DnsRecord srv(DnsName name, long ttl, boolean cacheFlush, int priority, int weight, int port, DnsName target) {
        if ((priority | weight | port) >>> 16 != 0) throw new IllegalArgumentException("priority, weight and port are 16 bit");
        return new DnsRecord(TYPE_SRV, name, ttl, cacheFlush, null, target, priority, weight, port, null);
    }

    public static DnsRecord txt(DnsName name, long ttl, boolean cacheFlush, List<String> entries) {
        List<byte[]> strings = new ArrayList<byte[]>();
        for (String e : entries) {
            byte[] b = e.getBytes(StandardCharsets.UTF_8);
            if (b.length > 255) throw new IllegalArgumentException("a TXT string is at most 255 bytes");
            strings.add(b);
        }
        return new DnsRecord(TYPE_TXT, name, ttl, cacheFlush, null, null, 0, 0, 0, strings);
    }

    /** From the wire: the strings as they are (empty ones are left out). */
    static DnsRecord txtBytes(DnsName name, long ttl, boolean cacheFlush, List<byte[]> strings) {
        return new DnsRecord(TYPE_TXT, name, ttl, cacheFlush, null, null, 0, 0, 0, strings);
    }

    public int type() {
        return type;
    }

    public DnsName name() {
        return name;
    }

    /** The time to live in seconds (32 bit unsigned). */
    public long ttl() {
        return ttl;
    }

    public boolean cacheFlush() {
        return cacheFlush;
    }

    /** A TTL of zero says that the record is withdrawn (RFC 6762 section 10.1). */
    public boolean isGoodbye() {
        return ttl == 0;
    }

    /** The 4 or 16 bytes of an A or AAAA record (a copy). */
    public byte[] address() {
        return address.clone();
    }

    /** The name a PTR record points to, or the host of an SRV record. */
    public DnsName target() {
        return target;
    }

    public int priority() {
        return priority;
    }

    public int weight() {
        return weight;
    }

    public int port() {
        return port;
    }

    /** The strings of a TXT record in order (UTF-8); an empty TXT record has none. */
    public List<String> txtEntries() {
        List<String> out = new ArrayList<String>();
        for (byte[] b : txt) out.add(new String(b, StandardCharsets.UTF_8));
        return Collections.unmodifiableList(out);
    }

    List<byte[]> txtBytes() {
        return txt;
    }

    /**
     * The attributes of a TXT record: {@code key=value} gives the pair, a string without {@code =} gives the key with an empty value. Keys are compared without
     * regard to case, so they are lower case here; if a key is there twice the first one counts (RFC 6763 section 6.4).
     */
    public Map<String, String> txtMap() {
        Map<String, String> map = new LinkedHashMap<String, String>();
        for (String e : txtEntries()) {
            int eq = e.indexOf('=');
            String key = eq < 0 ? e : e.substring(0, eq);
            String value = eq < 0 ? "" : e.substring(eq + 1);
            key = lowerAscii(key);
            if (key.isEmpty() || map.containsKey(key)) continue;
            map.put(key, value);
        }
        return map;
    }

    private static String lowerAscii(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    /** True if the other record has the same type, name and data; the TTL and the cache-flush bit do not count. */
    public boolean sameData(DnsRecord o) {
        if (o.type != type || !o.name.equals(name)) return false;
        switch (type) {
            case TYPE_A:
            case TYPE_AAAA:
                return Arrays.equals(address, o.address);
            case TYPE_PTR:
                return target.equals(o.target);
            case TYPE_SRV:
                return priority == o.priority && weight == o.weight && port == o.port && target.equals(o.target);
            case TYPE_TXT:
                if (txt.size() != o.txt.size()) return false;
                for (int i = 0; i < txt.size(); i++) {
                    if (!Arrays.equals(txt.get(i), o.txt.get(i))) return false;
                }
                return true;
            default:
                return false;
        }
    }

    /**
     * The order of two records of the same name for the tie-break of simultaneous probes (RFC 6762 section 8.2.1): by type, then by the data (an address byte by
     * byte as unsigned numbers; a service by priority, weight, port and target; text strings one by one). Negative if this record is smaller.
     */
    int compareData(DnsRecord o) {
        if (type != o.type) return type < o.type ? -1 : 1;
        int c;
        switch (type) {
            case TYPE_A:
            case TYPE_AAAA:
                return compareBytes(address, o.address);
            case TYPE_PTR:
                return target.toString().toLowerCase(Locale.ROOT).compareTo(o.target.toString().toLowerCase(Locale.ROOT));
            case TYPE_SRV:
                if (priority != o.priority) return priority < o.priority ? -1 : 1;
                if (weight != o.weight) return weight < o.weight ? -1 : 1;
                if (port != o.port) return port < o.port ? -1 : 1;
                c = target.toString().toLowerCase(Locale.ROOT).compareTo(o.target.toString().toLowerCase(Locale.ROOT));
                return c < 0 ? -1 : c > 0 ? 1 : 0;
            case TYPE_TXT:
                for (int i = 0; i < Math.min(txt.size(), o.txt.size()); i++) {
                    c = compareBytes(txt.get(i), o.txt.get(i));
                    if (c != 0) return c;
                }
                return txt.size() < o.txt.size() ? -1 : txt.size() > o.txt.size() ? 1 : 0;
            default:
                return 0;
        }
    }

    private static int compareBytes(byte[] a, byte[] b) {
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            int x = a[i] & 0xff;
            int y = b[i] & 0xff;
            if (x != y) return x < y ? -1 : 1;
        }
        return a.length < b.length ? -1 : a.length > b.length ? 1 : 0;
    }

    /** The same record with another TTL (a goodbye, a refresh). */
    public DnsRecord withTtl(long newTtl) {
        return new DnsRecord(type, name, newTtl, cacheFlush, address, target, priority, weight, port, txt);
    }

    @Override
    public String toString() {
        switch (type) {
            case TYPE_A:
            case TYPE_AAAA:
                return name + " A/AAAA " + Arrays.toString(address) + " ttl " + ttl;
            case TYPE_PTR:
                return name + " PTR " + target + " ttl " + ttl;
            case TYPE_SRV:
                return name + " SRV " + target + ":" + port + " ttl " + ttl;
            default:
                return name + " TXT " + txtEntries() + " ttl " + ttl;
        }
    }
}
