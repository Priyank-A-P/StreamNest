package com.localdlna.server;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

public class MainActivity extends AppCompatActivity {
    private static final int[] TABS = {R.id.nav_home, R.id.nav_server, R.id.nav_media, R.id.nav_settings};
    private int selected = -1;
    private View content, bar;
    private Prefs prefs;
    private boolean unlocked, authing;
    private long stoppedAt;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        prefs = Prefs.get(this);
        content = findViewById(R.id.container);
        bar = findViewById(R.id.nav_bar);
        for (final int id : TABS) {
            findViewById(id).setOnClickListener(v -> select(id, true));
        }
        if (b == null) {
            select(R.id.nav_home, true);
            if (!prefs.onboarded()) startActivity(new Intent(this, OnboardingActivity.class));
        } else {
            select(b.getInt("tab", R.id.nav_home), false);
        }
        handleIntent(getIntent());
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", selected);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleIntent(i);
    }

    private void handleIntent(Intent i) {
        if (i != null && "server".equals(i.getStringExtra("tab"))) select(R.id.nav_server, true);
    }

    public void showTab(int menuId) { select(menuId, true); }

    private void select(int id, boolean swap) {
        if (id == selected && !swap) return;
        int accent = ContextCompat.getColor(this, R.color.accent);
        int dim = ContextCompat.getColor(this, R.color.text_secondary);
        for (int t : TABS) {
            NeuLayout item = findViewById(t);
            boolean on = t == id;
            item.setNeuStyle(on ? Neu.INSET : Neu.FLAT);
            ((ImageView) item.getChildAt(0)).setImageTintList(ColorStateList.valueOf(on ? accent : dim));
            ((TextView) item.getChildAt(1)).setTextColor(on ? accent : dim);
        }
        if (swap && id != selected) {
            Fragment f;
            if (id == R.id.nav_server) f = new ServerFragment();
            else if (id == R.id.nav_media) f = new MediaFragment();
            else if (id == R.id.nav_settings) f = new SettingsFragment();
            else f = new HomeFragment();
            getSupportFragmentManager().beginTransaction().replace(R.id.container, f).commit();
        }
        selected = id;
    }

    // ---------- app lock (device PIN / pattern / biometrics) ----------

    @Override
    protected void onStart() {
        super.onStart();
        if (!prefs.appLock()) {
            unlocked = true;
            content.setVisibility(View.VISIBLE);
            bar.setVisibility(View.VISIBLE);
            return;
        }
        boolean expired = System.currentTimeMillis() - stoppedAt > 30_000;
        if (!unlocked || expired) {
            unlocked = false;
            content.setVisibility(View.INVISIBLE);
            bar.setVisibility(View.INVISIBLE);
            authenticate();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        stoppedAt = System.currentTimeMillis();
    }

    @SuppressWarnings("deprecation")
    private void authenticate() {
        if (authing) return;
        int auth = BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            unlocked = true;
            content.setVisibility(View.VISIBLE);
            bar.setVisibility(View.VISIBLE);
            return;
        }
        authing = true;
        BiometricPrompt.PromptInfo.Builder pi = new BiometricPrompt.PromptInfo.Builder().setTitle("Unlock StreamNest");
        if (Build.VERSION.SDK_INT >= 30) pi.setAllowedAuthenticators(auth);
        else pi.setDeviceCredentialAllowed(true);
        BiometricPrompt bp = new BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult r) {
                        authing = false;
                        unlocked = true;
                        content.setVisibility(View.VISIBLE);
                        bar.setVisibility(View.VISIBLE);
                    }

                    @Override
                    public void onAuthenticationError(int code, @NonNull CharSequence msg) {
                        authing = false;
                        Toast.makeText(MainActivity.this, "Locked", Toast.LENGTH_SHORT).show();
                        finish();
                    }
                });
        bp.authenticate(pi.build());
    }
}
