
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

    private View btnEvaluateNow;
    private CharSequence originalEvaluateText;
    private boolean evaluating = false;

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

        SwitchMaterial switchAutomatic =
                view.findViewById(R.id.switchAutomatic);

        switchAutomatic.setChecked(
                AlertManager.isAutomaticEnabled(requireContext())
        );

        switchAutomatic.setOnCheckedChangeListener((button, checked) ->
                AlertManager.setAutomaticEnabled(
                        requireContext(),
                        checked
                )
        );

        /*
         * Evaluación manual real en segundo plano.
         */
        btnEvaluateNow = view.findViewById(R.id.btnEvaluateNow);

        if (btnEvaluateNow instanceof TextView) {
            originalEvaluateText =
                    ((TextView) btnEvaluateNow).getText();
        }

        btnEvaluateNow.setOnClickListener(v -> startManualEvaluation());

        RecyclerView recyclerView = view.findViewById(R.id.rv);

        recyclerView.setLayoutManager(
                new LinearLayoutManager(requireContext())
        );

        adapter = new Adapter();
        recyclerView.setAdapter(adapter);

        /*
         * Borrar historial de eventos.
         */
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

    /**
     * Inicia la evaluación real sin bloquear la pantalla.
     */
    private void startManualEvaluation() {

        if (!isAdded() || evaluating || btnEvaluateNow == null) {
            return;
        }

        evaluating = true;

        btnEvaluateNow.setEnabled(false);

        if (btnEvaluateNow instanceof TextView) {
            ((TextView) btnEvaluateNow).setText("Evaluando...");
        }

        Context appContext = requireContext().getApplicationContext();

        AlertManager.evaluateNowAsync(
                appContext,
                new AlertManager.EvaluationCallback() {

                    @Override
                    public void onComplete(
                            int findings,
                            int checkedSites,
                            int checkedServices) {

                        if (!isAdded() || getView() == null) {
                            return;
                        }

                        finishEvaluation();

                        refresh();

                        String message =
                                "Sitios web comprobados: " + checkedSites
                                + "\nServicios comprobados: " + checkedServices
                                + "\nIncidencias encontradas: " + findings;

                        if (findings == 0) {
                            message += "\n\nNo se detectaron incidencias "
                                    + "en las comprobaciones realizadas.";
                        } else {
                            message += "\n\nConsulta el historial para "
                                    + "ver el resumen de las incidencias.";
                        }

                        new MaterialAlertDialogBuilder(requireContext())
                                .setTitle("Evaluación manual completada")
                                .setMessage(message)
                                .setPositiveButton("Aceptar", null)
                                .show();
                    }

                    @Override
                    public void onError(String error) {

                        if (!isAdded() || getView() == null) {
                            return;
                        }

                        finishEvaluation();

                        new MaterialAlertDialogBuilder(requireContext())
                                .setTitle("Error de evaluación")
                                .setMessage(error)
                                .setPositiveButton("Aceptar", null)
                                .show();
                    }
                }
        );
    }

    /**
     * Restablece el botón después de finalizar el escaneo.
     */
    private void finishEvaluation() {

        evaluating = false;

        if (btnEvaluateNow != null) {
            btnEvaluateNow.setEnabled(true);

            if (btnEvaluateNow instanceof TextView
                    && originalEvaluateText != null) {

                ((TextView) btnEvaluateNow)
                        .setText(originalEvaluateText);
            }
        }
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

    @Override
    public void onDestroyView() {

        btnEvaluateNow = null;
        tvSummary = null;
        tvEmpty = null;
        adapter = null;

        super.onDestroyView();
    }

    /**
     * Actualiza el historial de eventos.
     */
    private void refresh() {

        if (!isAdded()
                || getView() == null
                || adapter == null
                || tvSummary == null
                || tvEmpty == null) {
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

    /**
     * Adaptador del historial.
     */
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
        public void onBindViewHolder(
                @NonNull VH holder,
                int position) {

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
