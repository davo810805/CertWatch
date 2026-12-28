
package com.certwatch.net.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.certwatch.net.R;
import com.certwatch.net.core.ServiceMonitorService;
import com.certwatch.net.core.ServiceProbe;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.ServiceBackup;
import com.certwatch.net.data.ServiceEntry;
import com.certwatch.net.data.ServiceStore;
import com.certwatch.net.data.SiteStore;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class ServicesFragment extends Fragment {

    private LinearLayout content;
    private String section = "HOME";
    private String selectedServiceName = "";

    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private boolean receiverRegistered = false;
    private volatile boolean manualChecking = false;

    private ActivityResultLauncher<String> exportBackupLauncher;
    private ActivityResultLauncher<String[]> importBackupLauncher;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        exportBackupLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                this::onBackupExportDestination
        );

        importBackupLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                this::onBackupImportSource
        );
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (isAdded()) {
                showSection();
            }
        }
    };

    @Nullable
    @Override
    public View onCreateView(
            @NonNull android.view.LayoutInflater inflater,
            @Nullable ViewGroup parent,
            @Nullable Bundle state) {

        ScrollView scroll = new ScrollView(requireContext());

        content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);

        int padding = dp(14);
        content.setPadding(padding, padding, padding, padding);

        scroll.addView(
                content,
                new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        showSection();

        return scroll;
    }

    @Override
    public void onStart() {
        super.onStart();

        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                    requireContext(),
                    receiver,
                    new IntentFilter(
                            ServiceMonitorService.ACTION_UPDATED
                    ),
                    ContextCompat.RECEIVER_NOT_EXPORTED
            );

            receiverRegistered = true;
        }

        showSection();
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

    private void showSection() {

        if (content == null || !isAdded()) {
            return;
        }

        content.removeAllViews();

        if ("HOME".equals(section)) {
            showHome();

        } else if ("CONFIG".equals(section)) {
            showConfig();

        } else if ("MONITOR".equals(section)) {
            showMonitor();

        } else if ("STATS".equals(section)) {
            showStats();

        } else if ("EVENTS".equals(section)) {
            showEvents();

        } else if ("SERVICE_EVENTS".equals(section)) {
            showServiceEvents();
        }
    }

    // ---------------------------------------------------------
    // INICIO
    // ---------------------------------------------------------

    private void showHome() {

        heading(
                "Servicios",
                "Supervisión de puertos TCP/UDP/HTTP/HTTPS e ICMP (ping)"
        );

        List<ServiceEntry> entries =
                ServiceStore.load(requireContext());

        int up = 0;
        int down = 0;
        int uncertain = 0;

        for (ServiceEntry entry : entries) {
            if (entry.status == ServiceEntry.UP) {
                up++;
            } else if (entry.status == ServiceEntry.DOWN) {
                down++;
            } else {
                uncertain++;
            }
        }

        card(
                "Resumen actual",
                entries.size() + " servicios configurados\n"
                        + up + " arriba · "
                        + down + " caídos · "
                        + uncertain + " sin confirmar"
        );

        action(
                "Configuración de servicio",
                "Agregar, editar y administrar servicios",
                "CONFIG"
        );

        action(
                "Monitoreo de servicios",
                "Consultar estados y tiempos de respuesta",
                "MONITOR"
        );

        action(
                "Estadísticas",
                "Disponibilidad, tiempos, caídas y recuperaciones",
                "STATS"
        );

        action(
                "Eventos y alertas",
                "Historial de cambios de estado",
                "EVENTS"
        );

        card(
                "Monitoreo automático",
                stateLabel(ServiceStore.state(requireContext()))
        );

        buttons(
                new String[]{"Iniciar", "Pausar", "Detener"},
                new Runnable[]{
                        this::startMonitoring,
                        () -> {
                            ServiceMonitorService.send(
                                    requireContext(),
                                    ServiceMonitorService.ACTION_PAUSE
                            );
                            toast("Monitoreo pausado");
                        },
                        () -> {
                            ServiceMonitorService.send(
                                    requireContext(),
                                    ServiceMonitorService.ACTION_STOP
                            );
                            toast("Monitoreo detenido");
                        }
                }
        );
    }

    private void startMonitoring() {

        if (manualChecking) {
            toast("Espera a que termine la comprobación manual");
            return;
        }

        if (ServiceStore.load(requireContext()).isEmpty()) {
            toast("Agrega al menos un servicio");
            return;
        }

        ServiceMonitorService.send(
                requireContext(),
                ServiceMonitorService.ACTION_START
        );

        toast("Monitoreo iniciado");
    }

    // ---------------------------------------------------------
    // CONFIGURACIÓN
    // ---------------------------------------------------------

    private void showConfig() {

        toolbarBack("Configuración de servicios", "HOME");

        MaterialButton add = button("＋ Agregar servicio");
        add.setOnClickListener(v -> editService(null));
        content.addView(add);

        MaterialButton interval = button(
                "Intervalo de verificación: "
                        + ServiceStore.intervalSeconds(requireContext())
                        + " segundos"
        );

        interval.setOnClickListener(v -> chooseInterval());
        content.addView(interval);

        LinearLayout backupRow = horizontal();

        MaterialButton exportButton = button("Exportar");
        exportButton.setIcon(ContextCompat.getDrawable(
                requireContext(), R.drawable.ic_export_config
        ));
        exportButton.setIconSize(dp(20));
        exportButton.setIconPadding(dp(8));
        exportButton.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        exportButton.setOnClickListener(v -> exportConfiguration());

        MaterialButton importButton = button("Importar");
        importButton.setIcon(ContextCompat.getDrawable(
                requireContext(), R.drawable.ic_import_config
        ));
        importButton.setIconSize(dp(20));
        importButton.setIconPadding(dp(8));
        importButton.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        importButton.setOnClickListener(v -> importConfiguration());

        LinearLayout.LayoutParams exportParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );
        exportParams.setMargins(dp(2), dp(4), dp(2), dp(8));

        LinearLayout.LayoutParams importParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );
        importParams.setMargins(dp(2), dp(4), dp(2), dp(8));

        backupRow.addView(exportButton, exportParams);
        backupRow.addView(importButton, importParams);
        content.addView(backupRow);

        List<ServiceEntry> entries =
                ServiceStore.load(requireContext());

        for (ServiceEntry entry : entries) {

            MaterialCardView card = cardView();

            LinearLayout box = vertical();
            box.setPadding(dp(12), dp(10), dp(12), dp(10));

            box.addView(text(entry.name, 16, true));

            box.addView(
                    text(
                            endpointText(entry),
                            13,
                            false
                    )
            );

            buttonsInto(
                    box,
                    new String[]{"Editar", "Eliminar"},
                    new Runnable[]{
                            () -> editService(entry),
                            () -> confirmDelete(entry)
                    }
            );

            card.addView(box);
            content.addView(card);
        }

        if (entries.isEmpty()) {
            content.addView(
                    text(
                            "Todavía no hay servicios configurados.",
                            14,
                            false
                    )
            );
        }
    }

    // ---------------------------------------------------------
    // RESPALDO COMPLETO
    // ---------------------------------------------------------

    private void exportConfiguration() {

        if (ServiceStore.load(requireContext()).isEmpty()) {
            toast("No hay servicios para exportar");
            return;
        }

        if (exportBackupLauncher != null) {
            exportBackupLauncher.launch("CertWatch_servicios.json");
        }
    }

    private void onBackupExportDestination(@Nullable Uri destination) {

        if (destination == null || !isAdded()) {
            return;
        }

        try {
            JSONObject config = ServiceStore.exportFullConfig(
                    requireContext()
            );

            JSONArray services = config.getJSONArray("services");
            int interval = config.getInt("interval_seconds");

            ServiceBackup.exportServices(
                    requireContext(),
                    destination,
                    services,
                    interval
            );

            toast("Respaldo completo exportado correctamente");

        } catch (IOException | JSONException | RuntimeException e) {
            toast("No se pudo exportar el respaldo: " + safeError(e));
        }
    }

    private void importConfiguration() {

        if (importBackupLauncher != null) {
            importBackupLauncher.launch(new String[]{
                    "application/json",
                    "text/json",
                    "application/octet-stream"
            });
        }
    }

    private void onBackupImportSource(@Nullable Uri source) {

        if (source == null || !isAdded()) {
            return;
        }

        try {
            JSONObject backup = ServiceBackup.importBackup(
                    requireContext(),
                    source
            );

            JSONArray services = backup.getJSONArray("services");
            int interval = backup.getInt("interval_seconds");

            int added = ServiceStore.importConfig(
                    requireContext(),
                    services
            );

            ServiceStore.importInterval(
                    requireContext(),
                    interval
            );

            ServiceMonitorService.send(
                    requireContext(),
                    ServiceMonitorService.ACTION_STOP
            );

            ServiceStore.setState(
                    requireContext(),
                    "STOPPED"
            );

            String message = "Intervalo restaurado: "
                    + interval + " segundos.\n";

            message += added == 1
                    ? "Se agregó 1 servicio nuevo."
                    : "Se agregaron " + added + " servicios nuevos.";

            if (added == 0) {
                message += "\nLos servicios ya existían o no eran válidos.";
            }

            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Respaldo importado")
                    .setMessage(message)
                    .setPositiveButton("Aceptar", (dialog, which) -> {
                        section = "CONFIG";
                        showSection();
                    })
                    .show();

        } catch (IOException | JSONException | RuntimeException e) {
            toast("No se pudo importar el respaldo: " + safeError(e));
        }
    }

    private String safeError(Exception error) {
        String message = error.getMessage();

        return message == null || message.trim().isEmpty()
                ? "archivo no válido"
                : message;
    }

    // ---------------------------------------------------------
    // ADMINISTRACIÓN DE SERVICIOS
    // ---------------------------------------------------------

    private void confirmDelete(ServiceEntry entry) {

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Eliminar servicio")
                .setMessage(
                        "¿Deseas eliminar el servicio "
                                + entry.name + "?"
                )
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Eliminar", (dialog, which) -> {

                    boolean removed = ServiceStore.remove(
                            requireContext(),
                            entry.id
                    );

                    toast(
                            removed
                                    ? "Servicio eliminado"
                                    : "No se pudo eliminar el servicio"
                    );

                    showSection();
                })
                .show();
    }

    private void editService(@Nullable ServiceEntry old) {

        Context context = requireContext();

        LinearLayout form = vertical();
        form.setPadding(dp(8), dp(4), dp(8), 0);

        EditText name = input(
                context,
                "Nombre del servicio",
                InputType.TYPE_CLASS_TEXT
        );

        EditText host = input(
                context,
                "Dirección IP o nombre DNS",
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_URI
        );

        EditText port = input(
                context,
                "Puertos: 80,443,8000-8010",
                InputType.TYPE_CLASS_TEXT
        );

        Spinner protocol = new Spinner(context);

        String[] protocols = {
                ServiceEntry.TCP,
                ServiceEntry.UDP,
                ServiceEntry.HTTP,
                ServiceEntry.HTTPS,
                ServiceEntry.ICMP
        };

        protocol.setAdapter(
                new ArrayAdapter<>(
                        context,
                        android.R.layout.simple_spinner_dropdown_item,
                        protocols
                )
        );

        if (old != null) {
            name.setText(old.name);
            host.setText(old.host);
            port.setText(ServiceEntry.ICMP.equals(old.protocol)
                    ? "" : String.valueOf(old.port));

            int selectedProtocol = 0;
            for (int i = 0; i < protocols.length; i++) {
                if (protocols[i].equals(old.protocol)) {
                    selectedProtocol = i;
                    break;
                }
            }
            protocol.setSelection(selectedProtocol);
        }

        port.setEnabled(! (old != null
                && ServiceEntry.ICMP.equals(old.protocol)));
        port.setHint("Puertos: 80,443,8000-8010");

        protocol.setOnItemSelectedListener(
                new android.widget.AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(
                            android.widget.AdapterView<?> parent,
                            View view,
                            int position,
                            long id
                    ) {
                        boolean needsPort = !ServiceEntry.ICMP.equals(
                                protocols[position]
                        );
                        port.setEnabled(needsPort);
                        port.setHint(needsPort
                                ? "Puertos: 80,443,8000-8010"
                                : "ICMP no necesita puerto");
                        if (!needsPort) {
                            port.setText("");
                        } else if (port.getText().toString().trim().isEmpty()
                                && old != null && old.port > 0) {
                            port.setText(String.valueOf(old.port));
                        }
                    }

                    @Override
                    public void onNothingSelected(
                            android.widget.AdapterView<?> parent
                    ) {
                    }
                }
        );

        form.addView(name);
        form.addView(host);
        form.addView(text("Protocolo", 13, true));
        form.addView(protocol);
        form.addView(text("Puerto(s)", 13, true));
        form.addView(port);
        form.addView(text(
                "Ejemplos: 80,443 · 21,22,80,443 · 1-80 · 80,443,8000-8010",
                11,
                false
        ));

        new MaterialAlertDialogBuilder(context)
                .setTitle(old == null
                        ? "Agregar servicio"
                        : "Editar servicio")
                .setView(form)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", (dialog, which) -> {

                    String serviceName = name.getText().toString().trim();
                    String serviceHost = host.getText().toString().trim();
                    String selectedProtocol = protocol.getSelectedItem().toString();

                    if (serviceName.isEmpty() || serviceHost.isEmpty()) {
                        toast("Completa el nombre y la dirección del servicio");
                        return;
                    }

                    List<Integer> ports;
                    if (ServiceEntry.ICMP.equals(selectedProtocol)) {
                        ports = new java.util.ArrayList<>();
                        ports.add(0);
                    } else {
                        try {
                            ports = parsePortExpression(
                                    port.getText().toString()
                            );
                        } catch (IllegalArgumentException ex) {
                            toast(ex.getMessage());
                            return;
                        }
                    }

                    if (old == null) {
                        int added = 0;
                        for (Integer portNumber : ports) {
                            ServiceEntry entry = new ServiceEntry(
                                    UUID.randomUUID().toString(),
                                    serviceName,
                                    serviceHost,
                                    portNumber,
                                    selectedProtocol
                            );
                            if (ServiceStore.add(context, entry)) {
                                added++;
                            }
                        }

                        if (added == 0) {
                            toast("Los servicios ya existen o los datos no son válidos");
                            return;
                        }

                        toast(added == 1
                                ? "Servicio agregado"
                                : added + " comprobaciones agregadas");

                    } else {
                        int firstPort = ports.get(0);
                        ServiceEntry edited = new ServiceEntry(
                                old.id,
                                serviceName,
                                serviceHost,
                                firstPort,
                                selectedProtocol
                        );

                        if (!ServiceStore.update(context, edited)) {
                            toast("No se pudo actualizar. Comprueba que no exista otro servicio igual.");
                            return;
                        }

                        int added = 0;
                        for (int i = 1; i < ports.size(); i++) {
                            ServiceEntry extra = new ServiceEntry(
                                    UUID.randomUUID().toString(),
                                    serviceName,
                                    serviceHost,
                                    ports.get(i),
                                    selectedProtocol
                            );
                            if (ServiceStore.add(context, extra)) {
                                added++;
                            }
                        }

                        toast(added > 0
                                ? "Servicio actualizado y " + added + " puertos adicionales agregados"
                                : "Servicio actualizado");
                    }

                    showSection();
                })
                .show();
    }

    /**
     * Convierte listas y rangos de puertos en puertos individuales.
     * Se limita a 512 puertos por servicio para evitar configuraciones
     * accidentales que saturen el ciclo de supervisión.
     */
    private List<Integer> parsePortExpression(String expression) {
        if (expression == null || expression.trim().isEmpty()) {
            throw new IllegalArgumentException("Introduce al menos un puerto");
        }

        java.util.LinkedHashSet<Integer> result =
                new java.util.LinkedHashSet<>();

        String[] parts = expression.trim().split(",");
        for (String raw : parts) {
            String part = raw.trim();
            if (part.isEmpty()) {
                throw new IllegalArgumentException("La lista de puertos contiene un elemento vacío");
            }

            int dash = part.indexOf('-');
            try {
                if (dash >= 0) {
                    if (dash != part.lastIndexOf('-')) {
                        throw new IllegalArgumentException("Rango inválido: " + part);
                    }
                    int from = Integer.parseInt(part.substring(0, dash).trim());
                    int to = Integer.parseInt(part.substring(dash + 1).trim());
                    if (from < 1 || to > 65535 || from > to) {
                        throw new IllegalArgumentException("Rango inválido: " + part);
                    }
                    if (to - from + 1 > 512 || result.size() + (to - from + 1) > 512) {
                        throw new IllegalArgumentException("Máximo 512 puertos por servicio");
                    }
                    for (int value = from; value <= to; value++) {
                        result.add(value);
                    }
                } else {
                    int value = Integer.parseInt(part);
                    if (value < 1 || value > 65535) {
                        throw new IllegalArgumentException("Puerto fuera del rango 1-65535: " + part);
                    }
                    result.add(value);
                }
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Puerto o rango inválido: " + part);
            }
            if (result.size() > 512) {
                throw new IllegalArgumentException("Máximo 512 puertos por servicio");
            }
        }

        return new java.util.ArrayList<>(result);
    }

    private String endpointText(ServiceEntry entry) {
        return ServiceEntry.ICMP.equals(entry.protocol)
                ? entry.host + " · ICMP (sin puerto)"
                : entry.host + ":" + entry.port + " · " + entry.protocol;
    }

    private void chooseInterval() {

        String[] values = {
                "15 segundos",
                "30 segundos",
                "60 segundos",
                "2 minutos",
                "5 minutos",
                "10 minutos",
                "30 minutos",
                "60 minutos"
        };

        int[] seconds = {
                15, 30, 60, 120, 300, 600, 1800, 3600
        };

        int current = ServiceStore.intervalSeconds(
                requireContext()
        );

        int selected = 2;

        for (int i = 0; i < seconds.length; i++) {
            if (seconds[i] == current) {
                selected = i;
                break;
            }
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Intervalo de verificación")
                .setSingleChoiceItems(
                        values,
                        selected,
                        (dialog, which) -> {

                            ServiceStore.setIntervalSeconds(
                                    requireContext(),
                                    seconds[which]
                            );

                            if ("RUNNING".equals(
                                    ServiceStore.state(requireContext())
                            )) {
                                ServiceMonitorService.send(
                                        requireContext(),
                                        ServiceMonitorService.ACTION_INTERVAL_CHANGED
                                );
                            }

                            dialog.dismiss();
                            showSection();
                        }
                )
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------------------------------------------------------
    // MONITOREO
    // ---------------------------------------------------------

    private void showMonitor() {

        toolbarBack("Monitoreo de servicios", "HOME");

        List<ServiceEntry> entries =
                ServiceStore.load(requireContext());

        int up = 0;
        int down = 0;
        int uncertain = 0;

        for (ServiceEntry entry : entries) {

            if (entry.status == ServiceEntry.UP) {
                up++;

            } else if (entry.status == ServiceEntry.DOWN) {
                down++;

            } else {
                uncertain++;
            }
        }

        card(
                "Estado general",
                "🟢 " + up + " arriba\n"
                        + "🔴 " + down + " caídos\n"
                        + "⚪ " + uncertain + " sin confirmar\n\n"
                        + "Monitoreo: "
                        + stateLabel(ServiceStore.state(requireContext()))
        );

        buttons(
                new String[]{"Verificar ahora", "Iniciar"},
                new Runnable[]{
                        this::checkAll,
                        this::startMonitoring
                }
        );

        buttons(
                new String[]{"Pausar", "Detener"},
                new Runnable[]{
                        () -> {
                            ServiceMonitorService.send(
                                    requireContext(),
                                    ServiceMonitorService.ACTION_PAUSE
                            );
                            toast("Monitoreo pausado");
                        },
                        () -> {
                            ServiceMonitorService.send(
                                    requireContext(),
                                    ServiceMonitorService.ACTION_STOP
                            );
                            toast("Monitoreo detenido");
                        }
                }
        );

        for (ServiceEntry entry : entries) {

            MaterialCardView card = cardView();

            LinearLayout box = vertical();
            box.setPadding(dp(12), dp(10), dp(12), dp(10));

            LinearLayout row = horizontal();

            TextView lamp = text(
                    lamp(entry.status),
                    26,
                    true
            );

            lamp.setTextColor(statusColor(entry.status));
            row.addView(lamp);

            LinearLayout info = vertical();
            info.setPadding(dp(10), 0, 0, 0);

            info.addView(text(entry.name, 15, true));

            info.addView(
                    text(
                            endpointText(entry),
                            13,
                            false
                    )
            );

            String latency = entry.responseMs >= 0
                    ? entry.responseMs + " ms"
                    : "—";

            info.addView(
                    text(
                            statusText(entry.status) + " · " + latency,
                            13,
                            true
                    )
            );

            // Código HTTP/HTTPS, cuando existe.
            if (entry.isWebProtocol() && entry.httpCode > 0) {
                info.addView(
                        text(
                                "HTTP " + entry.httpCode,
                                12,
                                true
                        )
                );
            }

            info.addView(
                    text(
                            entry.lastCheck > 0
                                    ? "Última comprobación: "
                                    + DateFormat.getDateTimeInstance()
                                    .format(new Date(entry.lastCheck))
                                    : "Sin comprobar",
                            11,
                            false
                    )
            );

            row.addView(
                    info,
                    new LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1
                    )
            );

            box.addView(row);

            double availability = entry.getAvailabilityPercent();

            String availabilityText = availability >= 0
                    ? String.format(
                            Locale.getDefault(),
                            "%.2f%%",
                            availability
                    )
                    : "Sin datos suficientes";

            box.addView(
                    text(
                            "Disponibilidad: " + availabilityText
                                    + "\nTiempo arriba: "
                                    + formatDuration(entry.getUptimeMs())
                                    + "\nTiempo caído: "
                                    + formatDuration(entry.getDowntimeMs())
                                    + "\nCaídas: " + entry.outages
                                    + " · Recuperaciones: " + entry.recoveries,
                            12,
                            false
                    )
            );

            MaterialButton history = button("Ver historial");
            history.setOnClickListener(v -> {
                selectedServiceName = entry.name;
                section = "SERVICE_EVENTS";
                showSection();
            });

            box.addView(history);

            card.addView(box);
            content.addView(card);
        }

        if (entries.isEmpty()) {
            content.addView(
                    text(
                            "Configura servicios para comenzar el monitoreo.",
                            14,
                            false
                    )
            );
        }
    }

    private void checkAll() {

        Context context = requireContext().getApplicationContext();

        if (manualChecking) {
            toast("Ya hay una comprobación manual en ejecución");
            return;
        }

        String state = ServiceStore.state(context);

        if ("RUNNING".equals(state)) {
            toast("El monitoreo automático ya está ejecutándose");
            return;
        }

        List<ServiceEntry> entries = ServiceStore.load(context);

        if (entries.isEmpty()) {
            toast("No hay servicios configurados");
            return;
        }

        manualChecking = true;
        toast("Comprobando servicios...");

        new Thread(() -> {

            try {

                for (ServiceEntry snapshot : entries) {

                    try {

                        ServiceProbe.Result result =
                                ServiceProbe.check(snapshot, 5000);

                        if (result == null) {
                            continue;
                        }

                        // Recupera el registro más reciente.
                        List<ServiceEntry> currentEntries =
                                ServiceStore.load(context);

                        ServiceEntry entry = null;

                        for (ServiceEntry current : currentEntries) {
                            if (current.id.equals(snapshot.id)) {
                                entry = current;
                                break;
                            }
                        }

                        if (entry == null) {
                            continue;
                        }

                        int previousStatus = entry.status;

                        long checkedAt = System.currentTimeMillis();

                        // Guarda el resultado manual sin alterar
                        // las estadísticas del monitoreo automático.
                        entry.recordManualCheck(
                                result.status,
                                result.elapsed,
                                checkedAt,
                                result.httpCode
                        );

                        boolean saved = ServiceStore.updateResult(
                                context,
                                entry
                        );

                        if (saved && previousStatus != result.status) {

                            if (result.status == ServiceEntry.INCONCLUSIVE
                                    && previousStatus == ServiceEntry.UNKNOWN) {
                                continue;
                            }

                            String level;

                            if (result.status == ServiceEntry.DOWN) {
                                level = EventItem.CRIT;

                            } else if (result.status == ServiceEntry.UP) {
                                level = EventItem.OK;

                            } else {
                                level = EventItem.WARN;
                            }

                            String message;

                            if (previousStatus == ServiceEntry.UNKNOWN) {
                                message = "Estado inicial: "
                                        + statusText(result.status);
                            } else {
                                message = "Cambio de estado: "
                                        + statusText(previousStatus)
                                        + " → " + statusText(result.status);
                            }

                            message += " · "
                                    + (ServiceEntry.ICMP.equals(entry.protocol)
                                    ? entry.host : entry.host + ":" + entry.port)
                                    + " " + entry.protocol
                                    + " · " + result.detail;

                            if (entry.isWebProtocol()
                                    && entry.httpCode > 0) {
                                message += " · HTTP " + entry.httpCode;
                            }

                            SiteStore.addEvent(
                                    context,
                                    level,
                                    "Servicio: " + entry.name,
                                    message
                            );
                        }

                    } catch (Exception serviceError) {
                        // Continúa con el siguiente servicio.
                    }
                }

            } finally {

                mainHandler.post(() -> {

                    manualChecking = false;

                    Intent update = new Intent(
                            ServiceMonitorService.ACTION_UPDATED
                    );
                    update.setPackage(context.getPackageName());
                    context.sendBroadcast(update);

                    if (isAdded()) {
                        toast("Comprobación finalizada");
                        showSection();
                    }
                });

            }

        }, "CertWatch-ManualCheck").start();
    }

    // ---------------------------------------------------------
    // ESTADÍSTICAS
    // ---------------------------------------------------------

    private void showStats() {

        toolbarBack("Estadísticas", "HOME");

        List<ServiceEntry> entries =
                ServiceStore.load(requireContext());

        int up = 0;
        int down = 0;
        int unknown = 0;
        int checks = 0;
        int failures = 0;
        int outages = 0;
        int recoveries = 0;

        long totalUptime = 0;
        long totalDowntime = 0;

        for (ServiceEntry entry : entries) {

            if (entry.status == ServiceEntry.UP) {
                up++;

            } else if (entry.status == ServiceEntry.DOWN) {
                down++;

            } else {
                unknown++;
            }

            checks += entry.checks;
            failures += entry.failures;

            outages += entry.outages;
            recoveries += entry.recoveries;

            totalUptime += entry.getUptimeMs();
            totalDowntime += entry.getDowntimeMs();
        }

        long confirmedTime = totalUptime + totalDowntime;

        String availability = confirmedTime > 0
                ? String.format(
                        Locale.getDefault(),
                        "%.2f%%",
                        totalUptime * 100.0 / confirmedTime
                )
                : "—";

        card(
                "Disponibilidad global",
                availability
                        + "\nServicios configurados: " + entries.size()
                        + "\nArriba: " + up
                        + " · Caídos: " + down
                        + "\nSin confirmar: " + unknown
        );

        card(
                "Tiempo acumulado",
                "Tiempo arriba: " + formatDuration(totalUptime)
                        + "\nTiempo caído: " + formatDuration(totalDowntime)
        );

        card(
                "Actividad general",
                "Comprobaciones realizadas: " + checks
                        + "\nFallos detectados: " + failures
                        + "\nCaídas registradas: " + outages
                        + "\nRecuperaciones: " + recoveries
        );

        for (ServiceEntry entry : entries) {

            double serviceAvailability =
                    entry.getAvailabilityPercent();

            String percentage = serviceAvailability >= 0
                    ? String.format(
                            Locale.getDefault(),
                            "%.2f%%",
                            serviceAvailability
                    )
                    : "Sin datos suficientes";

            String details =
                    "Dirección: " + (ServiceEntry.ICMP.equals(entry.protocol)
                            ? entry.host : entry.host + ":" + entry.port)
                            + "\nProtocolo: " + entry.protocol
                            + "\nEstado actual: " + statusText(entry.status);

            if (entry.isWebProtocol() && entry.httpCode > 0) {
                details += "\nCódigo HTTP: " + entry.httpCode;
            }

            details += "\nDisponibilidad: " + percentage
                    + "\nTiempo arriba: "
                    + formatDuration(entry.getUptimeMs())
                    + "\nTiempo caído: "
                    + formatDuration(entry.getDowntimeMs())
                    + "\nComprobaciones: " + entry.checks
                    + "\nFallos: " + entry.failures
                    + "\nCaídas: " + entry.outages
                    + "\nRecuperaciones: " + entry.recoveries;

            card(entry.name, details);
        }

        if (entries.isEmpty()) {
            content.addView(
                    text(
                            "No hay servicios configurados para calcular estadísticas.",
                            14,
                            false
                    )
            );
        }
    }

    // ---------------------------------------------------------
    // EVENTOS GENERALES
    // ---------------------------------------------------------

    private void showEvents() {

        toolbarBack("Eventos de servicios", "HOME");

        List<EventItem> events =
                SiteStore.events(requireContext());

        int shown = 0;

        for (int i = events.size() - 1; i >= 0; i--) {

            EventItem event = events.get(i);

            if (event.site != null
                    && event.site.startsWith("Servicio:")) {

                card(
                        DateFormat.getDateTimeInstance().format(
                                new Date(event.time)
                        ) + " · " + event.site,
                        event.message
                );

                shown++;
            }
        }

        if (shown == 0) {
            content.addView(
                    text(
                            "Todavía no hay cambios de estado registrados. "
                                    + "Inicia el monitoreo para comenzar.",
                            14,
                            false
                    )
            );
        }
    }

    // ---------------------------------------------------------
    // HISTORIAL INDIVIDUAL
    // ---------------------------------------------------------

    private void showServiceEvents() {

        toolbarBack(
                "Historial: " + selectedServiceName,
                "MONITOR"
        );

        List<EventItem> events =
                SiteStore.events(requireContext());

        int shown = 0;

        String expectedSite = "Servicio: " + selectedServiceName;

        for (int i = events.size() - 1; i >= 0; i--) {

            EventItem event = events.get(i);

            if (event.site != null
                    && event.site.equals(expectedSite)) {

                card(
                        DateFormat.getDateTimeInstance().format(
                                new Date(event.time)
                        ) + " · " + event.site,
                        event.message
                );

                shown++;
            }
        }

        if (shown == 0) {
            content.addView(
                    text(
                            "Todavía no hay eventos registrados para este servicio.",
                            14,
                            false
                    )
            );
        }
    }

    // ---------------------------------------------------------
    // COMPONENTES DE INTERFAZ
    // ---------------------------------------------------------

    private void heading(String title, String subtitle) {
        content.addView(text(title, 22, true));
        content.addView(text(subtitle, 13, false));
    }

    private void toolbarBack(String title, String target) {

        MaterialButton back = button("‹  " + title);

        back.setOnClickListener(v -> {
            section = target;
            showSection();
        });

        content.addView(back);
    }

    private void action(
            String title,
            String description,
            String target) {

        MaterialCardView card = cardView();

        LinearLayout box = vertical();
        box.setPadding(dp(14), dp(12), dp(14), dp(12));

        box.addView(text(title + "   ›", 17, true));
        box.addView(text(description, 12, false));

        card.addView(box);

        card.setOnClickListener(v -> {
            section = target;
            showSection();
        });

        content.addView(card);
    }

    private void card(String title, String body) {

        MaterialCardView card = cardView();

        LinearLayout box = vertical();
        box.setPadding(dp(14), dp(12), dp(14), dp(12));

        box.addView(text(title, 16, true));
        box.addView(text(body, 14, false));

        card.addView(box);
        content.addView(card);
    }

    private MaterialCardView cardView() {

        MaterialCardView card =
                new MaterialCardView(requireContext());

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        params.bottomMargin = dp(10);

        card.setLayoutParams(params);
        card.setRadius(dp(12));
        card.setCardElevation(dp(2));

        return card;
    }

    private void buttons(
            String[] labels,
            Runnable[] actions) {

        LinearLayout row = horizontal();

        for (int i = 0; i < labels.length; i++) {

            final Runnable action = actions[i];

            MaterialButton button = button(labels[i]);

            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1
                    );

            params.setMargins(dp(2), dp(4), dp(2), dp(8));

            row.addView(button, params);
            button.setOnClickListener(v -> action.run());
        }

        content.addView(row);
    }

    private void buttonsInto(
            LinearLayout parent,
            String[] labels,
            Runnable[] actions) {

        LinearLayout row = horizontal();

        for (int i = 0; i < labels.length; i++) {

            final Runnable action = actions[i];

            MaterialButton button = button(labels[i]);

            row.addView(
                    button,
                    new LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1
                    )
            );

            button.setOnClickListener(v -> action.run());
        }

        parent.addView(row);
    }

    private MaterialButton button(String label) {

        MaterialButton button =
                new MaterialButton(requireContext());

        button.setText(label);

        return button;
    }

    private LinearLayout vertical() {

        LinearLayout layout =
                new LinearLayout(requireContext());

        layout.setOrientation(LinearLayout.VERTICAL);

        return layout;
    }

    private LinearLayout horizontal() {

        LinearLayout layout =
                new LinearLayout(requireContext());

        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);

        return layout;
    }

    private TextView text(
            String value,
            int size,
            boolean bold) {

        TextView view =
                new TextView(requireContext());

        view.setText(value);
        view.setTextSize(size);

        if (bold) {
            view.setTypeface(null, 1);
        }

        view.setPadding(0, dp(3), 0, dp(3));

        return view;
    }

    private EditText input(
            Context context,
            String hint,
            int inputType) {

        EditText edit = new EditText(context);

        edit.setSingleLine(true);
        edit.setHint(hint);
        edit.setInputType(inputType);

        return edit;
    }

    // ---------------------------------------------------------
    // FORMATO DE TIEMPOS
    // ---------------------------------------------------------

    private String formatDuration(long milliseconds) {

        if (milliseconds < 0) {
            milliseconds = 0;
        }

        long totalSeconds = milliseconds / 1000;

        long days = totalSeconds / 86400;
        long hours = (totalSeconds % 86400) / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;

        if (days > 0) {
            return days + " d " + hours + " h " + minutes + " min";
        }

        if (hours > 0) {
            return hours + " h " + minutes + " min";
        }

        if (minutes > 0) {
            return minutes + " min " + seconds + " s";
        }

        return seconds + " s";
    }

    // ---------------------------------------------------------
    // ESTADOS Y UTILIDADES
    // ---------------------------------------------------------

    private int dp(int value) {

        return (int) (
                value * getResources()
                        .getDisplayMetrics().density + 0.5f
        );
    }

    private int statusColor(int status) {

        int color;

        if (status == ServiceEntry.UP) {
            color = R.color.st_ok;

        } else if (status == ServiceEntry.DOWN) {
            color = R.color.st_bad;

        } else if (status == ServiceEntry.INCONCLUSIVE) {
            color = R.color.st_warn;

        } else {
            color = R.color.st_unknown;
        }

        return ContextCompat.getColor(requireContext(), color);
    }

    private String lamp(int status) {
        return status == ServiceEntry.UNKNOWN ? "○" : "●";
    }

    private String statusText(int status) {

        if (status == ServiceEntry.UP) {
            return "ARRIBA";
        }

        if (status == ServiceEntry.DOWN) {
            return "CAÍDO";
        }

        if (status == ServiceEntry.INCONCLUSIVE) {
            return "INCONCLUSO";
        }

        return "SIN COMPROBAR";
    }

    private String stateLabel(String state) {

        if ("RUNNING".equals(state)) {
            return "En ejecución";
        }

        if ("PAUSED".equals(state)) {
            return "Pausado";
        }

        return "Detenido";
    }

    private void toast(String message) {

        if (!isAdded()) {
            return;
        }

        Toast.makeText(
                requireContext(),
                message,
                Toast.LENGTH_SHORT
        ).show();
    }
}
