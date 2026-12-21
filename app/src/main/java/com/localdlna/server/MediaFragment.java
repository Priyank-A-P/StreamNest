package com.localdlna.server;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Browse the phone's folders like a file manager. Each folder has a switch; each file inside a shared folder has one too. */
public class MediaFragment extends Fragment {
    private static String lastFolder = "0";

    private ServerState st;
    private Prefs prefs;
    private MediaIndexer.Node cur;
    private String query = "";
    private TextView title, status, empty;
    private View back;
    private RecyclerView rv;
    private Adapter adapter;
    private OnBackPressedCallback backCb;
    private ActivityResultLauncher<Uri> pickFolder;
    private ActivityResultLauncher<String[]> askMedia;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater i, @Nullable ViewGroup c, @Nullable Bundle b) {
        View v = i.inflate(R.layout.fragment_media, c, false);
        st = ServerState.get(requireContext());
        prefs = st.prefs;
        title = v.findViewById(R.id.tv_title);
        status = v.findViewById(R.id.tv_media_status);
        empty = v.findViewById(R.id.tv_empty);
        back = v.findViewById(R.id.btn_back);
        rv = v.findViewById(R.id.rv_media);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        rv.setHasFixedSize(true);
        adapter = new Adapter();
        rv.setAdapter(adapter);

        pickFolder = registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
            if (uri == null) return;
            requireContext().getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Set<String> s = prefs.safTrees();
            s.add(uri.toString());
            prefs.setSafTrees(s);
            lastFolder = "f";
            rescan();
        });
        askMedia = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> rescan());

        backCb = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() { goUp(); }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), backCb);
        back.setOnClickListener(x -> goUp());

        ((EditText) v.findViewById(R.id.et_search)).addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c2) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c2) { }
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                reload();
            }
        });
        v.findViewById(R.id.btn_refresh).setOnClickListener(x -> {
            if (!Util.hasMedia(requireContext())) askMedia.launch(Util.mediaPerms());
            else rescan();
        });
        v.findViewById(R.id.btn_add_folder).setOnClickListener(x -> pickFolder.launch(null));
        return v;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!st.indexer.hasScanned() && Util.hasMedia(requireContext())) rescan();
        else reload();
    }

    private void rescan() {
        status.setText("Scanning…");
        st.indexer.scanAsync(requireContext(), () -> { if (isAdded()) reload(); });
    }

    private void goUp() {
        if (cur != null && cur.parent != null) {
            lastFolder = cur.parent.id;
            reload();
        }
    }

    private void open(MediaIndexer.Node n) {
        lastFolder = n.id;
        reload();
    }

    private void reload() {
        if (!isAdded()) return;
        MediaIndexer.Node n = st.indexer.get(lastFolder);
        if (n == null || !n.isContainer()) { n = st.indexer.get("0"); lastFolder = "0"; }
        cur = n;
        boolean atRoot = n == null || n.parent == null;
        back.setVisibility(atRoot ? View.GONE : View.VISIBLE);
        backCb.setEnabled(!atRoot);
        title.setText(atRoot ? "Media" : n.title);

        List<MediaIndexer.Node> rows = new ArrayList<>();
        if (n != null) {
            for (MediaIndexer.Node c : n.children) {
                if (query.isEmpty() || c.title.toLowerCase(Locale.ROOT).contains(query)) rows.add(c);
            }
        }
        adapter.set(rows, n != null && prefs.isFolderShared(n.shareKey));

        boolean scanned = st.indexer.hasScanned();
        if (!Util.hasMedia(requireContext()) && !scanned) {
            empty.setText("Allow media access to see your folders.\nTap Rescan to continue.");
        } else if (st.indexer.scanning) {
            empty.setText("Scanning…");
        } else if (rows.isEmpty()) {
            empty.setText(query.isEmpty() ? "Nothing in this folder." : "No match.");
        }
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);

        if (atRoot) {
            int k = prefs.sharedFolderCount();
            status.setText(k == 0 ? "Nothing shared yet. Switch on the folders you want players to see."
                    : k + (k == 1 ? " folder shared" : " folders shared") + " · tap a folder to open it");
        } else if (prefs.isFolderShared(n.shareKey)) {
            status.setText("This folder is on. Switch off any file you want to keep private.");
        } else if (!n.shareKey.isEmpty()) {
            status.setText("This folder is off. Switch it on to share its files.");
        } else {
            status.setText("Open a folder to choose what to share.");
        }
    }

    private static String countText(MediaIndexer.Node n) {
        int f = 0, i = 0;
        for (MediaIndexer.Node c : n.children) { if (c.isContainer()) f++; else i++; }
        StringBuilder b = new StringBuilder();
        if (f > 0) b.append(f).append(f == 1 ? " folder" : " folders");
        if (f > 0 && i > 0) b.append(" · ");
        if (i > 0) b.append(i).append(i == 1 ? " file" : " files");
        return b.length() == 0 ? "Empty" : b.toString();
    }

    private class Adapter extends RecyclerView.Adapter<Adapter.VH> {
        private List<MediaIndexer.Node> rows = new ArrayList<>();
        private boolean parentOn;

        void set(List<MediaIndexer.Node> r, boolean on) { rows = r; parentOn = on; notifyDataSetChanged(); }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_media, p, false));
        }

        @Override
        public void onBindViewHolder(@NonNull final VH vh, int pos) {
            final MediaIndexer.Node n = rows.get(pos);
            int accent = ContextCompat.getColor(requireContext(), R.color.accent);
            int dim = ContextCompat.getColor(requireContext(), R.color.text_secondary);
            vh.title.setText(n.title);
            vh.sw.setOnChange(null);

            if (n.isContainer()) {
                vh.icon.setImageResource(R.drawable.ic_folder);
                vh.icon.setImageTintList(ColorStateList.valueOf(accent));
                vh.sub.setText(countText(n));
                if (n.shareKey.isEmpty()) {
                    vh.sw.setVisibility(View.GONE);
                } else {
                    vh.sw.setVisibility(View.VISIBLE);
                    vh.sw.setEnabled(true);
                    vh.sw.setChecked(prefs.isFolderShared(n.shareKey));
                    vh.sw.setOnChange((s, on) -> {
                        List<String> keys = st.indexer.keysUnder(n);
                        prefs.setFoldersShared(keys, on);
                        if (on && keys.size() > 1) {
                            Toast.makeText(requireContext(), "Folder and its subfolders are on", Toast.LENGTH_SHORT).show();
                        }
                        vh.itemView.post(MediaFragment.this::reload);
                    });
                }
                vh.itemView.setOnClickListener(x -> open(n));
            } else {
                vh.icon.setImageResource(n.type == MediaIndexer.T_VIDEO ? R.drawable.ic_video
                        : n.type == MediaIndexer.T_AUDIO ? R.drawable.ic_music : R.drawable.ic_photo);
                vh.icon.setImageTintList(ColorStateList.valueOf(dim));
                String kind = n.type == MediaIndexer.T_VIDEO ? "Video" : n.type == MediaIndexer.T_AUDIO ? "Music" : "Photo";
                vh.sub.setText(kind + (n.size > 0 ? " · " + Util.fmtBytes(n.size) : ""));
                vh.sw.setVisibility(View.VISIBLE);
                vh.sw.setEnabled(parentOn);
                vh.sw.setChecked(parentOn && !prefs.isHidden(n.id));
                vh.sw.setOnChange((s, on) -> prefs.setHidden(n.id, !on));
                vh.itemView.setOnClickListener(x -> {
                    if (!parentOn) {
                        Toast.makeText(requireContext(), "Switch this folder on first", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    boolean on = !vh.sw.isChecked();
                    vh.sw.setChecked(on);
                    prefs.setHidden(n.id, !on);
                });
            }
            vh.itemView.setOnLongClickListener(x -> {
                if (n.treeKey.isEmpty()) return false;
                new AlertDialog.Builder(requireContext()).setTitle("Remove this added folder?")
                        .setMessage(n.title)
                        .setPositiveButton("Remove", (d, w) -> {
                            Set<String> s = new HashSet<>(prefs.safTrees());
                            s.remove(n.treeKey);
                            prefs.setSafTrees(s);
                            try {
                                requireContext().getContentResolver().releasePersistableUriPermission(
                                        Uri.parse(n.treeKey), Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            } catch (Exception ignored) { }
                            lastFolder = "0";
                            rescan();
                        })
                        .setNegativeButton("Cancel", null).show();
                return true;
            });
        }

        @Override public int getItemCount() { return rows.size(); }

        class VH extends RecyclerView.ViewHolder {
            final TextView title, sub;
            final ImageView icon;
            final NeuSwitch sw;
            VH(View v) {
                super(v);
                title = v.findViewById(R.id.tv_title);
                sub = v.findViewById(R.id.tv_sub);
                icon = v.findViewById(R.id.img_icon);
                sw = v.findViewById(R.id.sw_share);
            }
        }
    }
}
