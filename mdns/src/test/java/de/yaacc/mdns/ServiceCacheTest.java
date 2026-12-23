package de.yaacc.mdns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;

public class ServiceCacheTest {

    private static final DnsName TYPE = DnsName.of("_sendspin._tcp.local");
    private static final DnsName INSTANCE = DnsName.of("Living Room._sendspin._tcp.local");
    private static final DnsName HOST = DnsName.of("phone.local");

    private ServiceCache cache;

    @Before
    public void setUp() {
        cache = new ServiceCache(TYPE, 512);
    }

    private static DnsRecord ptr(long ttl) {
        return DnsRecord.ptr(TYPE, ttl, false, INSTANCE);
    }

    private static DnsRecord srv(long ttl, int port) {
        return DnsRecord.srv(INSTANCE, ttl, true, 0, 0, port, HOST);
    }

    private static DnsRecord txt(long ttl, String... entries) {
        return DnsRecord.txt(INSTANCE, ttl, true, Arrays.asList(entries));
    }

    private static DnsRecord a(long ttl, int last) {
        return DnsRecord.a(HOST, ttl, true, new byte[] {10, 0, 0, (byte) last});
    }

    private List<ServiceCache.Event> addAll(long now, DnsRecord... rs) {
        return cache.addAll(Arrays.asList(rs), now);
    }

    private static String kinds(List<ServiceCache.Event> events) {
        StringBuilder s = new StringBuilder();
        for (ServiceCache.Event e : events) s.append(e.kind == ServiceCache.Event.FOUND ? 'F' : e.kind == ServiceCache.Event.UPDATED ? 'U' : 'L');
        return s.toString();
    }

    // ------------------------------------------------------------------ found

    @Test
    public void a_complete_answer_gives_one_found_event_with_all_the_data() {
        List<ServiceCache.Event> ev = addAll(0, ptr(4500), srv(4500, 8927), txt(4500, "path=/sendspin", "name=Living Room"), a(120, 7));
        assertEquals("F", kinds(ev));
        ServiceCache.Service s = ev.get(0).service;
        assertEquals(INSTANCE, s.instance);
        assertEquals("Living Room", s.name());
        assertEquals(HOST, s.host);
        assertEquals(8927, s.port);
        assertEquals("/sendspin", s.txt.get("path"));
        assertEquals("Living Room", s.txt.get("name"));
        assertEquals(1, s.addresses.size());
        assertEquals("10.0.0.7", s.addresses.get(0).getHostAddress());
    }

    @Test
    public void nothing_is_reported_until_the_service_is_complete() {
        assertEquals("", kinds(addAll(0, ptr(4500))));
        assertEquals("", kinds(addAll(0, srv(4500, 80))));
        assertEquals("F", kinds(addAll(0, a(120, 7))));
        cache = new ServiceCache(TYPE, 512);
        assertEquals("", kinds(addAll(0, srv(4500, 80))));
        assertEquals("", kinds(addAll(0, a(120, 7))));
        assertEquals("F", kinds(addAll(0, ptr(4500))));
    }

    @Test
    public void an_address_is_only_kept_when_some_srv_record_points_to_its_host() {
        assertEquals("", kinds(addAll(0, a(120, 7))));
        assertEquals(0, cache.size());
        assertEquals("", kinds(addAll(0, ptr(4500), srv(4500, 80))));
        assertEquals(2, cache.size());
        assertEquals("F", kinds(addAll(0, a(120, 7))));
    }

    @Test
    public void in_one_message_the_address_may_come_before_the_records_that_need_it() {
        assertEquals("F", kinds(addAll(0, a(120, 7), srv(4500, 80), ptr(4500))));
    }

    @Test
    public void the_txt_record_is_not_needed_for_the_service_to_be_found() {
        List<ServiceCache.Event> ev = addAll(0, ptr(4500), srv(4500, 80), a(120, 7));
        assertEquals("F", kinds(ev));
        assertTrue(ev.get(0).service.txt.isEmpty());
        assertEquals("U", kinds(addAll(10, txt(4500, "path=/x"))));
    }

