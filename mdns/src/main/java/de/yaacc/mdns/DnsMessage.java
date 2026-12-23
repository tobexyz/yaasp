package de.yaacc.mdns;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A DNS message as mDNS uses it (RFC 1035 and RFC 6762): the codec for the packets on port 5353. */
public final class DnsMessage {

    /** The longest packet that is read (RFC 6762 section 17: 9000 bytes). */
    public static final int MAX_PACKET = 9000;

    private static final int HEADER = 12;
    private static final int CLASS_IN = 1;
    private static final int MAX_JUMPS = 64;

    /** One question; {@code unicast} is the "unicast response wanted" bit of the class. */
    public static final class Question {
        public final DnsName name;
        public final int type;
        public final boolean unicast;

        public Question(DnsName name, int type, boolean unicast) {
            this.name = name;
            this.type = type;
            this.unicast = unicast;
        }
    }

    public int id;
    public boolean response;
    public boolean authoritative;
    public boolean truncated;
    public final List<Question> questions = new ArrayList<Question>();
    public final List<DnsRecord> answers = new ArrayList<DnsRecord>();
    public final List<DnsRecord> authorities = new ArrayList<DnsRecord>();
    public final List<DnsRecord> additionals = new ArrayList<DnsRecord>();

    public static DnsMessage query() {
        return new DnsMessage();
    }

    /** A response of an mDNS responder: id 0, the response and authoritative bits set (RFC 6762 section 18). */
    public static DnsMessage response() {
        DnsMessage m = new DnsMessage();
        m.response = true;
        m.authoritative = true;
        return m;
    }

    // ------------------------------------------------------------------ reading

    /**
     * Reads a packet. Returns null for everything that is not a usable mDNS message: too short or too long, a malformed name or record, an opcode or a response
     * code other than 0 (RFC 6762 section 18.3 and 18.11: those are ignored). Records of a class other than IN and of a type that is not understood are skipped.
     * Never throws.
     */
    public static DnsMessage parse(byte[] data, int len) {
        try {
            return parseStrict(data, len);
        } catch (RuntimeException e) {
            return null; // belt and braces: the checks in parseStrict are meant to catch everything (the tests call parseStrict, so a miss shows there)
        }
    }

    /** {@link #parse} without the safety net: what the checks do not catch is thrown. For the tests. */
    static DnsMessage parseStrict(byte[] d, int len) {
        if (len < HEADER || len > MAX_PACKET || len > d.length) return null;
        int flags = u16(d, 2);
        if (((flags >> 11) & 0xF) != 0 || (flags & 0xF) != 0) return null;
        int qd = u16(d, 4), an = u16(d, 6), ns = u16(d, 8), ar = u16(d, 10);
        // a question takes at least 5 bytes, a record at least 11: more than that cannot be in this packet
        if ((long) HEADER + 5L * qd + 11L * ((long) an + ns + ar) > len) return null;
        DnsMessage m = new DnsMessage();
        m.id = u16(d, 0);
        m.response = (flags & 0x8000) != 0;
        m.authoritative = (flags & 0x0400) != 0;
        m.truncated = (flags & 0x0200) != 0;
        int[] pos = {HEADER};
        for (int i = 0; i < qd; i++) {
            DnsName name = readName(d, len, pos, len);
            if (name == null || pos[0] + 4 > len) return null;
            int type = u16(d, pos[0]);
            int cls = u16(d, pos[0] + 2);
            pos[0] += 4;
            m.questions.add(new Question(name, type, (cls & 0x8000) != 0));
        }
        if (!readRecords(d, len, pos, an, m.answers)) return null;
        if (!readRecords(d, len, pos, ns, m.authorities)) return null;
        if (!readRecords(d, len, pos, ar, m.additionals)) return null;
        return m;
    }

    private static boolean readRecords(byte[] d, int len, int[] pos, int count, List<DnsRecord> out) {
        for (int i = 0; i < count; i++) {
            DnsName name = readName(d, len, pos, len);
            if (name == null || pos[0] + 10 > len) return false;
            int type = u16(d, pos[0]);
            int cls = u16(d, pos[0] + 2);
            long ttl = ((long) u16(d, pos[0] + 4) << 16) | u16(d, pos[0] + 6);
            int rdLen = u16(d, pos[0] + 8);
            int start = pos[0] + 10;
            int end = start + rdLen;
            if (end > len) return false;
            pos[0] = end;
            boolean flush = (cls & 0x8000) != 0;
            DnsRecord r;
            switch (type) {
                case DnsRecord.TYPE_A:
                    if (rdLen != 4) return false;
                    r = DnsRecord.a(name, ttl, flush, Arrays.copyOfRange(d, start, end));
                    break;
                case DnsRecord.TYPE_AAAA:
                    if (rdLen != 16) return false;
                    r = DnsRecord.aaaa(name, ttl, flush, Arrays.copyOfRange(d, start, end));
                    break;
                case DnsRecord.TYPE_PTR: {
                    int[] p = {start};
                    DnsName target = readName(d, len, p, end);
                    if (target == null || p[0] != end) return false;
                    r = DnsRecord.ptr(name, ttl, flush, target);
                    break;
                }
                case DnsRecord.TYPE_SRV: {
                    if (rdLen < 7) return false;
                    int[] p = {start + 6};
                    DnsName target = readName(d, len, p, end);
                    if (target == null || p[0] != end) return false;
                    r = DnsRecord.srv(name, ttl, flush, u16(d, start), u16(d, start + 2), u16(d, start + 4), target);
                    break;
                }
                case DnsRecord.TYPE_TXT: {
                    List<byte[]> strings = new ArrayList<byte[]>();
                    int p = start;
                    while (p < end) {
                        int n = d[p] & 0xFF;
                        if (p + 1 + n > end) return false;
                        if (n > 0) strings.add(Arrays.copyOfRange(d, p + 1, p + 1 + n));
                        p += 1 + n;
                    }
                    if (rdLen == 0) return false; // RFC 6763 section 6.1: at least one string (it may be empty)
                    r = DnsRecord.txtBytes(name, ttl, flush, strings);
                    break;
                }
                default:
                    continue;
            }
            if ((cls & 0x7FFF) == CLASS_IN) out.add(r);
        }
        return true;
    }

