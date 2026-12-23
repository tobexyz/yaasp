package de.yaacc.mdns;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

public class DnsMessageTest {

    private static final DnsName TYPE = DnsName.of("_sendspin._tcp.local");
    private static final DnsName INSTANCE = DnsName.of("Living Room._sendspin._tcp.local");
    private static final DnsName HOST = DnsName.of("phone.local");

    private static byte[] hex(String s) {
        s = s.replace(" ", "");
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    private static DnsMessage parse(byte[] b) {
        return DnsMessage.parseStrict(b, b.length); // without the safety net: an exception is a failure
    }

    private static DnsMessage fullResponse() {
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(TYPE, 4500, false, INSTANCE));
        m.answers.add(DnsRecord.srv(INSTANCE, 4500, true, 0, 0, 8927, HOST));
        m.answers.add(DnsRecord.txt(INSTANCE, 4500, true, Arrays.asList("path=/sendspin", "name=Living Room")));
        m.additionals.add(DnsRecord.a(HOST, 120, true, new byte[] {(byte) 192, (byte) 168, 0, 7}));
        return m;
    }

    // ------------------------------------------------------------------ exact bytes

    @Test
    public void a_ptr_query_is_these_bytes() {
        DnsMessage q = DnsMessage.query();
        q.questions.add(new DnsMessage.Question(TYPE, DnsRecord.TYPE_PTR, false));
        byte[] expected = hex("0000 0000 0001 0000 0000 0000" + "09 5f73656e647370696e 04 5f746370 05 6c6f63616c 00" + "000c 0001");
        assertArrayEquals(expected, q.toBytes());
    }

    @Test
    public void the_unicast_response_bit_is_the_top_bit_of_the_question_class() {
        DnsMessage q = DnsMessage.query();
        q.questions.add(new DnsMessage.Question(TYPE, DnsRecord.TYPE_PTR, true));
        byte[] b = q.toBytes();
        assertEquals((byte) 0x80, b[b.length - 2]);
        assertEquals(0x01, b[b.length - 1]);
        assertTrue(parse(b).questions.get(0).unicast);
        assertFalse(parse(q2(false)).questions.get(0).unicast);
    }

    private static byte[] q2(boolean unicast) {
        DnsMessage q = DnsMessage.query();
        q.questions.add(new DnsMessage.Question(TYPE, DnsRecord.TYPE_PTR, unicast));
        return q.toBytes();
    }

    @Test
    public void a_response_has_the_response_and_authoritative_bits_and_id_zero() {
        byte[] b = fullResponse().toBytes();
        assertEquals(0x00, b[0]);
        assertEquals(0x00, b[1]);
        assertEquals((byte) 0x84, b[2]);
        assertEquals(0x00, b[3]);
        assertEquals(3, b[7]); // three answers
        assertEquals(1, b[11]); // one additional
    }

    @Test
    public void the_truncated_bit_is_kept() {
        DnsMessage q = DnsMessage.query();
        q.truncated = true;
        q.questions.add(new DnsMessage.Question(TYPE, DnsRecord.TYPE_PTR, false));
        byte[] b = q.toBytes();
        assertEquals(0x02, b[2]);
        assertTrue(parse(b).truncated);
        assertFalse(parse(q2(false)).truncated);
    }

    @Test
    public void a_known_packet_with_a_compression_pointer_is_read() {
        // response: question-less, answer PTR _sendspin._tcp.local -> Kitchen + pointer to the type name at offset 12
        byte[] p = hex("0000 8400 0000 0001 0000 0000"
                + "09 5f73656e647370696e 04 5f746370 05 6c6f63616c 00" // name at 12
                + "000c 0001 00001194 000a" // PTR IN ttl 4500 rdlength 10
                + "07 4b69746368656e c00c"); // Kitchen + pointer to offset 12
        DnsMessage m = parse(p);
        assertNotNull(m);
        assertEquals(1, m.answers.size());
        assertEquals(TYPE, m.answers.get(0).name());
        assertEquals(DnsName.of("Kitchen._sendspin._tcp.local"), m.answers.get(0).target());
        assertEquals(4500, m.answers.get(0).ttl());
    }

    // ------------------------------------------------------------------ round trips