    @Test
    public void records_of_other_service_types_are_ignored() {
        DnsName other = DnsName.of("X._other._tcp.local");
        List<ServiceCache.Event> ev = addAll(0, DnsRecord.ptr(DnsName.of("_other._tcp.local"), 4500, false, other), DnsRecord.srv(other, 4500, true, 0, 0, 80, HOST), a(120, 7));
        assertEquals("", kinds(ev));
        assertTrue(cache.services().isEmpty());
    }

    @Test
    public void a_name_that_is_deeper_than_an_instance_is_ignored() {
        DnsName deep = DnsName.of("Sub._x.Living Room._sendspin._tcp.local");
        assertEquals("", kinds(addAll(0, DnsRecord.ptr(TYPE, 4500, false, deep), DnsRecord.srv(deep, 4500, true, 0, 0, 80, HOST), a(120, 7))));
    }

    @Test
    public void a_second_instance_is_a_second_service_and_shares_the_host_address() {
        DnsName second = DnsName.of("Kitchen._sendspin._tcp.local");
        addAll(0, ptr(4500), srv(4500, 80), a(120, 7));
        List<ServiceCache.Event> ev = addAll(5, DnsRecord.ptr(TYPE, 4500, false, second), DnsRecord.srv(second, 4500, true, 0, 0, 81, HOST));
        assertEquals("F", kinds(ev));
        assertEquals("Kitchen", ev.get(0).service.name());
        assertEquals(2, cache.services().size());
    }

    // ------------------------------------------------------------------ updated

    @Test
    public void a_new_port_a_new_txt_and_a_new_address_are_updates() {
        addAll(0, ptr(4500), srv(4500, 80), txt(4500, "a=1"), a(120, 7));
        List<ServiceCache.Event> ev = addAll(10, srv(4500, 81));
        assertEquals("U", kinds(ev));
        assertEquals(81, ev.get(0).service.port);
        ev = addAll(20, txt(4500, "a=2"));
        assertEquals("U", kinds(ev));
        assertEquals("2", ev.get(0).service.txt.get("a"));
        ev = addAll(30, DnsRecord.a(HOST, 120, false, new byte[] {10, 0, 0, 8}));
        assertEquals("U", kinds(ev));
        assertEquals(2, ev.get(0).service.addresses.size());
    }

    @Test
    public void the_same_records_again_are_no_event_and_extend_the_life() {
        addAll(0, ptr(4500), srv(4500, 80), a(120, 7));
        assertEquals("", kinds(addAll(100000, ptr(4500), srv(4500, 80), a(120, 7))));
        assertEquals("", kinds(cache.expire(200000))); // the a record would have died at 120 s without the refresh
        assertEquals(1, cache.services().size());
    }

    // ------------------------------------------------------------------ lost

    @Test
    public void a_goodbye_ends_the_service_after_one_second() {
        addAll(0, ptr(4500), srv(4500, 80), a(120, 7));
        assertEquals("", kinds(addAll(10000, ptr(0))));
        assertEquals("", kinds(cache.expire(10999)));
        List<ServiceCache.Event> ev = cache.expire(11000);
        assertEquals("L", kinds(ev));
        assertEquals(INSTANCE, ev.get(0).service.instance);
        assertTrue(cache.services().isEmpty());
    }

    @Test
    public void a_goodbye_for_something_unknown_does_nothing() {
        assertEquals("", kinds(addAll(0, ptr(0))));
        assertEquals("", kinds(cache.expire(5000)));
    }

    @Test
    public void the_service_is_lost_when_its_ptr_record_runs_out() {
        addAll(0, ptr(100), srv(4500, 80), a(4500, 7));
        assertEquals("", kinds(cache.expire(99999)));
        assertEquals("L", kinds(cache.expire(100000)));
    }

    @Test
    public void the_service_is_lost_when_its_srv_record_runs_out() {
        addAll(0, ptr(4500), srv(100, 80), a(4500, 7));
        assertEquals("L", kinds(cache.expire(100000)));
    }

    @Test
    public void the_service_is_lost_when_every_address_has_run_out() {
        addAll(0, ptr(4500), srv(4500, 80), a(120, 7));
        assertEquals("", kinds(cache.expire(119999)));
        assertEquals("L", kinds(cache.expire(120000)));
    }

