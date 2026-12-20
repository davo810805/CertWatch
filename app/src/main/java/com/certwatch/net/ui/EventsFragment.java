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
import com.certwatch.net.core.MonitorService;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.SiteStore;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pestaña "Eventos": bitácora de cambios de estado, alertas y acciones del monitor. */
public class EventsFragment extends Fragment {
    private TextView tvSummary, tvEmpty;
    private Adapter adapter;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refresh(); }
    };

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_events, parent, false);
        tvSummary = v.findViewById(R.id.tvSummary);
        tvEmpty = v.findViewById(R.id.tvEmpty);
        RecyclerView rv = v.findViewById(R.id.rv);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new Adapter();
        rv.setAdapter(adapter);
        v.findViewById(R.id.btnClear).setOnClickListener(x ->
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Borrar eventos")
                        .setMessage("¿Eliminar todo el historial de eventos?")
                        .setPositiveButton("Borrar", (d, w) -> { SiteStore.clearEvents(requireContext()); refresh(); })
                        .setNegativeButton("Cancelar", null)
                        .show());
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

    private void refresh() {
        if (!isAdded() || getView() == null) return;
        List<EventItem> l = new ArrayList<>(SiteStore.events(requireContext()));
        Collections.reverse(l); // más reciente primero
        adapter.set(l);
        tvSummary.setText("Eventos registrados: " + l.size());
        tvEmpty.setVisibility(l.isEmpty() ? View.VISIBLE : View.GONE);
    }

    static class Adapter extends RecyclerView.Adapter<Adapter.VH> {
        private final List<EventItem> items = new ArrayList<>();

        void set(List<EventItem> l) { items.clear(); items.addAll(l); notifyDataSetChanged(); }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_event, p, false));
        }

        @Override public void onBindViewHolder(@NonNull VH h, int i) {
            EventItem e = items.get(i);
            Context c = h.itemView.getContext();
            int res;
            switch (e.level) {
                case EventItem.OK: res = R.color.st_ok; break;
                case EventItem.WARN: res = R.color.st_warn; break;
                case EventItem.CRIT: res = R.color.st_bad; break;
                default: res = R.color.st_unknown; break;
            }
            h.tvHead.setTextColor(ContextCompat.getColor(c, res));
            h.tvHead.setText(Fmt.dateTimeSec(e.time) + "  ·  " + e.site);
            h.tvMsg.setText(e.message);
        }

        @Override public int getItemCount() { return items.size(); }

        static class VH extends RecyclerView.ViewHolder {
            final TextView tvHead, tvMsg;
            VH(View v) {
                super(v);
                tvHead = v.findViewById(R.id.tvHead);
                tvMsg = v.findViewById(R.id.tvMsg);
            }
        }
    }
}