    @Test
    public void every_record_type_survives_a_round_trip() {
        DnsMessage back = parse(fullResponse().toBytes());
        assertNotNull(back);
        assertTrue(back.response);
        assertTrue(back.authoritative);
        assertEquals(3, back.answers.size());
        assertEquals(1, back.additionals.size());
        DnsRecord ptr = back.answers.get(0), srv = back.answers.get(1), txt = back.answers.get(2), a = back.additionals.get(0);
        assertEquals(DnsRecord.TYPE_PTR, ptr.type());
        assertEquals(TYPE, ptr.name());
        assertEquals(INSTANCE, ptr.target());
        assertFalse(ptr.cacheFlush());
        assertEquals(DnsRecord.TYPE_SRV, srv.type());
        assertEquals(INSTANCE, srv.name());
        assertEquals(8927, srv.port());
        assertEquals(0, srv.priority());
        assertEquals(0, srv.weight());
        assertEquals(HOST, srv.target());
        assertTrue(srv.cacheFlush());
        assertEquals(DnsRecord.TYPE_TXT, txt.type());
        assertEquals(Arrays.asList("path=/sendspin", "name=Living Room"), txt.txtEntries());
        assertEquals(DnsRecord.TYPE_A, a.type());
        assertArrayEquals(new byte[] {(byte) 192, (byte) 168, 0, 7}, a.address());
        assertEquals(120, a.ttl());
        assertTrue(a.cacheFlush());
    }

