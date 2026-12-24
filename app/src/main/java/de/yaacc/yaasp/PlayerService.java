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

import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import de.yaacc.logging.LibLog;
import de.yaacc.multiroom.codec.AndroidDecoderFactory;
import de.yaacc.multiroom.codec.DefaultDecoderFactory;
import de.yaacc.multiroom.discovery.AddressFilter;
import de.yaacc.multiroom.engine.AudioTrackSink;
import de.yaacc.multiroom.engine.ClientEngine;
import de.yaacc.multiroom.engine.ClientEngineConfig;
import de.yaacc.multiroom.engine.EngineHost;
import de.yaacc.multiroom.engine.EngineStatus;
import de.yaacc.multiroom.engine.MicroClock;
import de.yaacc.multiroom.engine.OffsetSource;
import de.yaacc.sendspin.SendspinSettings;
import de.yaacc.sendspin.discovery.SendspinSelf;
import de.yaacc.sendspin.hub.Connector;
import de.yaacc.sendspin.hub.InboundServer;
import de.yaacc.sendspin.player.SendspinAudioEngine;
import de.yaacc.sendspin.player.SendspinPlayerHost;
import de.yaacc.sendspin.player.SendspinPlayerRuntime;
import java.io.IOException;
import java.net.InetAddress;

/**
 * The player: a foreground service that listens on port 8928 (path {@code /sendspin}), announces itself as {@code _sendspin._tcp} and
 * hands every server that connects to a {@link SendspinPlayerHost}. The wake lock and the Wi-Fi lock are held only while a stream plays.
 * Only addresses of the local network are accepted. Version gates: the notification channel from API 26, the foreground service type from
 * API 29, {@code startForegroundService} from API 26.
 */
public final class PlayerService extends Service {

    private static final String ACTION_STOP = "de.yaacc.yaasp.STOP";
    private static final String CHANNEL_ID = "yaasp_player";
    private static final int NOTIFICATION_ID = 8928;
    static final int PORT = 8928;
    private static final int MAX_CONNECTIONS = 8;
    private static final int UPGRADE_TIMEOUT_MILLIS = 5000;
    private static final long ADDRESS_CHECK_MILLIS = 10_000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private String shownNotification;
    private volatile boolean destroyed;
    private SendspinPlayerHost host;
    private SharedPreferences.OnSharedPreferenceChangeListener roleListener;
    private InboundServer server;
    private MdnsAdvert advert;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;

