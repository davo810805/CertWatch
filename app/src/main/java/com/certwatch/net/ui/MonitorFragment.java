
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
import com.certwatch.net.ProxySettings;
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
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Pestaña de monitoreo SSL.
 * Gestión de sitios, controles, configuración y estadísticas.
 */
public class MonitorFragment extends Fragment {

    private static final int[] INTERVALS = {
            1, 5, 15, 30, 60, 180, 360, 720, 1440
    };

    private TextView tvState;
    private TextView tvNext;
    private TextView tvStats;
    private TextView tvEmpty;

    private Spinner spInterval;

    private TextInputEditText etTimeout;
    private TextInputEditText etWarn;
    private TextInputEditText etCrit;

    private MaterialSwitch swDark;

    private View progress;
    private RecyclerView rv;

    private SiteAdapter adapter;

    /*
     * Indica si existe una comprobación manual en curso.
     * Se conserva aunque la vista del fragmento se destruya.
     */
    private volatile boolean busy = false;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    private final ActivityResultLauncher<String> importLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.GetContent(),
                    this::onImport
            );

    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("text/plain"),
                    this::onExport
            );

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {

        View v = inflater.inflate(
                R.layout.fragment_monitor,
                container,
                false
        );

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

        Context c = requireContext();

        configureInterval(c);
        configureSettings(c);
        v.findViewById(R.id.btnProxyCertificates).setOnClickListener(
                button -> ProxyConfigDialog.show(requireContext(), ProxySettings.PROFILE_CERTS)
        );
        configureSiteList(c);
        configureButtons(v);

        setBusy(busy);
        refresh();

        return v;
    }

    private void configureInterval(Context c) {

        List<String> labels = new ArrayList<>();

        for (int minutes : INTERVALS) {
            labels.add(MonitorService.describeInterval(minutes));
        }

        ArrayAdapter<String> intervalAdapter = new ArrayAdapter<>(
                c,
                android.R.layout.simple_spinner_dropdown_item,
                labels
        );

        spInterval.setAdapter(intervalAdapter);

        int current = Prefs.intervalMin(c);

        int selected = 4;

        for (int i = 0; i < INTERVALS.length; i++) {
            if (INTERVALS[i] == current) {
                selected = i;
                break;
            }
        }

        spInterval.setSelection(selected);
    }

    private void configureSettings(Context c) {

        etTimeout.setText(String.valueOf(Prefs.timeoutSec(c)));
        etWarn.setText(String.valueOf(Prefs.warnDays(c)));
        etCrit.setText(String.valueOf(Prefs.critDays(c)));

        swDark.setChecked(isDarkNow());

        swDark.setOnCheckedChangeListener((button, checked) -> {

            int mode = checked
                    ? AppCompatDelegate.MODE_NIGHT_YES
                    : AppCompatDelegate.MODE_NIGHT_NO;

            Context context = getContext();

            if (context == null) {
                return;
            }

            Prefs.setNightMode(context, mode);
            AppCompatDelegate.setDefaultNightMode(mode);
        });
    }

    private void configureSiteList(Context c) {

        adapter = new SiteAdapter(new SiteAdapter.Listener() {

            @Override
            public void onCheck(SiteEntry site) {
                checkOne(site);
            }

            @Override
            public void onEdit(SiteEntry site) {
                showSiteDialog(site);
            }

            @Override
            public void onDelete(SiteEntry site) {
                confirmDelete(site);
            }
        });

        rv.setLayoutManager(new LinearLayoutManager(c));
        rv.setAdapter(adapter);
    }

    private void configureButtons(View v) {

        v.findViewById(R.id.btnStart).setOnClickListener(x -> startMonitor());

        v.findViewById(R.id.btnPause).setOnClickListener(x -> {

            Context c = getContext();

            if (c == null) {
                return;
            }

            if (Prefs.STATE_STOPPED.equals(Prefs.state(c))) {
                Ui.toast(c, "El monitoreo no está activo");
                return;
            }

            MonitorService.send(c, MonitorService.ACTION_PAUSE);
        });

        v.findViewById(R.id.btnStop).setOnClickListener(x -> {

            Context c = getContext();

            if (c == null) {
                return;
            }

            if (Prefs.STATE_STOPPED.equals(Prefs.state(c))) {
                Ui.toast(c, "El monitoreo ya está detenido");
                return;
            }

            MonitorService.send(c, MonitorService.ACTION_STOP);
        });

        v.findViewById(R.id.btnCheckAll)
                .setOnClickListener(x -> runAll(true, false));

        v.findViewById(R.id.btnSslAll)
                .setOnClickListener(x -> runAll(false, true));

        v.findViewById(R.id.btnApply)
                .setOnClickListener(x -> applySettings());

        v.findViewById(R.id.btnAdd)
                .setOnClickListener(x -> showSiteDialog(null));

        v.findViewById(R.id.btnImport)
                .setOnClickListener(x -> importLauncher.launch("*/*"));

        v.findViewById(R.id.btnExport).setOnClickListener(x -> {

            Context c = getContext();

            if (c == null) {
                return;
            }

            if (SiteStore.load(c).isEmpty()) {
                Ui.toast(c, "No hay URLs para exportar");
                return;
            }

            exportLauncher.launch("certwatch_urls.txt");
        });
    }

    private boolean isDarkNow() {

        Context c = getContext();

        if (c == null) {
            return false;
        }

        int mode = Prefs.nightMode(c);

        if (mode == AppCompatDelegate.MODE_NIGHT_YES) {
            return true;
        }

        if (mode == AppCompatDelegate.MODE_NIGHT_NO) {
            return false;
        }

        int ui = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;

        return ui == Configuration.UI_MODE_NIGHT_YES;
    }

    @Override
    public void onStart() {
        super.onStart();

        Context c = getContext();

        if (c == null) {
            return;
        }

        ContextCompat.registerReceiver(
                c,
                receiver,
                new IntentFilter(MonitorService.ACTION_UPDATED),
                ContextCompat.RECEIVER_NOT_EXPORTED
        );

        refresh();
    }

    @Override
    public void onStop() {
        try {
            Context c = getContext();

            if (c != null) {
                c.unregisterReceiver(receiver);
            }

        } catch (IllegalArgumentException ignored) {
        }

        super.onStop();
    }

    @Override
    public void onDestroyView() {

        if (rv != null) {
            rv.setAdapter(null);
            rv.setLayoutManager(null);
        }

        adapter = null;

        tvState = null;
        tvNext = null;
        tvStats = null;
        tvEmpty = null;

        spInterval = null;

        etTimeout = null;
        etWarn = null;
        etCrit = null;

        swDark = null;

        progress = null;
        rv = null;

        super.onDestroyView();
    }

    // -------------------------------------------------
    // Estado y estadísticas
    // -------------------------------------------------

    private void refresh() {

        if (!isAdded() || getView() == null || adapter == null) {
            return;
        }

        Context c = getContext();

        if (c == null) {
            return;
        }

        String state = Prefs.state(c);

        String label;

        if (Prefs.STATE_RUNNING.equals(state)) {
            label = "● Monitoreo ACTIVO";
        } else if (Prefs.STATE_PAUSED.equals(state)) {
            label = "❚❚ Monitoreo EN PAUSA";
        } else {
            label = "■ Monitoreo DETENIDO";
        }

        tvState.setText(label);

        long next = Prefs.nextRun(c);
        long last = Prefs.lastRun(c);

        String info = "Última ejecución automática: "
                + Fmt.dateTime(last);

        if (Prefs.STATE_RUNNING.equals(state) && next > 0) {
            info += "  ·  Próxima: " + Fmt.dateTime(next);
        }

        tvNext.setText(info);

        List<SiteEntry> list = SiteStore.load(c);

        adapter.setItems(list);

        tvEmpty.setVisibility(
                list.isEmpty() ? View.VISIBLE : View.GONE
        );

        int ok = 0;
        int warn = 0;
        int crit = 0;
        int bad = 0;
        int unknown = 0;

        int up = 0;
        int down = 0;
        int disabled = 0;

        SiteEntry soonest = null;

        for (SiteEntry site : list) {

            if (!site.enabled) {
                disabled++;
            }

            switch (site.status) {

                case SiteEntry.OK:
                    ok++;
                    break;

                case SiteEntry.WARNING:
                    warn++;
                    break;

                case SiteEntry.CRITICAL:
                    crit++;
                    break;

                case SiteEntry.EXPIRED:
                case SiteEntry.INVALID:
                case SiteEntry.ERROR:
                    bad++;
                    break;

                default:
                    unknown++;
                    break;
            }

            if ("UP".equals(site.reach)) {
                up++;
            }

            if ("DOWN".equals(site.reach)) {
                down++;
            }

            if (site.hasCert
                    && (soonest == null
                    || site.daysLeft < soonest.daysLeft)) {

                soonest = site;
            }
        }

        StringBuilder sb = new StringBuilder();

        sb.append("Sitios registrados: ")
                .append(list.size())
                .append("  (desactivados: ")
                .append(disabled)
                .append(")\n");

        sb.append("✔ Válidos: ")
                .append(ok)
                .append("   ⚠ Por vencer: ")
                .append(warn)
                .append("   ‼ Críticos: ")
                .append(crit)
                .append('\n');

        sb.append("✖ Vencidos/inválidos/error: ")
                .append(bad)
                .append("   ? Sin verificar: ")
                .append(unknown)
                .append('\n');

        sb.append("Disponibilidad: ")
                .append(up)
                .append(" en línea, ")
                .append(down)
                .append(" caídos\n");

        if (soonest != null) {

            sb.append("Próximo a vencer: ")
                    .append(soonest.displayUrl())
                    .append(" → ");

            if (soonest.daysLeft < 0) {

                sb.append("vencido hace ")
                        .append(-soonest.daysLeft)
                        .append(" días");

            } else {

                sb.append(soonest.daysLeft)
                        .append(" días (")
                        .append(Fmt.day(soonest.notAfter))
                        .append(")");
            }

        } else {

            sb.append("Próximo a vencer: —");
        }

        tvStats.setText(sb.toString());
    }

    private void setBusy(boolean value) {

        busy = value;

        if (progress != null) {
            progress.setVisibility(
                    value ? View.VISIBLE : View.GONE
            );
        }
    }

    // -------------------------------------------------
    // Control del monitoreo
    // -------------------------------------------------

    private void startMonitor() {

        Context c = getContext();

        if (c == null) {
            return;
        }

        if (SiteStore.load(c).isEmpty()) {
            Ui.toast(c, "Agregue al menos un sitio antes de iniciar");
            return;
        }

        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(
                c,
                Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_GRANTED) {

            Ui.toast(
                    c,
                    "Sin permiso de notificaciones no recibirá alertas (actívelo en Ajustes)"
            );
        }

        MonitorService.start(c);
    }

    private void applySettings() {

        Context c = getContext();

        if (c == null) {
            return;
        }

        if (etTimeout == null || etWarn == null
                || etCrit == null || spInterval == null) {
            return;
        }

        int timeout;
        int warn;
        int crit;

        try {

            timeout = Integer.parseInt(
                    String.valueOf(etTimeout.getText()).trim()
            );

            warn = Integer.parseInt(
                    String.valueOf(etWarn.getText()).trim()
            );

            crit = Integer.parseInt(
                    String.valueOf(etCrit.getText()).trim()
            );

        } catch (NumberFormatException e) {

            Ui.toast(c, "Ingrese valores numéricos válidos");
            return;
        }

        if (timeout < 2 || timeout > 120) {
            Ui.toast(c, "Timeout: entre 2 y 120 segundos");
            return;
        }

        if (crit < 1 || warn < 1 || crit >= warn) {
            Ui.toast(c, "Debe cumplirse: 1 ≤ Crítico < Aviso");
            return;
        }

        int position = spInterval.getSelectedItemPosition();

        if (position < 0 || position >= INTERVALS.length) {
            Ui.toast(c, "Seleccione un intervalo válido");
            return;
        }

        Prefs.setIntervalMin(c, INTERVALS[position]);
        Prefs.setTimeoutSec(c, timeout);
        Prefs.setWarnDays(c, warn);
        Prefs.setCritDays(c, crit);

        if (Prefs.STATE_RUNNING.equals(Prefs.state(c))) {
            MonitorService.send(c, MonitorService.ACTION_APPLY);
        }

        Ui.toast(c, "Configuración aplicada");

        refresh();
    }

    // -------------------------------------------------
    // Comprobaciones manuales
    // -------------------------------------------------

    private void runAll(final boolean http, final boolean ssl) {

        if (busy) {
            return;
        }

        Context current = getContext();

        if (current == null) {
            return;
        }

        final Context c = current.getApplicationContext();

        if (SiteStore.load(c).isEmpty()) {
            Ui.toast(current, "No hay sitios registrados");
            return;
        }

        setBusy(true);

        Bg.IO.execute(() -> {

            String error = null;

            try {

                CheckRunner.runAll(c, http, ssl, false, null);

            } catch (Exception e) {

                error = e.getMessage();

            } finally {

                final String resultError = error;

                Bg.MAIN.post(() -> {

                    setBusy(false);

                    if (!isAdded() || getView() == null) {
                        return;
                    }

                    if (resultError != null) {
                        Context context = getContext();

                        if (context != null) {
                            Ui.toast(
                                    context,
                                    "Error durante la verificación: "
                                            + resultError
                            );
                        }
                    }

                    refresh();
                });
            }
        });
    }

    private void checkOne(final SiteEntry site) {

        if (busy || site == null) {
            return;
        }

        Context current = getContext();

        if (current == null) {
            return;
        }

        final Context c = current.getApplicationContext();

        setBusy(true);

        Bg.IO.execute(() -> {

            String error = null;

            try {

                CheckRunner.runOne(c, site.id, true, true);

            } catch (Exception e) {

                error = e.getMessage();

            } finally {

                final String resultError = error;

                Bg.MAIN.post(() -> {

                    setBusy(false);

                    if (!isAdded() || getView() == null) {
                        return;
                    }

                    if (resultError != null) {

                        Context context = getContext();

                        if (context != null) {
                            Ui.toast(
                                    context,
                                    "Error al verificar el sitio: "
                                            + resultError
                            );
                        }
                    }

                    refresh();
                });
            }
        });
    }

    // -------------------------------------------------
    // Agregar, editar y eliminar sitios
    // -------------------------------------------------

    private void showSiteDialog(@Nullable final SiteEntry existing) {

        Context c = getContext();

        if (c == null) {
            return;
        }

        View v = LayoutInflater.from(c)
                .inflate(R.layout.dialog_site, null);

        final TextInputEditText etUrl =
                v.findViewById(R.id.etUrl);

        final TextInputEditText etName =
                v.findViewById(R.id.etName);

        final MaterialSwitch swEnabled =
                v.findViewById(R.id.swEnabled);

        if (existing != null) {

            etUrl.setText(existing.displayUrl());
            etName.setText(existing.name);
            swEnabled.setChecked(existing.enabled);
        }

        final androidx.appcompat.app.AlertDialog dialog =
                new MaterialAlertDialogBuilder(c)
                        .setTitle(
                                existing == null
                                        ? "Agregar URL"
                                        : "Editar URL"
                        )
                        .setView(v)
                        .setPositiveButton("Guardar", null)
                        .setNegativeButton("Cancelar", null)
                        .create();

        dialog.setOnShowListener(di -> {

            dialog.getButton(
                    androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE
            ).setOnClickListener(x -> {

                SiteEntry parsed = SiteEntry.parse(
                        String.valueOf(etUrl.getText())
                );

                if (parsed == null) {
                    etUrl.setError("URL o dominio no válido");
                    return;
                }

                parsed.name = String.valueOf(
                        etName.getText()
                ).trim();

                parsed.enabled = swEnabled.isChecked();

                boolean success;

                if (existing == null) {

                    success = SiteStore.add(c, parsed);

                } else {

                    parsed.id = existing.id;

                    success = SiteStore.updateConfig(c, parsed);
                }

                if (!success) {
                    etUrl.setError("Ese sitio ya está registrado");
                    return;
                }

                dialog.dismiss();

                refresh();
            });
        });

        dialog.show();
    }

    private void confirmDelete(final SiteEntry site) {

        Context c = getContext();

        if (c == null || site == null) {
            return;
        }

        new MaterialAlertDialogBuilder(c)
                .setTitle("Eliminar sitio")
                .setMessage(
                        "¿Eliminar " + site.title()
                                + " del monitoreo?"
                )
                .setPositiveButton("Eliminar", (dialog, which) -> {

                    Context context = getContext();

                    if (context == null) {
                        return;
                    }

                    SiteStore.remove(context, site.id);

                    refresh();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // -------------------------------------------------
    // Importar sitios
    // -------------------------------------------------

    private void onImport(final Uri uri) {

        if (uri == null) {
            return;
        }

        Context current = getContext();

        if (current == null) {
            return;
        }

        final Context c = current.getApplicationContext();

        Bg.IO.execute(() -> {

            int added = 0;
            int duplicates = 0;
            int invalid = 0;

            try {

                InputStream input =
                        c.getContentResolver().openInputStream(uri);

                if (input == null) {
                    throw new IOException("No se pudo abrir el archivo");
                }

                try (InputStream in = input;
                     BufferedReader reader = new BufferedReader(
                             new InputStreamReader(
                                     in,
                                     StandardCharsets.UTF_8
                             )
                     )) {

                    String line;
                    int count = 0;

                    while ((line = reader.readLine()) != null
                            && count++ < 5000) {

                        if (line.length() > 0
                                && line.charAt(0) == '\uFEFF') {

                            line = line.substring(1);
                        }

                        String value = line.trim();

                        if (value.isEmpty() || value.startsWith("#")) {
                            continue;
                        }

                        SiteEntry entry = SiteEntry.parse(value);

                        if (entry == null) {
                            invalid++;
                            continue;
                        }

                        if (SiteStore.add(c, entry)) {
                            added++;
                        } else {
                            duplicates++;
                        }
                    }
                }

            } catch (Exception e) {

                final String message =
                        "No se pudo leer el archivo: "
                                + e.getMessage();

                Bg.MAIN.post(() -> Ui.toast(c, message));

                return;
            }

            final String message =
                    "Importadas: " + added
                            + " · duplicadas: " + duplicates
                            + " · inválidas: " + invalid;

            Bg.MAIN.post(() -> {

                Ui.toast(c, message);

                refresh();
            });
        });
    }

    // -------------------------------------------------
    // Exportar sitios
    // -------------------------------------------------

    private void onExport(final Uri uri) {

        if (uri == null) {
            return;
        }

        Context current = getContext();

        if (current == null) {
            return;
        }

        final Context c = current.getApplicationContext();

        Bg.IO.execute(() -> {

            try {

                OutputStream output =
                        c.getContentResolver().openOutputStream(uri);

                if (output == null) {
                    throw new IOException("No se pudo crear el archivo");
                }

                try (OutputStream out = output) {

                    StringBuilder sb = new StringBuilder();

                    sb.append(
                            "# CertWatch - una URL por línea "
                                    + "(formato: url[,nombre])\n"
                    );

                    for (SiteEntry site : SiteStore.load(c)) {

                        sb.append(site.displayUrl());

                        if (site.name != null
                                && !site.name.isEmpty()) {

                            sb.append(',')
                                    .append(
                                            site.name.replace(',', ' ')
                                    );
                        }

                        sb.append('\n');
                    }

                    out.write(
                            sb.toString().getBytes(StandardCharsets.UTF_8)
                    );

                    out.flush();
                }

                Bg.MAIN.post(() ->
                        Ui.toast(c, "Exportación completada")
                );

            } catch (Exception e) {

                final String message =
                        "No se pudo exportar: "
                                + e.getMessage();

                Bg.MAIN.post(() ->
                        Ui.toast(c, message)
                );
            }
        });
    }

    // -------------------------------------------------
    // Adaptador de sitios
    // -------------------------------------------------

    static class SiteAdapter
            extends RecyclerView.Adapter<SiteAdapter.VH> {

        interface Listener {

            void onCheck(SiteEntry site);

            void onEdit(SiteEntry site);

            void onDelete(SiteEntry site);
        }

        private final List<SiteEntry> items =
                new ArrayList<>();

        private final Listener listener;

        SiteAdapter(Listener listener) {
            this.listener = listener;
        }

        void setItems(List<SiteEntry> newItems) {

            items.clear();

            if (newItems != null) {
                items.addAll(newItems);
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
                    .inflate(R.layout.item_site, parent, false);

            return new VH(view);
        }

        @Override
        public void onBindViewHolder(
                @NonNull VH holder,
                int position
        ) {

            final SiteEntry site = items.get(position);

            Context c = holder.itemView.getContext();

            holder.tvUrl.setText(site.title());

            StringBuilder info = new StringBuilder(
                    Ui.statusLabel(site.status)
            );

            if (site.hasCert) {

                info.append(" · ")
                        .append(Ui.daysText(site));

                if (site.daysLeft >= 0) {
                    info.append(" días");
                }
            }

            if (!site.enabled) {
                info.append(" · desactivado");
            }

            if ("DOWN".equals(site.reach)) {

                info.append(" · sitio caído");

            } else if ("UP".equals(site.reach)) {

                info.append(" · en línea");
            }

            holder.tvInfo.setText(info.toString());

            holder.ivStatus.setColorFilter(
                    Ui.statusColor(
                            c,
                            site.enabled
                                    ? site.status
                                    : "UNKNOWN"
                    )
            );

            holder.btnSsl.setOnClickListener(v ->
                    listener.onCheck(site)
            );

            holder.btnEdit.setOnClickListener(v ->
                    listener.onEdit(site)
            );

            holder.btnDelete.setOnClickListener(v ->
                    listener.onDelete(site)
            );
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class VH extends RecyclerView.ViewHolder {

            final TextView tvUrl;
            final TextView tvInfo;

            final ImageView ivStatus;

            final ImageButton btnSsl;
            final ImageButton btnEdit;
            final ImageButton btnDelete;

            VH(View view) {

                super(view);

                tvUrl = view.findViewById(R.id.tvUrl);
                tvInfo = view.findViewById(R.id.tvInfo);

                ivStatus = view.findViewById(R.id.ivStatus);

                btnSsl = view.findViewById(R.id.btnSsl);
                btnEdit = view.findViewById(R.id.btnEdit);
                btnDelete = view.findViewById(R.id.btnDelete);
            }
        }
    }
}