    @Test
    public void srv_priority_weight_and_port_use_all_sixteen_bits() {
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.srv(INSTANCE, 10, false, 0xABCD, 0x1234, 0xFFFF, HOST));
        DnsRecord r = parse(m.toBytes()).answers.get(0);
        assertEquals(0xABCD, r.priority());
        assertEquals(0x1234, r.weight());
        assertEquals(0xFFFF, r.port());
    }

    @Test
    public void a_ttl_above_the_signed_int_is_read_unsigned() {
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(TYPE, 0xFFFFFFF0L, false, INSTANCE));
        assertEquals(0xFFFFFFF0L, parse(m.toBytes()).answers.get(0).ttl());
    }

    @Test
    public void a_goodbye_is_a_ttl_of_zero() {
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(TYPE, 0, false, INSTANCE));
        m.answers.add(DnsRecord.ptr(TYPE, 1, false, INSTANCE));
        DnsMessage back = parse(m.toBytes());
        assertTrue(back.answers.get(0).isGoodbye());
        assertFalse(back.answers.get(1).isGoodbye());
    }

    @Test
    public void an_aaaa_record_is_kept_as_sixteen_bytes() {
        byte[] ip6 = new byte[16];
        for (int i = 0; i < 16; i++) ip6[i] = (byte) (i + 1);
        DnsMessage m = DnsMessage.response();
        m.additionals.add(DnsRecord.aaaa(HOST, 120, true, ip6));
        DnsRecord r = parse(m.toBytes()).additionals.get(0);
        assertEquals(DnsRecord.TYPE_AAAA, r.type());
        assertArrayEquals(ip6, r.address());
    }

    @Test
    public void the_address_returned_is_a_copy() {
        DnsRecord r = DnsRecord.a(HOST, 120, true, new byte[] {1, 2, 3, 4});
        r.address()[0] = 99;
        assertEquals(1, r.address()[0]);
        byte[] in = {1, 2, 3, 4};
        DnsRecord s = DnsRecord.a(HOST, 120, true, in);
        in[0] = 99;
        assertEquals(1, s.address()[0]);
    }

    @Test
    public void instance_names_with_spaces_dots_and_umlauts_survive() {
        DnsName n = DnsName.ofLabels("K\u00fcche. Nr 1", "_sendspin", "_tcp", "local");
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(TYPE, 4500, false, n));
        m.answers.add(DnsRecord.txt(n, 4500, true, Collections.singletonList("name=K\u00fcche")));
        DnsMessage back = parse(m.toBytes());
        assertEquals(n, back.answers.get(0).target());
        assertEquals("K\u00fcche. Nr 1", back.answers.get(0).target().labels().get(0));
        assertEquals("K\u00fcche", back.answers.get(1).txtMap().get("name"));
    }

    @Test
    public void questions_and_all_sections_round_trip_together() {
        DnsMessage m = DnsMessage.query();
        m.questions.add(new DnsMessage.Question(TYPE, DnsRecord.TYPE_PTR, false));
        m.questions.add(new DnsMessage.Question(HOST, DnsRecord.TYPE_ANY, true));
        m.answers.add(DnsRecord.ptr(TYPE, 4000, false, INSTANCE));
        m.authorities.add(DnsRecord.srv(INSTANCE, 120, false, 0, 0, 1, HOST));
        m.additionals.add(DnsRecord.a(HOST, 120, false, new byte[] {10, 0, 0, 1}));
        DnsMessage back = parse(m.toBytes());
        assertFalse(back.response);
        assertEquals(2, back.questions.size());
        assertEquals(DnsRecord.TYPE_ANY, back.questions.get(1).type);
        assertEquals(HOST, back.questions.get(1).name);
        assertEquals(1, back.answers.size());
        assertEquals(1, back.authorities.size());
        assertEquals(1, back.additionals.size());
    }

    // ------------------------------------------------------------------ name compression on write

    @Test
    public void shared_name_suffixes_are_written_once() {
        byte[] compressed = fullResponse().toBytes();
        // the uncompressed size: every name in full
        int plain = 12;
        for (DnsRecord r : fullResponse().answers) plain += r.name().wireLength() + 10 + rdataLength(r);
        plain += HOST.wireLength() + 10 + 4;
        assertTrue("compressed " + compressed.length + " plain " + plain, compressed.length < plain - 40);
        assertNotNull(parse(compressed));
    }

    private static int rdataLength(DnsRecord r) {
        switch (r.type()) {
            case DnsRecord.TYPE_PTR:
                return r.target().wireLength();
            case DnsRecord.TYPE_SRV:
                return 6 + r.target().wireLength();
            default:
                int n = 0;
                for (String s : r.txtEntries()) n += 1 + s.getBytes(java.nio.charset.Charset.forName("UTF-8")).length;
                return n;
        }
    }

    @Test
    public void compression_ignores_ascii_case_of_the_name_but_the_reader_gets_a_valid_name() {
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(DnsName.of("_SENDSPIN._tcp.local"), 4500, false, DnsName.of("a._sendspin._TCP.local")));
        DnsMessage back = parse(m.toBytes());
        assertEquals(DnsName.of("a._sendspin._tcp.local"), back.answers.get(0).target());
        assertEquals(DnsName.of("_sendspin._tcp.local"), back.answers.get(0).name());
    }

    @Test
    public void the_srv_target_is_not_a_pointer() {
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(HOST, 120, false, DnsName.of("x.local")));
        m.answers.add(DnsRecord.srv(INSTANCE, 120, false, 0, 0, 1, HOST));
        byte[] b = m.toBytes();
        // the SRV rdata ends with the target in full: 05 'phone' 05 'local' 00
        byte[] tail = hex("05 70686f6e65 05 6c6f63616c 00");
        byte[] end = Arrays.copyOfRange(b, b.length - tail.length, b.length);
        assertArrayEquals(tail, end);
    }

    // ------------------------------------------------------------------ txt

    @Test
    public void txt_entries_become_a_map_with_lower_case_keys() {
        DnsRecord r = DnsRecord.txt(INSTANCE, 4500, true, Arrays.asList("Path=/sendspin", "NAME=A=B", "flag", "empty="));
        Map<String, String> map = parse(wrap(r)).answers.get(0).txtMap();
        assertEquals("/sendspin", map.get("path"));
        assertEquals("A=B", map.get("name"));
        assertEquals("", map.get("flag"));
        assertEquals("", map.get("empty"));
        assertEquals(4, map.size());
    }

    @Test
    public void the_first_of_two_equal_keys_wins() {
        DnsRecord r = DnsRecord.txt(INSTANCE, 4500, true, Arrays.asList("k=1", "K=2"));
        assertEquals("1", parse(wrap(r)).answers.get(0).txtMap().get("k"));
    }

    @Test
    public void an_empty_txt_is_one_zero_length_string_on_the_wire() {
        DnsRecord r = DnsRecord.txt(INSTANCE, 4500, true, Collections.<String>emptyList());
        byte[] b = wrap(r);
        assertEquals(0x00, b[b.length - 1]);
        assertEquals(0x01, b[b.length - 2]); // rdlength 1
        DnsRecord back = parse(b).answers.get(0);
        assertTrue(back.txtMap().isEmpty());
        assertTrue(back.txtEntries().isEmpty());
    }

    @Test
    public void a_txt_string_of_255_bytes_is_the_longest() {
        StringBuilder s = new StringBuilder("k=");
        while (s.length() < 255) s.append('v');
        DnsRecord.txt(INSTANCE, 4500, true, Collections.singletonList(s.toString()));
        s.append('v');
        try {
            DnsRecord.txt(INSTANCE, 4500, true, Collections.singletonList(s.toString()));
            fail("256 bytes");
        } catch (IllegalArgumentException expected) {
            // good
        }
    }

    private static byte[] wrap(DnsRecord r) {
        DnsMessage m = DnsMessage.response();
        m.answers.add(r);
        return m.toBytes();
    }

    // ------------------------------------------------------------------ same data

    @Test
    public void same_data_ignores_ttl_and_the_cache_flush_bit_but_not_the_content() {
        DnsRecord a = DnsRecord.srv(INSTANCE, 4500, true, 0, 0, 80, HOST);
        assertTrue(a.sameData(DnsRecord.srv(INSTANCE, 10, false, 0, 0, 80, HOST)));
        assertTrue(a.sameData(DnsRecord.srv(DnsName.of("LIVING ROOM._sendspin._tcp.local"), 10, false, 0, 0, 80, DnsName.of("PHONE.local"))));
        assertFalse(a.sameData(DnsRecord.srv(INSTANCE, 4500, true, 0, 0, 81, HOST)));
        assertFalse(a.sameData(DnsRecord.srv(INSTANCE, 4500, true, 1, 0, 80, HOST)));
        assertFalse(a.sameData(DnsRecord.srv(INSTANCE, 4500, true, 0, 1, 80, HOST)));
        assertFalse(a.sameData(DnsRecord.srv(INSTANCE, 4500, true, 0, 0, 80, DnsName.of("other.local"))));
        assertFalse(a.sameData(DnsRecord.srv(DnsName.of("Other._sendspin._tcp.local"), 4500, true, 0, 0, 80, HOST)));
        assertFalse(a.sameData(DnsRecord.ptr(INSTANCE, 4500, true, HOST)));
        DnsRecord t = DnsRecord.txt(INSTANCE, 1, true, Arrays.asList("a=1"));
        assertTrue(t.sameData(DnsRecord.txt(INSTANCE, 2, false, Arrays.asList("a=1"))));
        assertFalse(t.sameData(DnsRecord.txt(INSTANCE, 1, true, Arrays.asList("a=2"))));
        DnsRecord ip = DnsRecord.a(HOST, 1, true, new byte[] {1, 2, 3, 4});
        assertTrue(ip.sameData(DnsRecord.a(HOST, 9, false, new byte[] {1, 2, 3, 4})));
        assertFalse(ip.sameData(DnsRecord.a(HOST, 1, true, new byte[] {1, 2, 3, 5})));
    }

    // ------------------------------------------------------------------ what is ignored or refused

    @Test
    public void records_of_another_class_are_skipped_not_fatal() {
        // an answer of class CH (3) then a valid one: the first is dropped, the second kept
        byte[] p = hex("0000 8400 0000 0002 0000 0000"
                + "01 61 00 0001 0003 00000078 0004 01020304"
                + "01 62 00 0001 0001 00000078 0004 05060708");
        DnsMessage m = parse(p);
        assertNotNull(m);
        assertEquals(1, m.answers.size());
        assertEquals(DnsName.of("b"), m.answers.get(0).name());
    }

    @Test
    public void a_record_of_an_unknown_type_is_skipped() {
        byte[] p = hex("0000 8400 0000 0002 0000 0000"
                + "01 61 00 002f 0001 00000078 0003 aabbcc"
                + "01 62 00 0001 0001 00000078 0004 05060708");
        DnsMessage m = parse(p);
        assertNotNull(m);
        assertEquals(1, m.answers.size());
        assertEquals(DnsName.of("b"), m.answers.get(0).name());
    }

    @Test
    public void a_message_with_an_opcode_is_ignored() {
        byte[] b = q2(false);
        b[2] = 0x10; // opcode 2 (status)
        assertNull(parse(b));
    }

    @Test
    public void a_response_with_an_error_code_is_ignored() {
        byte[] b = fullResponse().toBytes();
        b[3] = 0x03; // NXDOMAIN
        assertNull(parse(b));
    }

    @Test
    public void an_a_record_must_have_four_bytes() {
        byte[] p = hex("0000 8400 0000 0001 0000 0000 01 61 00 0001 0001 00000078 0005 0102030405");
        assertNull(parse(p));
    }

    @Test
    public void an_srv_record_shorter_than_its_fixed_part_is_refused() {
        byte[] p = hex("0000 8400 0000 0001 0000 0000 01 61 00 0021 0001 00000078 0004 00000000");
        assertNull(parse(p));
    }

    @Test
    public void rdata_that_runs_past_the_packet_is_refused() {
        byte[] p = hex("0000 8400 0000 0001 0000 0000 01 61 00 0001 0001 00000078 0004 010203");
        assertNull(parse(p));
    }

    @Test
    public void a_txt_string_that_runs_past_its_rdata_is_refused() {
        byte[] p = hex("0000 8400 0000 0001 0000 0000 01 61 00 0010 0001 00000078 0003 05 6162");
        assertNull(parse(p));
    }

    @Test
    public void a_ptr_target_must_end_inside_its_rdata() {
        // rdlength 3 but the name needs 4 bytes (01 'x' 00 is 3, so use 01 'x' 01 'y' 00 = 5 with rdlength 3)
        byte[] p = hex("0000 8400 0000 0001 0000 0000 01 61 00 000c 0001 00000078 0003 0178 01 79 00");
        assertNull(parse(p));
    }

    // ------------------------------------------------------------------ names on the wire

    @Test
    public void a_pointer_to_itself_is_refused() {
        byte[] p = hex("0000 0000 0001 0000 0000 0000 c00c 000c 0001");
        assertNull(parse(p));
    }

    @Test
    public void two_pointers_that_point_at_each_other_are_refused() {
        // question name at 12 is a pointer to 14, which is a pointer to 12
        byte[] p = hex("0000 0000 0001 0000 0000 0000 c00e c00c 000c 0001");
        assertNull(parse(p));
    }

    @Test
    public void a_pointer_to_a_later_position_is_refused() {
        // the name at 12 points forward to 18, where a valid name is
        byte[] p = hex("0000 0000 0001 0000 0000 0000 c012 000c 0001 01 61 00");
        assertNull(parse(p));
    }

    @Test
    public void a_pointer_outside_the_packet_is_refused() {
        byte[] p = hex("0000 0000 0001 0000 0000 0000 c0ff 000c 0001");
        assertNull(parse(p));
    }

    @Test
    public void a_label_with_the_reserved_length_bits_is_refused() {
        byte[] p = hex("0000 0000 0001 0000 0000 0000 41 61 00 000c 0001");
        assertNull(parse(p));
        byte[] q = hex("0000 0000 0001 0000 0000 0000 81 61 00 000c 0001");
        assertNull(parse(q));
    }

    @Test
    public void a_name_longer_than_255_bytes_is_refused() {
        StringBuilder s = new StringBuilder("0000 0000 0001 0000 0000 0000 ");
        for (int i = 0; i < 5; i++) {
            s.append("3f ");
            for (int j = 0; j < 63; j++) s.append("61");
        }
        s.append(" 00 000c 0001");
        assertNull(parse(hex(s.toString())));
    }

    @Test
    public void a_chain_of_pointers_is_followed_but_bounded() {
        // question name at 12: "a"; the answer name at 19 is "b" + a pointer to 12 (b.a); the PTR rdata at 33 is "c" + a pointer to 19 (c.b.a)
        byte[] p = hex("0000 8400 0001 0001 0000 0000"
                + "01 61 00 000c 0001" // question at 12: a
                + "01 62 c00c 000c 0001 00000078 0004 01 63 c013");
        DnsMessage m = parse(p);
        assertNotNull(m);
        assertEquals(DnsName.of("b.a"), m.answers.get(0).name());
        assertEquals(DnsName.of("c.b.a"), m.answers.get(0).target());
    }

    // ------------------------------------------------------------------ limits and robustness

    @Test
    public void a_packet_shorter_than_the_header_is_refused() {
        for (int n = 0; n < 12; n++) assertNull(DnsMessage.parseStrict(new byte[12], n));
    }

    @Test
    public void a_packet_larger_than_9000_bytes_is_refused() {
        byte[] b = new byte[9001];
        assertNull(parse(b));
    }

    @Test
    public void counts_that_promise_more_than_the_packet_holds_are_refused() {
        byte[] p = hex("0000 8400 ffff ffff ffff ffff");
        assertNull(parse(p));
    }

    @Test
    public void every_shorter_prefix_of_a_valid_packet_is_refused() {
        byte[] b = fullResponse().toBytes();
        assertNotNull(parse(b));
        for (int n = 0; n < b.length; n++) assertNull("prefix " + n, DnsMessage.parseStrict(b, n));
    }

    @Test
    public void only_the_given_length_is_read() {
        byte[] b = fullResponse().toBytes();
        byte[] padded = Arrays.copyOf(b, b.length + 50);
        for (int i = b.length; i < padded.length; i++) padded[i] = (byte) 0xFF;
        DnsMessage m = DnsMessage.parseStrict(padded, b.length);
        assertNotNull(m);
        assertEquals(3, m.answers.size());
    }

    @Test
    public void random_bytes_never_throw() {
        Random r = new Random(7);
        for (int i = 0; i < 30000; i++) {
            byte[] b = new byte[r.nextInt(200)];
            r.nextBytes(b);
            DnsMessage.parseStrict(b, b.length);
        }
    }

    @Test
    public void damaged_valid_packets_never_throw_and_never_loop() {
        byte[] good = fullResponse().toBytes();
        Random r = new Random(11);
        for (int i = 0; i < 30000; i++) {
            byte[] b = good.clone();
            int flips = 1 + r.nextInt(4);
            for (int k = 0; k < flips; k++) b[r.nextInt(b.length)] = (byte) r.nextInt(256);
            DnsMessage m = DnsMessage.parseStrict(b, b.length);
            if (m != null) {
                // whatever was read can be written again
                assertNotNull(m.toBytes());
            }
        }
    }

    @Test
    public void a_question_with_an_unknown_class_is_kept_with_its_type() {
        byte[] p = hex("0000 0000 0001 0000 0000 0000 01 61 00 000c 8001");
        DnsMessage m = parse(p);
        assertNotNull(m);
        assertEquals(1, m.questions.size());
        assertTrue(m.questions.get(0).unicast);
    }

    @Test
    public void the_lists_of_a_message_can_be_filled_and_read() {
        DnsMessage m = DnsMessage.query();
        List<DnsMessage.Question> qs = m.questions;
        assertTrue(qs.isEmpty());
        assertTrue(m.answers.isEmpty());
        assertTrue(m.authorities.isEmpty());
        assertTrue(m.additionals.isEmpty());
        assertFalse(m.response);
        assertTrue(DnsMessage.response().response);
        assertTrue(DnsMessage.response().authoritative);
        assertFalse(DnsMessage.query().authoritative);
    }

    // ------------------------------------------------------------------ the edges (found by the mutation checks)

    private static String zeros(int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) s.append("00");
        return s.toString();
    }

    private static String label(int n) {
        StringBuilder s = new StringBuilder(String.format("%02x", n));
        for (int i = 0; i < n; i++) s.append("61");
        return s.toString();
    }

    @Test
    public void a_name_of_255_bytes_is_read_and_one_of_256_is_not() {
        // 63 + 63 + 63 + 61 bytes of labels: 4 length bytes and the final zero make 255
        byte[] ok = hex("0000 0000 0001 0000 0000 0000 " + label(63) + label(63) + label(63) + label(61) + " 00 000c 0001");
        assertNotNull(parse(ok));
        byte[] tooLong = hex("0000 0000 0001 0000 0000 0000 " + label(63) + label(63) + label(63) + label(62) + " 00 000c 0001");
        assertNull(parse(tooLong));
    }

    @Test
    public void a_txt_string_that_ends_one_byte_behind_its_rdata_is_refused() {
        // rdlength 3 holds "03 61 62": the string wants 3 bytes but 2 are left; the next byte of the packet must not be used
        byte[] p = hex("0000 8400 0000 0001 0000 0000 01 61 00 0010 0001 00000078 0003 03 6162 63");
        assertNull(parse(p));
    }

    @Test
    public void a_txt_record_without_any_rdata_is_refused() {
        byte[] p = hex("0000 8400 0000 0001 0000 0000 01 61 00 0010 0001 00000078 0000");
        assertNull(parse(p));
    }

    @Test
    public void a_ptr_or_srv_record_with_bytes_behind_the_name_is_refused() {
        byte[] ptr = hex("0000 8400 0000 0001 0000 0000 01 61 00 000c 0001 00000078 0004 01 78 00 99");
        assertNull(parse(ptr));
        byte[] srv = hex("0000 8400 0000 0001 0000 0000 01 61 00 0021 0001 00000078 000a 0000 0000 0050 01 78 00 99");
        assertNull(parse(srv));
        byte[] ok = hex("0000 8400 0000 0001 0000 0000 01 61 00 0021 0001 00000078 0009 0000 0000 0050 01 78 00");
        assertNotNull(parse(ok));
    }

    @Test
    public void a_record_that_is_not_an_a_record_of_five_bytes_is_refused_without_an_exception() {
        assertNull(parse(hex("0000 8400 0000 0001 0000 0000 01 61 00 0001 0001 00000078 0005 0102030405")));
        assertNull(parse(hex("0000 8400 0000 0001 0000 0000 01 61 00 001c 0001 00000078 0011 " + "01020304050607080910111213141516" + "17")));
        assertNull(parse(hex("0000 8400 0000 0001 0000 0000 01 61 00 001c 0001 00000078 000f " + "010203040506070809101112131415")));
    }

    @Test
    public void srv_data_of_six_bytes_is_refused_and_of_seven_with_a_name_is_read() {
        assertNull(parse(hex("0000 8400 0000 0001 0000 0000 01 61 00 0021 0001 00000078 0006 000000000050")));
        assertNotNull(parse(hex("0000 8400 0000 0001 0000 0000 01 61 00 0021 0001 00000078 0007 0000 0000 0050 00")));
    }

    @Test
    public void every_opcode_and_every_error_code_is_ignored() {
        byte[] b = q2(false);
        for (int opcode = 1; opcode < 16; opcode++) {
            byte[] c = b.clone();
            c[2] = (byte) (opcode << 3);
            assertNull("opcode " + opcode, parse(c));
        }
        byte[] r = fullResponse().toBytes();
        for (int rcode = 1; rcode < 16; rcode++) {
            byte[] c = r.clone();
            c[3] = (byte) rcode;
            assertNull("rcode " + rcode, parse(c));
        }
    }

    @Test
    public void a_packet_of_exactly_9000_bytes_is_read() {
        byte[] b = new byte[9000];
        assertNotNull(parse(b));
        assertNull(parse(new byte[9001]));
    }

    @Test
    public void a_ttl_beyond_32_bits_is_written_as_the_largest_value() {
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(TYPE, 0x1_0000_0005L, false, INSTANCE));
        assertEquals(0xFFFFFFFFL, parse(m.toBytes()).answers.get(0).ttl());
    }

    @Test
    public void txt_records_with_a_different_number_of_strings_are_different() {
        DnsRecord one = DnsRecord.txt(INSTANCE, 1, true, Arrays.asList("a=1"));
        DnsRecord two = DnsRecord.txt(INSTANCE, 1, true, Arrays.asList("a=1", "b=2"));
        assertFalse(one.sameData(two));
        assertFalse(two.sameData(one));
    }

    @Test
    public void the_reserved_label_types_are_refused_with_enough_data_behind_them() {
        for (int len : new int[] {0x40, 0x41, 0x7f, 0x80, 0x81, 0xbf}) {
            StringBuilder s = new StringBuilder("0000 0000 0001 0000 0000 0000 " + String.format("%02x", len));
            int n = len & 0x3f;
            for (int i = 0; i < n + 70; i++) s.append("61");
            s.append(" 00 000c 0001");
            assertNull("label byte " + len, parse(hex(s.toString())));
        }
    }
}
