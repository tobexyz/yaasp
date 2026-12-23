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
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import de.yaacc.sendspin.SendspinSettings;
import de.yaacc.sendspin.player.SendspinPlayerHost;
import de.yaacc.sendspin.player.SendspinPlayerRuntime;
import java.util.List;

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

        heading(column, R.string.name);
        final EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT);
        name.setHint(SendspinSettings.DEFAULT_CLIENT_NAME);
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
        TextView view = new TextView(this);
        view.setText(token);
        view.setTextIsSelectable(true);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        view.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this)
                .setTitle(R.string.token_title)
                .setMessage(R.string.token_message)
                .setView(view)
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

    private void showCode() {
        Credentials credentials = Credentials.of(this);
        SendspinPlayerHost host = SendspinPlayerRuntime.host();
        if (host != null) {
            host.openPairingWindow(); // the operator's gesture: the window is open for five minutes
        } else {
            credentials.codePairing().window().open();
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.code_title)
                .setMessage(getString(R.string.code_message, credentials.staticCode(this)))
                .setPositiveButton(android.R.string.ok, null)
                .show();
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
        final SharedPreferences prefs = Prefs.of(this);
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setChecked(prefs.getBoolean(key, defaultValue));
        box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean checked) {
                prefs.edit().putBoolean(key, checked).apply();
            }
        });
        parent.addView(box, wrap());
    }

    private void toast(int resource) {
        Toast.makeText(this, resource, Toast.LENGTH_SHORT).show();
    }
}
