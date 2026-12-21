package com.localdlna.server;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.biometric.BiometricManager;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Hand-built settings screen (no preference library) so it can use the soft-UI cards. */
public class SettingsFragment extends Fragment {
    private Prefs prefs;
    private SharedPreferences sp;
    private LinearLayout box, card;
    private TextView trustedSub, themeSub, ifaceSub, cooldownSub, nameSub, portSub;
    private ActivityResultLauncher<String> locPerm;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup c, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_settings, c, false);
        prefs = Prefs.get(requireContext());
        sp = prefs.raw();
        box = v.findViewById(R.id.settings_box);
        locPerm = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> trustCurrent());

        section("Appearance");
        themeSub = choice("Theme", "theme", "system", new String[]{"System default", "Light", "Dark"},
                new String[]{"system", "light", "dark"}, val -> Prefs.applyTheme(val));

        section("Library");
        toggle("Separate files by type", "Split Media into Videos, Music and Photos instead of device folders",
                "group_by_type", false, on -> {
                    ServerState.get(requireContext()).indexer.scanAsync(requireContext(), null);
                });

        section("Server and network");
        nameSub = action("Server name", prefs.serverName(), () -> editText("Server name", "server_name", InputType.TYPE_CLASS_TEXT, null, true));
        portSub = action("Port", String.valueOf(prefs.port()), () -> editText("Port (1024-65535)", "port", InputType.TYPE_CLASS_NUMBER,
                val -> {
                    try { int n = Integer.parseInt(val.trim()); return n >= 1024 && n <= 65535; } catch (Exception e) { return false; }
                }, true));
        ifaceSub = choice("Preferred network", "iface", "auto", new String[]{"Automatic", "Wi-Fi", "Hotspot"},
                new String[]{"auto", "wifi", "hotspot"}, val -> restartIfRunning());
        toggle("Auto-stop when Wi-Fi drops", "Saves battery if you walk out of range", "auto_stop", true, null);

        section("Security and alerts");
        toggle("Device access alerts", "A notification when a device connects", "alerts", true, null);
        cooldownSub = choice("Alert cooldown", "cooldown", "300", new String[]{"1 minute", "5 minutes", "15 minutes", "1 hour"},
                new String[]{"60", "300", "900", "3600"}, null);
        toggle("Approve new devices", "Unknown devices wait until you tap Allow", "approve_new", false, null);
        toggleGuarded("App lock", "Uses your phone's screen lock", "app_lock");
        toggle("Untrusted Wi-Fi guard", "Won't run on networks you haven't trusted (hotspot is fine)", "guard", false, null);
        action("Trust current Wi-Fi", "Needs location permission, only to read the network name", () -> {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) locPerm.launch(Manifest.permission.ACCESS_FINE_LOCATION);
            else trustCurrent();
        });
        trustedSub = action("Trusted networks", trustedText(), this::showTrusted);

        section("Help");
        action("User manual", "Setup, VLC and troubleshooting", () -> startActivity(new Intent(requireContext(), ManualActivity.class)));
        action("Replay first-time setup", "Walk through the permissions again", () -> startActivity(new Intent(requireContext(), OnboardingActivity.class)));
        return v;
    }

    // ---------- builders ----------

    private void section(String name) {
        TextView t = new TextView(requireContext());
        t.setText(name);
        t.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
        t.setTextSize(13);
        t.setPadding(Math.round(Neu.dp(requireContext(), 8)), Math.round(Neu.dp(requireContext(), 16)), 0, Math.round(Neu.dp(requireContext(), 2)));
        box.addView(t);
        card = new NeuLayout(requireContext(), Neu.RAISED, 22);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(Neu.dp(requireContext(), 4));
        card.setPadding(card.getPaddingLeft() + p, card.getPaddingTop() + p, card.getPaddingRight() + p, card.getPaddingBottom() + p);
        box.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View row(String title, String sub) {
        if (card.getChildCount() > 0) {
            View d = new View(requireContext());
            d.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.divider));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.setMargins(Math.round(Neu.dp(requireContext(), 10)), 0, Math.round(Neu.dp(requireContext(), 10)), 0);
            card.addView(d, lp);
        }
        View r = LayoutInflater.from(requireContext()).inflate(R.layout.row_setting, card, false);
        ((TextView) r.findViewById(R.id.row_title)).setText(title);
        TextView s = r.findViewById(R.id.row_sub);
        if (sub == null || sub.isEmpty()) s.setVisibility(View.GONE); else s.setText(sub);
        card.addView(r);
        return r;
    }

    private interface Pick { void on(String value); }
    private interface Validator { boolean ok(String v); }
    private interface Flip { void on(boolean on); }

    private TextView choice(String title, final String key, String def, final String[] labels, final String[] values, final Pick cb) {
        final View r = row(title, "");
        final TextView sub = r.findViewById(R.id.row_sub);
        sub.setVisibility(View.VISIBLE);
        String cur = sp.getString(key, def);
        sub.setText(labelFor(cur, labels, values));
        r.setOnClickListener(x -> {
            String now = sp.getString(key, def);
            int sel = 0;
            for (int i = 0; i < values.length; i++) if (values[i].equals(now)) sel = i;
            new AlertDialog.Builder(requireContext()).setTitle(title).setSingleChoiceItems(labels, sel, (d, which) -> {
                sp.edit().putString(key, values[which]).apply();
                sub.setText(labels[which]);
                if (cb != null) cb.on(values[which]);
                d.dismiss();
            }).show();
        });
        return sub;
    }

    private static String labelFor(String v, String[] labels, String[] values) {
        for (int i = 0; i < values.length; i++) if (values[i].equals(v)) return labels[i];
        return labels[0];
    }

    private void toggle(String title, String sub, final String key, boolean def, final Flip cb) {
        final View r = row(title, sub);
        final NeuSwitch sw = r.findViewById(R.id.row_switch);
        r.findViewById(R.id.row_chev).setVisibility(View.GONE);
        sw.setVisibility(View.VISIBLE);
        sw.setChecked(sp.getBoolean(key, def));
        sw.setOnChange((s, on) -> {
            sp.edit().putBoolean(key, on).apply();
            if (cb != null) cb.on(on);
        });
        r.setOnClickListener(x -> sw.performClick());
    }

    private void toggleGuarded(String title, String sub, final String key) {
        final View r = row(title, sub);
        final NeuSwitch sw = r.findViewById(R.id.row_switch);
        r.findViewById(R.id.row_chev).setVisibility(View.GONE);
        sw.setVisibility(View.VISIBLE);
        sw.setChecked(sp.getBoolean(key, false));
        sw.setOnChange((s, on) -> {
            if (on) {
                int auth = BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
                if (BiometricManager.from(requireContext()).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
                    Toast.makeText(requireContext(), "Set a screen lock in Android settings first", Toast.LENGTH_LONG).show();
                    sw.setChecked(false);
                    return;
                }
            }
            sp.edit().putBoolean(key, on).apply();
        });
        r.setOnClickListener(x -> sw.performClick());
    }

    private TextView action(String title, String sub, final Runnable run) {
        View r = row(title, sub);
        r.setOnClickListener(x -> run.run());
        return r.findViewById(R.id.row_sub);
    }

    private void editText(String title, final String key, int inputType, final Validator val, final boolean restart) {
        final EditText et = new EditText(requireContext());
        et.setInputType(inputType);
        et.setText(key.equals("port") ? String.valueOf(prefs.port()) : prefs.serverName());
        et.setSelectAllOnFocus(true);
        int p = Math.round(Neu.dp(requireContext(), 20));
        et.setPadding(p, p / 2, p, p / 2);
        new AlertDialog.Builder(requireContext()).setTitle(title).setView(et)
                .setPositiveButton("Save", (d, w) -> {
                    String v = et.getText().toString().trim();
                    if (val != null && !val.ok(v)) {
                        Toast.makeText(requireContext(), "That value is not valid", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    sp.edit().putString(key, v).apply();
                    nameSub.setText(prefs.serverName());
                    portSub.setText(String.valueOf(prefs.port()));
                    if (restart) restartIfRunning();
                }).setNegativeButton("Cancel", null).show();
    }

    private void restartIfRunning() {
        if (ServerState.get(requireContext()).running) {
            Intent i = new Intent(requireContext(), DlnaService.class).setAction(DlnaService.ACTION_RESTART);
            ContextCompat.startForegroundService(requireContext(), i);
            Toast.makeText(requireContext(), "Restarting server…", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- trusted Wi-Fi ----------

    private String trustedText() {
        Set<String> s = prefs.trusted();
        return s.isEmpty() ? "None yet" : android.text.TextUtils.join(", ", s);
    }

    private void trustCurrent() {
        String ssid = NetUtil.currentSsid(requireContext());
        if (ssid == null) {
            Toast.makeText(requireContext(), "Could not read the Wi-Fi name. Connect to Wi-Fi and allow location.", Toast.LENGTH_LONG).show();
            return;
        }
        Set<String> s = prefs.trusted();
        s.add(ssid);
        prefs.setTrusted(s);
        trustedSub.setText(trustedText());
        Toast.makeText(requireContext(), "Trusted: " + ssid, Toast.LENGTH_SHORT).show();
    }

    private void showTrusted() {
        final List<String> l = new ArrayList<>(prefs.trusted());
        if (l.isEmpty()) {
            Toast.makeText(requireContext(), "No trusted networks yet", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(requireContext()).setTitle("Tap a network to remove it")
                .setItems(l.toArray(new String[0]), (d, which) -> {
                    Set<String> s = new HashSet<>(prefs.trusted());
                    s.remove(l.get(which));
                    prefs.setTrusted(s);
                    trustedSub.setText(trustedText());
                }).setNegativeButton("Close", null).show();
    }
}
