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

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Módulo de servicios TCP/UDP.
 * Incluye configuración, monitoreo, estadísticas e historial.
 */
public class ServicesFragment extends Fragment {

    private LinearLayout content;
    private String section = "HOME";

    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private boolean receiverRegistered = false;
    private boolean manualChecking = false;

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
        }
    }

    // ---------------------------------------------------------
    // INICIO
    // ---------------------------------------------------------

    private void showHome() {

        heading(
                "Servicios",
                "Supervisión de puertos y servicios TCP/UDP"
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
                "Disponibilidad, verificaciones y fallos",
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

        // Exportar e importar la configuración de servicios.
        LinearLayout backupRow = horizontal();

        MaterialButton exportButton = button("Exportar respaldo");
        exportButton.setOnClickListener(v -> exportConfiguration());

        MaterialButton importButton = button("Importar respaldo");
        importButton.setOnClickListener(v -> importConfiguration());

        LinearLayout.LayoutParams exportParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );
        exportParams.setMargins(dp(2), dp(4), dp(4), dp(8));

        LinearLayout.LayoutParams importParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );
        importParams.setMargins(dp(4), dp(4), dp(2), dp(8));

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
                            entry.host + ":" + entry.port
                                    + " · " + entry.protocol,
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
