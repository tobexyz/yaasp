package de.yaacc.mdns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.Before;
import org.junit.Test;

public class AdvertiserTest {

    private static final DnsName TYPE = DnsName.of("_sendspin._tcp.local");
    private static final DnsName ENUM = DnsName.of("_services._dns-sd._udp.local");
    private static final byte[] IP = {10, 0, 0, 7};

    private FakeScheduler clock;
    private final List<DnsMessage> sent = new ArrayList<DnsMessage>();
    private final List<Long> sentAt = new ArrayList<Long>();
    private final List<String> events = new ArrayList<String>();
    private Advertiser adv;

    private static DnsName instance(String name) {
        return DnsName.ofLabels(name, "_sendspin", "_tcp", "local");
    }

    @Before
    public void setUp() {
        clock = new FakeScheduler();
        adv = newAdvertiser("Living Room", "phone", 8927, Arrays.asList("path=/sendspin"), 1);
    }

    private Advertiser newAdvertiser(String name, String host, int port, List<String> txt, long seed) {
        return new Advertiser(name, TYPE, host, IP, port, txt, new Sender() {
            @Override
            public void send(byte[] packet) {
                DnsMessage m = DnsMessage.parseStrict(packet, packet.length);
                assertNotNull("a packet the codec cannot read", m);
                sent.add(m);
                sentAt.add(clock.now());
            }
        }, clock, new Random(seed), new Advertiser.Listener() {
            @Override
            public void onRegistered(String instanceName) {
                events.add("registered " + instanceName + "@" + clock.now());
            }

            @Override
            public void onFailed() {
                events.add("failed");
            }
        });
    }

    private List<DnsMessage> probes() {
        List<DnsMessage> out = new ArrayList<DnsMessage>();
        for (DnsMessage m : sent) {
            if (!m.response) out.add(m);
        }
        return out;
    }

    private List<DnsMessage> responses() {
        List<DnsMessage> out = new ArrayList<DnsMessage>();
        for (DnsMessage m : sent) {
            if (m.response) out.add(m);
        }
        return out;
    }

    private static DnsRecord find(List<DnsRecord> rs, int type, DnsName name) {
        for (DnsRecord r : rs) {
            if (r.type() == type && r.name().equals(name)) return r;
        }
        return null;
    }

    private static List<DnsRecord> all(DnsMessage m) {
        List<DnsRecord> l = new ArrayList<DnsRecord>(m.answers);
        l.addAll(m.additionals);
        return l;
    }

    private static DnsMessage ask(DnsName name, int type) {
        DnsMessage q = DnsMessage.query();
        q.questions.add(new DnsMessage.Question(name, type, false));
        return q;
    }

    /** Runs the advertiser until it has announced (probing takes at most 250 + 3 * 250 ms). */
    private void registered() {
        adv.start();
        clock.advance(1000);
        assertTrue(events.get(0).startsWith("registered Living Room"));
        sent.clear();
        sentAt.clear();
    }

    // ------------------------------------------------------------------ probing

    @Test
    public void nothing_is_sent_before_start() {
        clock.advance(10_000);
        assertTrue(sent.isEmpty());
    }

    @Test
    public void three_probes_250_ms_apart_with_the_first_after_0_to_250_ms() {
        adv.start();
        clock.advance(2000);
        List<DnsMessage> p = probes();
        assertEquals(3, p.size());
        assertTrue(sentAt.get(0) <= 250);
        assertEquals(250L, sentAt.get(1) - sentAt.get(0));
        assertEquals(250L, sentAt.get(2) - sentAt.get(1));
    }

    @Test
    public void a_probe_asks_for_both_names_with_the_unicast_bit_and_carries_the_proposed_records() {
        adv.start();
        clock.advance(2000);
        DnsMessage p = probes().get(0);
        assertEquals(2, p.questions.size());
        DnsName inst = instance("Living Room");
        DnsName host = DnsName.of("phone.local");
        boolean seenInstance = false, seenHost = false;
        for (DnsMessage.Question q : p.questions) {
            assertEquals(DnsRecord.TYPE_ANY, q.type);
            assertTrue(q.unicast);
            seenInstance |= q.name.equals(inst);
            seenHost |= q.name.equals(host);
        }
        assertTrue(seenInstance && seenHost);
        assertEquals(2, p.authorities.size());
        DnsRecord srv = find(p.authorities, DnsRecord.TYPE_SRV, inst);
        assertNotNull(srv);
        assertEquals(8927, srv.port());
        assertEquals(host, srv.target());
        DnsRecord a = find(p.authorities, DnsRecord.TYPE_A, host);
        assertNotNull(a);
        assertEquals("10.0.0.7", addr(a).getHostAddress());
    }