    @Test
    public void when_one_of_two_addresses_runs_out_the_service_is_updated() {
        addAll(0, ptr(4500), srv(4500, 80), a(100, 7), DnsRecord.a(HOST, 4500, false, new byte[] {10, 0, 0, 8}));
        List<ServiceCache.Event> ev = cache.expire(100000);
        assertEquals("U", kinds(ev));
        assertEquals(1, ev.get(0).service.addresses.size());
        assertEquals("10.0.0.8", ev.get(0).service.addresses.get(0).getHostAddress());
    }

    @Test
    public void a_lost_service_that_comes_back_is_found_again() {
        addAll(0, ptr(4500), srv(4500, 80), a(120, 7));
        addAll(1000, ptr(0));
        assertEquals("L", kinds(cache.expire(2000)));
        assertEquals("F", kinds(addAll(3000, ptr(4500), srv(4500, 80), a(120, 7))));
    }

    @Test
    public void a_record_that_has_run_out_is_not_used_when_the_next_one_arrives() {
        addAll(0, ptr(4500), srv(4500, 80), a(1, 7));
        // the address ran out at 1000 ms; at 5000 ms a message brings only the ptr again: the service is lost, and not found without an address
        List<ServiceCache.Event> ev = addAll(5000, ptr(4500));
        assertEquals("L", kinds(ev));
    }

    // ------------------------------------------------------------------ cache flush

    @Test
    public void a_cache_flush_record_replaces_the_old_data_after_one_second() {
        addAll(0, ptr(4500), srv(4500, 80), a(4500, 7));
        List<ServiceCache.Event> ev = addAll(5000, DnsRecord.a(HOST, 4500, true, new byte[] {10, 0, 0, 9}));
        assertEquals("U", kinds(ev));
        assertEquals(2, ev.get(0).service.addresses.size()); // both for the second
        assertEquals("", kinds(cache.expire(5999)));
        ev = cache.expire(6000);
        assertEquals("U", kinds(ev));
        assertEquals(1, ev.get(0).service.addresses.size());
        assertEquals("10.0.0.9", ev.get(0).service.addresses.get(0).getHostAddress());
    }

    @Test
    public void a_cache_flush_record_does_not_end_records_that_came_in_the_same_second() {
        addAll(0, ptr(4500), srv(4500, 80));
        addAll(500, a(4500, 7), DnsRecord.a(HOST, 4500, true, new byte[] {10, 0, 0, 8}));
        assertEquals(2, cache.services().get(0).addresses.size());
        cache.expire(5000);
        assertEquals(2, cache.services().get(0).addresses.size());
    }

    @Test
    public void a_record_without_the_flush_bit_adds_to_the_set() {
        addAll(0, ptr(4500), srv(4500, 80), DnsRecord.a(HOST, 4500, false, new byte[] {10, 0, 0, 7}));
        addAll(5000, DnsRecord.a(HOST, 4500, false, new byte[] {10, 0, 0, 8}));
        cache.expire(9000);
        assertEquals(2, cache.services().get(0).addresses.size());
    }

    // ------------------------------------------------------------------ deadlines

    @Test
    public void the_next_deadline_is_the_earliest_expiry_and_nothing_when_empty() {
        assertEquals(Long.MAX_VALUE, cache.nextDeadline());
        addAll(1000, ptr(4500), srv(4500, 80), a(120, 7));
        assertEquals(1000 + 120_000, cache.nextDeadline());
        addAll(2000, ptr(0));
        assertEquals(3000, cache.nextDeadline());
    }

    @Test
    public void the_next_refresh_is_the_next_stage_of_the_record_that_comes_first() {
        assertEquals(Long.MAX_VALUE, cache.nextRefresh());
        addAll(1000, ptr(100), srv(4500, 80), a(4500, 7));
        assertEquals(1000 + 80_000, cache.nextRefresh());
        cache.questions(81_000);
        assertEquals(1000 + 85_000, cache.nextRefresh());
        cache.questions(86_000);
        assertEquals(1000 + 90_000, cache.nextRefresh());
        cache.questions(91_000);
        assertEquals(1000 + 95_000, cache.nextRefresh());
        cache.questions(96_000);
        assertEquals(1000 + 3_600_000, cache.nextRefresh()); // the srv record: 80 percent of 4500 s
        addAll(97_000, ptr(0));
    }