    /**
     * Reads a name at {@code pos[0]} and moves {@code pos[0]} behind it (behind the first pointer if there is one). The name must end before {@code limit}; a
     * pointer must point to an earlier position than its own. Returns null if the name is malformed.
     */
    private static DnsName readName(byte[] d, int len, int[] pos, int limit) {
        List<byte[]> labels = new ArrayList<byte[]>();
        int p = pos[0];
        int after = -1;
        int wire = 1;
        int jumps = 0;
        while (true) {
            if (p >= len || (after < 0 && p >= limit)) return null;
            int b = d[p] & 0xFF;
            if (b == 0) {
                if (after < 0) after = p + 1;
                break;
            }
            if ((b & 0xC0) == 0xC0) {
                if (p + 1 >= len || (after < 0 && p + 2 > limit)) return null;
                int target = ((b & 0x3F) << 8) | (d[p + 1] & 0xFF);
                if (target >= p) return null;
                if (after < 0) after = p + 2;
                if (++jumps > MAX_JUMPS) return null;
                p = target;
                continue;
            }
            if ((b & 0xC0) != 0) return null;
            if (p + 1 + b > len || (after < 0 && p + 1 + b > limit)) return null;
            wire += 1 + b;
            if (wire > DnsName.MAX_WIRE) return null;
            labels.add(Arrays.copyOfRange(d, p + 1, p + 1 + b));
            p += 1 + b;
        }
        pos[0] = after;
        return DnsName.ofBytes(labels.toArray(new byte[0][]));
    }

    private static int u16(byte[] d, int p) {
        return ((d[p] & 0xFF) << 8) | (d[p + 1] & 0xFF);
    }

    // ------------------------------------------------------------------ writing

    public byte[] toBytes() {
        Writer w = new Writer();
        w.u16(id);
        w.u16((response ? 0x8000 : 0) | (authoritative ? 0x0400 : 0) | (truncated ? 0x0200 : 0));
        w.u16(questions.size());
        w.u16(answers.size());
        w.u16(authorities.size());
        w.u16(additionals.size());
        for (Question q : questions) {
            w.name(q.name, true);
            w.u16(q.type);
            w.u16(CLASS_IN | (q.unicast ? 0x8000 : 0));
        }
        for (DnsRecord r : answers) w.record(r);
        for (DnsRecord r : authorities) w.record(r);
        for (DnsRecord r : additionals) w.record(r);
        return Arrays.copyOf(w.buf, w.n);
    }

    private static final class Writer {
        byte[] buf = new byte[512];
        int n;
        final Map<String, Integer> offsets = new HashMap<String, Integer>();

        void ensure(int more) {
            if (n + more > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, n + more));
        }

        void u8(int v) {
            ensure(1);
            buf[n++] = (byte) v;
        }

        void u16(int v) {
            u8(v >> 8);
            u8(v);
        }

        void u32(long v) {
            u16((int) (v >> 16));
            u16((int) v);
        }

        void bytes(byte[] b) {
            ensure(b.length);
            System.arraycopy(b, 0, buf, n, b.length);
            n += b.length;
        }

        /** Writes the name; if {@code compress} a suffix that was written before becomes a pointer. Every label written is remembered as a target. */
        void name(DnsName name, boolean compress) {
            for (int i = 0; i < name.size(); i++) {
                String key = name.suffixKey(i);
                Integer at = offsets.get(key);
                if (compress && at != null) {
                    u16(0xC000 | at);
                    return;
                }
                if (at == null && n < 0x4000) offsets.put(key, n);
                byte[] l = name.labelBytes(i);
                u8(l.length);
                bytes(l);
            }
            u8(0);
        }

        void record(DnsRecord r) {
            name(r.name(), true);
            u16(r.type());
            u16(CLASS_IN | (r.cacheFlush() ? 0x8000 : 0));
            u32(Math.min(r.ttl(), 0xFFFFFFFFL));
            int lenAt = n;
            u16(0);
            int start = n;
            switch (r.type()) {
                case DnsRecord.TYPE_A:
                case DnsRecord.TYPE_AAAA:
                    bytes(r.address());
                    break;
                case DnsRecord.TYPE_PTR:
                    name(r.target(), true);
                    break;
                case DnsRecord.TYPE_SRV:
                    u16(r.priority());
                    u16(r.weight());
                    u16(r.port());
                    name(r.target(), false); // the target of an SRV record is written in full
                    break;
                default:
                    if (r.txtBytes().isEmpty()) {
                        u8(0);
                    } else {
                        for (byte[] s : r.txtBytes()) {
                            u8(s.length);
                            bytes(s);
                        }
                    }
                    break;
            }
            int rdLen = n - start;
            buf[lenAt] = (byte) (rdLen >> 8);
            buf[lenAt + 1] = (byte) rdLen;
        }
    }
}
