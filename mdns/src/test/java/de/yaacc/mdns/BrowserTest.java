package de.yaacc.mdns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Before;
import org.junit.Test;

public class BrowserTest {

    private static final DnsName TYPE = DnsName.of("_sendspin._tcp.local");
    private static final DnsName INSTANCE = DnsName.of("Living Room._sendspin._tcp.local");
    private static final DnsName HOST = DnsName.of("phone.local");

    private FakeScheduler clock;
    private final List<DnsMessage> sent = new ArrayList<DnsMessage>();
    private final List<Long> sentAt = new ArrayList<Long>();
    private final List<String> events = new ArrayList<String>();
    private Browser browser;

    @Before
    public void setUp() {
        clock = new FakeScheduler();
        browser = new Browser(TYPE, new Sender() {
            @Override
            public void send(byte[] packet) {
                DnsMessage m = DnsMessage.parseStrict(packet, packet.length);
                assertNotNull("a packet the codec cannot read", m);
                assertFalse("a query with no question", m.questions.isEmpty());
                sent.add(m);
                sentAt.add(clock.now());
            }
        }, clock, new Random(1), new Browser.Listener() {
            @Override
            public void onFound(ServiceCache.Service s) {
                events.add("found " + s.name() + ":" + s.port);
            }

            @Override
            public void onUpdated(ServiceCache.Service s) {
                events.add("updated " + s.name() + ":" + s.port);
            }

            @Override
            public void onLost(ServiceCache.Service s) {
                events.add("lost " + s.name());
            }
        });
    }

