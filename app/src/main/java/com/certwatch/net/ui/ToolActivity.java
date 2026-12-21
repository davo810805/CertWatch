
package com.certwatch.net.ui;

import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.certwatch.net.R;
import com.certwatch.net.core.Bg;
import com.certwatch.net.tools.Field;
import com.certwatch.net.tools.NetTool;
import com.certwatch.net.tools.Output;
import com.certwatch.net.tools.ToolRegistry;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;

/**
 * Pantalla genérica de herramientas.
 *
 * Construye el formulario, solicita permisos,
 * ejecuta las operaciones en segundo plano
 * y muestra los resultados progresivamente.
 */
public class ToolActivity extends AppCompatActivity {

    public static final String EXTRA_TOOL = "tool";

    private static final String EMPTY_RESULT =
            "Los resultados aparecerán aquí.";

    private NetTool tool;

    private final Map<String, View> inputs = new HashMap<>();

    private TextView tvOut;
    private ScrollView scroll;
    private View progress;
    private MaterialButton btnRun;

    private volatile boolean cancelled;
    private volatile boolean uiDestroyed;

    private volatile Thread workerThread;

    private boolean running;

    private final StringBuilder pending = new StringBuilder();

    private boolean flushScheduled;

    private String exportText;

    private final Runnable flushRunnable = this::flush;

