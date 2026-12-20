package com.certwatch.net.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.certwatch.net.Fmt;
import com.certwatch.net.R;
import com.certwatch.net.core.Bg;
import com.certwatch.net.core.CheckRunner;
import com.certwatch.net.core.MonitorService;
import com.certwatch.net.data.SiteEntry;
import com.certwatch.net.data.SiteStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Pestaña "Verificar SSL": tabla con # · URL · estado · expiración · días · emisor · última verificación. */
public class VerifyFragment extends Fragment {
    private TextView tvSummary;
    private View progress;
    private Adapter adapter;
    private boolean busy;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refresh(); }
    };

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_verify, parent, false);
        tvSummary = v.findViewById(R.id.tvSummary);
        progress = v.findViewById(R.id.progress);
        RecyclerView rv = v.findViewById(R.id.rv);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new Adapter();
        rv.setAdapter(adapter);
        v.findViewById(R.id.btnVerify).setOnClickListener(x -> verifyAll());
        return v;
    }

    @Override public void onStart() {
        super.onStart();
        ContextCompat.registerReceiver(requireContext(), receiver,
                new IntentFilter(MonitorService.ACTION_UPDATED), ContextCompat.RECEIVER_NOT_EXPORTED);
        refresh();
    }

    @Override public void onStop() {
        super.onStop();
        try { requireContext().unregisterReceiver(receiver); } catch (Exception ignored) {}
    }

    private void verifyAll() {
        if (busy) return;
        final Context c = requireContext().getApplicationContext();
        if (SiteStore.load(c).isEmpty()) { Ui.toast(c, "No hay sitios registrados"); return; }
        busy = true;
        progress.setVisibility(View.VISIBLE);
        Bg.IO.execute(() -> {
            CheckRunner.runAll(c, true, true, false, null);
            Bg.MAIN.post(() -> {
                busy = false;
                if (progress != null) progress.setVisibility(View.GONE);
                refresh();
            });
        });
    }

    private void refresh() {
        if (!isAdded() || getView() == null) return;
        List<SiteEntry> l = new ArrayList<>(SiteStore.load(requireContext()));
        // Orden: más urgentes primero; sin certificado al final.
        Collections.sort(l, new Comparator<SiteEntry>() {
            @Override public int compare(SiteEntry a, SiteEntry b) {
                if (a.hasCert != b.hasCert) return a.hasCert ? -1 : 1;
                return Integer.compare(a.daysLeft, b.daysLeft);
            }
        });
        adapter.set(l);
        tvSummary.setText("# de sitios: " + l.size());
    }

    static class Adapter extends RecyclerView.Adapter<Adapter.VH> {
        private final List<SiteEntry> items = new ArrayList<>();

        void set(List<SiteEntry> l) { items.clear(); items.addAll(l); notifyDataSetChanged(); }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_verify_row, p, false));
        }

        @Override public void onBindViewHolder(@NonNull VH h, int i) {
            final SiteEntry s = items.get(i);
            int color = Ui.statusColor(h.itemView.getContext(), s.status);
            h.c1.setText(String.valueOf(i + 1));
            h.c2.setText(s.title());
            h.c3.setText(Ui.statusLabel(s.status));
            h.c3.setTextColor(color);
            h.c4.setText(s.hasCert ? Fmt.day(s.notAfter) : "—");
            h.c5.setText(Ui.daysText(s));
            h.c5.setTextColor(color);
            h.c6.setText(s.hasCert ? s.issuer : "—");
            h.c7.setText(Fmt.dateTime(s.lastCheck));
            h.itemView.setOnClickListener(v -> {
                String body = s.details == null || s.details.isEmpty() ? "Sin verificar." : s.details;
                Ui.showText(v.getContext(), s.title(), body);
            });
        }

        @Override public int getItemCount() { return items.size(); }

        static class VH extends RecyclerView.ViewHolder {
            final TextView c1, c2, c3, c4, c5, c6, c7;
            VH(View v) {
                super(v);
                c1 = v.findViewById(R.id.c1); c2 = v.findViewById(R.id.c2); c3 = v.findViewById(R.id.c3);
                c4 = v.findViewById(R.id.c4); c5 = v.findViewById(R.id.c5); c6 = v.findViewById(R.id.c6);
                c7 = v.findViewById(R.id.c7);
            }
        }
    }
}
