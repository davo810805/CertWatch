package com.certwatch.net.ui;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.certwatch.net.Fmt;
import com.certwatch.net.Prefs;
import com.certwatch.net.R;
import com.certwatch.net.core.Bg;
import com.certwatch.net.core.CheckRunner;
import com.certwatch.net.core.MonitorService;
import com.certwatch.net.data.SiteEntry;
import com.certwatch.net.data.SiteStore;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Pestaña 1: gestión de URLs, control de monitoreo, configuración y estadísticas. */
public class MonitorFragment extends Fragment {

    private static final int[] INTERVALS = {1, 5, 15, 30, 60, 180, 360, 720, 1440};

    private TextView tvState, tvNext, tvStats, tvEmpty;
    private Spinner spInterval;
    private TextInputEditText etTimeout, etWarn, etCrit;
    private MaterialSwitch swDark;
    private View progress;
    private RecyclerView rv;
    private SiteAdapter adapter;
    private boolean busy;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { refresh(); }
    };

    private final ActivityResultLauncher<String> importLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::onImport);
    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"), this::onExport);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle b) {
        View v = inflater.inflate(R.layout.fragment_monitor, container, false);
        tvState = v.findViewById(R.id.tvState);
        tvNext = v.findViewById(R.id.tvNext);
        tvStats = v.findViewById(R.id.tvStats);
        tvEmpty = v.findViewById(R.id.tvEmpty);
        spInterval = v.findViewById(R.id.spInterval);
        etTimeout = v.findViewById(R.id.etTimeout);
        etWarn = v.findViewById(R.id.etWarn);
        etCrit = v.findViewById(R.id.etCrit);
        swDark = v.findViewById(R.id.swDark);
        progress = v.findViewById(R.id.progress);
        rv = v.findViewById(R.id.rvSites);

        List<String> labels = new ArrayList<>();
        for (int m : INTERVALS) labels.add(MonitorService.describeInterval(m));
        spInterval.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels));

        Context c = requireContext();
        int cur = Prefs.intervalMin(c);
        for (int i = 0; i < INTERVALS.length; i++) if (INTERVALS[i] == cur) spInterval.setSelection(i);
        etTimeout.setText(String.valueOf(Prefs.timeoutSec(c)));
        etWarn.setText(String.valueOf(Prefs.warnDays(c)));
        etCrit.setText(String.valueOf(Prefs.critDays(c)));
        swDark.setChecked(isDarkNow());
        swDark.setOnCheckedChangeListener((btn, checked) -> {
            if (!btn.isPressed()) return;
            int mode = checked ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO;
            Prefs.setNightMode(requireContext(), mode);
            AppCompatDelegate.setDefaultNightMode(mode);
        });

        adapter = new SiteAdapter(new SiteAdapter.Listener() {
            @Override public void onCheck(SiteEntry s) { checkOne(s); }
            @Override public void onEdit(SiteEntry s) { showSiteDialog(s); }
            @Override public void onDelete(SiteEntry s) { confirmDelete(s); }
        });
        rv.setLayoutManager(new LinearLayoutManager(c));
        rv.setAdapter(adapter);

        v.findViewById(R.id.btnStart).setOnClickListener(x -> startMonitor());
        v.findViewById(R.id.btnPause).setOnClickListener(x -> {
            if (Prefs.STATE_STOPPED.equals(Prefs.state(requireContext()))) { Ui.toast(requireContext(), "El monitoreo no está activo"); return; }
            MonitorService.send(requireContext(), MonitorService.ACTION_PAUSE);
        });
        v.findViewById(R.id.btnStop).setOnClickListener(x -> {
            if (Prefs.STATE_STOPPED.equals(Prefs.state(requireContext()))) { Ui.toast(requireContext(), "El monitoreo ya está detenido"); return; }
            MonitorService.send(requireContext(), MonitorService.ACTION_STOP);
        });
        v.findViewById(R.id.btnCheckAll).setOnClickListener(x -> runAll(true, false));
        v.findViewById(R.id.btnSslAll).setOnClickListener(x -> runAll(false, true));
        v.findViewById(R.id.btnApply).setOnClickListener(x -> applySettings());
        v.findViewById(R.id.btnAdd).setOnClickListener(x -> showSiteDialog(null));
        v.findViewById(R.id.btnImport).setOnClickListener(x -> importLauncher.launch("*/*"));
        v.findViewById(R.id.btnExport).setOnClickListener(x -> {
            if (SiteStore.load(requireContext()).isEmpty()) { Ui.toast(requireContext(), "No hay URLs para exportar"); return; }
            exportLauncher.launch("certwatch_urls.txt");
        });
        return v;
    }

    private boolean isDarkNow() {
        int mode = Prefs.nightMode(requireContext());
        if (mode == AppCompatDelegate.MODE_NIGHT_YES) return true;
        if (mode == AppCompatDelegate.MODE_NIGHT_NO) return false;
        int ui = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return ui == Configuration.UI_MODE_NIGHT_YES;
    }

    @Override
    public void onStart() {
        super.onStart();
        ContextCompat.registerReceiver(requireContext(), receiver,
                new IntentFilter(MonitorService.ACTION_UPDATED), ContextCompat.RECEIVER_NOT_EXPORTED);
        refresh();
    }

    @Override
    public void onStop() {
        super.onStop();
        try { requireContext().unregisterReceiver(receiver); } catch (Exception ignored) {}
    }

    // ---------------- Estado y estadísticas ----------------

    private void refresh() {
        if (!isAdded() || getView() == null) return;
        Context c = requireContext();
        String st = Prefs.state(c);
        String label = Prefs.STATE_RUNNING.equals(st) ? "● Monitoreo ACTIVO"
                : Prefs.STATE_PAUSED.equals(st) ? "❚❚ Monitoreo EN PAUSA" : "■ Monitoreo DETENIDO";
        tvState.setText(label);
        long next = Prefs.nextRun(c);
        long last = Prefs.lastRun(c);
        String info = "Última ejecución automática: " + Fmt.dateTime(last);
        if (Prefs.STATE_RUNNING.equals(st) && next > 0) info += "  ·  Próxima: " + Fmt.dateTime(next);
        tvNext.setText(info);

        List<SiteEntry> list = SiteStore.load(c);
        adapter.setItems(list);
        tvEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);

        int ok = 0, warn = 0, crit = 0, bad = 0, unk = 0, up = 0, down = 0, off = 0;
        SiteEntry soonest = null;
        for (SiteEntry s : list) {
            if (!s.enabled) off++;
            switch (s.status) {
                case SiteEntry.OK: ok++; break;
                case SiteEntry.WARNING: warn++; break;
                case SiteEntry.CRITICAL: crit++; break;
                case SiteEntry.EXPIRED:
                case SiteEntry.INVALID:
                case SiteEntry.ERROR: bad++; break;
                default: unk++; break;
            }
            if ("UP".equals(s.reach)) up++;
            if ("DOWN".equals(s.reach)) down++;
            if (s.hasCert && (soonest == null || s.daysLeft < soonest.daysLeft)) soonest = s;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Sitios registrados: ").append(list.size()).append("  (desactivados: ").append(off).append(")\n");
        sb.append("✔ Válidos: ").append(ok).append("   ⚠ Por vencer: ").append(warn)
                .append("   ‼ Críticos: ").append(crit).append('\n');
        sb.append("✖ Vencidos/inválidos/error: ").append(bad).append("   ? Sin verificar: ").append(unk).append('\n');
        sb.append("Disponibilidad: ").append(up).append(" en línea, ").append(down).append(" caídos\n");
        if (soonest != null) {
            sb.append("Próximo a vencer: ").append(soonest.displayUrl()).append(" → ")
                    .append(soonest.daysLeft < 0 ? "vencido hace " + (-soonest.daysLeft) + " días"
                            : soonest.daysLeft + " días (" + Fmt.day(soonest.notAfter) + ")");
        } else {
            sb.append("Próximo a vencer: —");
        }
        tvStats.setText(sb.toString());
    }

    private void setBusy(boolean b) {
        busy = b;
        if (progress != null) progress.setVisibility(b ? View.VISIBLE : View.GONE);
    }

    // ---------------- Control ----------------

    private void startMonitor() {
        Context c = requireContext();
        if (SiteStore.load(c).isEmpty()) {
            Ui.toast(c, "Agregue al menos un sitio antes de iniciar");
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            Ui.toast(c, "Sin permiso de notificaciones no recibirá alertas (actívelo en Ajustes)");
        }
        MonitorService.start(c);
    }

    private void applySettings() {
        Context c = requireContext();
        int timeout, warn, crit;
        try {
            timeout = Integer.parseInt(String.valueOf(etTimeout.getText()).trim());
            warn = Integer.parseInt(String.valueOf(etWarn.getText()).trim());
            crit = Integer.parseInt(String.valueOf(etCrit.getText()).trim());
        } catch (NumberFormatException e) {
            Ui.toast(c, "Ingrese valores numéricos válidos");
            return;
        }
        if (timeout < 2 || timeout > 120) { Ui.toast(c, "Timeout: entre 2 y 120 segundos"); return; }
        if (crit < 1 || warn < 1 || crit >= warn) { Ui.toast(c, "Debe cumplirse: 1 ≤ Crítico < Aviso"); return; }
        Prefs.setIntervalMin(c, INTERVALS[spInterval.getSelectedItemPosition()]);
        Prefs.setTimeoutSec(c, timeout);
        Prefs.setWarnDays(c, warn);
        Prefs.setCritDays(c, crit);
        if (Prefs.STATE_RUNNING.equals(Prefs.state(c))) MonitorService.send(c, MonitorService.ACTION_APPLY);
        Ui.toast(c, "Configuración aplicada");
        refresh();
    }

    private void runAll(final boolean http, final boolean ssl) {
        if (busy) return;
        final Context c = requireContext().getApplicationContext();
        if (SiteStore.load(c).isEmpty()) { Ui.toast(c, "No hay sitios registrados"); return; }
        setBusy(true);
        Bg.IO.execute(() -> {
            CheckRunner.runAll(c, http, ssl, false, null);
            Bg.MAIN.post(() -> { setBusy(false); refresh(); });
        });
    }

    private void checkOne(final SiteEntry s) {
        if (busy) return;
        final Context c = requireContext().getApplicationContext();
        setBusy(true);
        Bg.IO.execute(() -> {
            CheckRunner.runOne(c, s.id, true, true);
            Bg.MAIN.post(() -> { setBusy(false); refresh(); });
        });
    }

    // ---------------- Agregar / editar / eliminar ----------------

    private void showSiteDialog(@Nullable final SiteEntry existing) {
        final Context c = requireContext();
        View v = LayoutInflater.from(c).inflate(R.layout.dialog_site, null);
        final TextInputEditText etUrl = v.findViewById(R.id.etUrl);
        final TextInputEditText etName = v.findViewById(R.id.etName);
        final MaterialSwitch swEnabled = v.findViewById(R.id.swEnabled);
        if (existing != null) {
            etUrl.setText(existing.displayUrl());
            etName.setText(existing.name);
            swEnabled.setChecked(existing.enabled);
        }
        final androidx.appcompat.app.AlertDialog d = new MaterialAlertDialogBuilder(c)
                .setTitle(existing == null ? "Agregar URL" : "Editar URL")
                .setView(v)
                .setPositiveButton("Guardar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        d.setOnShowListener(di -> d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(x -> {
            SiteEntry parsed = SiteEntry.parse(String.valueOf(etUrl.getText()));
            if (parsed == null) { etUrl.setError("URL o dominio no válido"); return; }
            parsed.name = String.valueOf(etName.getText()).trim();
            parsed.enabled = swEnabled.isChecked();
            boolean ok;
            if (existing == null) {
                ok = SiteStore.add(c, parsed);
            } else {
                parsed.id = existing.id;
                ok = SiteStore.updateConfig(c, parsed);
            }
            if (!ok) { etUrl.setError("Ese sitio ya está registrado"); return; }
            d.dismiss();
            refresh();
        }));
        d.show();
    }

    private void confirmDelete(final SiteEntry s) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Eliminar sitio")
                .setMessage("¿Eliminar " + s.title() + " del monitoreo?")
                .setPositiveButton("Eliminar", (d, w) -> {
                    SiteStore.remove(requireContext(), s.id);
                    refresh();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------------- Importar / exportar ----------------

    private void onImport(final Uri uri) {
        if (uri == null) return;
        final Context c = requireContext().getApplicationContext();
        Bg.IO.execute(() -> {
            int added = 0, dup = 0, bad = 0;
            try (InputStream in = c.getContentResolver().openInputStream(uri);
                 BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                int count = 0;
                while ((line = br.readLine()) != null && count++ < 5000) {
                    if (line.length() > 0 && line.charAt(0) == '\uFEFF') line = line.substring(1);
                    String t = line.trim();
                    if (t.isEmpty() || t.startsWith("#")) continue;
                    SiteEntry e = SiteEntry.parse(t);
                    if (e == null) { bad++; continue; }
                    if (SiteStore.add(c, e)) added++; else dup++;
                }
            } catch (Exception ex) {
                final String m = "No se pudo leer el archivo: " + ex.getMessage();
                Bg.MAIN.post(() -> Ui.toast(c, m));
                return;
            }
            final String msg = "Importadas: " + added + " · duplicadas: " + dup + " · inválidas: " + bad;
            Bg.MAIN.post(() -> { Ui.toast(c, msg); refresh(); });
        });
    }

    private void onExport(final Uri uri) {
        if (uri == null) return;
        final Context c = requireContext().getApplicationContext();
        Bg.IO.execute(() -> {
            try (OutputStream out = c.getContentResolver().openOutputStream(uri)) {
                StringBuilder sb = new StringBuilder("# CertWatch - una URL por línea (formato: url[,nombre])\n");
                for (SiteEntry s : SiteStore.load(c)) {
                    sb.append(s.displayUrl());
                    if (s.name != null && !s.name.isEmpty()) sb.append(',').append(s.name.replace(',', ' '));
                    sb.append('\n');
                }
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                Bg.MAIN.post(() -> Ui.toast(c, "Exportación completada"));
            } catch (Exception ex) {
                final String m = "No se pudo exportar: " + ex.getMessage();
                Bg.MAIN.post(() -> Ui.toast(c, m));
            }
        });
    }

    // ---------------- Adaptador ----------------

    static class SiteAdapter extends RecyclerView.Adapter<SiteAdapter.VH> {
        interface Listener {
            void onCheck(SiteEntry s);
            void onEdit(SiteEntry s);
            void onDelete(SiteEntry s);
        }

        private final List<SiteEntry> items = new ArrayList<>();
        private final Listener l;

        SiteAdapter(Listener l) { this.l = l; }

        void setItems(List<SiteEntry> n) {
            items.clear();
            items.addAll(n);
            notifyDataSetChanged();
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_site, p, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            final SiteEntry s = items.get(pos);
            Context c = h.itemView.getContext();
            h.tvUrl.setText(s.title());
            StringBuilder info = new StringBuilder(Ui.statusLabel(s.status));
            if (s.hasCert) info.append(" · ").append(Ui.daysText(s)).append(s.daysLeft >= 0 ? " días" : "");
            if (!s.enabled) info.append(" · desactivado");
            if ("DOWN".equals(s.reach)) info.append(" · sitio caído");
            else if ("UP".equals(s.reach)) info.append(" · en línea");
            h.tvInfo.setText(info.toString());
            h.ivStatus.setColorFilter(Ui.statusColor(c, s.enabled ? s.status : "UNKNOWN"));
            h.btnSsl.setOnClickListener(v -> l.onCheck(s));
            h.btnEdit.setOnClickListener(v -> l.onEdit(s));
            h.btnDelete.setOnClickListener(v -> l.onDelete(s));
        }

        @Override public int getItemCount() { return items.size(); }

        static class VH extends RecyclerView.ViewHolder {
            final TextView tvUrl, tvInfo;
            final ImageView ivStatus;
            final ImageButton btnSsl, btnEdit, btnDelete;

            VH(View v) {
                super(v);
                tvUrl = v.findViewById(R.id.tvUrl);
                tvInfo = v.findViewById(R.id.tvInfo);
                ivStatus = v.findViewById(R.id.ivStatus);
                btnSsl = v.findViewById(R.id.btnSsl);
                btnEdit = v.findViewById(R.id.btnEdit);
                btnDelete = v.findViewById(R.id.btnDelete);
            }
        }
    }
}