    // ------------------------------------------------------------------ questions

    private static String qs(List<DnsMessage.Question> q) {
        List<String> out = new ArrayList<String>();
        for (DnsMessage.Question x : q) out.add(x.name + "/" + x.type);
        Collections.sort(out);
        return out.toString();
    }

    @Test
    public void a_record_is_asked_for_again_at_80_85_90_and_95_percent_of_its_life() {
        addAll(0, ptr(100), srv(4500, 80), txt(4500, "a=1"), a(4500, 7));
        assertEquals("[]", qs(cache.questions(79_999)));
        assertEquals("[_sendspin._tcp.local/12]", qs(cache.questions(80_000)));
        assertEquals("[]", qs(cache.questions(84_999)));
        assertEquals("[_sendspin._tcp.local/12]", qs(cache.questions(85_000)));
        assertEquals("[]", qs(cache.questions(85_001)));
        assertEquals("[_sendspin._tcp.local/12]", qs(cache.questions(90_000)));
        assertEquals("[_sendspin._tcp.local/12]", qs(cache.questions(95_000)));
        assertEquals("[]", qs(cache.questions(99_000)));
    }

    @Test
    public void a_stage_that_was_missed_is_asked_once_not_four_times() {
        addAll(0, ptr(100), srv(4500, 80), a(4500, 7));
        assertEquals("[_sendspin._tcp.local/12]", qs(cache.questions(96_000)));
        assertEquals("[]", qs(cache.questions(96_001)));
    }

    @Test
    public void a_refresh_resets_the_stages() {
        addAll(0, ptr(100), srv(4500, 80), a(4500, 7));
        assertEquals("[_sendspin._tcp.local/12]", qs(cache.questions(80_000)));
        addAll(81_000, ptr(100));
        assertEquals("[]", qs(cache.questions(85_000)));
        assertEquals("[_sendspin._tcp.local/12]", qs(cache.questions(161_000)));
    }

    @Test
    public void the_srv_txt_and_address_are_asked_for_when_they_are_missing_but_only_once_a_second() {
        addAll(0, ptr(4500));
        assertEquals("[Living Room._sendspin._tcp.local/16, Living Room._sendspin._tcp.local/33]", qs(cache.questions(0)));
        assertEquals("[]", qs(cache.questions(500)));
        assertEquals("[Living Room._sendspin._tcp.local/16, Living Room._sendspin._tcp.local/33]", qs(cache.questions(1000)));
        addAll(1100, srv(4500, 80));
        assertEquals("[phone.local/1]", qs(cache.questions(2100)));
        addAll(2200, a(4500, 7));
        assertEquals("[]", qs(cache.questions(3300))); // the txt record is asked for only together with the srv record
    }

    @Test
    public void a_missing_record_is_asked_for_three_times_and_then_no_more_until_it_comes() {
        addAll(0, ptr(4500));
        assertEquals(2, cache.questions(0).size());
        assertEquals(2, cache.questions(1000).size());
        assertEquals(2, cache.questions(2000).size());
        assertEquals(0, cache.questions(3000).size());
        assertEquals(0, cache.questions(9000).size());
        addAll(9500, srv(4500, 80)); // it came
        assertEquals("[phone.local/1]", qs(cache.questions(9600)));
    }

    // ------------------------------------------------------------------ known answers

    @Test
    public void known_answers_are_the_ptr_records_with_more_than_half_of_their_life_left() {
        addAll(0, ptr(100), srv(4500, 80), a(4500, 7));
        List<DnsRecord> known = cache.knownAnswers(49_000);
        assertEquals(1, known.size());
        assertEquals(INSTANCE, known.get(0).target());
        assertEquals(51, known.get(0).ttl());
        assertTrue(cache.knownAnswers(50_000).isEmpty());
        assertTrue(cache.knownAnswers(60_000).isEmpty());
    }

    @Test
    public void a_goodbye_is_not_a_known_answer() {
        addAll(0, ptr(4500), srv(4500, 80), a(4500, 7));
        addAll(100, ptr(0));
        assertTrue(cache.knownAnswers(200).isEmpty());
    }

