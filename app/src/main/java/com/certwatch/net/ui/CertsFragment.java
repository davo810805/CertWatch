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

/** Pestaña "Certificados SSL": un certificado por sitio, con detalle completo al tocarlo. */
public class CertsFragment extends Fragment {
    private TextView tvSummary, tvEmpty;
    private View progress;
    private Adapter adapter;
    private boolean busy;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refresh(); }
    };

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_list, parent, false);
        tvSummary = v.findViewById(R.id.tvSummary);
        tvEmpty = v.findViewById(R.id.tvEmpty);
        progress = v.findViewById(R.id.progress);
        RecyclerView rv = v.findViewById(R.id.rv);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new Adapter(s -> {
            String body = s.details == null || s.details.isEmpty()
                    ? "Este sitio aún no se ha verificado. Use «SSL All» para leer su certificado." : s.details;
            Ui.showText(requireContext(), s.title(), body);
        });
        rv.setAdapter(adapter);

        v.findViewById(R.id.btnA).setOnClickListener(x -> {
            StringBuilder sb = new StringBuilder();
            for (SiteEntry s : SiteStore.load(requireContext())) {
                sb.append("████ ").append(s.title()).append(" ████\n");
                sb.append(s.details == null || s.details.isEmpty() ? "(sin verificar)\n" : s.details).append("\n\n");
            }
            if (sb.length() == 0) { Ui.toast(requireContext(), "No hay sitios registrados"); return; }
            Ui.showText(requireContext(), "Todos los certificados", sb.toString());
        });
        v.findViewById(R.id.btnB).setOnClickListener(x -> sslAll());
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

    private void sslAll() {
        if (busy) return;
        final Context c = requireContext().getApplicationContext();
        if (SiteStore.load(c).isEmpty()) { Ui.toast(c, "No hay sitios registrados"); return; }
        busy = true;
        progress.setVisibility(View.VISIBLE);
        Bg.IO.execute(() -> {
            CheckRunner.runAll(c, false, true, false, null);
            Bg.MAIN.post(() -> {
                busy = false;
                if (progress != null) progress.setVisibility(View.GONE);
                refresh();
            });
        });
    }

    private void refresh() {
        if (!isAdded() || getView() == null) return;
        List<SiteEntry> l = SiteStore.load(requireContext());
        adapter.set(l);
        int withCert = 0;
        for (SiteEntry s : l) if (s.hasCert) withCert++;
        tvSummary.setText("Certificados leídos: " + withCert + " de " + l.size() + " sitios");
        tvEmpty.setVisibility(l.isEmpty() ? View.VISIBLE : View.GONE);
        tvEmpty.setText("No hay sitios. Agréguelos en la pestaña Monitoreo.");
    }

    static class Adapter extends RecyclerView.Adapter<Adapter.VH> {
        interface Click { void on(SiteEntry s); }
        private final List<SiteEntry> items = new ArrayList<>();
        private final Click click;

        Adapter(Click c) { click = c; }

        void set(List<SiteEntry> l) { items.clear(); items.addAll(l); notifyDataSetChanged(); }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_cert, p, false));
        }

        @Override public void onBindViewHolder(@NonNull VH h, int i) {
            final SiteEntry s = items.get(i);
            int color = Ui.statusColor(h.itemView.getContext(), s.status);
            h.tvHost.setText(s.title());
            h.ivStatus.setColorFilter(color);
            h.tvDays.setTextColor(color);
            h.tvDays.setText(s.hasCert ? (s.daysLeft < 0 ? "Vencido" : s.daysLeft + " días") : Ui.statusLabel(s.status));
            StringBuilder b = new StringBuilder();
            if (s.hasCert) {
                b.append("Sujeto: ").append(s.subject).append('\n');
                b.append("Emisor: ").append(s.issuer).append('\n');
                b.append("Válido: ").append(Fmt.day(s.notBefore)).append(" → ").append(Fmt.day(s.notAfter)).append('\n');
                b.append("Estado: ").append(Ui.statusLabel(s.status));
                if (!s.error.isEmpty()) b.append(" — ").append(s.error);
            } else {
                b.append(s.error.isEmpty() ? "Sin verificar" : s.error);
            }
            h.tvBody.setText(b.toString());
            h.itemView.setOnClickListener(v -> click.on(s));
        }

        @Override public int getItemCount() { return items.size(); }

        static class VH extends RecyclerView.ViewHolder {
            final TextView tvHost, tvDays, tvBody;
            final ImageView ivStatus;
            VH(View v) {
                super(v);
                tvHost = v.findViewById(R.id.tvHost);
                tvDays = v.findViewById(R.id.tvDays);
                tvBody = v.findViewById(R.id.tvBody);
                ivStatus = v.findViewById(R.id.ivStatus);
            }
        }
    }
}
