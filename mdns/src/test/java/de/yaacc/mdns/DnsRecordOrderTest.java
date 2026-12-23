package de.yaacc.mdns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class DnsRecordOrderTest {

    private static final DnsName N = DnsName.of("x.local");
    private static final DnsName H1 = DnsName.of("aaa.local");
    private static final DnsName H2 = DnsName.of("bbb.local");

    private static DnsRecord a(int... b) {
        byte[] x = new byte[4];
        for (int i = 0; i < 4; i++) x[i] = (byte) b[i];
        return DnsRecord.a(N, 120, true, x);
    }

    private static DnsRecord srv(int prio, int weight, int port, DnsName target) {
        return DnsRecord.srv(N, 120, true, prio, weight, port, target);
    }

    private static void less(DnsRecord small, DnsRecord big) {
        assertTrue(small + " < " + big, small.compareData(big) < 0);
        assertTrue(big + " > " + small, big.compareData(small) > 0);
    }

    @Test
    public void addresses_are_compared_byte_by_byte_as_unsigned_numbers() {
        less(a(10, 0, 0, 9), a(10, 0, 0, 10));
        less(a(10, 0, 0, 9), a(10, 0, 0, 200));
        less(a(10, 0, 0, 200), a(10, 0, 1, 1));
        less(a(9, 255, 255, 255), a(10, 0, 0, 0));
        assertEquals(0, a(1, 2, 3, 4).compareData(a(1, 2, 3, 4)));
    }

    @Test
    public void a_service_is_compared_by_priority_then_weight_then_port_then_target() {
        less(srv(0, 9, 9, H2), srv(1, 0, 0, H1));
        less(srv(1, 0, 9, H2), srv(1, 1, 0, H1));
        less(srv(1, 1, 80, H2), srv(1, 1, 81, H1));
        less(srv(1, 1, 80, H1), srv(1, 1, 80, H2));
        assertEquals(0, srv(1, 1, 80, H1).compareData(srv(1, 1, 80, DnsName.of("AAA.local"))));
    }

    @Test
    public void records_of_different_types_are_ordered_by_type() {
        less(a(1, 1, 1, 1), srv(0, 0, 0, H1));
        less(DnsRecord.ptr(N, 1, false, H1), DnsRecord.txt(N, 1, false, Arrays.asList("a")));
    }

    @Test
    public void text_records_are_compared_string_by_string_and_then_by_count() {
        DnsRecord t1 = DnsRecord.txt(N, 1, true, Arrays.asList("a=1", "b=2"));
        DnsRecord t2 = DnsRecord.txt(N, 1, true, Arrays.asList("a=1", "b=3"));
        DnsRecord t3 = DnsRecord.txt(N, 1, true, Arrays.asList("a=1"));
        less(t1, t2);
        less(t3, t1);
        assertEquals(0, t1.compareData(t1));
    }

    @Test
    public void pointers_are_compared_by_target_without_regard_to_case() {
        less(DnsRecord.ptr(N, 1, false, H1), DnsRecord.ptr(N, 1, false, H2));
        assertEquals(0, DnsRecord.ptr(N, 1, false, H1).compareData(DnsRecord.ptr(N, 1, false, DnsName.of("AAA.LOCAL"))));
    }
}