    private final ActivityResultLauncher<String[]> permLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onPermissionResult
            );

    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("text/plain"),
                    this::saveExport
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        tool = ToolRegistry.byId(
                getIntent().getStringExtra(EXTRA_TOOL)
        );

        if (tool == null) {
            finish();
            return;
        }

        setContentView(R.layout.activity_tool);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);

        toolbar.setTitle(tool.title());
        toolbar.setNavigationIcon(R.drawable.ic_back);
        toolbar.setNavigationOnClickListener(v -> finish());

        ((TextView) findViewById(R.id.tvDesc))
                .setText(tool.help());

        tvOut = findViewById(R.id.tvOut);
        scroll = findViewById(R.id.scroll);
        progress = findViewById(R.id.progress);
        btnRun = findViewById(R.id.btnRun);

        LinearLayout form = findViewById(R.id.form);

        List<Field> fields = tool.fields();

        if (fields != null) {
            for (Field field : fields) {
                if (field != null) {
                    form.addView(buildField(field));
                }
            }
        }

        btnRun.setOnClickListener(v -> {
            if (running) {
                stopRun();
            } else {
                requestAndRun();
            }
        });

        findViewById(R.id.btnCopy).setOnClickListener(v ->
                copyResult(getCurrentResult())
        );

        findViewById(R.id.btnExport).setOnClickListener(v ->
                exportResult(getCurrentResult())
        );

        findViewById(R.id.btnClear).setOnClickListener(v -> {
            tvOut.setText("");

            synchronized (pending) {
                pending.setLength(0);
                flushScheduled = false;
            }

            Bg.MAIN.removeCallbacks(flushRunnable);
        });

        // El resultado se abre al tocar su área.
        // La selección de texto se reserva para la ventana completa.
        tvOut.setTextIsSelectable(false);

        scroll.setOnClickListener(v -> showFullResult());
        tvOut.setOnClickListener(v -> showFullResult());
    }

    private View buildField(Field field) {

        if (field.type == Field.SPINNER) {

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);

            TextView label = new TextView(this);

            label.setText(field.label);
            label.setPadding(
                    Ui.dp(this, 4),
                    Ui.dp(this, 8),
                    0,
                    0
            );

            Spinner spinner = new Spinner(this);

            String[] options = field.options == null
                    ? new String[0]
                    : field.options;

            spinner.setAdapter(
                    new ArrayAdapter<>(
                            this,
                            android.R.layout.simple_spinner_dropdown_item,
                            options
                    )
            );

            box.addView(label);

            box.addView(
                    spinner,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            Ui.dp(this, 48)
                    )
            );

            inputs.put(field.key, spinner);

            return box;
        }

        TextInputLayout layout = new TextInputLayout(
                this,
                null,
                com.google.android.material.R.attr.textInputOutlinedStyle
        );

        layout.setHint(field.label);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        params.topMargin = Ui.dp(this, 8);

        layout.setLayoutParams(params);

        TextInputEditText editText =
                new TextInputEditText(layout.getContext());

        editText.setInputType(
                field.type == Field.NUMBER
                        ? InputType.TYPE_CLASS_NUMBER
                        : InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_URI
        );

        editText.setSingleLine(true);

        if (field.def != null) {
            editText.setText(field.def);
        }

        layout.addView(editText);

        inputs.put(field.key, editText);

        return layout;
    }

    private Map<String, String> collect() {

        Map<String, String> values = new HashMap<>();

        for (Map.Entry<String, View> entry : inputs.entrySet()) {

            View view = entry.getValue();

            if (view instanceof Spinner) {

                Object selected =
                        ((Spinner) view).getSelectedItem();

                values.put(
                        entry.getKey(),
                        selected == null ? "" : selected.toString()
                );

            } else if (view instanceof TextInputEditText) {

                TextInputEditText editText =
                        (TextInputEditText) view;

                values.put(
                        entry.getKey(),
                        editText.getText() == null
                                ? ""
                                : editText.getText().toString().trim()
                );
            }
        }

        return values;
    }

    private void requestAndRun() {

        if (running || isFinishing() || isDestroyed()) {
            return;
        }

        Set<String> required = new LinkedHashSet<>();

        String[] permissions = tool.permissions();

        if (permissions != null) {

            for (String permission : permissions) {

                if (permission == null ||
                        permission.trim().isEmpty()) {
                    continue;
                }

                if (ContextCompat.checkSelfPermission(
                        this,
                        permission
                ) != PackageManager.PERMISSION_GRANTED) {

                    required.add(permission);
                }
            }
        }

        if (required.isEmpty()) {
            startRun();
        } else {
            permLauncher.launch(required.toArray(new String[0]));
        }
    }

    private void onPermissionResult(Map<String, Boolean> results) {

        if (isFinishing() || isDestroyed()) {
            return;
        }

        String[] permissions = tool.permissions();

        if (permissions == null || permissions.length == 0) {
            startRun();
            return;
        }

        List<String> denied = new ArrayList<>();

        for (String permission : permissions) {

            if (permission == null ||
                    permission.trim().isEmpty()) {
                continue;
            }

            boolean granted = results != null &&
                    Boolean.TRUE.equals(results.get(permission));

            if (!granted) {
                granted = ContextCompat.checkSelfPermission(
                        this,
                        permission
                ) == PackageManager.PERMISSION_GRANTED;
            }

            if (!granted) {
                denied.add(permission);
            }
        }

        if (!denied.isEmpty()) {

            Ui.toast(
                    this,
                    "No se puede ejecutar la herramienta: "
                            + "faltan permisos necesarios."
            );

            return;
        }

        startRun();
    }

    private void startRun() {

        if (running || isFinishing() || isDestroyed()) {
            return;
        }

        running = true;
        cancelled = false;

        btnRun.setEnabled(true);
        btnRun.setText("Detener");
        btnRun.setIconResource(R.drawable.ic_stop);

        progress.setVisibility(View.VISIBLE);

        final Map<String, String> input = collect();

        synchronized (pending) {
            pending.setLength(0);
            flushScheduled = false;
        }

        Bg.MAIN.removeCallbacks(flushRunnable);

        tvOut.setText("");

        final Output output = new Output() {

            @Override
            public void print(String text) {
                append(text);
            }

            @Override
            public void println(String text) {
                append(text + "\n");
            }

            @Override
            public boolean isCancelled() {
                return cancelled ||
                        Thread.currentThread().isInterrupted();
            }
        };

        try {

            Bg.IO.execute(() -> {

                workerThread = Thread.currentThread();

                try {

                    if (!output.isCancelled()) {

                        tool.run(
                                getApplicationContext(),
                                input,
                                output
                        );
                    }

                    if (output.isCancelled()) {
                        output.println("\n[Detenido por el usuario]");
                    }

                } catch (Exception e) {

                    if (output.isCancelled()) {

                        output.println("\n[Detenido por el usuario]");

                    } else {

                        String message = e.getMessage();

                        if (message == null ||
                                message.trim().isEmpty()) {
                            message = e.getClass().getSimpleName();
                        }

                        output.println(
                                "\n✖ Error ("
                                        + e.getClass().getSimpleName()
                                        + "): "
                                        + message
                        );
                    }

                } finally {

                    workerThread = null;

                    Bg.MAIN.post(() -> {

                        if (uiDestroyed ||
                                isFinishing() ||
                                isDestroyed()) {
                            return;
                        }

                        flush();

                        running = false;

                        btnRun.setEnabled(true);
                        btnRun.setText("Ejecutar");
                        btnRun.setIconResource(R.drawable.ic_play);

                        progress.setVisibility(View.GONE);
                    });
                }
            });

        } catch (RejectedExecutionException e) {

            running = false;

            btnRun.setEnabled(true);
            btnRun.setText("Ejecutar");
            btnRun.setIconResource(R.drawable.ic_play);

            progress.setVisibility(View.GONE);

            Ui.toast(
                    this,
                    "No se pudo iniciar la tarea. Inténtalo nuevamente."
            );
        }
    }

    private void stopRun() {

        if (!running) {
            return;
        }

        cancelled = true;

        btnRun.setText("Deteniendo...");
        btnRun.setEnabled(false);

        Thread worker = workerThread;

        if (worker != null) {
            worker.interrupt();
        }
    }

    private void append(String text) {

        if (uiDestroyed || text == null || text.isEmpty()) {
            return;
        }

        boolean schedule = false;

        synchronized (pending) {

            pending.append(text);

            if (!flushScheduled) {
                flushScheduled = true;
                schedule = true;
            }
        }

        if (schedule && !uiDestroyed) {
            Bg.MAIN.postDelayed(flushRunnable, 80);
        }
    }

    private void flush() {

        if (uiDestroyed ||
                isFinishing() ||
                isDestroyed()) {
            return;
        }

        String chunk;

        synchronized (pending) {

            chunk = pending.toString();

            pending.setLength(0);
            flushScheduled = false;
        }

        if (chunk.isEmpty()) {
            return;
        }

        // No recortamos el resultado: conservamos toda la salida.
        tvOut.append(chunk);

        scroll.post(() -> {

            if (!uiDestroyed &&
                    !isFinishing() &&
                    !isDestroyed()) {

                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    /**
     * Obtiene tanto el texto ya mostrado como el que
     * todavía está esperando a ser actualizado en pantalla.
     */
    private String getCurrentResult() {

        String visible = tvOut.getText().toString();

        synchronized (pending) {

            if (pending.length() > 0) {
                visible += pending.toString();
            }
        }

        if (visible.equals(EMPTY_RESULT)) {
            return "";
        }

        return visible;
    }

    private void copyResult(String text) {

        if (text == null || text.isEmpty()) {
            Ui.toast(this, "No hay resultados para copiar");
            return;
        }

        Ui.copy(this, tool.title(), text);
    }

    /**
     * Muestra el resultado completo en una ventana independiente
     * con desplazamiento vertical y texto seleccionable.
     */
    private void showFullResult() {

        String result = getCurrentResult();

        if (result.isEmpty()) {
            Ui.toast(this, "Todavía no hay resultados");
            return;
        }

        ScrollView dialogScroll = new ScrollView(this);
        dialogScroll.setFillViewport(true);

        TextView fullText = new TextView(this);

        fullText.setText(result);
        fullText.setTextSize(13);
        fullText.setTextColor(
                getColor(com.google.android.material.R.color.material_on_surface_emphasis_medium)
        );
        fullText.setFontFeatureSettings("monospace");
        fullText.setTextIsSelectable(true);
        fullText.setPadding(
                Ui.dp(this, 16),
                Ui.dp(this, 12),
                Ui.dp(this, 16),
                Ui.dp(this, 12)
        );

        dialogScroll.addView(
                fullText,
                new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        int screenHeight =
                getResources().getDisplayMetrics().heightPixels;

        int dialogHeight = Math.min(
                Ui.dp(this, 520),
                (int) (screenHeight * 0.65f)
        );

        dialogScroll.setLayoutParams(
                new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dialogHeight
                )
        );

        new MaterialAlertDialogBuilder(this)
                .setTitle("Resultado completo")
                .setView(dialogScroll)
                .setNeutralButton("Copiar", (dialog, which) ->
                        copyResult(result)
                )
                .setNegativeButton("Exportar", (dialog, which) ->
                        exportResult(result)
                )
                .setPositiveButton("Cerrar", null)
                .show();
    }

    /**
     * Abre el selector de Android para guardar el resultado
     * como archivo de texto, sin solicitar permisos generales.
     */
    private void exportResult(String text) {

        if (text == null || text.isEmpty()) {
            Ui.toast(this, "No hay resultados para exportar");
            return;
        }

        exportText = text;

        String safeId = tool.id().replaceAll(
                "[^A-Za-z0-9_-]",
                "_"
        );

        String date = new SimpleDateFormat(
                "yyyyMMdd_HHmmss",
                Locale.ROOT
        ).format(new Date());

        String fileName =
                "CertWatch_" + safeId + "_" + date + ".txt";

        exportLauncher.launch(fileName);
    }

    private void saveExport(Uri uri) {

        if (uri == null) {
            exportText = null;
            return;
        }

        String content = exportText;
        exportText = null;

        if (content == null || content.isEmpty()) {
            Ui.toast(this, "No hay contenido para guardar");
            return;
        }

        try (OutputStream outputStream =
                     getContentResolver().openOutputStream(uri)) {

            if (outputStream == null) {
                throw new IOException(
                        "No se pudo abrir el archivo de destino"
                );
            }

            try (OutputStreamWriter writer =
                         new OutputStreamWriter(
                                 outputStream,
                                 StandardCharsets.UTF_8
                         )) {

                writer.write(content);
                writer.flush();
            }

            Ui.toast(this, "Resultado exportado correctamente");

        } catch (IOException e) {

            Ui.toast(
                    this,
                    "No se pudo guardar el archivo: " + e.getMessage()
            );
        }
    }

    @Override
    protected void onDestroy() {

        uiDestroyed = true;
        cancelled = true;

        Thread worker = workerThread;

        if (worker != null) {
            worker.interrupt();
        }

        Bg.MAIN.removeCallbacks(flushRunnable);

        synchronized (pending) {
            pending.setLength(0);
            flushScheduled = false;
        }

        super.onDestroy();
    }
}