    /** Starts the service if the switch is on, stops it if it is off. Call from the main thread. */
    static void sync(Context context) {
        Context app = context.getApplicationContext();
        Intent intent = new Intent(app, PlayerService.class);
        if (SendspinSettings.isPlayerEnabled(Prefs.booleans(app))) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    app.startForegroundService(intent);
                } else {
                    app.startService(intent);
                }
            } catch (RuntimeException refused) {
                LibLog.w("PlayerService", "the player service was not started: " + refused.getClass().getSimpleName());
            }
        } else {
            app.stopService(intent);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!startForegroundNow()) { // a service started as a foreground service must post its notification at once
            askForStart();
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager started = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (started != null) {
            started.cancel(NOTIFICATION_ID + 1); // the request to start is answered
        }
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            Prefs.of(this).edit().putBoolean(SendspinSettings.KEY_PLAYER, false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!SendspinSettings.isPlayerEnabled(Prefs.booleans(this))) {
            stopSelf();
            return START_NOT_STICKY;
        }
        ensureRunning();
        return START_NOT_STICKY; // the start of the app brings it back (sync)
    }

    /** Which remote addresses are read at all: the local network, never an address of the device itself (the loopback is not needed here). */
    static boolean acceptsAddress(InetAddress address) {
        return AddressFilter.isAcceptedForDiscovery(address) && !SendspinSelf.isThisDevice(address);
    }

    private InboundServer.Listener playerListener() {
        return new InboundServer.Listener() {
            @Override
            public void onConnection(Connector.Link link, InetAddress remote) {
                host.accept(link, false);
            }

            @Override
            public void onConnection(Connector.Link link, InetAddress remote, int remotePort, boolean local) {
                host.accept(link, false); // no app of its own dials this player over the loopback address: never trusted
            }
        };
    }

    private synchronized void ensureRunning() {
        if (host != null) {
            return;
        }
        final Credentials credentials = Credentials.of(this);
        final SharedPreferences preferences = Prefs.of(this);
        final SendspinSettings.BooleanSource booleans = Prefs.booleans(this);
        final MicroClock micro = MicroClock.fromNanoSource(new java.util.function.LongSupplier() {
            @Override
            public long getAsLong() {
                return SystemClock.elapsedRealtimeNanos();
            }
        });
        final String name = Prefs.playerName(this);
        host = new SendspinPlayerHost(credentials.identity(), credentials.pairings(), new java.util.function.BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return SendspinSettings.isUnpairedServersAllowed(Prefs.booleans(PlayerService.this));
            }
        }, new java.util.function.Supplier<java.util.List<String>>() {
            @Override
            public java.util.List<String> get() {
                return SendspinSettings.playerCodecs(booleans);
            }
        }, name, new SendspinPlayerHost.EngineFactory() {
            @Override
            public SendspinPlayerHost.Engine open(OffsetSource offsets, MicroClock clock) {
                return openEngine(offsets, clock);
            }
        }, micro, credentials.random(), new PreferenceStore(preferences), new SendspinPlayerHost.Listener() {
            @Override
            public void changed() {
                refresh();
            }
        });
        host.setDisplayRoles(new java.util.function.Supplier<java.util.List<String>>() {
            @Override
            public java.util.List<String> get() {
                return SendspinSettings.playerDisplayRoles(booleans);
            }
        });
        // the roles of a connection are fixed by its hello: a switch of a display role makes the servers connect again
        final SendspinPlayerHost started = host;
        roleListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override
            public void onSharedPreferenceChanged(SharedPreferences changed, String key) {
                if (SendspinSettings.isDisplayRoleKey(key)) {
                    started.displayRolesChanged();
                }
            }
        };
        preferences.registerOnSharedPreferenceChangeListener(roleListener);
        host.setCodePairing(credentials.codePairing());
        int port = openPort();
        if (port <= 0) {
            LibLog.w("PlayerService", "the player could not open its port");
            stopSelf();
            return;
        }
        SendspinPlayerRuntime.set(host);
        SendspinPlayerRuntime.setPort(port);
        advert = new MdnsAdvert(this, credentials.identity().id(), name, port);
        advert.start();
        main.postDelayed(addressCheck, ADDRESS_CHECK_MILLIS);
        refresh();
    }

    /** The own port, else any free one (a server finds the player through the announcement either way). */
    private int openPort() {
        for (int wanted : new int[]{PORT, 0}) {
            server = new InboundServer(wanted, Advert.PATH, new java.util.function.Predicate<InetAddress>() {
                @Override
                public boolean test(InetAddress address) {
                    return acceptsAddress(address);
                }
            }, playerListener(), MAX_CONNECTIONS, UPGRADE_TIMEOUT_MILLIS);
            try {
                server.start();
                return server.port();
            } catch (IOException busy) {
                server = null;
            }
        }
        return -1;
    }

    /** The Wi-Fi may change its address, or come late: the announcement follows. */
    private final Runnable addressCheck = new Runnable() {
        @Override
        public void run() {
            MdnsAdvert a = advert;
            if (a != null && !destroyed) {
                a.refresh();
                main.postDelayed(this, ADDRESS_CHECK_MILLIS);
            }
        }
    };

    private static final class PreferenceStore implements SendspinPlayerHost.Store {
        private final SharedPreferences preferences;

        PreferenceStore(SharedPreferences preferences) {
            this.preferences = preferences;
        }

        @Override
        public int volume() {
            return Math.max(0, Math.min(100, preferences.getInt("yaasp_volume", 70)));
        }

        @Override
        public boolean muted() {
            return preferences.getBoolean("yaasp_muted", false);
        }

        @Override
        public int outputDelayMs() {
            return Math.max(0, Math.min(5000, preferences.getInt("yaasp_delay", 0)));
        }

        @Override
        public String lastPlaybackServer() {
            return preferences.getString("yaasp_last_playback", null);
        }

        @Override
        public void setLastPlaybackServer(String serverId) {
            preferences.edit().putString("yaasp_last_playback", serverId).apply();
        }

        @Override
        public void save(int volume, boolean muted, int outputDelayMs) {
            preferences.edit().putInt("yaasp_volume", volume).putBoolean("yaasp_muted", muted).putInt("yaasp_delay", outputDelayMs).apply();
        }
    }

    // ------------------------------------------------------------------ the engine of one stream

    private SendspinPlayerHost.Engine openEngine(OffsetSource offsets, MicroClock clock) {
        AudioTrackSink sink = new AudioTrackSink(clock);
        // FLAC is always decoded by our own decoder (tested against the reference files); the platform decoders of FLAC differ from device to device
        // a Sendspin server fills the buffer the player announced and stamps the chunks with the time they are heard: the engine takes
        // chunks up to 30 s ahead
        ClientEngine engine = new ClientEngine(new ClientEngineConfig().smoothCorrections(true).chunkAhead(30_000, 4096), sink,
                new DefaultDecoderFactory(new AndroidDecoderFactory(), true), offsets, clock);
        final EngineHost engineHost = new EngineHost(engine, new ClientEngineConfig().getTickMs(), new java.util.concurrent.ThreadFactory() {
            @Override
            public Thread newThread(final Runnable runnable) {
                Thread thread = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
                        runnable.run();
                    }
                }, "sendspin-audio");
                thread.setDaemon(true);
                return thread;
            }
        }, new EngineHost.Observer() {
            @Override
            public void onStatus(EngineStatus status) {
                // the numbers are not shown
            }

            @Override
            public void onEnded(EngineStatus status) {
                // the host closes the engine when the stream ends
            }
        });
        engineHost.start();
        final SendspinAudioEngine.Target target = SendspinAudioEngine.onHost(engineHost);
        return new SendspinPlayerHost.Engine() {
            @Override
            public SendspinAudioEngine.Target target() {
                return target;
            }

            @Override
            public void close() {
                engineHost.stop();
            }
        };
    }

    // ------------------------------------------------------------------ notification and locks

    private void refresh() {
        if (destroyed) {
            return; // sessions that end after the service ended must not post its notification again
        }
        SendspinPlayerHost current = host;
        boolean playing = current != null && current.isPlaying();
        updateLocks(playing);
        // the host reports every change of a session, also the colours of a display (five a second): the notification is posted only
        // when its text changes, else the system sheds the notifications of the app
        String serverName = current == null ? null : current.playingServerName();
        String content = serverName == null ? "waiting" : "playing|" + serverName;
        synchronized (this) {
            if (content.equals(shownNotification)) {
                return;
            }
            shownNotification = content;
        }
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, notification(current));
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private void ensureChannel() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW);
            manager.createNotificationChannel(channel);
        }
    }

    @SuppressWarnings("deprecation") // Notification.Builder(Context) is the builder below API 26
    private Notification notification(SendspinPlayerHost current) {
        String serverName = current == null ? null : current.playingServerName();
        String text = serverName != null ? getString(R.string.notification_playing, serverName) : getString(R.string.notification_waiting);
        Intent stop = new Intent(this, PlayerService.class).setAction(ACTION_STOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent stopIntent = PendingIntent.getService(this, 0, stop, flags);
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openIntent = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ensureChannel();
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        return builder.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(text)
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, getString(R.string.notification_stop), stopIntent)
                .build();
    }

    /** @return false if the system refused the foreground service (Android 12 and later: not allowed from the background, from 15 not at boot) */
    private boolean startForegroundNow() {
        Notification notification = notification(host);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            return true;
        } catch (RuntimeException refused) { // ForegroundServiceStartNotAllowedException and ForegroundServiceTypeNotAllowedException (API 31+)
            LibLog.w("PlayerService", "the system refused the foreground service: " + refused.getClass().getSimpleName());
            return false;
        }
    }

    /** The service could not run as a foreground service: one notification that the user taps to open the app, which starts the player. */
    @SuppressWarnings("deprecation") // Notification.Builder(Context) is the builder below API 26
    private void askForStart() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        PendingIntent open = PendingIntent.getActivity(this, 2, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ensureChannel();
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        manager.notify(NOTIFICATION_ID + 1, builder.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.notification_start_title))
                .setContentText(getString(R.string.notification_start_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build());
    }

    /** The locks are held only while a stream plays: no timeout, because a stream has no length; they are released when it ends. */
    @android.annotation.SuppressLint("WakelockTimeout")
    private synchronized void updateLocks(boolean playing) {
        try {
            if (playing) {
                if (wakeLock == null) {
                    PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
                    if (power != null) {
                        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yaasp:player");
                        wakeLock.setReferenceCounted(false);
                        wakeLock.acquire();
                    }
                }
                if (wifiLock == null) {
                    WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                    if (wifi != null) {
                        wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "yaasp:player");
                        wifiLock.setReferenceCounted(false);
                        wifiLock.acquire();
                    }
                }
            } else {
                releaseLocks();
            }
        } catch (RuntimeException e) {
            LibLog.d("PlayerService", "locks: " + e.getClass().getSimpleName());
        }
    }

    private void releaseLocks() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        wakeLock = null;
        if (wifiLock != null && wifiLock.isHeld()) {
            wifiLock.release();
        }
        wifiLock = null;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        MdnsAdvert a = advert;
        advert = null;
        if (a != null) {
            a.stop();
        }
        InboundServer s = server;
        server = null;
        if (s != null) {
            s.close();
        }
        SendspinPlayerHost h = host;
        host = null;
        if (roleListener != null) {
            Prefs.of(this).unregisterOnSharedPreferenceChangeListener(roleListener);
            roleListener = null;
        }
        SendspinPlayerRuntime.set(null);
        SendspinPlayerRuntime.setPort(0);
        if (h != null) {
            h.close();
        }
        releaseLocks();
        super.onDestroy();
    }
}
