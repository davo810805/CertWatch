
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

/**
 * Pestaña Verificar SSL.
 *
 * Muestra una tabla con:
 * número, URL, estado, expiración, días restantes,
 * emisor y última verificación.
 */
public class VerifyFragment extends Fragment {

    private TextView tvSummary;
    private View progress;
    private Adapter adapter;

    private boolean busy;
    private boolean receiverRegistered;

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
            @Nullable Bundle savedInstanceState
    ) {
        View view = inflater.inflate(
                R.layout.fragment_verify,
                parent,
                false
        );

        tvSummary = view.findViewById(R.id.tvSummary);
        progress = view.findViewById(R.id.progress);

        RecyclerView recyclerView = view.findViewById(R.id.rv);

        recyclerView.setLayoutManager(
                new LinearLayoutManager(requireContext())
        );

        adapter = new Adapter();
        recyclerView.setAdapter(adapter);

        view.findViewById(R.id.btnVerify)
                .setOnClickListener(v -> verifyAll());

        setBusy(busy);

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();

        if (!receiverRegistered) {
            Context context = requireContext();

            ContextCompat.registerReceiver(
                    context,
                    receiver,
                    new IntentFilter(MonitorService.ACTION_UPDATED),
                    ContextCompat.RECEIVER_NOT_EXPORTED
            );

            receiverRegistered = true;
        }

        refresh();
    }

    @Override
    public void onStop() {
        if (receiverRegistered) {
            try {
                requireContext().unregisterReceiver(receiver);
            } catch (Exception ignored) {
            }

            receiverRegistered = false;
        }

        super.onStop();
    }

    @Override
    public void onDestroyView() {
        if (adapter != null) {
            adapter.set(new ArrayList<>());
        }

        adapter = null;
        tvSummary = null;
        progress = null;

        super.onDestroyView();
    }

    /**
     * Ejecuta la verificación SSL y HTTP de todos los sitios.
     */
    private void verifyAll() {
        if (busy) return;

        Context context = getContext();

        if (context == null) return;

        final Context appContext = context.getApplicationContext();

        if (SiteStore.load(appContext).isEmpty()) {
            Ui.toast(context, "No hay sitios registrados");
            return;
        }

        busy = true;
        setBusy(true);

        try {
            Bg.IO.execute(() -> {
                String failure = null;

                try {
                    CheckRunner.runAll(
                            appContext,
                            true,
                            true,
                            false,
                            null
                    );

                } catch (Exception e) {
                    failure = e.getMessage();

                    if (failure == null || failure.trim().isEmpty()) {
                        failure = e.getClass().getSimpleName();
                    }

                } finally {
                    final String error = failure;

                    Bg.MAIN.post(() -> finishVerification(error));
                }
            });

        } catch (RuntimeException e) {
            busy = false;
            setBusy(false);

            if (getContext() != null) {
                Ui.toast(
                        requireContext(),
                        "No se pudo iniciar la verificación"
                );
            }
        }
    }

    /**
     * Finaliza el proceso en el hilo principal.
     */
    private void finishVerification(String error) {
        busy = false;

        if (!isAdded() || getView() == null) return;

        setBusy(false);
        refresh();

        if (error != null && !error.isEmpty()) {
            Context context = getContext();

            if (context != null) {
                Ui.toast(
                        context,
                        "Error durante la verificación: " + error
                );
            }
        }
    }

    private void setBusy(boolean value) {
        if (progress != null) {
            progress.setVisibility(
                    value ? View.VISIBLE : View.GONE
            );
        }
    }

    /**
     * Actualiza los datos y ordena los certificados
     * colocando primero los que vencen antes.
     */
    private void refresh() {
        if (!isAdded() || getView() == null || adapter == null) {
            return;
        }

        Context context = getContext();

        if (context == null) return;

        List<SiteEntry> sites = new ArrayList<>(
                SiteStore.load(context)
        );

        Collections.sort(sites, new Comparator<SiteEntry>() {
            @Override
            public int compare(SiteEntry a, SiteEntry b) {
                if (a.hasCert != b.hasCert) {
                    return a.hasCert ? -1 : 1;
                }

                if (!a.hasCert) {
                    return 0;
                }

                return Integer.compare(
                        a.daysLeft,
                        b.daysLeft
                );
            }
        });

        adapter.set(sites);

        if (tvSummary != null) {
            tvSummary.setText(
                    "# de sitios: " + sites.size()
            );
        }
    }

    /**
     * Adaptador de la tabla de certificados.
     */
    static class Adapter extends RecyclerView.Adapter<Adapter.VH> {

        private final List<SiteEntry> items = new ArrayList<>();

        void set(List<SiteEntry> sites) {
            items.clear();

            if (sites != null) {
                items.addAll(sites);
            }

            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(
                @NonNull ViewGroup parent,
                int viewType
        ) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(
                            R.layout.item_verify_row,
                            parent,
                            false
                    );

            return new VH(view);
        }

        @Override
        public void onBindViewHolder(
                @NonNull VH holder,
                int position
        ) {
            final SiteEntry site = items.get(position);

            int color = Ui.statusColor(
                    holder.itemView.getContext(),
                    site.status
            );

            holder.c1.setText(
                    String.valueOf(position + 1)
            );

            holder.c2.setText(site.title());

            holder.c3.setText(
                    Ui.statusLabel(site.status)
            );

            holder.c3.setTextColor(color);

            holder.c4.setText(
                    site.hasCert
                            ? Fmt.day(site.notAfter)
                            : "—"
            );

            holder.c5.setText(
                    Ui.daysText(site)
            );

            holder.c5.setTextColor(color);

            holder.c6.setText(
                    site.hasCert
                            ? safe(site.issuer)
                            : "—"
            );

            holder.c7.setText(
                    Fmt.dateTime(site.lastCheck)
            );

            holder.itemView.setOnClickListener(v -> {
                String body =
                        site.details == null || site.details.isEmpty()
                                ? "Sin verificar."
                                : site.details;

                Ui.showText(
                        v.getContext(),
                        site.title(),
                        body
                );
            });
        }

        private static String safe(String value) {
            return value == null ? "" : value;
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class VH extends RecyclerView.ViewHolder {

            final TextView c1;
            final TextView c2;
            final TextView c3;
            final TextView c4;
            final TextView c5;
            final TextView c6;
            final TextView c7;

            VH(View view) {
                super(view);

                c1 = view.findViewById(R.id.c1);
                c2 = view.findViewById(R.id.c2);
                c3 = view.findViewById(R.id.c3);
                c4 = view.findViewById(R.id.c4);
                c5 = view.findViewById(R.id.c5);
                c6 = view.findViewById(R.id.c6);
                c7 = view.findViewById(R.id.c7);
            }
        }
    }
}
