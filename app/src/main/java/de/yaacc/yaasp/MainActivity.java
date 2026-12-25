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

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import de.yaacc.sendspin.SendspinSettings;
import de.yaacc.sendspin.player.ClientCodePairing;
import de.yaacc.sendspin.player.SendspinPlayerHost;
import de.yaacc.sendspin.player.SendspinPlayerRuntime;
import java.util.List;
import java.util.Locale;

/**
 * The one screen of the app: the switch of the player, its name, the codecs, the roles of the display, the pairing (the token, the code,
 * the paired servers) and what is connected. A plain framework activity built in code: no AndroidX, so that it runs on Android 4.4.
 */
public final class MainActivity extends Activity {

    private static final long REFRESH_MILLIS = 1000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView status;
    private LinearLayout pairedList;
    private String shownPaired = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.app_name);
        final SharedPreferences prefs = Prefs.of(this);
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(column, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        status = text(column, "", 16f);

        Switch player = new Switch(this);
        player.setText(R.string.play_on_this_device);
        player.setChecked(SendspinSettings.isPlayerEnabled(Prefs.booleans(this)));
        player.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean checked) {
                prefs.edit().putBoolean(SendspinSettings.KEY_PLAYER, checked).apply();
                PlayerService.sync(MainActivity.this);
            }
        });
        column.addView(player, wrap());
        check(column, R.string.start_with_device, BootStart.KEY, BootStart.DEFAULT, new Runnable() {
            @Override
            public void run() {
                BootStart.apply(MainActivity.this); // the receiver of the start of the device is on only while the setting is
            }
        });

        check(column, R.string.keep_wifi, LockPolicy.KEEP_WIFI_KEY, LockPolicy.KEEP_WIFI_DEFAULT); // the service listens to it
        text(column, getString(R.string.keep_wifi_note), 12f);

        heading(column, R.string.name);
        final EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        name.setHint(Advert.defaultName(Build.MODEL));
        name.setText(prefs.getString(Prefs.KEY_NAME, ""));
        column.addView(name, wrap());
        Button saveName = new Button(this);
        saveName.setText(R.string.save_name);
        saveName.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.edit().putString(Prefs.KEY_NAME, name.getText().toString().trim()).apply();
                // the name is in the announcement and the hello: the service starts again with it
                stopService(new Intent(MainActivity.this, PlayerService.class));
                PlayerService.sync(MainActivity.this);
                toast(R.string.name_saved);
            }
        });
        column.addView(saveName, wrap());

        heading(column, R.string.codecs);
        check(column, R.string.codec_pcm, SendspinSettings.KEY_PLAYER_PCM, true);
        check(column, R.string.codec_flac, SendspinSettings.KEY_PLAYER_FLAC, true);
        if (DeviceCodecs.opusIsUseful(Build.VERSION.SDK_INT)) {
            check(column, R.string.codec_opus, SendspinSettings.KEY_PLAYER_OPUS, true);
        }
        text(column, getString(R.string.codecs_note), 12f);

        heading(column, R.string.display_roles);
        check(column, R.string.role_now_playing, SendspinSettings.KEY_PLAYER_SHOW_NOW_PLAYING, true);
        check(column, R.string.role_cover, SendspinSettings.KEY_PLAYER_SHOW_COVER, true);
        check(column, R.string.role_colors, SendspinSettings.KEY_PLAYER_SHOW_COLORS, true);
        check(column, R.string.role_visualizer, SendspinSettings.KEY_PLAYER_SHOW_VISUALIZER, true);
        Button display = new Button(this);
        display.setText(R.string.open_display);
        display.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, DisplayActivity.class));
            }
        });
        column.addView(display, wrap());

        heading(column, R.string.pairing);
        check(column, R.string.allow_unpaired, SendspinSettings.KEY_UNPAIRED_SERVERS, SendspinSettings.UNPAIRED_SERVERS_DEFAULT);
        text(column, getString(R.string.pairing_note), 12f);
        Button token = new Button(this);
        token.setText(R.string.show_token);
        token.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showToken();
            }
        });
        column.addView(token, wrap());
        Button code = new Button(this);
        code.setText(R.string.show_code);
        code.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCode();
            }
        });
        column.addView(code, wrap());
        heading(column, R.string.paired_servers);
        pairedList = new LinearLayout(this);
        pairedList.setOrientation(LinearLayout.VERTICAL);
        column.addView(pairedList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        PlayerService.sync(this);
        main.post(refresh);
    }

    @Override
    protected void onPause() {
        main.removeCallbacksAndMessages(null);
        super.onPause();
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            showStatus();
            showPaired();
            main.postDelayed(this, REFRESH_MILLIS);
        }
    };

    private void showStatus() {
        SendspinPlayerHost host = SendspinPlayerRuntime.host();
        if (host == null) {
            status.setText(SendspinSettings.isPlayerEnabled(Prefs.booleans(this)) ? R.string.status_starting : R.string.status_off);
            return;
        }
        StringBuilder sb = new StringBuilder(getString(R.string.status_waiting, Prefs.playerName(this), SendspinPlayerRuntime.port()));
        List<SendspinPlayerHost.SessionInfo> sessions = host.sessionInfos();
        for (SendspinPlayerHost.SessionInfo s : sessions) {
            sb.append('\n').append(s.serverName == null ? "?" : s.serverName).append(": ").append(s.phase);
            if (s.playing) {
                sb.append(", ").append(getString(R.string.playing));
                if (s.codec != null) {
                    sb.append(" (").append(s.codec).append(')');
                }
            }
        }
        status.setText(sb.toString());
    }

    private void showPaired() {
        final List<String> ids = Credentials.of(this).pairings().pairedServerIds();
        String key = ids.toString();
        if (key.equals(shownPaired)) {
            return;
        }
        shownPaired = key;
        pairedList.removeAllViews();
        if (ids.isEmpty()) {
            text(pairedList, getString(R.string.no_paired_servers), 14f);
            return;
        }
        for (final String id : ids) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            TextView label = new TextView(this);
            label.setText(id.length() > 12 ? id.substring(0, 12) + "\u2026" : id);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button forget = new Button(this);
            forget.setText(R.string.forget);
            forget.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Credentials.of(MainActivity.this).pairings().unpair(id);
                    shownPaired = "";
                    showPaired();
                }
            });
            row.addView(forget, wrap());
            pairedList.addView(row, wrap());
        }
    }

    // ------------------------------------------------------------------ pairing

    private void showToken() {
        final Credentials credentials = Credentials.of(this);
        final String token = credentials.pairings().token(credentials.identity());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        box.addView(qrView(token), centered());
        TextView view = new TextView(this);
        view.setText(token);
        view.setTextIsSelectable(true);
        view.setPadding(0, pad, 0, 0);
        box.addView(view, wrap());
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle(R.string.token_title)
                .setMessage(R.string.token_qr_message)
                .setView(scroll)
                .setPositiveButton(R.string.copy, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        copy(token);
                    }
                })
                .setNeutralButton(R.string.withdraw, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        credentials.pairings().withdrawToken();
                        toast(R.string.token_withdrawn);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** The pairing by code: opens the window and shows, live, what a server that pairs asks for (digits, or a QR code) and the fixed code. */
    private void showCode() {
        final Credentials credentials = Credentials.of(this);
        SendspinPlayerHost host = SendspinPlayerRuntime.host();
        if (host != null) {
            host.openPairingWindow(); // the operator's gesture: the window is open for five minutes
        } else {
            credentials.codePairing().window().open();
        }
        final ClientCodePairing pairing = credentials.codePairing();
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        final TextView status = new TextView(this);
        final TextView shown = new TextView(this);
        final FrameLayout qrHolder = new FrameLayout(this);
        TextView fixed = new TextView(this);
        fixed.setText(getString(R.string.code_static, credentials.staticCode(this)));
        box.addView(status, wrap());
        box.addView(shown, wrap());
        box.addView(qrHolder, centered());
        box.addView(fixed, wrap());
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        final String[] drawn = new String[1];
        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                boolean open = pairing.window().isOpen();
                long left = pairing.window().remainingMillis();
                status.setText(open ? getString(R.string.code_open_status, String.format(Locale.ROOT, "%d:%02d", left / 60000, (left / 1000) % 60))
                        : getString(R.string.code_closed_status));
                ClientCodePairing.Shown code = pairing.shown();
                shown.setTextSize(code == null ? 14f : 24f);
                if (code == null) {
                    shown.setText(open ? getString(R.string.code_waiting) : "");
                    qrHolder.removeAllViews();
                    drawn[0] = null;
                } else {
                    shown.setText(code.digits == null ? getString(R.string.code_shown_qr) : getString(R.string.code_shown, code.digits));
                    if (code.qrToken != null && !code.qrToken.equals(drawn[0])) {
                        qrHolder.removeAllViews();
                        qrHolder.addView(qrView(code.qrToken));
                        drawn[0] = code.qrToken;
                    } else if (code.qrToken == null) {
                        qrHolder.removeAllViews();
                        drawn[0] = null;
                    }
                }
                handler.postDelayed(this, 1000L);
            }
        };
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.code_title)
                .setMessage(R.string.code_message)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                handler.removeCallbacks(refresh);
            }
        });
        dialog.show();
        refresh.run();
    }

    /** The QR code of the text as a picture of about 240 dp (the scale is a whole number of pixels per module, so that the code stays sharp). */
    private ImageView qrView(String text) {
        boolean[][] modules = QrCodes.modules(text);
        int target = (int) (240 * getResources().getDisplayMetrics().density);
        int scale = Math.max(1, target / QrCodes.sizeOf(modules.length, 1));
        int side = QrCodes.sizeOf(modules.length, scale);
        ImageView view = new ImageView(this);
        view.setImageBitmap(Bitmap.createBitmap(QrCodes.pixels(modules, scale), side, side, Bitmap.Config.ARGB_8888));
        view.setContentDescription(text);
        return view;
    }

    private static LinearLayout.LayoutParams centered() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        return params;
    }

    private void copy(String text) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("token", text));
            toast(R.string.copied);
        }
    }

    // ------------------------------------------------------------------ views

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView text(ViewGroup parent, CharSequence text, float sp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        parent.addView(t, wrap());
        return t;
    }

    private void heading(ViewGroup parent, int resource) {
        TextView t = text(parent, getString(resource), 18f);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, (int) (20 * getResources().getDisplayMetrics().density), 0, 0);
    }

    /** A switch that is kept as a preference (the player reads the codecs and the roles when a server connects). */
    private void check(ViewGroup parent, int label, final String key, boolean defaultValue) {
        check(parent, label, key, defaultValue, null);
    }

    /** A switch that is kept as a preference; {@code after} (if not null) runs when it is changed. */
    private void check(ViewGroup parent, int label, final String key, boolean defaultValue, final Runnable after) {
        final SharedPreferences prefs = Prefs.of(this);
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setChecked(prefs.getBoolean(key, defaultValue));
        box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean checked) {
                prefs.edit().putBoolean(key, checked).apply();
                if (after != null) {
                    after.run();
                }
            }
        });
        parent.addView(box, wrap());
    }

    private static final int MENU_LOG = 1;
    private static final int MENU_ABOUT = 2;

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, MENU_LOG, 1, R.string.menu_log);
        menu.add(Menu.NONE, MENU_ABOUT, 2, R.string.menu_about);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_LOG) {
            LogActivity.show(this);
            return true;
        }
        if (item.getItemId() == MENU_ABOUT) {
            AboutDialog.show(this);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void toast(int resource) {
        Toast.makeText(this, resource, Toast.LENGTH_SHORT).show();
    }
}
