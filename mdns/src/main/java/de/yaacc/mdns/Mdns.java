package de.yaacc.mdns;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The module's front door: one {@link Transport} shared by any number of browses and advertisements. The methods may be called from any thread; the work is done
 * on the thread of the {@link Scheduler}, and the listeners are called there.
 *
 * <p>Our own packets come back from the multicast group, so a browse also finds the services that this object advertises; the caller leaves them out by name if
 * it does not want them.
 */
public final class Mdns {

    /** A running browse or advertisement. */
    public interface Handle {
        /** Stops it (an advertisement says goodbye first). Safe to call more than once. */
        void stop();
    }

    private final Transport transport;
    private final Scheduler scheduler;
    private final Random random;
    private final Sender sender;

    // the lists are used on the scheduler thread only
    private final List<Browser> browsers = new ArrayList<Browser>();
    private final List<Advertiser> advertisers = new ArrayList<Advertiser>();
    private volatile boolean open;
    private boolean started;
    private volatile long dropped;

    public Mdns(Transport transport, Scheduler scheduler, Random random) {
        this.transport = transport;
        this.scheduler = scheduler;
        this.random = random;
        this.sender = new Sender() {
            @Override
            public void send(byte[] packet) {
                Mdns.this.transport.send(packet);
            }
        };
    }

    /** Joins the group. */
    public synchronized void start() throws IOException {
        if (started) return;
        transport.open(new Transport.Receiver() {
            @Override
            public void onPacket(byte[] data, int length) {
                final byte[] copy = new byte[length];
                System.arraycopy(data, 0, copy, 0, length);
                scheduler.schedule(new Runnable() {
                    @Override
                    public void run() {
                        dispatch(copy);
                    }
                }, 0);
            }
        });
        started = true;
        open = true;
    }

    /** How many browses and advertisements run (for tests; call it on the scheduler thread). */
    int active() {
        return browsers.size() + advertisers.size();
    }

    /** How many packets were not understood (malformed, or not a standard query or response). */
    public long droppedPackets() {
        return dropped;
    }

    public Handle browse(final DnsName type, final Browser.Listener listener) {
        requireOpen();
        final Browser b = new Browser(type, sender, scheduler, random, listener);
        scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                if (!open) return;
                browsers.add(b);
                b.start();
            }
        }, 0);
        return new Handle() {
            @Override
            public void stop() {
                scheduler.schedule(new Runnable() {
                    @Override
                    public void run() {
                        b.stop();
                        browsers.remove(b);
                    }
                }, 0);
            }
        };
    }

    public Handle advertise(String instance, DnsName type, String hostLabel, byte[] ipv4, int port, List<String> txt, Advertiser.Listener listener) {
        requireOpen();
        final Advertiser a = new Advertiser(instance, type, hostLabel, ipv4, port, txt, sender, scheduler, random, listener);
        scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                if (!open) return;
                advertisers.add(a);
                a.start();
            }
        }, 0);
        return new Handle() {
            @Override
            public void stop() {
                scheduler.schedule(new Runnable() {
                    @Override
                    public void run() {
                        a.stop();
                        advertisers.remove(a);
                    }
                }, 0);
            }
        };
    }

    /** Stops every browse and advertisement (the goodbyes are sent) and leaves the group. */
    public void close() {
        synchronized (this) {
            if (!started) return;
            started = false;
        }
        scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                for (Advertiser a : new ArrayList<Advertiser>(advertisers)) a.stop();
                for (Browser b : new ArrayList<Browser>(browsers)) b.stop();
                advertisers.clear();
                browsers.clear();
                open = false;
                transport.close();
            }
        }, 0);
    }

    private synchronized void requireOpen() {
        if (!started) throw new IllegalStateException("not started");
    }

    private void dispatch(byte[] packet) {
        if (!open) return;
        DnsMessage m = DnsMessage.parse(packet, packet.length);
        if (m == null) {
            dropped++;
            return;
        }
        for (Browser b : new ArrayList<Browser>(browsers)) b.handle(m);
        for (Advertiser a : new ArrayList<Advertiser>(advertisers)) a.handle(m);
    }
}
