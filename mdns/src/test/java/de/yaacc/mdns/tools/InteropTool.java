package de.yaacc.mdns.tools;

import de.yaacc.mdns.Advertiser;
import de.yaacc.mdns.Browser;
import de.yaacc.mdns.DnsName;
import de.yaacc.mdns.Mdns;
import de.yaacc.mdns.ServiceCache;
import de.yaacc.mdns.ThreadScheduler;
import de.yaacc.mdns.UdpTransport;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Random;

/**
 * A small command line around the module, for trying it against other mDNS programs (python-zeroconf, avahi, dns-sd):
 * <pre>
 *   advertise &lt;instance&gt; &lt;type&gt; &lt;host&gt; &lt;port&gt; [key=value ...]
 *   browse &lt;type&gt;
 * </pre>
 * It prints one line per event on standard output and runs until it is killed (the goodbye is sent on SIGTERM).
 */
public final class InteropTool {

    private InteropTool() {}

    public static void main(String[] args) throws Exception {
        NetworkInterface nif = null;
        byte[] ip = null;
        Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
        while (all.hasMoreElements() && ip == null) {
            NetworkInterface n = all.nextElement();
            if (!n.isUp() || !n.supportsMulticast() || n.isLoopback()) continue;
            for (InetAddress a : Collections.list(n.getInetAddresses())) {
                if (a instanceof Inet4Address) {
                    nif = n;
                    ip = a.getAddress();
                    break;
                }
            }
        }
        if (ip == null) throw new IllegalStateException("no interface with an IPv4 address that can do multicast");
        final ThreadScheduler scheduler = new ThreadScheduler("interop", null);
        final Mdns mdns = new Mdns(new UdpTransport(nif), scheduler, new Random());
        mdns.start();
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                mdns.close();
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ignored) {
                    // leaving anyway
                }
            }
        }));
        if ("advertise".equals(args[0])) {
            List<String> txt = new ArrayList<String>();
            for (int i = 5; i < args.length; i++) txt.add(args[i]);
            mdns.advertise(args[1], DnsName.of(args[2]), args[3], ip, Integer.parseInt(args[4]), txt, new Advertiser.Listener() {
                @Override
                public void onRegistered(String instanceName) {
                    System.out.println("registered " + instanceName);
                    System.out.flush();
                }

                @Override
                public void onFailed() {
                    System.out.println("failed");
                    System.out.flush();
                }
            });
        } else {
            mdns.browse(DnsName.of(args[1]), new Browser.Listener() {
                @Override
                public void onFound(ServiceCache.Service s) {
                    print("found", s);
                }

                @Override
                public void onUpdated(ServiceCache.Service s) {
                    print("updated", s);
                }

                @Override
                public void onLost(ServiceCache.Service s) {
                    print("lost", s);
                }
            });
        }
        Thread.sleep(Long.MAX_VALUE);
    }

    private static void print(String what, ServiceCache.Service s) {
        System.out.println(what + " name=" + s.name() + " host=" + s.host + " port=" + s.port + " addr=" + s.addresses + " txt=" + s.txt);
        System.out.flush();
    }
}
