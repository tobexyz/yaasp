package de.yaacc.mdns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.Before;
import org.junit.Test;

/** Browser and Advertiser together over an in-memory network: the whole discovery as the devices will do it. */
public class MdnsTest {

    private static final DnsName TYPE = DnsName.of("_sendspin._tcp.local");

    /** One multicast group: every packet goes to every node, the sender included. */
    private static final class Bus {
        final List<Node> nodes = new ArrayList<Node>();
        final List<byte[]> packets = new ArrayList<byte[]>();
        boolean dropAll;
    }

    private static final class Node implements Transport {
        final Bus bus;
        Receiver receiver;
        boolean closed;
        boolean failOpen;

        Node(Bus bus) {
            this.bus = bus;
            bus.nodes.add(this);
        }

        @Override
        public void open(Receiver r) throws IOException {
            if (failOpen) throw new IOException("no multicast");
            receiver = r;
        }

        @Override
        public void send(byte[] packet) {
            bus.packets.add(packet);
            if (bus.dropAll) return;
            for (Node n : bus.nodes) {
                if (n.receiver != null && !n.closed) n.receiver.onPacket(packet, packet.length);
            }
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private FakeScheduler clock;
    private Bus bus;
    private Node nodeA;
    private Node nodeB;
    private Mdns a;
    private Mdns b;
    private final List<String> seen = new ArrayList<String>();
    private final List<ServiceCache.Service> found = new ArrayList<ServiceCache.Service>();

    @Before
    public void setUp() throws IOException {
        clock = new FakeScheduler();
        bus = new Bus();
        nodeA = new Node(bus);
        nodeB = new Node(bus);
        a = new Mdns(nodeA, clock, new Random(1));
        b = new Mdns(nodeB, clock, new Random(2));
        a.start();
        b.start();
    }

    private Browser.Listener listener() {
        return new Browser.Listener() {
            @Override
            public void onFound(ServiceCache.Service s) {
                seen.add("found " + s.name() + ":" + s.port);
                found.add(s);
            }

            @Override
            public void onUpdated(ServiceCache.Service s) {
                seen.add("updated " + s.name() + ":" + s.port);
            }

            @Override
            public void onLost(ServiceCache.Service s) {
                seen.add("lost " + s.name());
            }
        };
    }

    private final List<String> registered = new ArrayList<String>();

    private Advertiser.Listener adListener() {
        return new Advertiser.Listener() {
            @Override
            public void onRegistered(String instanceName) {
                registered.add(instanceName);
            }

            @Override
            public void onFailed() {
                registered.add("failed");
            }
        };
    }

    private Mdns.Handle advertise(Mdns m, String name, String host, int port, int last) {
        return m.advertise(name, TYPE, host, new byte[] {10, 0, 0, (byte) last}, port, Arrays.asList("path=/sendspin"), adListener());
    }

    // ------------------------------------------------------------------

    @Test
    public void a_service_that_is_advertised_on_one_node_is_found_on_the_other() {
        b.browse(TYPE, listener());
        advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(3000);
        assertEquals(Arrays.asList("found Living Room:8927"), seen);
        ServiceCache.Service s = found.get(0);
        assertEquals("/sendspin", s.txt.get("path"));
        assertEquals("10.0.0.7", s.addresses.get(0).getHostAddress());
        assertEquals(DnsName.of("phone.local"), s.host);
        assertEquals(Arrays.asList("Living Room"), registered);
    }

    @Test
    public void a_browse_that_starts_later_finds_the_service_with_its_own_query() {
        advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(10_000);
        bus.packets.clear();
        b.browse(TYPE, listener());
        clock.advance(500);
        assertEquals(Arrays.asList("found Living Room:8927"), seen);
    }

    @Test
    public void goodbye_makes_the_service_lost_within_a_second_and_a_new_start_finds_it_again() {
        b.browse(TYPE, listener());
        Mdns.Handle h = advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(3000);
        h.stop();
        clock.advance(1100);
        assertEquals(Arrays.asList("found Living Room:8927", "lost Living Room"), seen);
        advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(3000);
        assertEquals(Arrays.asList("found Living Room:8927", "lost Living Room", "found Living Room:8927"), seen);
    }

    @Test
    public void a_changed_port_comes_as_an_update() {
        b.browse(TYPE, listener());
        Mdns.Handle h = advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(3000);
        h.stop();
        clock.advance(100);
        advertise(a, "Living Room", "phone", 9000, 7);
        clock.advance(3000);
        assertEquals("found Living Room:8927", seen.get(0));
        assertTrue(seen.contains("updated Living Room:9000") || seen.contains("found Living Room:9000"));
    }

    @Test
    public void two_nodes_with_the_same_name_end_up_with_two_names() {
        b.browse(TYPE, listener());
        advertise(a, "Phone", "host-a", 1, 7);
        advertise(b, "Phone", "host-b", 2, 8);
        clock.advance(10_000);
        List<String> names = new ArrayList<String>();
        for (String s : seen) {
            if (s.startsWith("found ")) names.add(s.substring(6));
        }
        Collections.sort(names);
        assertEquals(2, names.size());
        assertTrue(names.toString(), names.get(0).startsWith("Phone (2):") ^ names.get(1).startsWith("Phone (2):"));
        assertEquals(2, registered.size());
        assertFalse(registered.contains("failed"));
    }

    @Test
    public void a_browse_on_the_same_node_finds_its_own_advertisement() {
        a.browse(TYPE, listener());
        advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(3000);
        assertEquals(Arrays.asList("found Living Room:8927"), seen);
    }

    @Test
    public void two_browses_and_two_advertisements_do_not_disturb_each_other() {
        DnsName other = DnsName.of("_sendspin-server._tcp.local");
        final List<String> serverSeen = new ArrayList<String>();
        b.browse(TYPE, listener());
        b.browse(other, new Browser.Listener() {
            @Override
            public void onFound(ServiceCache.Service s) {
                serverSeen.add("found " + s.name());
            }

            @Override
            public void onUpdated(ServiceCache.Service s) {}

            @Override
            public void onLost(ServiceCache.Service s) {
                serverSeen.add("lost " + s.name());
            }
        });
        advertise(a, "Player", "phone", 1, 7);
        a.advertise("Server", other, "phone", new byte[] {10, 0, 0, 7}, 2, Collections.<String>emptyList(), adListener());
        clock.advance(5000);
        assertEquals(Arrays.asList("found Player:1"), seen);
        assertEquals(Arrays.asList("found Server"), serverSeen);
    }

    @Test
    public void a_stopped_browse_hears_no_more() {
        Mdns.Handle h = b.browse(TYPE, listener());
        clock.advance(100);
        h.stop();
        advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(5000);
        assertTrue(seen.isEmpty());
        h.stop(); // twice is fine
        clock.advance(10);
    }

    @Test
    public void close_says_goodbye_stops_everything_and_closes_the_transport() {
        b.browse(TYPE, listener());
        advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(3000);
        a.close();
        clock.advance(10);
        assertTrue(nodeA.closed);
        clock.advance(1100);
        assertEquals("lost Living Room", seen.get(seen.size() - 1));
        int n = bus.packets.size();
        clock.advance(10 * 60_000);
        // only the browser on b goes on asking (its queries), nobody answers
        for (int i = n; i < bus.packets.size(); i++) assertFalse(DnsMessage.parse(bus.packets.get(i), bus.packets.get(i).length).response);
        a.close(); // twice is fine
        clock.advance(10);
    }

    @Test
    public void garbage_is_counted_and_ignored() {
        b.browse(TYPE, listener());
        nodeB.receiver.onPacket(new byte[] {1, 2, 3}, 3);
        nodeB.receiver.onPacket(new byte[0], 0);
        byte[] big = new byte[20000];
        nodeB.receiver.onPacket(big, big.length);
        clock.advance(100);
        assertEquals(3, b.droppedPackets());
        advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(3000);
        assertEquals(1, seen.size());
    }

    @Test
    public void the_data_of_a_packet_is_copied_before_the_receiver_returns() {
        b.browse(TYPE, listener());
        clock.advance(100);
        byte[] buffer = new byte[2000];
        DnsMessage m = DnsMessage.response();
        m.answers.add(DnsRecord.ptr(TYPE, 4500, false, DnsName.ofLabels("X", "_sendspin", "_tcp", "local")));
        m.additionals.add(DnsRecord.srv(DnsName.ofLabels("X", "_sendspin", "_tcp", "local"), 4500, true, 0, 0, 5, DnsName.of("h.local")));
        m.additionals.add(DnsRecord.a(DnsName.of("h.local"), 120, true, new byte[] {1, 2, 3, 4}));
        byte[] wire = m.toBytes();
        System.arraycopy(wire, 0, buffer, 0, wire.length);
        nodeB.receiver.onPacket(buffer, wire.length);
        Arrays.fill(buffer, (byte) 0); // the transport reuses its buffer
        clock.advance(10);
        assertEquals(Arrays.asList("found X:5"), seen);
    }

    @Test(expected = IllegalStateException.class)
    public void browse_before_start_is_refused() {
        new Mdns(new Node(new Bus()), clock, new Random(3)).browse(TYPE, listener());
    }

    @Test(expected = IllegalStateException.class)
    public void advertise_before_start_is_refused() {
        new Mdns(new Node(new Bus()), clock, new Random(3)).advertise("X", TYPE, "h", new byte[] {1, 2, 3, 4}, 1, Collections.<String>emptyList(), adListener());
    }

    @Test
    public void a_transport_that_cannot_open_gives_the_exception_and_the_object_stays_unstarted() {
        Node bad = new Node(new Bus());
        bad.failOpen = true;
        Mdns m = new Mdns(bad, clock, new Random(3));
        try {
            m.start();
            fail("expected an IOException");
        } catch (IOException expected) {
            // good
        }
        try {
            m.browse(TYPE, listener());
            fail("not started");
        } catch (IllegalStateException expected) {
            // good
        }
        bad.failOpen = false;
        try {
            m.start();
        } catch (IOException e) {
            fail("a second try is allowed: " + e);
        }
        m.browse(TYPE, listener());
    }

    @Test
    public void start_twice_opens_the_transport_once() throws IOException {
        final int[] opens = {0};
        Mdns m = new Mdns(new Transport() {
            @Override
            public void open(Receiver r) {
                opens[0]++;
            }

            @Override
            public void send(byte[] p) {}

            @Override
            public void close() {}
        }, clock, new Random(3));
        m.start();
        m.start();
        assertEquals(1, opens[0]);
    }

    @Test
    public void when_nothing_arrives_the_browse_keeps_asking_and_never_reports() {
        bus.dropAll = true;
        b.browse(TYPE, listener());
        advertise(a, "Living Room", "phone", 8927, 7);
        clock.advance(5 * 60_000);
        assertTrue(seen.isEmpty());
        assertEquals(1, registered.size()); // alone on the net: the name is free
    }

    @Test
    public void a_browse_on_a_closed_object_asks_no_more() {
        a.browse(TYPE, listener());
        clock.advance(100);
        a.close();
        clock.advance(10);
        int n = bus.packets.size();
        clock.advance(10 * 60_000);
        assertEquals(n, bus.packets.size());
        assertEquals(0, clock.pending());
    }

    @Test
    public void stopped_handles_are_forgotten() {
        Mdns.Handle h1 = a.browse(TYPE, listener());
        Mdns.Handle h2 = advertise(a, "X", "h", 1, 7);
        clock.advance(100);
        assertEquals(2, a.active());
        h1.stop();
        clock.advance(10);
        assertEquals(1, a.active());
        h2.stop();
        clock.advance(10);
        assertEquals(0, a.active());
    }

    @Test
    public void close_twice_closes_the_transport_once() throws IOException {
        final int[] closes = {0};
        Mdns m = new Mdns(new Transport() {
            @Override
            public void open(Receiver r) {}

            @Override
            public void send(byte[] p) {}

            @Override
            public void close() {
                closes[0]++;
            }
        }, clock, new Random(3));
        m.start();
        m.close();
        m.close();
        clock.advance(10);
        assertEquals(1, closes[0]);
    }
}
