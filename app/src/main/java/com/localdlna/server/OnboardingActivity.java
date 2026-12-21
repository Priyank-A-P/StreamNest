package com.localdlna.server;

import android.Manifest;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import java.util.HashSet;
import java.util.Set;

public class OnboardingActivity extends AppCompatActivity {
    private ViewPager2 pager;
    private NeuButton next;
    private LinearLayout dots;
    private ActivityResultLauncher<String[]> media;
    private ActivityResultLauncher<String> notif;
    private ActivityResultLauncher<Uri> folder;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_onboarding);
        final Prefs prefs = Prefs.get(this);
        media = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> {
            ServerState.get(this).indexer.scanAsync(this, null);
        });
        notif = registerForActivityResult(new ActivityResultContracts.RequestPermission(), r -> { });
        folder = registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
            if (uri == null) return;
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Set<String> s = new HashSet<>(prefs.safTrees());
            s.add(uri.toString());
            prefs.setSafTrees(s);
            Toast.makeText(this, "Folder added. Switch it on in Media.", Toast.LENGTH_SHORT).show();
        });

        pager = findViewById(R.id.pager);
        next = findViewById(R.id.btn_next);
        dots = findViewById(R.id.dots);
        pager.setAdapter(new PageAdapter());
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int p) {
                next.setText(p == 2 ? "Finish" : "Next");
                paintDots(p);
            }
        });
        paintDots(0);
        next.setOnClickListener(v -> {
            if (pager.getCurrentItem() < 2) pager.setCurrentItem(pager.getCurrentItem() + 1);
            else finishSetup();
        });
        findViewById(R.id.btn_skip).setOnClickListener(v -> finishSetup());
    }

    private void paintDots(int sel) {
        dots.removeAllViews();
        for (int i = 0; i < 3; i++) {
            View d = new View(this);
            int w = Math.round(Neu.dp(this, i == sel ? 22 : 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, Math.round(Neu.dp(this, 8)));
            lp.setMargins(6, 0, 6, 0);
            d.setBackground(new NeuDrawable(this, NeuDrawable.RAISED, Neu.dp(this, 4), 0,
                    i == sel ? ContextCompat.getColor(this, R.color.accent) : ContextCompat.getColor(this, R.color.off)));
            dots.addView(d, lp);
        }
    }

    private void finishSetup() {
        Prefs.get(this).setOnboarded(true);
        finish();
    }

    private class PageAdapter extends RecyclerView.Adapter<PageAdapter.VH> {
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.page_onboarding, p, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH vh, int pos) {
            vh.icon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(OnboardingActivity.this, R.color.accent)));
            if (pos == 0) {
                vh.icon.setImageResource(R.drawable.ic_folder);
                vh.title.setText(R.string.ob1_title);
                vh.body.setText(R.string.ob1_body);
                vh.a.setText("Allow media access");
                vh.a.setOnClickListener(v -> media.launch(Util.mediaPerms()));
                vh.b.setVisibility(View.VISIBLE);
                vh.b.setText("Add a custom folder (optional)");
                vh.b.setOnClickListener(v -> folder.launch(null));
            } else if (pos == 1) {
                vh.icon.setImageResource(R.drawable.ic_server);
                vh.title.setText(R.string.ob2_title);
                vh.body.setText(R.string.ob2_body);
                vh.a.setText("Allow notifications");
                vh.a.setOnClickListener(v -> notif.launch(Manifest.permission.POST_NOTIFICATIONS));
                vh.b.setVisibility(View.VISIBLE);
                vh.b.setText("Allow unrestricted battery");
                vh.b.setOnClickListener(v -> {
                    PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                    try {
                        if (!pm.isIgnoringBatteryOptimizations(getPackageName())) {
                            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:" + getPackageName())));
                        } else {
                            Toast.makeText(OnboardingActivity.this, "Already unrestricted", Toast.LENGTH_SHORT).show();
                        }
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    }
                });
            } else {
                vh.icon.setImageResource(R.drawable.ic_video);
                vh.title.setText(R.string.ob3_title);
                vh.body.setText(R.string.ob3_body);
                vh.a.setText("Open the manual");
                vh.a.setOnClickListener(v -> startActivity(new Intent(OnboardingActivity.this, ManualActivity.class)));
                vh.b.setVisibility(View.GONE);
            }
        }

        @Override public int getItemCount() { return 3; }

        class VH extends RecyclerView.ViewHolder {
            final TextView title, body;
            final ImageView icon;
            final NeuButton a, b;
            VH(View v) {
                super(v);
                icon = v.findViewById(R.id.ob_icon);
                title = v.findViewById(R.id.ob_title);
                body = v.findViewById(R.id.ob_body);
                a = v.findViewById(R.id.ob_btn_a);
                b = v.findViewById(R.id.ob_btn_b);
            }
        }
    }
}