    // ------------------------------------------------------------------ limits

    @Test
    public void the_cache_holds_at_most_the_given_number_of_records() {
        ServiceCache small = new ServiceCache(TYPE, 20);
        for (int i = 0; i < 1000; i++) {
            DnsName inst = DnsName.of("N" + i + "._sendspin._tcp.local");
            small.add(DnsRecord.ptr(TYPE, 4500, false, inst), i);
            small.add(DnsRecord.srv(inst, 4500, true, 0, 0, 80, HOST), i);
        }
        assertTrue(small.size() <= 20);
        assertTrue(small.size() > 0);
    }

    @Test
    public void an_existing_record_is_still_refreshed_when_the_cache_is_full() {
        ServiceCache small = new ServiceCache(TYPE, 3);
        small.add(ptr(10), 0);
        small.add(srv(10, 80), 0);
        small.add(a(10, 7), 0);
        small.add(DnsRecord.ptr(TYPE, 10, false, DnsName.of("Other._sendspin._tcp.local")), 0); // refused: full
        assertEquals(3, small.size());
        assertEquals(0, small.expire(5000).size());
        small.addAll(Arrays.asList(ptr(100), srv(100, 80), a(100, 7)), 5000);
        assertEquals(0, small.expire(14_000).size()); // the old life would have ended at 10 s
        assertEquals(1, small.services().size());
    }

    @Test
    public void a_service_has_no_txt_entries_by_default_and_the_list_is_read_only() {
        addAll(0, ptr(4500), srv(4500, 80), a(120, 7));
        ServiceCache.Service s = cache.services().get(0);
        assertNull(s.txt.get("x"));
        try {
            s.txt.put("x", "y");
            org.junit.Assert.fail("read only");
        } catch (UnsupportedOperationException expected) {
            // good
        }
        try {
            s.addresses.add(null);
            org.junit.Assert.fail("read only");
        } catch (UnsupportedOperationException expected) {
            // good
        }
        InetAddress first = s.addresses.get(0);
        assertFalse(first.isLoopbackAddress());
    }

    // ------------------------------------------------------------------ the edges (found by the mutation checks)

    @Test
    public void a_record_that_has_just_run_out_is_taken_out_of_the_cache() {
        addAll(0, ptr(4500), srv(4500, 80), a(10, 7));
        assertEquals(3, cache.size());
        cache.expire(9999);
        assertEquals(3, cache.size());
        cache.expire(10_000);
        assertEquals(2, cache.size());
    }

    @Test
    public void a_cache_flush_leaves_the_records_that_are_exactly_one_second_old() {
        addAll(0, ptr(4500), srv(4500, 80), a(4500, 7));
        addAll(1000, DnsRecord.a(HOST, 4500, true, new byte[] {10, 0, 0, 9}));
        cache.expire(5000);
        assertEquals(2, cache.services().get(0).addresses.size());
    }

    @Test
    public void a_goodbye_does_not_prolong_a_record_that_runs_out_sooner() {
        addAll(0, ptr(4500), srv(4500, 80), a(1, 7), DnsRecord.a(HOST, 4500, false, new byte[] {10, 0, 0, 8}));
        addAll(500, DnsRecord.a(HOST, 0, false, new byte[] {10, 0, 0, 7}));
        assertEquals("", kinds(cache.expire(999)));
        assertEquals("U", kinds(cache.expire(1000))); // the goodbye was for the address that ran out at 1 s anyway: the other one is left
        assertEquals(1, cache.services().get(0).addresses.size());
    }

    @Test
    public void a_cache_flush_does_not_prolong_a_record_that_runs_out_sooner() {
        addAll(0, ptr(4500), srv(4500, 80), a(3, 7));
        addAll(2500, DnsRecord.a(HOST, 4500, true, new byte[] {10, 0, 0, 9}));
        assertEquals("", kinds(cache.expire(2999)));
        assertEquals("U", kinds(cache.expire(3000)));
        assertEquals(1, cache.services().get(0).addresses.size());
    }

    @Test
    public void of_two_srv_records_that_came_together_the_later_one_counts() {
        List<ServiceCache.Event> ev = addAll(0, ptr(4500), srv(4500, 80), srv(4500, 81), a(120, 7));
        assertEquals(81, ev.get(0).service.port);
    }

