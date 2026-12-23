package de.yaacc.mdns;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A DNS name: a list of labels. A label is up to 63 bytes of UTF-8 and may hold any character, a dot and a space too (DNS-SD instance names do). Two names are
 * equal if their labels are equal with the ASCII letters compared without regard to case (RFC 6762 section 16).
 */
public final class DnsName {

    public static final int MAX_LABEL = 63;
    public static final int MAX_WIRE = 255;

    private final byte[][] labels;
    private final int hash;

    private DnsName(byte[][] labels) {
        this.labels = labels;
        int h = 17;
        for (byte[] l : labels) {
            h = h * 31 + l.length;
            for (byte b : l) h = h * 31 + fold(b);
        }
        this.hash = h;
    }

    /** The name written as text: labels separated by dots; {@code \.} is a dot and {@code \\} a backslash inside a label; a trailing dot is allowed. */
    public static DnsName of(String text) {
        List<String> parts = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                cur.append(text.charAt(++i));
            } else if (c == '.') {
                parts.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        parts.add(cur.toString());
        if (parts.get(parts.size() - 1).isEmpty()) parts.remove(parts.size() - 1); // the dot at the end ends the name
        if (parts.size() == 1 && parts.get(0).isEmpty()) parts.clear(); // "." is the root
        return ofLabels(parts.toArray(new String[0]));
    }

    public static DnsName ofLabels(String... labels) {
        byte[][] b = new byte[labels.length][];
        for (int i = 0; i < labels.length; i++) b[i] = labels[i].getBytes(StandardCharsets.UTF_8);
        return ofBytes(b);
    }

    /** From raw labels (the parser's way in); the arrays are used as they are. */
    static DnsName ofBytes(byte[][] labels) {
        int wire = 1;
        for (byte[] l : labels) {
            if (l.length == 0) throw new IllegalArgumentException("empty label");
            if (l.length > MAX_LABEL) throw new IllegalArgumentException("label longer than 63 bytes");
            wire += 1 + l.length;
        }
        if (wire > MAX_WIRE) throw new IllegalArgumentException("name longer than 255 bytes");
        return new DnsName(labels);
    }

    public int size() {
        return labels.length;
    }

    public List<String> labels() {
        List<String> out = new ArrayList<String>(labels.length);
        for (byte[] l : labels) out.add(new String(l, StandardCharsets.UTF_8));
        return Collections.unmodifiableList(out);
    }

    /** The number of bytes of the name written without compression. */
    public int wireLength() {
        int n = 1;
        for (byte[] l : labels) n += 1 + l.length;
        return n;
    }

    byte[] labelBytes(int i) {
        return labels[i];
    }

    /** True if the last labels of this name are those of {@code suffix}. */
    public boolean endsWith(DnsName suffix) {
        int off = labels.length - suffix.labels.length;
        if (off < 0) return false;
        for (int i = 0; i < suffix.labels.length; i++) {
            if (!sameLabel(labels[off + i], suffix.labels[i])) return false;
        }
        return true;
    }

    /** A key for the labels from {@code from} to the end, equal for names that are equal (for the compression table). */
    String suffixKey(int from) {
        StringBuilder s = new StringBuilder();
        for (int i = from; i < labels.length; i++) {
            for (byte b : labels[i]) s.append((char) (fold(b) & 0xFF));
            s.append('\u0000');
        }
        return s.toString();
    }

    private static int fold(byte b) {
        return (b >= 'A' && b <= 'Z') ? b + 32 : b;
    }

    private static boolean sameLabel(byte[] a, byte[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (fold(a[i]) != fold(b[i])) return false;
        }
        return true;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DnsName)) return false;
        DnsName n = (DnsName) o;
        if (n.labels.length != labels.length || n.hash != hash) return false;
        for (int i = 0; i < labels.length; i++) {
            if (!sameLabel(labels[i], n.labels[i])) return false;
        }
        return true;
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < labels.length; i++) {
            if (i > 0) s.append('.');
            String l = new String(labels[i], StandardCharsets.UTF_8);
            for (int k = 0; k < l.length(); k++) {
                char c = l.charAt(k);
                if (c == '.' || c == '\\') s.append('\\');
                s.append(c);
            }
        }
        return s.toString();
    }
}
