package com.localdlna.server;

import androidx.appcompat.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ServerFragment extends Fragment {
    private ServerState st;
    private TextView vName, vAddr, vNet, vUp, vStreams, vSpeed, vTotal, log, empty;
    private DeviceAdapter adapter;
    private final Handler h = new Handler(Looper.getMainLooper());
    private long prevBytes, prevTime;
    private double mbps;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            h.postDelayed(this, 2000);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater i, @Nullable ViewGroup c, @Nullable Bundle b) {
        View v = i.inflate(R.layout.fragment_server, c, false);
        st = ServerState.get(requireContext());
        vName = v.findViewById(R.id.v_name);
        vAddr = v.findViewById(R.id.v_addr);
        vNet = v.findViewById(R.id.v_net);
        vUp = v.findViewById(R.id.v_up);
        vStreams = v.findViewById(R.id.v_streams);
        vSpeed = v.findViewById(R.id.v_speed);
        vTotal = v.findViewById(R.id.v_total);
        log = v.findViewById(R.id.tv_log);
        empty = v.findViewById(R.id.tv_empty_devices);
        RecyclerView rv = v.findViewById(R.id.rv_devices);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new DeviceAdapter();
        rv.setAdapter(adapter);
        return v;
    }

    @Override public void onResume() { super.onResume(); prevBytes = st.registry.totalBytes.get(); prevTime = System.currentTimeMillis(); h.post(tick); }
    @Override public void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private void refresh() {
        if (!isAdded()) return;
        long now = System.currentTimeMillis();
        long bytes = st.registry.totalBytes.get();
        if (now > prevTime) mbps = (bytes - prevBytes) * 8.0 / 1_000_000.0 / ((now - prevTime) / 1000.0);
        prevBytes = bytes;
        prevTime = now;

        vName.setText(st.running ? st.name : st.prefs.serverName());
        vAddr.setText(st.running ? st.url() : "Stopped");
        vNet.setText(st.running ? st.ifaceLabel + " (" + st.ifName + ")" : "-");
        vUp.setText(st.running ? Util.fmtUptime(now - st.startedAt) : "-");
        vStreams.setText(String.valueOf(st.registry.activeStreams()));
        vSpeed.setText(st.running ? String.format(Locale.US, "%.1f Mbps", mbps) : "-");
        vTotal.setText(Util.fmtBytes(bytes));

        List<DeviceRegistry.Device> list = st.registry.snapshot();
        empty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.set(list);

        StringBuilder sb = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
        for (AccessLog.Entry e : st.log.snapshot(60)) {
            sb.append(f.format(new Date(e.ts))).append("  ").append(e.name.isEmpty() ? e.ip : e.name)
                    .append(" (").append(e.ip).append(")  ").append(e.what).append("  [").append(e.status).append("]\n");
        }
        log.setText(sb.length() == 0 ? "Nothing yet." : sb);
    }

    private void rename(final DeviceRegistry.Device d) {
        final EditText et = new EditText(requireContext());
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setText(st.prefs.nickname(d.ip));
        et.setHint("e.g. Bedroom TV");
        new AlertDialog.Builder(requireContext()).setTitle("Nickname for " + d.ip).setView(et)
                .setPositiveButton("Save", (x, w) -> { st.prefs.setNickname(d.ip, et.getText().toString()); refresh(); })
                .setNegativeButton("Cancel", null).show();
    }

    private class DeviceAdapter extends RecyclerView.Adapter<DeviceAdapter.VH> {
        private List<DeviceRegistry.Device> items = new ArrayList<>();

        void set(List<DeviceRegistry.Device> l) { items = l; notifyDataSetChanged(); }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_device, p, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH vh, int pos) {
            final DeviceRegistry.Device d = items.get(pos);
            String status = st.registry.statusLabel(d.ip);
            boolean ok = status.equals("Allowed");
            vh.name.setText(st.registry.displayName(d));
            vh.status.setText(status);
            vh.status.setTextColor(requireContext().getColor(ok ? R.color.ok : R.color.bad));
            vh.meta.setText(d.ip + " · last seen " + Util.ago(d.lastSeen) + " · " + Util.fmtBytes(d.bytes.get()));
            vh.file.setText(d.currentFile.isEmpty() ? "" : "Last file: " + d.currentFile
                    + (st.registry.hasStream(d.ip) ? "  (streaming)" : ""));
            vh.file.setVisibility(d.currentFile.isEmpty() ? View.GONE : View.VISIBLE);
            boolean blocked = st.prefs.isBlocked(d.ip);
            boolean pending = "Pending approval".equals(status);
            vh.block.setText(blocked ? "Unblock" : "Block");
            vh.allow.setVisibility(pending ? View.VISIBLE : View.GONE);
            vh.kick.setEnabled(st.registry.hasStream(d.ip) || ok);
            vh.rename.setOnClickListener(x -> rename(d));
            vh.kick.setOnClickListener(x -> { st.registry.kick(d.ip); refresh(); });
            vh.allow.setOnClickListener(x -> { st.prefs.allow(d.ip); st.registry.clearKick(d.ip); refresh(); });
            vh.block.setOnClickListener(x -> {
                if (st.prefs.isBlocked(d.ip)) { st.prefs.unblock(d.ip); st.registry.clearKick(d.ip); }
                else { st.prefs.block(d.ip); st.registry.kick(d.ip); }
                refresh();
            });
        }

        @Override public int getItemCount() { return items.size(); }

        class VH extends RecyclerView.ViewHolder {
            final TextView name, status, meta, file, block;
            final View rename, kick, allow;
            VH(View v) {
                super(v);
                name = v.findViewById(R.id.tv_name);
                status = v.findViewById(R.id.tv_status);
                meta = v.findViewById(R.id.tv_meta);
                file = v.findViewById(R.id.tv_file);
                rename = v.findViewById(R.id.btn_rename);
                kick = v.findViewById(R.id.btn_kick);
                allow = v.findViewById(R.id.btn_allow);
                block = v.findViewById(R.id.btn_block);
            }
        }
    }
}
