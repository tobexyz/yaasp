package de.yaacc.mdns;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNoException;

import java.io.IOException;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

/** Real sockets. They need a network interface that can do multicast; where there is none (a sandbox) the tests are skipped, not failed. */
public class UdpTransportTest {

    private static NetworkInterface multicastInterface() throws IOException {
        Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
        while (all != null && all.hasMoreElements()) {
            NetworkInterface n = all.nextElement();
            if (n.isUp() && n.supportsMulticast() && !n.isLoopback() && n.getInetAddresses().hasMoreElements()) return n;
        }
        return null;
    }

    private static final class Collector implements Transport.Receiver {
        final List<byte[]> got = Collections.synchronizedList(new ArrayList<byte[]>());
        final CountDownLatch latch;

        Collector(int n) {
            latch = new CountDownLatch(n);
        }

        @Override
        public void onPacket(byte[] data, int length) {
            byte[] c = new byte[length];
            System.arraycopy(data, 0, c, 0, length);
            got.add(c);
            latch.countDown();
        }
    }

    @Test
    public void a_packet_sent_to_the_group_comes_back_to_every_member_including_the_sender() throws Exception {
        NetworkInterface nif = multicastInterface();
        UdpTransport one = new UdpTransport(nif);
        UdpTransport two = new UdpTransport(nif);
        Collector c1 = new Collector(1);
        Collector c2 = new Collector(1);
        try {
            one.open(c1);
            two.open(c2);
        } catch (IOException noMulticast) {
            one.close();
            two.close();
            assumeNoException(noMulticast);
            return;
        }
        try {
            byte[] packet = DnsMessage.query().toBytes();
            DnsMessage q = DnsMessage.query();
            q.questions.add(new DnsMessage.Question(DnsName.of("_sendspin._tcp.local"), DnsRecord.TYPE_PTR, false));
            packet = q.toBytes();
            one.send(packet);
            boolean seen1 = c1.latch.await(2, TimeUnit.SECONDS);
            boolean seen2 = c2.latch.await(2, TimeUnit.SECONDS);
            if (!seen1 && !seen2) {
                // the interface does not loop multicast back (a container without a multicast route): nothing to test here
                org.junit.Assume.assumeTrue("no multicast on this host", false);
            }
            assertTrue(seen1 && seen2);
            assertArrayEquals(packet, c1.got.get(0));
            assertArrayEquals(packet, c2.got.get(0));
            assertEquals(0, one.sendErrors());
        } finally {
            one.close();
            two.close();
        }
    }

    @Test
    public void close_ends_the_reader_and_is_safe_twice_and_sending_after_close_is_lost_quietly() throws Exception {
        UdpTransport t = new UdpTransport(multicastInterface());
        try {
            t.open(new Collector(1));
        } catch (IOException noMulticast) {
            t.close();
            assumeNoException(noMulticast);
            return;
        }
        t.close();
        t.close();
        t.send(new byte[] {1, 2, 3});
        assertEquals(0, t.sendErrors());
        for (Thread th : Thread.getAllStackTraces().keySet()) {
            assertTrue(!"mdns-receive".equals(th.getName()) || !th.isAlive());
        }
    }

    @Test
    public void sending_before_open_is_lost_quietly() {
        UdpTransport t = new UdpTransport(null);
        t.send(new byte[] {1});
        assertEquals(0, t.sendErrors());
        t.close();
    }

    @Test
    public void open_twice_is_the_same_as_once() throws Exception {
        UdpTransport t = new UdpTransport(multicastInterface());
        try {
            t.open(new Collector(1));
            t.open(new Collector(1));
        } catch (IOException noMulticast) {
            t.close();
            assumeNoException(noMulticast);
            return;
        }
        t.close();
    }
}