    @Test
    public void a_record_that_comes_again_after_its_goodbye_is_alive_and_a_known_answer_again() {
        addAll(0, ptr(4500), srv(4500, 80), a(4500, 7));
        addAll(100, ptr(0));
        assertTrue(cache.knownAnswers(200).isEmpty());
        addAll(300, ptr(4500));
        assertEquals(1, cache.knownAnswers(400).size());
        assertEquals("", kinds(cache.expire(5000)));
    }

    @Test
    public void asking_for_a_missing_record_starts_again_after_it_came_and_went() {
        addAll(0, ptr(4500));
        cache.questions(0);
        cache.questions(1000);
        cache.questions(2000);
        assertEquals(0, cache.questions(3000).size());
        addAll(3500, srv(5, 80), txt(4500, "a=1")); // came
        assertEquals("[phone.local/1]", qs(cache.questions(3600)));
        cache.expire(9000); // the srv record ran out
        assertEquals("[Living Room._sendspin._tcp.local/16, Living Room._sendspin._tcp.local/33]", qs(cache.questions(9000)));
    }

    @Test
    public void a_record_that_is_going_away_is_not_asked_for_again() {
        addAll(0, ptr(100), srv(4500, 80), a(4500, 7));
        addAll(79_500, ptr(0)); // runs out at 80_500
        assertEquals("[]", qs(cache.questions(80_000)));
    }

    @Test
    public void a_record_that_ran_out_is_not_asked_for_again() {
        addAll(0, ptr(4500), srv(4500, 80), txt(1, "a=1"), a(4500, 7));
        assertEquals("[]", qs(cache.questions(2000)));
    }

    @Test
    public void a_going_away_record_is_not_the_next_refresh_and_its_instance_is_not_asked_for() {
        addAll(0, ptr(100), srv(4500, 80));
        addAll(10, ptr(0));
        assertEquals(3_600_000, cache.nextRefresh());
        assertEquals("[]", qs(cache.questions(20))); // no srv question for an instance that says goodbye
        cache = new ServiceCache(TYPE, 512);
        addAll(0, ptr(4500));
        addAll(10, ptr(0));
        assertEquals("[]", qs(cache.questions(20)));
    }

    @Test
    public void an_address_of_another_host_is_not_kept() {
        addAll(0, ptr(4500), srv(4500, 80));
        addAll(1, DnsRecord.a(DnsName.of("stranger.local"), 120, true, new byte[] {10, 0, 0, 99}));
        assertEquals(2, cache.size());
    }

    @Test
    public void asking_does_not_change_what_services_reports() {
        addAll(0, ptr(10), srv(4500, 80), a(4500, 7));
        cache.questions(20_000);
        assertEquals(1, cache.services().size());
        assertEquals("L", kinds(cache.expire(20_000)));
    }

    @Test
    public void a_query_never_holds_more_than_the_allowed_number_of_questions_and_the_rest_comes_next() {
        for (int i = 0; i < 30; i++) {
            addAll(0, DnsRecord.ptr(TYPE, 4500, false, DnsName.of("N" + i + "._sendspin._tcp.local")));
        }
        assertEquals(ServiceCache.MAX_QUESTIONS, cache.questions(0).size());
        int total = ServiceCache.MAX_QUESTIONS;
        for (int i = 0; i < 10; i++) total += cache.questions(0).size(); // the ones that were not sent are not counted as asked
        assertEquals(60, total);
    }

    @Test
    public void a_refresh_stage_that_did_not_fit_in_the_query_is_kept_for_the_next_one() {
        addAll(0, ptr(100), srv(4500, 80), a(4500, 7));
        for (int i = 0; i < 30; i++) {
            addAll(0, DnsRecord.ptr(TYPE, 4500, false, DnsName.of("N" + i + "._sendspin._tcp.local")));
        }
        cache.questions(0);
        List<DnsMessage.Question> q = cache.questions(80_000);
        assertEquals(ServiceCache.MAX_QUESTIONS, q.size());
        assertTrue(qs(cache.questions(80_000)).contains("_sendspin._tcp.local/12") || qs(q).contains("_sendspin._tcp.local/12"));
    }
}
