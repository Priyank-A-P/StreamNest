package com.localdlna.server;

import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

/** Short, scannable manual: one soft card per topic, numbered steps, no walls of text. */
public class ManualActivity extends AppCompatActivity {
    private LinearLayout box, card;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_manual);
        box = findViewById(R.id.manual_box);
        findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        card("Quick start");
        step(1, "Put your phone and TV on the same Wi-Fi, or connect the TV to your phone's hotspot.");
        step(2, "Open Media and switch on the folders you want to share.");
        step(3, "On Home, tap the big power button until it says Running.");

        card("VLC on a TV or Android TV");
        step(1, "Open VLC and go to Browse.");
        step(2, "Under Local Network, pick your StreamNest server.");
        step(3, "Open a folder and press play.");

        card("VLC on a computer");
        step(1, "Open VLC, then View > Playlist (Ctrl+L).");
        step(2, "Choose Universal Plug'n'Play under Local Network.");
        step(3, "Click your server and browse.");
        note("Missing from the list? Tools > Preferences > Show settings: All > Playlist > Services discovery, tick Universal Plug and Play, then restart VLC.");

        card("Other players");
        line("Smart TV", "Sources or Media Player, then your server");
        line("Kodi", "Videos > Files > Add videos > Browse > UPnP devices");
        line("Nova Video Player", "Android TV and Google TV");
        line("BubbleUPnP", "Browse from another Android phone");

        card("Choosing what to share");
        bullet("Nothing is shared until you switch a folder on.");
        bullet("Turning a folder on also turns on its subfolders. You can switch any of them off again.");
        bullet("Inside a shared folder, each file has its own switch.");
        bullet("Add folder lets you share any folder, and it also finds .srt subtitles next to your videos.");
        bullet("Settings > Separate files by type splits the list into Videos, Music and Photos.");

        card("Devices and privacy");
        bullet("The Server tab lists every device that connected.");
        bullet("Kick cuts the stream and blocks the device for a minute. Block keeps it out until you unblock it.");
        bullet("Approve new devices makes strangers wait for your Allow.");
        bullet("App lock and the Wi-Fi guard are in Settings.");

        card("If it doesn't work");
        bullet("Both devices must be on the same network. Guest Wi-Fi often blocks this.");
        bullet("Turn off any VPN.");
        bullet("On Windows, set the network to Private and let VLC through the firewall.");
        bullet("Use 5 GHz Wi-Fi for 1080p and 4K.");
        bullet("After changing Wi-Fi, tap Restart in the notification and refresh in VLC.");
        bullet("Still not listed? Enter the address from the Home screen in your player by hand.");
    }

    private int dp(float v) { return Math.round(Neu.dp(this, v)); }

    private void card(String title) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        t.setTextSize(16);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(dp(8), dp(14), 0, dp(2));
        box.addView(t);
        card = new NeuLayout(this, Neu.RAISED, 22);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(card.getPaddingLeft() + dp(8), card.getPaddingTop() + dp(8), card.getPaddingRight() + dp(8), card.getPaddingBottom() + dp(8));
        box.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private TextView text(String s, int color, float size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(ContextCompat.getColor(this, color));
        t.setTextSize(size);
        t.setLineSpacing(0, 1.12f);
        return t;
    }

    private void step(int n, String s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(5), 0, dp(5));
        TextView badge = text(String.valueOf(n), R.color.on_accent, 12);
        badge.setGravity(Gravity.CENTER);
        badge.setTypeface(badge.getTypeface(), android.graphics.Typeface.BOLD);
        badge.setBackground(new NeuDrawable(this, NeuDrawable.RAISED, dp(14), dp(0), ContextCompat.getColor(this, R.color.accent)));
        row.addView(badge, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView t = text(s, R.color.text_primary, 14);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(dp(12));
        row.addView(t, lp);
        card.addView(row);
    }

    private void bullet(String s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(4), 0, dp(4));
        TextView dot = text("•", R.color.accent, 16);
        row.addView(dot, new LinearLayout.LayoutParams(dp(18), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(text(s, R.color.text_primary, 14), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row);
    }

    private void line(String name, String what) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));
        TextView a = text(name, R.color.text_primary, 14);
        a.setTypeface(a.getTypeface(), android.graphics.Typeface.BOLD);
        row.addView(a);
        row.addView(text(what, R.color.text_secondary, 13));
        card.addView(row);
    }

    private void note(String s) {
        TextView t = text(s, R.color.text_secondary, 12.5f);
        t.setPadding(dp(38), dp(4), 0, dp(2));
        card.addView(t);
    }
}
