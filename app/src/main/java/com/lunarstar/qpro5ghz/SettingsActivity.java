package com.lunarstar.qpro5ghz;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SettingsActivity extends Activity {
    private SharedPreferences prefs;
    private boolean worldReadableActive;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private TextView staStatusView;
    private TextView p2pStatusView;
    private TextView modeStatusView;
    private Button requestRootBtn;

    @SuppressWarnings("deprecation")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            prefs = getSharedPreferences(Prefs.PREF_NAME, Context.MODE_WORLD_READABLE);
            worldReadableActive = true;
        } catch (SecurityException e) {
            prefs = getSharedPreferences(Prefs.PREF_NAME, Context.MODE_PRIVATE);
            worldReadableActive = false;
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#121212"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Quest Pro Controller 5GHz Enforcer");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(worldReadableActive
                ? "Toggles apply on the next channel selection (or tap Restart CMS below to apply immediately)."
                : "Module not hooked by Vector/LSPosed yet (enable module in Vector first so settings can be shared).");
        subtitle.setTextColor(worldReadableActive ? Color.parseColor("#B0B0B0") : Color.parseColor("#FFB74D"));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subtitle.setPadding(0, dp(6), 0, dp(16));
        root.addView(subtitle);

        root.addView(buildStatusCard());

        addToggle(root,
                "Enforce 5GHz Controller Link",
                "In-app master switch. Blocks 2.4GHz low-latency downgrade and 2.4GHz channel fallbacks.",
                Prefs.KEY_ENABLED,
                true);

        addToggle(root,
                "Force 5GHz When Headset is on 6GHz",
                "Keep controllers on 5GHz on Wi-Fi 6E. Turn off if 5GHz+6GHz triggers MCC ~20ms latency spikes.",
                Prefs.KEY_FORCE_5GHZ_ON_6GHZ,
                true);

        addToggle(root,
                "Prefer 5GHz SCC (Match Router Channel)",
                "When headset is on 5GHz, force controllers onto the same 5GHz channel to avoid MCC time-slicing.",
                Prefs.KEY_FORCE_5GHZ_SCC,
                true);

        addToggle(root,
                "Avoid DFS Channels (52–64, 100–144)",
                "Rejects DFS channels and falls back to a non-DFS 5GHz channel (e.g. Ch 149 or Ch 36).",
                Prefs.KEY_AVOID_DFS,
                false);

        addToggle(root,
                "Only Avoid DFS on 6GHz / Non-5GHz Router",
                "If your router is on a 5GHz DFS channel, allow controllers to match it to avoid MCC time-slicing.",
                Prefs.KEY_AVOID_DFS_ONLY_ON_6GHZ,
                true);

        scroll.addView(root);
        setContentView(scroll);

        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private LinearLayout buildStatusCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1E1E1E"));
        bg.setCornerRadius(dp(12));
        bg.setStroke(1, Color.parseColor("#333333"));
        card.setBackground(bg);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(16);
        card.setLayoutParams(cardParams);

        TextView header = new TextView(this);
        header.setText("Live Radio Status");
        header.setTextColor(Color.parseColor("#90CAF9"));
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        header.setPadding(0, 0, 0, dp(8));
        card.addView(header);

        staStatusView = new TextView(this);
        staStatusView.setTextColor(Color.WHITE);
        staStatusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        staStatusView.setText("Headset Wi-Fi (STA): Checking...");
        card.addView(staStatusView);

        p2pStatusView = new TextView(this);
        p2pStatusView.setTextColor(Color.WHITE);
        p2pStatusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        p2pStatusView.setPadding(0, dp(4), 0, 0);
        p2pStatusView.setText("Controller P2P AP: Checking...");
        card.addView(p2pStatusView);

        modeStatusView = new TextView(this);
        modeStatusView.setTextColor(Color.parseColor("#B0B0B0"));
        modeStatusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        modeStatusView.setPadding(0, dp(6), 0, dp(12));
        modeStatusView.setText("Mode: ...");
        card.addView(modeStatusView);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        Button refreshBtn = createCardButton("Refresh");
        refreshBtn.setOnClickListener(v -> refreshStatus());
        btnRow.addView(refreshBtn);

        Button restartBtn = createCardButton("Restart CMS");
        ((LinearLayout.LayoutParams) restartBtn.getLayoutParams()).setMarginStart(dp(8));
        restartBtn.setOnClickListener(v -> restartCms());
        btnRow.addView(restartBtn);

        requestRootBtn = createCardButton("Request Root");
        ((LinearLayout.LayoutParams) requestRootBtn.getLayoutParams()).setMarginStart(dp(8));
        requestRootBtn.setVisibility(View.GONE);
        requestRootBtn.setOnClickListener(v -> requestRoot());
        btnRow.addView(requestRootBtn);

        card.addView(btnRow);
        return card;
    }

    private Button createCardButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setSingleLine(true);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return btn;
    }

    private void refreshStatus() {
        executor.execute(() -> {
            int staFreq = -1;
            int linkSpeed = -1;
            try {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    WifiInfo info = wm.getConnectionInfo();
                    if (info != null) {
                        staFreq = info.getFrequency();
                        linkSpeed = info.getLinkSpeed();
                    }
                }
            } catch (Throwable ignored) {
            }

            int p2pFreq = -1;
            int p2pBw = -1;
            int p2pCh = -1;
            boolean rootOk = false;

            try {
                Process p = Runtime.getRuntime().exec(new String[]{findSuBinary(), "-c", "dumpsys cm_wifi"});
                BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line;
                while ((line = br.readLine()) != null) {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("mFrequency:") && p2pFreq == -1) {
                        p2pFreq = parseIntAfterColon(trimmed);
                    } else if (trimmed.startsWith("mBandwidth:") && p2pBw == -1) {
                        p2pBw = parseIntAfterColon(trimmed);
                    } else if (trimmed.startsWith("csaTargetChannel:") && p2pCh == -1) {
                        p2pCh = parseIntAfterColon(trimmed);
                    }
                    if (p2pFreq != -1 && p2pBw != -1 && p2pCh != -1) {
                        break;
                    }
                }
                int exit = p.waitFor();
                rootOk = (exit == 0);
            } catch (Throwable ignored) {
            }

            final int finalStaFreq = staFreq;
            final int finalLinkSpeed = linkSpeed;
            final int finalP2pFreq = p2pFreq;
            final int finalP2pBw = p2pBw;
            final int finalP2pCh = p2pCh;
            final boolean finalRootOk = rootOk;

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (finalStaFreq > 0) {
                    String staText = "Headset Wi-Fi (STA): " + finalStaFreq + " MHz (" + bandLabel(finalStaFreq) + ")";
                    if (finalLinkSpeed > 0) {
                        staText += " • " + finalLinkSpeed + " Mbps";
                    }
                    staStatusView.setText(staText);
                } else {
                    staStatusView.setText("Headset Wi-Fi (STA): Disconnected");
                }

                if (finalP2pFreq > 0) {
                    StringBuilder sb = new StringBuilder("Controller P2P AP: ");
                    sb.append(finalP2pFreq).append(" MHz (").append(bandLabel(finalP2pFreq)).append(")");
                    if (finalP2pCh > 0) {
                        sb.append(" • Ch ").append(finalP2pCh);
                    }
                    if (finalP2pBw > 0) {
                        sb.append(" • ").append(finalP2pBw).append(" MHz");
                    }
                    p2pStatusView.setText(sb.toString());
                    p2pStatusView.setTextColor(finalP2pFreq >= 5000 ? Color.parseColor("#81C784") : Color.parseColor("#FFB74D"));
                } else if (!finalRootOk) {
                    p2pStatusView.setText("Controller P2P AP: Root permission needed to read cm_wifi");
                    p2pStatusView.setTextColor(Color.parseColor("#FFB74D"));
                } else {
                    p2pStatusView.setText("Controller P2P AP: Inactive / not started");
                    p2pStatusView.setTextColor(Color.parseColor("#B0B0B0"));
                }

                requestRootBtn.setVisibility(finalRootOk ? View.GONE : View.VISIBLE);
                modeStatusView.setText("Mode: " + describeConcurrency(finalStaFreq, finalP2pFreq));
            });
        });
    }

    private void requestRoot() {
        p2pStatusView.setText("Controller P2P AP: Requesting root access...");
        p2pStatusView.setTextColor(Color.parseColor("#90CAF9"));
        executor.execute(() -> {
            int exit = -1;
            try {
                Process p = Runtime.getRuntime().exec(findSuBinary());
                OutputStreamWriter writer = new OutputStreamWriter(p.getOutputStream());
                writer.write("id\nexit\n");
                writer.flush();
                exit = p.waitFor();
            } catch (Throwable ignored) {
            }
            if (exit != 0) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        p2pStatusView.setText("Controller P2P AP: Root denied (check Magisk Superuser list)");
                        p2pStatusView.setTextColor(Color.parseColor("#EF5350"));
                    }
                });
                return;
            }
            refreshStatus();
        });
    }

    private void restartCms() {
        modeStatusView.setText("Mode: Restarting com.oculus.os.cm...");
        executor.execute(() -> {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{findSuBinary(), "-c", "killall com.oculus.os.cm"});
                p.waitFor();
                Thread.sleep(2000);
            } catch (Throwable ignored) {
            }
            refreshStatus();
        });
    }

    private static String findSuBinary() {
        String[] candidates = {
                "/debug_ramdisk/su",
                "/sbin/su",
                "/system/xbin/su",
                "/system/bin/su"
        };
        for (String path : candidates) {
            if (new File(path).exists()) {
                return path;
            }
        }
        return "su";
    }

    private static int parseIntAfterColon(String line) {
        int idx = line.indexOf(':');
        if (idx < 0) {
            return -1;
        }
        try {
            return Integer.parseInt(line.substring(idx + 1).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String bandLabel(int freq) {
        if (freq >= 5925) {
            return "6 GHz";
        }
        if (freq >= 4900) {
            return "5 GHz";
        }
        return "2.4 GHz";
    }

    private static String describeConcurrency(int staFreq, int p2pFreq) {
        if (staFreq <= 0 || p2pFreq <= 0) {
            return "Waiting for both STA and P2P links";
        }
        if (p2pFreq < 5000) {
            return "DBS (2.4 GHz P2P + " + bandLabel(staFreq) + " STA)";
        }
        if (staFreq >= 5925) {
            return "6 GHz STA + 5 GHz P2P (HBS; watch VD latency for MCC)";
        }
        if (staFreq >= 4900) {
            return staFreq == p2pFreq
                    ? "5 GHz SCC (same channel, shared airtime)"
                    : "5 GHz MCC (different channels, time-sliced)";
        }
        return "DBS (2.4 GHz STA + 5 GHz P2P)";
    }

    private void addToggle(LinearLayout parent, String label, String description, String key, boolean defValue) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        textParams.setMarginEnd(dp(16));
        textCol.setLayoutParams(textParams);

        TextView titleView = new TextView(this);
        titleView.setText(label);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        textCol.addView(titleView);

        TextView descView = new TextView(this);
        descView.setText(description);
        descView.setTextColor(Color.parseColor("#A0A0A0"));
        descView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        descView.setPadding(0, dp(2), 0, 0);
        textCol.addView(descView);

        Switch toggle = new Switch(this);
        toggle.setChecked(prefs.getBoolean(key, defValue));
        toggle.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(key, isChecked).apply());

        row.setOnClickListener(v -> toggle.toggle());
        row.addView(textCol);
        row.addView(toggle);

        parent.addView(row);

        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#2A2A2A"));
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));
        parent.addView(divider);
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