    private static java.net.InetAddress addr(DnsRecord a) {
        try {
            return java.net.InetAddress.getByAddress(a.address());
        } catch (java.net.UnknownHostException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void the_service_is_registered_250_ms_after_the_third_probe() {
        adv.start();
        clock.advance(2000);
        long third = sentAt.get(2);
        assertEquals("registered Living Room@" + (third + 250), events.get(0));
    }

    @Test
    public void the_start_delay_is_random_from_0_to_250() {
        long min = Long.MAX_VALUE, max = -1;
        for (int seed = 0; seed < 300; seed++) {
            sent.clear();
            sentAt.clear();
            clock = new FakeScheduler();
            Advertiser a = newAdvertiser("X", "h", 1, Collections.<String>emptyList(), seed);
            a.start();
            clock.advance(300);
            min = Math.min(min, sentAt.get(0));
            max = Math.max(max, sentAt.get(0));
        }
        assertEquals(0, min);
        assertEquals(250, max);
    }

    // ------------------------------------------------------------------ announcing

    @Test
    public void after_the_probes_the_records_are_announced_twice_one_second_apart() {
        adv.start();
        clock.advance(5000);
        List<DnsMessage> r = responses();
        assertEquals(2, r.size());
        assertEquals(sentAt.get(2) + 250, (long) sentAt.get(3));
        assertEquals(1000L, sentAt.get(4) - sentAt.get(3));
        for (DnsMessage m : r) {
            assertTrue(m.response);
            assertTrue(m.authoritative);
            assertEquals(0, m.id);
            DnsRecord ptr = find(m.answers, DnsRecord.TYPE_PTR, TYPE);
            assertNotNull(ptr);
            assertEquals(instance("Living Room"), ptr.target());
            assertEquals(4500, ptr.ttl());
            assertFalse(ptr.cacheFlush());
            DnsRecord srv = find(m.answers, DnsRecord.TYPE_SRV, instance("Living Room"));
            assertEquals(4500, srv.ttl());
            assertTrue(srv.cacheFlush());
            assertEquals(0, srv.priority());
            assertEquals(0, srv.weight());
            DnsRecord txt = find(m.answers, DnsRecord.TYPE_TXT, instance("Living Room"));
            assertEquals(Arrays.asList("path=/sendspin"), txt.txtEntries());
            assertTrue(txt.cacheFlush());
            DnsRecord a = find(m.answers, DnsRecord.TYPE_A, DnsName.of("phone.local"));
            assertEquals(120, a.ttl());
            assertTrue(a.cacheFlush());
        }
    }

    @Test
    public void an_empty_txt_record_is_announced_as_one_empty_string_that_can_be_read_back() {
        Advertiser a = newAdvertiser("Empty", "phone", 1, Collections.<String>emptyList(), 2);
        a.start();
        clock.advance(2000);
        DnsMessage m = responses().get(0);
        DnsRecord txt = find(m.answers, DnsRecord.TYPE_TXT, instance("Empty"));
        assertNotNull(txt);
        assertTrue(txt.txtEntries().isEmpty());
    }

    @Test
    public void the_goodbye_is_sent_on_stop_with_ttl_0_for_all_four_records() {
        registered();
        adv.stop();
        List<DnsMessage> r = responses();
        assertEquals(1, r.size());
        assertEquals(4, r.get(0).answers.size());
        for (DnsRecord rec : r.get(0).answers) assertTrue(rec.isGoodbye());
        assertNotNull(find(r.get(0).answers, DnsRecord.TYPE_PTR, TYPE));
        assertNotNull(find(r.get(0).answers, DnsRecord.TYPE_SRV, instance("Living Room")));
        assertNotNull(find(r.get(0).answers, DnsRecord.TYPE_TXT, instance("Living Room")));
        assertNotNull(find(r.get(0).answers, DnsRecord.TYPE_A, DnsName.of("phone.local")));
        clock.advance(60_000);
        assertEquals(1, sent.size());
    }

    @Test
    public void no_goodbye_when_nothing_was_ever_announced() {
        adv.start();
        clock.advance(100);
        adv.stop();
        clock.advance(60_000);
        assertTrue(responses().isEmpty());
        assertEquals(0, clock.pending());
    }

    @Test
    public void stop_in_the_middle_of_the_announcements_stops_the_second_one() {
        adv.start();
        clock.advance(1100); // probing done at 750 + d; the first announcement is out, the second is due
        adv.stop();
        int n = sent.size();
        clock.advance(10_000);
        assertEquals(n, sent.size());
        assertEquals(0, clock.pending());
    }

    @Test
    public void start_twice_is_the_same_as_once() {
        adv.start();
        adv.start();
        clock.advance(2000);
        assertEquals(3, probes().size());
    }

    @Test
    public void it_can_be_started_again_after_a_stop() {
        registered();
        adv.stop();
        sent.clear();
        sentAt.clear();
        adv.start();
        clock.advance(3000);
        assertEquals(3, probes().size());
        assertEquals(2, events.size()); // registered once for each start
    }

    // ------------------------------------------------------------------ conflicts

    private DnsMessage otherHostsAnswer(String instanceName, int port, String hostLabel, byte[] ip) {
        DnsMessage m = DnsMessage.response();
        DnsName inst = instance(instanceName);
        DnsName host = DnsName.ofLabels(hostLabel, "local");
        m.answers.add(DnsRecord.srv(inst, 120, true, 0, 0, port, host));
        m.additionals.add(DnsRecord.a(host, 120, true, ip));
        return m;
    }

    @Test
    public void another_host_that_answers_for_our_instance_name_during_probing_makes_us_take_another_name() {
        adv.start();
        clock.advance(100);
        adv.handle(otherHostsAnswer("Living Room", 1234, "other", new byte[] {10, 0, 0, 9}));
        sent.clear();
        sentAt.clear();
        clock.advance(3000);
        assertEquals(3, probes().size());
        assertEquals(instance("Living Room (2)"), find(probes().get(0).authorities, DnsRecord.TYPE_SRV, instance("Living Room (2)")).name());
        assertTrue(events.get(0).startsWith("registered Living Room (2)@"));
        assertEquals(1, events.size());
    }

    @Test
    public void a_second_conflict_gives_the_next_number() {
        adv.start();
        clock.advance(100);
        adv.handle(otherHostsAnswer("Living Room", 1234, "other", new byte[] {10, 0, 0, 9}));
        clock.advance(100);
        adv.handle(otherHostsAnswer("Living Room (2)", 1234, "other", new byte[] {10, 0, 0, 9}));
        clock.advance(3000);
        assertTrue(events.get(0).startsWith("registered Living Room (3)@"));
    }

    @Test
    public void a_conflict_on_the_host_name_renames_the_host() {
        adv.start();
        clock.advance(100);
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.a(DnsName.of("phone.local"), 120, true, new byte[] {10, 0, 0, 9}));
        adv.handle(m);
        sent.clear();
        clock.advance(3000);
        DnsMessage p = probes().get(0);
        assertNotNull(find(p.authorities, DnsRecord.TYPE_A, DnsName.of("phone-2.local")));
        assertNotNull(find(p.authorities, DnsRecord.TYPE_SRV, instance("Living Room")));
        assertEquals(DnsName.of("phone-2.local"), find(p.authorities, DnsRecord.TYPE_SRV, instance("Living Room")).target());
        assertTrue(events.get(0).startsWith("registered Living Room@"));
    }

    @Test
    public void our_own_packets_coming_back_are_no_conflict() {
        adv.start();
        clock.advance(1200);
        for (DnsMessage m : new ArrayList<DnsMessage>(sent)) adv.handle(m);
        clock.advance(5000);
        assertEquals(1, events.size());
        assertTrue(events.get(0).startsWith("registered Living Room@"));
    }

    @Test
    public void records_of_the_same_data_from_another_host_are_no_conflict() {
        adv.start();
        clock.advance(100);
        adv.handle(otherHostsAnswer("Living Room", 8927, "phone", IP));
        clock.advance(3000);
        assertTrue(events.get(0).startsWith("registered Living Room@"));
    }

    @Test
    public void a_conflict_after_the_announcement_starts_probing_again_with_a_new_name() {
        registered();
        adv.handle(otherHostsAnswer("Living Room", 1234, "other", new byte[] {10, 0, 0, 9}));
        clock.advance(3000);
        assertEquals(3, probes().size());
        assertTrue(events.get(events.size() - 1).startsWith("registered Living Room (2)@"));
    }

    @Test
    public void records_of_other_instances_are_no_conflict() {
        adv.start();
        clock.advance(100);
        adv.handle(otherHostsAnswer("Kitchen", 1234, "other", new byte[] {10, 0, 0, 9}));
        clock.advance(3000);
        assertTrue(events.get(0).startsWith("registered Living Room@"));
    }

    @Test
    public void after_too_many_conflicts_it_gives_up() {
        adv.start();
        String name = "Living Room";
        for (int i = 0; i < 40 && !events.contains("failed"); i++) {
            clock.advance(10);
            adv.handle(otherHostsAnswer(name, 1234, "other", new byte[] {10, 0, 0, 9}));
            name = Advertiser.nextInstanceName(name);
        }
        assertTrue(events.contains("failed"));
        sent.clear();
        clock.advance(60_000);
        assertTrue(sent.isEmpty());
        assertEquals(0, clock.pending());
    }

    // ------------------------------------------------------------------ simultaneous probes (RFC 6762 section 8.2)

    private DnsMessage otherHostsProbe(int port, byte[] ip) {
        DnsMessage m = DnsMessage.query();
        DnsName inst = instance("Living Room");
        DnsName host = DnsName.of("other.local");
        m.questions.add(new DnsMessage.Question(inst, DnsRecord.TYPE_ANY, true));
        m.authorities.add(DnsRecord.srv(inst, 120, false, 0, 0, port, host));
        return m;
    }

    @Test
    public void in_a_tie_the_greater_record_wins_and_the_loser_waits_one_second_and_probes_again() {
        adv.start();
        clock.advance(50);
        sent.clear();
        sentAt.clear();
        long t = clock.now();
        adv.handle(otherHostsProbe(9999, new byte[] {10, 0, 0, 9})); // port 9999 is greater than 8927: they win
        clock.advance(999);
        assertTrue("silent for one second", sent.isEmpty());
        clock.advance(1);
        assertEquals(1, probes().size()); // probing starts again at once
        assertEquals(t + 1000, (long) sentAt.get(0));
        clock.advance(3000);
        assertEquals(3, probes().size());
        assertTrue(events.get(0).startsWith("registered Living Room@"));
    }

    @Test
    public void in_a_tie_the_smaller_record_loses_and_we_go_on() {
        adv.start();
        clock.advance(50);
        long registeredSoon = clock.now();
        adv.handle(otherHostsProbe(100, new byte[] {10, 0, 0, 9})); // 100 is smaller than 8927: we win
        clock.advance(3000);
        assertEquals(3, probes().size());
        assertTrue(Long.parseLong(events.get(0).substring(events.get(0).indexOf('@') + 1)) < registeredSoon + 1000);
    }

    @Test
    public void a_probe_of_another_host_for_another_name_is_nothing() {
        adv.start();
        clock.advance(50);
        DnsMessage m = DnsMessage.query();
        DnsName other = instance("Kitchen");
        m.questions.add(new DnsMessage.Question(other, DnsRecord.TYPE_ANY, true));
        m.authorities.add(DnsRecord.srv(other, 120, false, 0, 0, 99999 & 0xffff, DnsName.of("other.local")));
        adv.handle(m);
        clock.advance(3000);
        assertEquals(3, probes().size());
    }

    // ------------------------------------------------------------------ answers

    @Test
    public void nothing_is_answered_during_probing() {
        adv.start();
        clock.advance(100);
        sent.clear();
        adv.handle(ask(TYPE, DnsRecord.TYPE_PTR));
        clock.advance(200);
        assertTrue(responses().isEmpty());
    }

    @Test
    public void a_ptr_question_is_answered_after_20_to_120_ms_with_the_other_records_attached() {
        registered();
        clock.advance(2000); // the rate limit of one second per record has passed
        sent.clear();
        sentAt.clear();
        long t = clock.now();
        adv.handle(ask(TYPE, DnsRecord.TYPE_PTR));
        clock.advance(19);
        assertTrue(sent.isEmpty());
        clock.advance(101);
        assertEquals(1, sent.size());
        assertTrue(sentAt.get(0) - t >= 20 && sentAt.get(0) - t <= 120);
        DnsMessage m = sent.get(0);
        assertTrue(m.response);
        assertEquals(1, m.answers.size());
        assertEquals(DnsRecord.TYPE_PTR, m.answers.get(0).type());
        assertNotNull(find(m.additionals, DnsRecord.TYPE_SRV, instance("Living Room")));
        assertNotNull(find(m.additionals, DnsRecord.TYPE_TXT, instance("Living Room")));
        assertNotNull(find(m.additionals, DnsRecord.TYPE_A, DnsName.of("phone.local")));
    }

    @Test
    public void the_answer_delay_is_random_from_20_to_120() {
        long min = Long.MAX_VALUE, max = -1;
        for (int seed = 0; seed < 300; seed++) {
            sent.clear();
            sentAt.clear();
            events.clear();
            clock = new FakeScheduler();
            Advertiser a = newAdvertiser("Living Room", "phone", 1, Collections.<String>emptyList(), seed);
            a.start();
            clock.advance(5000);
            sent.clear();
            sentAt.clear();
            long t = clock.now();
            a.handle(ask(TYPE, DnsRecord.TYPE_PTR));
            clock.advance(200);
            min = Math.min(min, sentAt.get(0) - t);
            max = Math.max(max, sentAt.get(0) - t);
        }
        assertEquals(20, min);
        assertEquals(120, max);
    }

    @Test
    public void questions_for_unique_records_are_answered_at_once() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(instance("Living Room"), DnsRecord.TYPE_SRV));
        assertEquals(1, sent.size());
        assertEquals(1, sent.get(0).answers.size());
        assertEquals(DnsRecord.TYPE_SRV, sent.get(0).answers.get(0).type());
        assertNotNull(find(sent.get(0).additionals, DnsRecord.TYPE_A, DnsName.of("phone.local")));
        sent.clear();
        adv.handle(ask(instance("Living Room"), DnsRecord.TYPE_TXT));
        assertEquals(DnsRecord.TYPE_TXT, sent.get(0).answers.get(0).type());
        sent.clear();
        adv.handle(ask(DnsName.of("phone.local"), DnsRecord.TYPE_A));
        assertEquals(DnsRecord.TYPE_A, sent.get(0).answers.get(0).type());
    }

    @Test
    public void an_any_question_for_the_instance_gives_srv_and_txt_and_for_the_host_the_address() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(instance("Living Room"), DnsRecord.TYPE_ANY));
        assertEquals(2, sent.get(0).answers.size());
        assertNotNull(find(sent.get(0).answers, DnsRecord.TYPE_SRV, instance("Living Room")));
        assertNotNull(find(sent.get(0).answers, DnsRecord.TYPE_TXT, instance("Living Room")));
        sent.clear();
        adv.handle(ask(DnsName.of("phone.local"), DnsRecord.TYPE_ANY));
        assertEquals(1, sent.get(0).answers.size());
    }

    @Test
    public void names_are_matched_without_regard_to_case() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(DnsName.of("LIVING ROOM._SENDSPIN._TCP.LOCAL"), DnsRecord.TYPE_SRV));
        assertEquals(1, sent.size());
    }

    @Test
    public void the_service_enumeration_is_answered_with_the_type() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(ENUM, DnsRecord.TYPE_PTR));
        clock.advance(200);
        assertEquals(1, sent.size());
        DnsRecord r = sent.get(0).answers.get(0);
        assertEquals(ENUM, r.name());
        assertEquals(TYPE, r.target());
        assertEquals(4500, r.ttl());
    }

    @Test
    public void other_questions_get_no_answer() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(DnsName.of("_http._tcp.local"), DnsRecord.TYPE_PTR));
        adv.handle(ask(instance("Kitchen"), DnsRecord.TYPE_SRV));
        adv.handle(ask(DnsName.of("phone.local"), DnsRecord.TYPE_AAAA));
        adv.handle(ask(instance("Living Room"), DnsRecord.TYPE_A));
        clock.advance(500);
        assertTrue(sent.isEmpty());
    }

    @Test
    public void a_question_with_the_unicast_bit_is_answered_too() {
        registered();
        clock.advance(2000);
        sent.clear();
        DnsMessage q = DnsMessage.query();
        q.questions.add(new DnsMessage.Question(instance("Living Room"), DnsRecord.TYPE_SRV, true));
        adv.handle(q);
        assertEquals(1, sent.size());
    }

    @Test
    public void responses_of_others_are_not_questions() {
        registered();
        clock.advance(2000);
        sent.clear();
        DnsMessage m = ask(TYPE, DnsRecord.TYPE_PTR);
        m.response = true;
        adv.handle(m);
        clock.advance(500);
        assertTrue(sent.isEmpty());
    }

    @Test
    public void a_known_answer_with_enough_ttl_suppresses_the_ptr_answer() {
        registered();
        clock.advance(2000);
        sent.clear();
        DnsMessage q = ask(TYPE, DnsRecord.TYPE_PTR);
        q.answers.add(DnsRecord.ptr(TYPE, 2250, false, instance("Living Room"))); // exactly half of 4500
        adv.handle(q);
        clock.advance(200);
        assertTrue(sent.isEmpty());
    }

    @Test
    public void a_known_answer_with_less_than_half_the_ttl_does_not_suppress() {
        registered();
        clock.advance(2000);
        sent.clear();
        DnsMessage q = ask(TYPE, DnsRecord.TYPE_PTR);
        q.answers.add(DnsRecord.ptr(TYPE, 2249, false, instance("Living Room")));
        adv.handle(q);
        clock.advance(200);
        assertEquals(1, sent.size());
    }

    @Test
    public void a_known_answer_for_another_instance_does_not_suppress() {
        registered();
        clock.advance(2000);
        sent.clear();
        DnsMessage q = ask(TYPE, DnsRecord.TYPE_PTR);
        q.answers.add(DnsRecord.ptr(TYPE, 4500, false, instance("Kitchen")));
        adv.handle(q);
        clock.advance(200);
        assertEquals(1, sent.size());
    }

    @Test
    public void a_known_srv_record_suppresses_the_srv_answer() {
        registered();
        clock.advance(2000);
        sent.clear();
        DnsMessage q = ask(instance("Living Room"), DnsRecord.TYPE_SRV);
        q.answers.add(DnsRecord.srv(instance("Living Room"), 4500, true, 0, 0, 8927, DnsName.of("phone.local")));
        adv.handle(q);
        assertTrue(sent.isEmpty());
    }

    @Test
    public void a_record_is_not_multicast_again_within_a_second() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(instance("Living Room"), DnsRecord.TYPE_SRV));
        assertEquals(1, sent.size());
        clock.advance(999);
        adv.handle(ask(instance("Living Room"), DnsRecord.TYPE_SRV));
        assertEquals(1, sent.size());
        clock.advance(1);
        adv.handle(ask(instance("Living Room"), DnsRecord.TYPE_SRV));
        assertEquals(2, sent.size());
    }

    @Test
    public void the_rate_limit_counts_from_the_announcement() {
        adv.start();
        clock.advance(1000); // first announcement at about d + 750
        long announced = sentAt.get(3);
        sent.clear();
        sentAt.clear();
        clock.advance(Math.max(0, announced + 500 - clock.now()));
        adv.handle(ask(instance("Living Room"), DnsRecord.TYPE_SRV));
        assertTrue(sent.isEmpty());
    }

    @Test
    public void when_another_host_answers_the_same_ptr_first_ours_is_dropped() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(TYPE, DnsRecord.TYPE_PTR));
        clock.advance(10);
        DnsMessage theirs = DnsMessage.response();
        theirs.answers.add(DnsRecord.ptr(TYPE, 4500, false, instance("Living Room")));
        adv.handle(theirs);
        clock.advance(200);
        assertTrue(sent.isEmpty());
    }

    @Test
    public void an_answer_of_another_host_for_something_else_does_not_cancel_ours() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(TYPE, DnsRecord.TYPE_PTR));
        clock.advance(10);
        DnsMessage theirs = DnsMessage.response();
        theirs.answers.add(DnsRecord.ptr(TYPE, 4500, false, instance("Kitchen")));
        adv.handle(theirs);
        clock.advance(200);
        assertEquals(1, sent.size());
    }

    @Test
    public void two_questions_in_one_query_give_one_answer_message() {
        registered();
        clock.advance(2000);
        sent.clear();
        DnsMessage q = ask(instance("Living Room"), DnsRecord.TYPE_SRV);
        q.questions.add(new DnsMessage.Question(instance("Living Room"), DnsRecord.TYPE_TXT, false));
        adv.handle(q);
        assertEquals(1, sent.size());
        assertEquals(2, sent.get(0).answers.size());
    }

    @Test
    public void nothing_is_answered_after_stop_and_a_pending_answer_is_dropped() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(TYPE, DnsRecord.TYPE_PTR));
        adv.stop();
        sent.clear();
        clock.advance(500);
        assertTrue(sent.isEmpty());
        adv.handle(ask(instance("Living Room"), DnsRecord.TYPE_SRV));
        assertTrue(sent.isEmpty());
    }

    // ------------------------------------------------------------------ names

    @Test
    public void the_next_instance_name_counts_up() {
        assertEquals("Living Room (2)", Advertiser.nextInstanceName("Living Room"));
        assertEquals("Living Room (3)", Advertiser.nextInstanceName("Living Room (2)"));
        assertEquals("Living Room (10)", Advertiser.nextInstanceName("Living Room (9)"));
        assertEquals("Room (a) (2)", Advertiser.nextInstanceName("Room (a)"));
        assertEquals(" (2)", Advertiser.nextInstanceName(""));
        assertEquals("X (2) ( (2)", Advertiser.nextInstanceName("X (2) ("));
    }

    @Test
    public void the_next_host_name_counts_up() {
        assertEquals("phone-2", Advertiser.nextHostLabel("phone"));
        assertEquals("phone-3", Advertiser.nextHostLabel("phone-2"));
        assertEquals("phone-10", Advertiser.nextHostLabel("phone-9"));
        assertEquals("a-b-2", Advertiser.nextHostLabel("a-b"));
    }

    @Test
    public void a_long_name_is_cut_so_that_the_label_stays_within_63_bytes() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 63; i++) b.append('x');
        String next = Advertiser.nextInstanceName(b.toString());
        assertTrue(next.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 63);
        assertTrue(next.endsWith(" (2)"));
        StringBuilder umlauts = new StringBuilder();
        for (int i = 0; i < 31; i++) umlauts.append('\u00e4'); // two bytes each
        next = Advertiser.nextInstanceName(umlauts.toString() + "x");
        assertTrue(next.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 63);
        assertTrue(next.endsWith(" (2)"));
        String host = Advertiser.nextHostLabel(b.toString());
        assertEquals(63, host.length());
        assertTrue(host.endsWith("-2"));
    }

    @Test
    public void an_instance_name_with_dots_is_one_label() {
        Advertiser a = newAdvertiser("Tobi's Phone v1.2", "phone", 1, Collections.<String>emptyList(), 3);
        a.start();
        clock.advance(2000);
        DnsRecord srv = find(responses().get(0).answers, DnsRecord.TYPE_SRV, DnsName.ofLabels("Tobi's Phone v1.2", "_sendspin", "_tcp", "local"));
        assertNotNull(srv);
        assertNull(find(responses().get(0).answers, DnsRecord.TYPE_SRV, DnsName.of("Tobi's Phone v1.2._sendspin._tcp.local")));
    }

    // ------------------------------------------------------------------ edges found by the mutation checks

    @Test
    public void it_gives_up_at_the_sixteenth_conflict_and_not_before() {
        adv.start();
        String name = "Living Room";
        int conflicts = 0;
        while (!events.contains("failed") && conflicts < 40) {
            clock.advance(10);
            adv.handle(otherHostsAnswer(name, 1234, "other", new byte[] {10, 0, 0, 9}));
            name = Advertiser.nextInstanceName(name);
            conflicts++;
        }
        assertEquals(Advertiser.MAX_RENAMES + 1, conflicts);
        assertEquals(Arrays.asList("failed"), events);
    }

    @Test
    public void a_goodbye_of_another_host_for_our_name_is_no_conflict() {
        adv.start();
        clock.advance(100);
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.srv(instance("Living Room"), 0, true, 0, 0, 1234, DnsName.of("other.local")));
        adv.handle(m);
        clock.advance(3000);
        assertTrue(events.get(0).startsWith("registered Living Room@"));
    }

    @Test
    public void a_different_txt_record_for_our_instance_is_a_conflict_and_so_is_an_a_record_of_another_address_for_the_host() {
        adv.start();
        clock.advance(100);
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.txt(instance("Living Room"), 120, true, Arrays.asList("x=1")));
        adv.handle(m);
        clock.advance(3000);
        assertTrue(events.get(0).startsWith("registered Living Room (2)@"));
        events.clear();
        m = DnsMessage.response();
        m.answers.add(DnsRecord.a(DnsName.of("phone.local"), 120, true, new byte[] {10, 0, 0, 99}));
        adv.handle(m);
        clock.advance(3000);
        assertEquals(1, events.size());
        assertNotNull(find(probes().get(probes().size() - 1).authorities, DnsRecord.TYPE_A, DnsName.of("phone-2.local")));
    }

    @Test
    public void the_same_txt_record_from_another_host_is_no_conflict() {
        adv.start();
        clock.advance(100);
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.txt(instance("Living Room"), 120, true, Arrays.asList("path=/sendspin")));
        adv.handle(m);
        clock.advance(3000);
        assertTrue(events.get(0).startsWith("registered Living Room@"));
    }

    @Test
    public void a_second_lost_tie_does_not_make_the_wait_longer() {
        adv.start();
        clock.advance(50);
        sent.clear();
        sentAt.clear();
        long t = clock.now();
        adv.handle(otherHostsProbe(9999, new byte[] {10, 0, 0, 9}));
        clock.advance(500);
        adv.handle(otherHostsProbe(9999, new byte[] {10, 0, 0, 9}));
        clock.advance(500);
        assertEquals(1, probes().size());
        assertEquals(t + 1000, (long) sentAt.get(0));
    }

    @Test
    public void a_probe_with_the_same_data_as_ours_is_no_tie() {
        adv.start();
        clock.advance(50);
        DnsMessage m = DnsMessage.query();
        m.questions.add(new DnsMessage.Question(instance("Living Room"), DnsRecord.TYPE_ANY, true));
        m.authorities.add(DnsRecord.srv(instance("Living Room"), 120, false, 0, 0, 8927, DnsName.of("phone.local")));
        adv.handle(m);
        clock.advance(1000);
        assertEquals(3, probes().size()); // we go on with the probes without a pause of a second
        assertTrue(events.get(0).startsWith("registered Living Room@"));
    }

    @Test
    public void the_service_enumeration_answer_has_no_additional_records() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(ENUM, DnsRecord.TYPE_PTR));
        clock.advance(200);
        assertTrue(sent.get(0).additionals.isEmpty());
    }

    @Test
    public void an_answer_of_another_host_with_too_little_ttl_does_not_replace_ours() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(TYPE, DnsRecord.TYPE_PTR));
        clock.advance(10);
        DnsMessage theirs = DnsMessage.response();
        theirs.answers.add(DnsRecord.ptr(TYPE, 100, false, instance("Living Room")));
        adv.handle(theirs);
        clock.advance(200);
        assertEquals(1, sent.size());
    }

    @Test
    public void two_questions_at_once_for_the_same_ptr_are_answered_once() {
        registered();
        clock.advance(2000);
        sent.clear();
        adv.handle(ask(TYPE, DnsRecord.TYPE_PTR));
        adv.handle(ask(TYPE, DnsRecord.TYPE_PTR));
        clock.advance(300);
        assertEquals(1, sent.size());
    }

    @Test
    public void numbers_in_names_that_are_too_big_or_not_numbers_are_not_counted() {
        assertEquals("X (99999999999) (2)", Advertiser.nextInstanceName("X (99999999999)"));
        assertEquals("X () (2)", Advertiser.nextInstanceName("X ()"));
        assertEquals("X (-1) (2)", Advertiser.nextInstanceName("X (-1)"));
        assertEquals("-5-2", Advertiser.nextHostLabel("-5"));
        assertEquals("a-99999999999-2", Advertiser.nextHostLabel("a-99999999999"));
        assertEquals("a--2", Advertiser.nextHostLabel("a-"));
    }

    @Test
    public void a_label_of_exactly_63_bytes_is_kept_and_one_more_byte_is_cut() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 59; i++) b.append('x');
        assertEquals(63, Advertiser.nextInstanceName(b.toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        assertEquals(b.toString() + " (2)", Advertiser.nextInstanceName(b.toString()));
        b.append('y');
        assertEquals(63, Advertiser.nextInstanceName(b.toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        assertEquals(b.substring(0, 59) + " (2)", Advertiser.nextInstanceName(b.toString()));
    }

    @Test
    public void a_tie_lost_again_after_the_restart_waits_again() {
        adv.start();
        clock.advance(50);
        adv.handle(otherHostsProbe(9999, new byte[] {10, 0, 0, 9}));
        clock.advance(1000); // probing starts again
        sent.clear();
        sentAt.clear();
        clock.advance(10);
        long t = clock.now();
        adv.handle(otherHostsProbe(9999, new byte[] {10, 0, 0, 9}));
        clock.advance(999);
        assertTrue(sent.isEmpty());
        clock.advance(1);
        assertEquals(1, probes().size());
        assertEquals(t + 1000, (long) sentAt.get(0));
    }

    @Test
    public void a_second_start_while_probing_does_not_start_the_probes_over() {
        adv.start();
        clock.advance(400);
        adv.start();
        clock.advance(3000);
        assertEquals(3, probes().size());
        assertEquals(1, events.size());
    }
}
