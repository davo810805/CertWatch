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
import com.certwatch.net.core.AlertManager;
import com.certwatch.net.core.MonitorService;
import com.certwatch.net.core.ServiceMonitorService;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.SiteStore;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pestaña Eventos: historial compartido de SSL y servicios de red. */
public class EventsFragment extends Fragment {

    private TextView tvSummary;
    private TextView tvEmpty;
    private Adapter adapter;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup parent,
            @Nullable Bundle savedInstanceState) {

        View view = inflater.inflate(
                R.layout.fragment_events,
                parent,
                false
        );

        tvSummary = view.findViewById(R.id.tvSummary);
        tvEmpty = view.findViewById(R.id.tvEmpty);

        SwitchMaterial switchAutomatic = view.findViewById(R.id.switchAutomatic);
        switchAutomatic.setChecked(AlertManager.isAutomaticEnabled(requireContext()));
        switchAutomatic.setOnCheckedChangeListener((button, checked) ->
                AlertManager.setAutomaticEnabled(requireContext(), checked));

        view.findViewById(R.id.btnEvaluateNow).setOnClickListener(v -> {
            int count = AlertManager.evaluateNow(requireContext());
            String message = count == 0
                    ? "No se encontraron incidencias en los últimos estados registrados."
                    : "Se encontraron " + count + " incidencia(s). Consulta el historial.";
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Evaluación manual")
                    .setMessage(message)
                    .setPositiveButton("Aceptar", null)
                    .show();
            refresh();
        });

        RecyclerView recyclerView = view.findViewById(R.id.rv);

        recyclerView.setLayoutManager(
                new LinearLayoutManager(requireContext())
        );

        adapter = new Adapter();
        recyclerView.setAdapter(adapter);

        view.findViewById(R.id.btnClear).setOnClickListener(v ->
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Borrar eventos")
                        .setMessage("¿Eliminar todo el historial de eventos?")
                        .setPositiveButton("Borrar", (dialog, which) -> {
                            SiteStore.clearEvents(requireContext());
                            refresh();
                        })
                        .setNegativeButton("Cancelar", null)
                        .show()
        );

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();

        Context context = requireContext();

        ContextCompat.registerReceiver(
                context,
                receiver,
                new IntentFilter(MonitorService.ACTION_UPDATED),
                ContextCompat.RECEIVER_NOT_EXPORTED
        );

        ContextCompat.registerReceiver(
                context,
                receiver,
                new IntentFilter(ServiceMonitorService.ACTION_UPDATED),
                ContextCompat.RECEIVER_NOT_EXPORTED
        );

        refresh();
    }

    @Override
    public void onStop() {
        try {
            requireContext().unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }

        super.onStop();
    }

    private void refresh() {

        if (!isAdded() || getView() == null || adapter == null) {
            return;
        }

        List<EventItem> events = new ArrayList<>(
                SiteStore.events(requireContext())
        );

        Collections.reverse(events);

        adapter.set(events);

        tvSummary.setText(
                "Eventos registrados: " + events.size()
        );

        tvEmpty.setVisibility(
                events.isEmpty() ? View.VISIBLE : View.GONE
        );
    }

    static class Adapter extends RecyclerView.Adapter<Adapter.VH> {

        private final List<EventItem> items = new ArrayList<>();

        void set(List<EventItem> events) {
            items.clear();
            items.addAll(events);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(
                @NonNull ViewGroup parent,
                int viewType) {

            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_event, parent, false);

            return new VH(view);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {

            EventItem event = items.get(position);
            Context context = holder.itemView.getContext();

            int colorResource;

            switch (event.level) {
                case EventItem.OK:
                    colorResource = R.color.st_ok;
                    break;

                case EventItem.WARN:
                    colorResource = R.color.st_warn;
                    break;

                case EventItem.CRIT:
                    colorResource = R.color.st_bad;
                    break;

                default:
                    colorResource = R.color.st_unknown;
                    break;
            }

            holder.tvHead.setTextColor(
                    ContextCompat.getColor(context, colorResource)
            );

            holder.tvHead.setText(
                    Fmt.dateTimeSec(event.time)
                            + "  ·  "
                            + event.site
            );

            holder.tvMsg.setText(event.message);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class VH extends RecyclerView.ViewHolder {

            final TextView tvHead;
            final TextView tvMsg;

            VH(View view) {
                super(view);

                tvHead = view.findViewById(R.id.tvHead);
                tvMsg = view.findViewById(R.id.tvMsg);
            }
        }
    }
}