    private static DnsMessage answer(long ptrTtl, int port, long aTtl) {
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(TYPE, ptrTtl, false, INSTANCE));
        m.additionals.add(DnsRecord.srv(INSTANCE, 4500, true, 0, 0, port, HOST));
        m.additionals.add(DnsRecord.txt(INSTANCE, 4500, true, Arrays.asList("path=/sendspin")));
        m.additionals.add(DnsRecord.a(HOST, aTtl, true, new byte[] {10, 0, 0, 7}));
        return m;
    }

    private static boolean asksPtr(DnsMessage q) {
        for (DnsMessage.Question x : q.questions) {
            if (x.type == DnsRecord.TYPE_PTR && x.name.equals(TYPE)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ the queries

    @Test
    public void nothing_is_sent_before_start() {
        clock.advance(10_000);
        assertTrue(sent.isEmpty());
    }

    @Test
    public void the_first_query_comes_between_20_and_120_ms_after_start_and_asks_for_the_type() {
        browser.start();
        clock.advance(19);
        assertTrue(sent.isEmpty());
        clock.advance(101);
        assertEquals(1, sent.size());
        assertTrue(sentAt.get(0) >= 20 && sentAt.get(0) <= 120);
        DnsMessage q = sent.get(0);
        assertFalse(q.response);
        assertEquals(1, q.questions.size());
        assertEquals(TYPE, q.questions.get(0).name);
        assertEquals(DnsRecord.TYPE_PTR, q.questions.get(0).type);
        assertFalse(q.questions.get(0).unicast);
        assertTrue(q.answers.isEmpty());
    }

    @Test
    public void the_delay_of_the_first_query_is_random_within_the_range() {
        long min = Long.MAX_VALUE, max = 0;
        for (int seed = 0; seed < 200; seed++) {
            FakeScheduler c = new FakeScheduler();
            final long[] at = {-1};
            final FakeScheduler cc = c;
            Browser b = new Browser(TYPE, new Sender() {
                @Override
                public void send(byte[] packet) {
                    if (at[0] < 0) at[0] = cc.now();
                }
            }, c, new Random(seed), new Browser.Listener() {
                @Override
                public void onFound(ServiceCache.Service s) {}

                @Override
                public void onUpdated(ServiceCache.Service s) {}

                @Override
                public void onLost(ServiceCache.Service s) {}
            });
            b.start();
            c.advance(200);
            min = Math.min(min, at[0]);
            max = Math.max(max, at[0]);
        }
        assertEquals(20, min);
        assertEquals(120, max);
    }

    @Test
    public void the_interval_between_queries_doubles_up_to_a_minute() {
        browser.start();
        clock.advance(10 * 60_000);
        List<Long> gaps = new ArrayList<Long>();
        for (int i = 1; i < sentAt.size(); i++) gaps.add(sentAt.get(i) - sentAt.get(i - 1));
        assertEquals(Arrays.asList(1000L, 2000L, 4000L, 8000L, 16000L, 32000L, 60000L, 60000L, 60000L, 60000L), gaps.subList(0, 10));
        assertTrue(gaps.get(gaps.size() - 1) == 60000L);
    }

    @Test
    public void start_twice_is_the_same_as_once() {
        browser.start();
        browser.start();
        clock.advance(500);
        assertEquals(1, sent.size());
    }

    @Test
    public void stop_ends_the_queries_and_the_timers() {
        browser.start();
        clock.advance(500);
        browser.handle(answer(4500, 80, 100)); // so that a wake-up timer is there too
        assertEquals(2, clock.pending());
        browser.stop();
        assertEquals(0, clock.pending());
        int n = sent.size();
        clock.advance(10 * 60_000);
        assertEquals(n, sent.size());
    }

    @Test
    public void after_stop_nothing_is_heard() {
        browser.start();
        browser.stop();
        browser.handle(answer(4500, 80, 120));
        assertTrue(events.isEmpty());
        assertTrue(browser.services().isEmpty());
    }

    @Test
    public void a_restart_asks_again_from_the_first_interval() {
        browser.start();
        clock.advance(10_000);
        browser.stop();
        sent.clear();
        sentAt.clear();
        long t0 = clock.now();
        browser.start();
        clock.advance(10_000);
        assertEquals(1000L, sentAt.get(2 - 1) - sentAt.get(0));
        assertTrue(sentAt.get(0) - t0 <= 120);
    }

    // ------------------------------------------------------------------ answers

    @Test
    public void an_answer_with_all_the_records_is_one_found_event() {
        browser.start();
        browser.handle(answer(4500, 8927, 120));
        assertEquals(Arrays.asList("found Living Room:8927"), events);
        assertEquals(1, browser.services().size());
        assertEquals("/sendspin", browser.services().get(0).txt.get("path"));
    }

    @Test
    public void queries_of_others_are_not_answers() {
        browser.start();
        DnsMessage q = answer(4500, 80, 120);
        q.response = false;
        browser.handle(q);
        assertTrue(events.isEmpty());
    }

    @Test
    public void a_change_is_an_update_and_a_goodbye_is_lost_a_second_later() {
        browser.start();
        browser.handle(answer(4500, 80, 120));
        clock.advance(5000);
        browser.handle(answer(4500, 81, 120));
        DnsMessage bye = DnsMessage.response();
        bye.answers.add(DnsRecord.ptr(TYPE, 0, false, INSTANCE));
        browser.handle(bye);
        assertEquals(Arrays.asList("found Living Room:80", "updated Living Room:81"), events);
        clock.advance(999);
        assertEquals(2, events.size());
        clock.advance(1);
        assertEquals("lost Living Room", events.get(2));
    }

    @Test
    public void a_service_whose_records_run_out_is_lost_at_the_end_of_their_life() {
        browser.start();
        browser.handle(answer(4500, 80, 100));
        clock.advance(99_999);
        assertEquals(1, events.size());
        clock.advance(1);
        assertEquals(Arrays.asList("found Living Room:80", "lost Living Room"), events);
    }

    @Test
    public void a_record_is_asked_for_at_80_percent_of_its_life_and_an_answer_keeps_the_service() {
        browser.start();
        browser.handle(answer(4500, 80, 100)); // the address lives 100 s
        sent.clear();
        sentAt.clear();
        clock.advance(79_000); // the periodic queries go on: skip them by looking at the time of the refresh only
        int before = countQuestionsFor(HOST, DnsRecord.TYPE_A);
        assertEquals(0, before);
        sent.clear();
        clock.advance(1000);
        assertEquals(1, countQuestionsFor(HOST, DnsRecord.TYPE_A));
        assertEquals(1, sent.size());
        assertEquals(1, sent.get(0).questions.size()); // only the record that is due, not the whole type again
        assertTrue(sent.get(0).answers.isEmpty());
        browser.handle(answer(4500, 80, 100)); // the answer
        clock.advance(30_000);
        assertEquals(1, events.size()); // still only "found": no loss, no update
    }

    private int countQuestionsFor(DnsName name, int type) {
        int n = 0;
        for (DnsMessage m : sent) {
            for (DnsMessage.Question q : m.questions) {
                if (q.type == type && q.name.equals(name)) n++;
            }
        }
        return n;
    }

    @Test
    public void the_following_queries_carry_the_known_answers() {
        browser.start();
        clock.advance(200); // the first query
        browser.handle(answer(4500, 80, 120));
        clock.advance(1000); // the second
        DnsMessage second = null;
        for (DnsMessage m : sent) {
            if (asksPtr(m) && !m.answers.isEmpty()) second = m;
        }
        assertNotNull(second);
        assertEquals(1, second.answers.size());
        assertEquals(DnsRecord.TYPE_PTR, second.answers.get(0).type());
        assertEquals(INSTANCE, second.answers.get(0).target());
        assertTrue(second.answers.get(0).ttl() > 4000);
    }

    @Test
    public void a_ptr_answer_without_srv_is_followed_by_questions_for_srv_and_txt() {
        browser.start();
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(TYPE, 4500, false, INSTANCE));
        browser.handle(m);
        clock.advance(1200);
        assertTrue(countQuestionsFor(INSTANCE, DnsRecord.TYPE_SRV) >= 1);
        assertTrue(countQuestionsFor(INSTANCE, DnsRecord.TYPE_TXT) >= 1);
        assertTrue(events.isEmpty());
        DnsMessage rest = DnsMessage.response();
        rest.answers.add(DnsRecord.srv(INSTANCE, 4500, true, 0, 0, 80, HOST));
        rest.answers.add(DnsRecord.a(HOST, 120, true, new byte[] {10, 0, 0, 7}));
        browser.handle(rest);
        assertEquals(Arrays.asList("found Living Room:80"), events);
    }

    @Test
    public void a_known_answer_list_that_would_not_fit_in_a_packet_is_cut() {
        browser.start();
        DnsMessage big = DnsMessage.response();
        for (int i = 0; i < 80; i++) {
            DnsName inst = DnsName.of("A rather long instance name number " + i + "._sendspin._tcp.local");
            big.answers.add(DnsRecord.ptr(TYPE, 4500, false, inst));
        }
        browser.handle(big);
        clock.advance(70_000);
        for (DnsMessage m : sent) assertTrue(m.toBytes().length <= 1400);
        boolean anyKnown = false;
        for (DnsMessage m : sent) anyKnown |= !m.answers.isEmpty();
        assertTrue(anyKnown);
    }

    @Test
    public void a_listener_hears_a_second_instance_as_a_second_service() {
        browser.start();
        browser.handle(answer(4500, 80, 120));
        DnsName kitchen = DnsName.of("Kitchen._sendspin._tcp.local");
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(TYPE, 4500, false, kitchen));
        m.additionals.add(DnsRecord.srv(kitchen, 4500, true, 0, 0, 81, HOST));
        browser.handle(m);
        assertEquals(Arrays.asList("found Living Room:80", "found Kitchen:81"), events);
        assertEquals(2, browser.services().size());
    }
}
