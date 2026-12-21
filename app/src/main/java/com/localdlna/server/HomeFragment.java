package com.localdlna.server;

import android.Manifest;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

public class HomeFragment extends Fragment {
    private ServerState st;
    private TextView state, address, error, videos, music, photos, folders, devCount, devSub;
    private ImageView powerIcon;
    private View hint;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            h.postDelayed(this, 1000);
        }
    };
    private ActivityResultLauncher<String> notifPerm;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater i, @Nullable ViewGroup c, @Nullable Bundle b) {
        View v = i.inflate(R.layout.fragment_home, c, false);
        st = ServerState.get(requireContext());
        state = v.findViewById(R.id.tv_state);
        address = v.findViewById(R.id.tv_address);
        error = v.findViewById(R.id.tv_error);
        videos = v.findViewById(R.id.tv_videos);
        music = v.findViewById(R.id.tv_music);
        photos = v.findViewById(R.id.tv_photos);
        folders = v.findViewById(R.id.tv_folders);
        devCount = v.findViewById(R.id.tv_dev_count);
        devSub = v.findViewById(R.id.tv_dev_sub);
        powerIcon = v.findViewById(R.id.img_power);
        hint = v.findViewById(R.id.card_hint);
        notifPerm = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> sendStart());
        v.findViewById(R.id.power).setOnClickListener(x -> onToggle());
        v.findViewById(R.id.card_devices).setOnClickListener(x -> ((MainActivity) requireActivity()).showTab(R.id.nav_server));
        v.findViewById(R.id.btn_choose).setOnClickListener(x -> ((MainActivity) requireActivity()).showTab(R.id.nav_media));
        return v;
    }

    private void onToggle() {
        if (st.running || st.starting) {
            Intent i = new Intent(requireContext(), DlnaService.class).setAction(DlnaService.ACTION_STOP);
            ContextCompat.startForegroundService(requireContext(), i);
            return;
        }
        if (!Util.hasMedia(requireContext())) {
            Toast.makeText(requireContext(), "Media access is off. Allow it from the Media tab.", Toast.LENGTH_LONG).show();
        }
        if (!Util.hasNotif(requireContext())) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS);
        else sendStart();
    }

    private void sendStart() {
        Intent i = new Intent(requireContext(), DlnaService.class).setAction(DlnaService.ACTION_START);
        ContextCompat.startForegroundService(requireContext(), i);
    }

    @Override public void onResume() { super.onResume(); h.post(tick); }
    @Override public void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private void refresh() {
        if (!isAdded()) return;
        int color; String label;
        if (st.running) { label = "Running"; color = R.color.accent; }
        else if (st.starting) { label = "Starting…"; color = R.color.warn; }
        else { label = "Stopped"; color = R.color.off; }
        powerIcon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), color)));
        state.setText(label);
        address.setText(st.running ? st.url() + "  ·  " + st.ifaceLabel : "Tap the button to start");

        if (!st.error.isEmpty()) { error.setText(st.error); error.setVisibility(View.VISIBLE); }
        else error.setVisibility(View.GONE);

        hint.setVisibility(st.prefs.sharedFolderCount() == 0 ? View.VISIBLE : View.GONE);
        if (st.indexer.hasScanned()) {
            int[] c = st.indexer.counts(st.prefs);
            videos.setText(String.valueOf(c[0]));
            music.setText(String.valueOf(c[1]));
            photos.setText(String.valueOf(c[2]));
            folders.setText(String.valueOf(c[3]));
        }
        int active = st.registry.activeDevices();
        devCount.setText(active == 0 ? "No active devices" : active + (active == 1 ? " device connected" : " devices connected"));
        devSub.setText(st.running ? "Tap to manage devices" : "Start the server to see devices");
    }
}
