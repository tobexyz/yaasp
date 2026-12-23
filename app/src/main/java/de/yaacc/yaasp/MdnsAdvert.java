/*
 *
 * Copyright (C) 2026 Tobias Schoene www.yaacc.de
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 */
package de.yaacc.yaasp;

import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import de.yaacc.logging.LibLog;
import de.yaacc.mdns.Advertiser;
import de.yaacc.mdns.DnsName;
import de.yaacc.mdns.Mdns;
import de.yaacc.mdns.ThreadScheduler;
import de.yaacc.mdns.UdpTransport;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * The announcement of the player as {@code _sendspin._tcp} by the own mDNS of the app (the module {@code mdns}: the platform's
 * {@code NsdManager} cannot set TXT records before Android 5). It holds the {@code MulticastLock} (a phone drops multicast without
 * it), uses the address and interface of the Wi-Fi, and starts again when the address changes ({@link #refresh}).
 */
final class MdnsAdvert {

    private static final String TAG = "MdnsAdvert";

    private final Context context;
    private final String instance;
    private final String hostLabel;
    private final String name;
    private final String yaaccId;
    private final int port;

    private WifiManager.MulticastLock lock;
    private Mdns mdns;
    private ThreadScheduler scheduler;
    private Mdns.Handle handle;
    private byte[] address;
    private boolean stopped;

    MdnsAdvert(Context context, String id, String name, int port) {
        this.context = context.getApplicationContext();
        this.instance = Advert.instanceName(id);
        this.hostLabel = Advert.hostLabel(id);
        this.name = name;
        this.yaaccId = id;
        this.port = port;
    }

    /** Starts the announcement if there is a network to announce on; does nothing if it runs. */
    synchronized void start() {
        stopped = false;
        refresh();
    }

    /**
     * Looks at the address of the Wi-Fi again: announces if it came, starts again if it changed, ends the announcement if it went. Called
     * when the network changes.
     */
    synchronized void refresh() {
        if (stopped) {
            return;
        }
        List<AddressChoice.Candidate> candidates = new ArrayList<AddressChoice.Candidate>();
        List<NetworkInterface> interfaces = new ArrayList<NetworkInterface>();
        list(candidates, interfaces);
        int index = AddressChoice.pick(candidates, wifiAddress());
        byte[] wanted = index < 0 ? null : candidates.get(index).ipv4;
        if (wanted == null) {
            if (mdns != null) {
                LibLog.d(TAG, "no address to announce on any more");
            }
            close();
            return;
        }
        if (mdns != null && Arrays.equals(address, wanted)) {
            return;
        }
        close();
        open(interfaces.get(index), wanted);
    }

    synchronized void stop() {
        stopped = true;
        close();
    }

    private void open(NetworkInterface networkInterface, byte[] ipv4) {
        try {
            acquireLock();
            scheduler = new ThreadScheduler("mdns-timer", new ThreadScheduler.ErrorHandler() {
                @Override
                public void onError(Throwable t) {
                    LibLog.w(TAG, "mdns: " + t.getClass().getSimpleName());
                }
            });
            mdns = new Mdns(new UdpTransport(networkInterface), scheduler, new SecureRandom());
            mdns.start();
            handle = mdns.advertise(instance, DnsName.of(Advert.TYPE), hostLabel, ipv4, port, Advert.txt(Advert.PATH, name, yaaccId),
                    new Advertiser.Listener() {
                        @Override
                        public void onRegistered(String instanceName) {
                            LibLog.d(TAG, "announced");
                        }

                        @Override
                        public void onFailed() {
                            LibLog.w(TAG, "the announcement failed (names in conflict)");
                        }
                    });
            address = ipv4;
        } catch (IOException e) {
            LibLog.w(TAG, "mdns did not start: " + e.getClass().getSimpleName());
            close();
        } catch (RuntimeException e) {
            LibLog.w(TAG, "mdns did not start: " + e.getClass().getSimpleName());
            close();
        }
    }

    private void close() {
        Mdns m = mdns;
        final ThreadScheduler s = scheduler;
        mdns = null;
        scheduler = null;
        handle = null;
        address = null;
        if (m != null) {
            m.close(); // the goodbye is sent on the scheduler thread
        }
        if (s != null) {
            // the scheduler runs one thread: this task comes after the goodbye and the closing of the socket, which are already queued
            s.schedule(new Runnable() {
                @Override
                public void run() {
                    s.shutdown();
                }
            }, 0);
        }
        releaseLock();
    }

    private void acquireLock() {
        if (lock != null) {
            return;
        }
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                lock = wifi.createMulticastLock("yaasp-mdns");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
        } catch (RuntimeException e) {
            lock = null; // without it the announcement may still work
        }
    }

    private void releaseLock() {
        try {
            if (lock != null && lock.isHeld()) {
                lock.release();
            }
        } catch (RuntimeException ignored) {
            // released
        }
        lock = null;
    }

    /** The IPv4 address of the Wi-Fi connection, or null (no Wi-Fi, or the permission is missing). */
    private byte[] wifiAddress() {
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wifi == null ? null : wifi.getConnectionInfo();
            int ip = info == null ? 0 : info.getIpAddress();
            if (ip == 0) {
                return null;
            }
            return new byte[]{(byte) (ip & 0xff), (byte) ((ip >> 8) & 0xff), (byte) ((ip >> 16) & 0xff), (byte) ((ip >> 24) & 0xff)};
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void list(List<AddressChoice.Candidate> candidates, List<NetworkInterface> interfaces) {
        try {
            Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
            if (all == null) {
                return;
            }
            for (NetworkInterface ni : Collections.list(all)) {
                boolean up;
                boolean loopback;
                boolean multicast;
                try {
                    up = ni.isUp();
                    loopback = ni.isLoopback();
                    multicast = ni.supportsMulticast();
                } catch (IOException e) {
                    continue;
                }
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address) {
                        candidates.add(new AddressChoice.Candidate(ni.getName(), a.getAddress(), up, loopback, multicast));
                        interfaces.add(ni);
                    }
                }
            }
        } catch (IOException e) {
            LibLog.d(TAG, "interfaces: " + e.getClass().getSimpleName());
        }
    }
}
