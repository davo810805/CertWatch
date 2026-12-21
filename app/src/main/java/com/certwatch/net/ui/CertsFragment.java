
package com.certwatch.net.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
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
import java.util.List;

/**
 * Pestaña Certificados SSL.
 * Muestra un certificado por sitio y permite consultar sus detalles.
 */
public class CertsFragment extends Fragment {

    private TextView tvSummary;
    private TextView tvEmpty;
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
        View view = inflater.inflate(R.layout.fragment_list, parent, false);

        tvSummary = view.findViewById(R.id.tvSummary);
        tvEmpty = view.findViewById(R.id.tvEmpty);
        progress = view.findViewById(R.id.progress);

        RecyclerView recyclerView = view.findViewById(R.id.rv);
        recyclerView.setLayoutManager(
                new LinearLayoutManager(requireContext())
        );

        adapter = new Adapter(site -> {
            Context context = getContext();

            if (context == null) return;

            String body = site.details == null || site.details.isEmpty()
                    ? "Este sitio aún no se ha verificado. Use «SSL All» para leer su certificado."
                    : site.details;

            Ui.showText(context, site.title(), body);
        });

        recyclerView.setAdapter(adapter);

        view.findViewById(R.id.btnA).setOnClickListener(v -> showAllCertificates());

        view.findViewById(R.id.btnB).setOnClickListener(v -> sslAll());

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
        tvEmpty = null;
        progress = null;

        super.onDestroyView();
    }

    /**
     * Muestra los detalles de todos los certificados.
     */
    private void showAllCertificates() {
        Context context = getContext();

        if (context == null) return;

        List<SiteEntry> sites = SiteStore.load(context);

        if (sites.isEmpty()) {
            Ui.toast(context, "No hay sitios registrados");
            return;
        }

        StringBuilder builder = new StringBuilder();

        for (SiteEntry site : sites) {
            builder.append("████ ")
                    .append(site.title())
                    .append(" ████\n");

            builder.append(
                    site.details == null || site.details.isEmpty()
                            ? "(sin verificar)\n"
                            : site.details
            );

            builder.append("\n\n");
        }

        Ui.showText(context, "Todos los certificados", builder.toString());
    }

    /**
     * Ejecuta una comprobación SSL de todos los sitios.
     */
    private void sslAll() {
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
                            false,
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

                    Bg.MAIN.post(() -> finishSslCheck(error));
                }
            });

        } catch (RuntimeException e) {
            busy = false;
            setBusy(false);

            if (getContext() != null) {
                Ui.toast(
                        requireContext(),
                        "No se pudo iniciar la comprobación"
                );
            }
        }
    }

    /**
     * Finaliza la comprobación en el hilo principal.
     */
    private void finishSslCheck(String error) {
        busy = false;

        if (!isAdded() || getView() == null) return;

        setBusy(false);
        refresh();

        if (error != null && !error.isEmpty()) {
            Context context = getContext();

            if (context != null) {
                Ui.toast(
                        context,
                        "Error durante la comprobación: " + error
                );
            }
        }
    }

    private void setBusy(boolean value) {
        if (progress != null) {
            progress.setVisibility(value ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * Actualiza la lista desde el almacenamiento.
     */
    private void refresh() {
        if (!isAdded() || getView() == null || adapter == null) {
            return;
        }

        Context context = getContext();

        if (context == null) return;

        List<SiteEntry> sites = SiteStore.load(context);

        adapter.set(sites);

        int withCert = 0;

        for (SiteEntry site : sites) {
            if (site.hasCert) {
                withCert++;
            }
        }

        if (tvSummary != null) {
            tvSummary.setText(
                    "Certificados leídos: "
                            + withCert
                            + " de "
                            + sites.size()
                            + " sitios"
            );
        }

        if (tvEmpty != null) {
            tvEmpty.setVisibility(
                    sites.isEmpty() ? View.VISIBLE : View.GONE
            );

            tvEmpty.setText(
                    "No hay sitios. Agréguelos en la pestaña Monitoreo."
            );
        }
    }

    /**
     * Adaptador de certificados.
     */
    static class Adapter extends RecyclerView.Adapter<Adapter.VH> {

        interface Click {
            void on(SiteEntry site);
        }

        private final List<SiteEntry> items = new ArrayList<>();
        private final Click click;

        Adapter(Click click) {
            this.click = click;
        }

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
                    .inflate(R.layout.item_cert, parent, false);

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

            holder.tvHost.setText(site.title());

            holder.ivStatus.setColorFilter(color);

            holder.tvDays.setTextColor(color);

            holder.tvDays.setText(
                    site.hasCert
                            ? (site.daysLeft < 0
                                ? "Vencido"
                                : site.daysLeft + " días")
                            : Ui.statusLabel(site.status)
            );

            StringBuilder builder = new StringBuilder();

            if (site.hasCert) {
                builder.append("Sujeto: ")
                        .append(safe(site.subject))
                        .append('\n');

                builder.append("Emisor: ")
                        .append(safe(site.issuer))
                        .append('\n');

                builder.append("Válido: ")
                        .append(Fmt.day(site.notBefore))
                        .append(" → ")
                        .append(Fmt.day(site.notAfter))
                        .append('\n');

                builder.append("Estado: ")
                        .append(Ui.statusLabel(site.status));

                if (site.error != null && !site.error.isEmpty()) {
                    builder.append(" — ").append(site.error);
                }

            } else {
                builder.append(
                        site.error == null || site.error.isEmpty()
                                ? "Sin verificar"
                                : site.error
                );
            }

            holder.tvBody.setText(builder.toString());

            holder.itemView.setOnClickListener(v -> {
                if (click != null) {
                    click.on(site);
                }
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

            final TextView tvHost;
            final TextView tvDays;
            final TextView tvBody;
            final ImageView ivStatus;

            VH(View view) {
                super(view);

                tvHost = view.findViewById(R.id.tvHost);
                tvDays = view.findViewById(R.id.tvDays);
                tvBody = view.findViewById(R.id.tvBody);
                ivStatus = view.findViewById(R.id.ivStatus);
            }
        }
    }
}
