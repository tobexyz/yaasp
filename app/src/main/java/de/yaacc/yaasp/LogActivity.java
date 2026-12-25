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
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * The log of the app (its own entries of the system log), read off the main thread and refreshed every two seconds while the screen is in
 * front. The same behaviour as the log of YAACC, built for Android 4.4: a plain activity, no AndroidX. Menu: pause (to select text), clear
 * (hides everything up to now), level, copy, share.
 */
public final class LogActivity extends Activity {

    private static final String KEY_LEVEL = "yaasp_log_level";
    private static final String KEY_CLEARED_AT = "yaasp_log_cleared_at";
    private static final long REFRESH_MILLIS = 2000L;
    /** Pixels from the bottom within which the view keeps following new lines. */
    private static final int FOLLOW_THRESHOLD_PX = 48;
    /** The view keeps at most this many characters; older lines are cut off at the front while it follows the end. */
    private static final int MAX_VIEW_CHARS = 1_000_000;
    /** Only the last lines are read, so that a large buffer cannot freeze the view. */
    private static final int MAX_LINES = 4000;
    private static final int MAX_LINE_CHARS = 1000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService reader;
    private TextView textView;
    private ScrollView scrollView;
    private String shownLog;
    private boolean resumed;
    /** The user paused the refresh, for example to select and copy text. */
    private boolean paused;
    private MenuItem pauseItem;
    /** Uptime of the last touch or scroll of the user, negative if none yet (see {@link LogRefreshGate}). */
    private long lastInteractionMillis = -1L;
    /** Set while this activity scrolls the view itself, so that its own scrolling is not taken for the user's. */
    private boolean scrollingByUs;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (!resumed) {
                return;
            }
            if (!paused) {
                readLog();
            }
            handler.postDelayed(this, REFRESH_MILLIS);
        }
    };

    static void show(Activity from) {
        from.startActivity(new Intent(from, LogActivity.class));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.log_title);
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (8 * density);
        textView = new TextView(this);
        textView.setTypeface(Typeface.MONOSPACE);
        textView.setTextSize(11f);
        textView.setTextIsSelectable(true);
        textView.setPadding(pad, pad, pad, pad);
        scrollView = new ScrollView(this);
        scrollView.addView(textView, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scrollView);
        scrollView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent event) {
                lastInteractionMillis = SystemClock.uptimeMillis();
                return false;
            }
        });
        // the scroll listener of the view needs API 23: the observer has one since API 16
        scrollView.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            @Override
            public void onScrollChanged() {
                if (!scrollingByUs) {
                    lastInteractionMillis = SystemClock.uptimeMillis();
                }
            }
        });
        reader = Executors.newSingleThreadExecutor();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        handler.removeCallbacks(refresh);
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(refresh);
        if (reader != null) {
            reader.shutdownNow();
        }
        super.onDestroy();
    }

    private static final int ID_PAUSE = 1;
    private static final int ID_CLEAR = 2;
    private static final int ID_LEVEL = 3;
    private static final int ID_COPY = 4;
    private static final int ID_SHARE = 5;

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        pauseItem = menu.add(Menu.NONE, ID_PAUSE, 1, R.string.log_pause);
        pauseItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM | MenuItem.SHOW_AS_ACTION_WITH_TEXT);
        menu.add(Menu.NONE, ID_CLEAR, 2, R.string.log_clear).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM | MenuItem.SHOW_AS_ACTION_WITH_TEXT);
        menu.add(Menu.NONE, ID_LEVEL, 3, R.string.log_level);
        menu.add(Menu.NONE, ID_COPY, 4, R.string.log_copy);
        menu.add(Menu.NONE, ID_SHARE, 5, R.string.log_share);
        applyPauseState();
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case ID_PAUSE:
                paused = !paused;
                applyPauseState();
                if (!paused) {
                    readLog(); // catch up at once
                }
                return true;
            case ID_CLEAR:
                clearLog();
                return true;
            case ID_LEVEL:
                chooseLevel();
                return true;
            case ID_COPY:
                copyLog();
                return true;
            case ID_SHARE:
                shareLog();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void applyPauseState() {
        if (pauseItem != null) {
            pauseItem.setTitle(paused ? R.string.log_resume : R.string.log_pause);
        }
    }

    private SharedPreferences preferences() {
        return Prefs.of(this);
    }

    /** Hides everything up to now and asks the system to empty its buffer as well (it may refuse; the marker alone hides the old lines). */
    private void clearLog() {
        preferences().edit().putLong(KEY_CLEARED_AT, System.currentTimeMillis()).apply();
        shownLog = null;
        textView.setText("");
        try {
            reader.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        // waited for, not destroyed: see readLogcat
                        Runtime.getRuntime().exec(LogCommand.clearBuffer()).waitFor();
                    } catch (IOException e) {
                        // the marker alone hides the old lines
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            // closing
        }
    }

    private void chooseLevel() {
        final int[] labels = {R.string.log_level_v, R.string.log_level_d, R.string.log_level_i, R.string.log_level_w, R.string.log_level_e};
        String[] names = new String[labels.length];
        int checked = 0;
        String current = LogCommand.safeLevel(preferences().getString(KEY_LEVEL, LogCommand.DEFAULT_LEVEL));
        for (int i = 0; i < labels.length; i++) {
            names[i] = getString(labels[i]);
            if (LogCommand.LEVELS[i].equals(current)) {
                checked = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.log_level)
                .setSingleChoiceItems(names, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        preferences().edit().putString(KEY_LEVEL, LogCommand.LEVELS[which]).apply();
                        dialog.dismiss();
                        shownLog = null;
                        readLog();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void copyLog() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("yaasp log", LogShare.tail(textView.getText().toString(), LogShare.MAX_CHARS)));
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareLog() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.app_name) + " " + getString(R.string.log_title));
        send.putExtra(Intent.EXTRA_TEXT, LogShare.tail(textView.getText().toString(), LogShare.MAX_CHARS));
        startActivity(Intent.createChooser(send, getString(R.string.log_share)));
    }

    /** Reads the log on the reader thread and shows it on the main thread if it changed. */
    private void readLog() {
        final String level = preferences().getString(KEY_LEVEL, LogCommand.DEFAULT_LEVEL);
        final long clearedAt = preferences().getLong(KEY_CLEARED_AT, 0L);
        try {
            reader.execute(new Runnable() {
                @Override
                public void run() {
                    String log;
                    try {
                        log = LogSince.after(readLogcat(LogCommand.build(level)), clearedAt, TimeZone.getDefault());
                        if (log.isEmpty()) {
                            log = getString(R.string.log_empty) + "\n";
                        }
                    } catch (IOException e) {
                        log = getString(R.string.log_error, String.valueOf(e.getMessage())) + "\n";
                    }
                    final String result = log;
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            show(result);
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            // closing
        }
    }

    /**
     * Runs a logcat command and returns the tail of its output. {@code logcat -d} ends by itself, so the process is waited for, not destroyed:
     * Android 4.4 logs a stack trace ("Failed to destroy process") for every destroy of a process that has already exited, and the viewer
     * would fill its own log with them. Destroy is only for the way out through an error.
     */
    private static String readLogcat(String[] command) throws IOException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        boolean finished = false;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String log = LogTail.read(in, MAX_LINES, MAX_LINE_CHARS);
            process.waitFor();
            finished = true;
            return log;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        } finally {
            if (!finished) {
                process.destroy();
            }
        }
    }

    private void show(String log) {
        if (isFinishing() || paused || !LogRefreshGate.mayChangeText(SystemClock.uptimeMillis(), lastInteractionMillis)) {
            return; // the next read catches up
        }
        // while the user has text selected nothing is touched: the next read catches up
        LogDelta delta = LogDelta.between(shownLog, log, textView.hasSelection());
        if (delta.kind() == LogDelta.Kind.NONE) {
            return;
        }
        View content = scrollView.getChildAt(0);
        boolean atBottom = content == null
                || content.getBottom() - (scrollView.getScrollY() + scrollView.getHeight()) <= FOLLOW_THRESHOLD_PX;
        boolean first = shownLog == null;
        final int scrollY = scrollView.getScrollY();
        final boolean follow = first || (atBottom && delta.kind() == LogDelta.Kind.APPEND);
        shownLog = log;
        if (delta.kind() == LogDelta.Kind.APPEND) {
            textView.append(delta.text()); // new lines at the end keep the selection
        } else {
            textView.setText(delta.text());
        }
        if (follow && textView.length() > MAX_VIEW_CHARS) {
            String text = textView.getText().toString();
            int cut = text.indexOf('\n', text.length() / 2);
            textView.setText(cut < 0 ? text.substring(text.length() / 2) : text.substring(cut + 1));
        }
        // A focused selectable text view scrolls its cursor at the top into view whenever its text changes: that was a jump to the top
        // (found in YAACC). After the layout, before the draw, the position is put back, or the view follows the end.
        scrollView.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                scrollView.getViewTreeObserver().removeOnPreDrawListener(this);
                scrollingByUs = true;
                try {
                    if (follow) {
                        scrollView.fullScroll(View.FOCUS_DOWN);
                    } else {
                        scrollView.scrollTo(0, scrollY);
                    }
                } finally {
                    scrollingByUs = false;
                }
                return true;
            }
        });
    }
}
