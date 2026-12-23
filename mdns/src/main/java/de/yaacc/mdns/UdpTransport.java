package de.yaacc.mdns;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;

/**
 * The real {@link Transport}: a {@link MulticastSocket} on port 5353 that joins 224.0.0.251 on one network interface (the Wi-Fi). It sets SO_REUSEADDR so that it can
 * live beside the system's own mDNS daemon.
 *
 * <p>On Android the app has to hold a {@code WifiManager.MulticastLock} while this is open, or the phone drops the multicast packets.
 */
public final class UdpTransport implements Transport {

    public static final int PORT = 5353;
    private static final String GROUP_ADDRESS = "224.0.0.251";

    private final NetworkInterface networkInterface;
    private final InetAddress group;
    private final Object lock = new Object();
    private MulticastSocket socket;
    private Thread reader;
    private volatile long sendErrors;

    /** @param networkInterface the interface to join on; {@code null} lets the system choose */
    public UdpTransport(NetworkInterface networkInterface) {
        this.networkInterface = networkInterface;
        try {
            this.group = InetAddress.getByName(GROUP_ADDRESS);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** How many packets could not be sent. */
    public long sendErrors() {
        return sendErrors;
    }

    @Override
    public void open(final Receiver receiver) throws IOException {
        synchronized (lock) {
            if (socket != null) return;
            MulticastSocket s = new MulticastSocket(null);
            try {
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(PORT));
                s.setTimeToLive(255);
                if (networkInterface != null) s.setNetworkInterface(networkInterface);
                s.joinGroup(new InetSocketAddress(group, PORT), networkInterface);
            } catch (IOException e) {
                s.close();
                throw e;
            }
            socket = s;
            final MulticastSocket mine = s;
            reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    byte[] buffer = new byte[DnsMessage.MAX_PACKET + 1];
                    DatagramPacket p = new DatagramPacket(buffer, buffer.length);
                    while (!mine.isClosed()) {
                        try {
                            p.setLength(buffer.length);
                            mine.receive(p);
                            receiver.onPacket(buffer, p.getLength());
                        } catch (IOException e) {
                            if (mine.isClosed()) return;
                        } catch (RuntimeException e) {
                            // a bad packet never ends the loop
                        }
                    }
                }
            }, "mdns-receive");
            reader.setDaemon(true);
            reader.start();
        }
    }

    @Override
    public void send(byte[] packet) {
        MulticastSocket s;
        synchronized (lock) {
            s = socket;
        }
        if (s == null) return;
        try {
            s.send(new DatagramPacket(packet, packet.length, group, PORT));
        } catch (IOException e) {
            sendErrors++;
        }
    }

    @Override
    public void close() {
        MulticastSocket s;
        Thread t;
        synchronized (lock) {
            s = socket;
            t = reader;
            socket = null;
            reader = null;
        }
        if (s == null) return;
        try {
            s.leaveGroup(new InetSocketAddress(group, PORT), networkInterface);
        } catch (IOException ignored) {
            // the socket is closed next anyway
        }
        s.close();
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
