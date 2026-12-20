
package com.certwatch.net.ui;

import android.content.pm.PackageManager;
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
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;

/**
 * Pantalla genérica de herramientas:
 * construye el formulario, solicita permisos,
 * ejecuta en segundo plano y muestra los resultados.
 */
public class ToolActivity extends AppCompatActivity {

    public static final String EXTRA_TOOL = "tool";
    private static final int MAX_CHARS = 250_000;

    private NetTool tool;
    private final Map<String, View> inputs = new HashMap<>();

    private TextView tvOut;
    private ScrollView scroll;
    private View progress;
    private MaterialButton btnRun;

    private volatile boolean cancelled;
    private boolean running;

    private final StringBuilder pending = new StringBuilder();
    private boolean flushScheduled;

    private final Runnable flushRunnable = this::flush;

    private final ActivityResultLauncher<String[]> permLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onPermissionResult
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

        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setTitle(tool.title());
        tb.setNavigationIcon(R.drawable.ic_back);
        tb.setNavigationOnClickListener(v -> finish());

        ((TextView) findViewById(R.id.tvDesc))
                .setText(tool.help());

        tvOut = findViewById(R.id.tvOut);
        scroll = findViewById(R.id.scroll);
        progress = findViewById(R.id.progress);
        btnRun = findViewById(R.id.btnRun);

        LinearLayout form = findViewById(R.id.form);

        for (Field f : tool.fields()) {
            form.addView(buildField(f));
        }

        btnRun.setOnClickListener(v -> {
            if (running) {
                stopRun();
            } else {
                requestAndRun();
            }
        });

        findViewById(R.id.btnCopy).setOnClickListener(v -> {
            if (tvOut.length() == 0) {
                Ui.toast(this, "No hay salida para copiar");
            } else {
                Ui.copy(
                        this,
                        tool.title(),
                        tvOut.getText().toString()
                );
            }
        });

        findViewById(R.id.btnClear).setOnClickListener(v -> {
            tvOut.setText("");
            synchronized (pending) {
                pending.setLength(0);
            }
        });
    }

    private View buildField(Field f) {

        if (f.type == Field.SPINNER) {

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);

            TextView lbl = new TextView(this);
            lbl.setText(f.label);
            lbl.setPadding(
                    Ui.dp(this, 4),
                    Ui.dp(this, 8),
                    0,
                    0
            );

            Spinner sp = new Spinner(this);

            sp.setAdapter(
                    new ArrayAdapter<>(
                            this,
                            android.R.layout.simple_spinner_dropdown_item,
                            f.options
                    )
            );

            box.addView(lbl);

            box.addView(
                    sp,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            Ui.dp(this, 48)
                    )
            );

            inputs.put(f.key, sp);

            return box;
        }

        TextInputLayout til = new TextInputLayout(
                this,
                null,
                com.google.android.material.R.attr.textInputOutlinedStyle
        );

        til.setHint(f.label);

        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        lp.topMargin = Ui.dp(this, 8);
        til.setLayoutParams(lp);

        TextInputEditText et =
                new TextInputEditText(til.getContext());

        et.setInputType(
                f.type == Field.NUMBER
                        ? InputType.TYPE_CLASS_NUMBER
                        : InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_URI
        );

        et.setSingleLine(true);

        if (f.def != null) {
            et.setText(f.def);
        }

        til.addView(et);
        inputs.put(f.key, et);

        return til;
    }

    private Map<String, String> collect() {

        Map<String, String> m = new HashMap<>();

        for (Map.Entry<String, View> e : inputs.entrySet()) {

            View v = e.getValue();

            if (v instanceof Spinner) {

                Object sel = ((Spinner) v).getSelectedItem();

                m.put(
                        e.getKey(),
                        sel == null ? "" : sel.toString()
                );

            } else {

                m.put(
                        e.getKey(),
                        String.valueOf(
                                ((TextInputEditText) v).getText()
                        ).trim()
                );
            }
        }

        return m;
    }

    /**
     * Comprueba los permisos antes de iniciar la herramienta.
     */
    private void requestAndRun() {

        if (running || isFinishing() || isDestroyed()) {
            return;
        }

        Set<String> need = new LinkedHashSet<>();

        String[] permissions = tool.permissions();

        if (permissions != null) {

            for (String permission : permissions) {

                if (permission == null || permission.trim().isEmpty()) {
                    continue;
                }

                if (ContextCompat.checkSelfPermission(
                        this,
                        permission
                ) != PackageManager.PERMISSION_GRANTED) {

                    need.add(permission);
                }
            }
        }

        if (need.isEmpty()) {
            startRun();
        } else {
            permLauncher.launch(need.toArray(new String[0]));
        }
    }

    /**
     * Solo inicia la herramienta si todos los permisos solicitados
     * han sido concedidos.
     */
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

            if (permission == null || permission.trim().isEmpty()) {
                continue;
            }

            boolean granted = Boolean.TRUE.equals(
                    results.get(permission)
            );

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

        final Map<String, String> in = collect();

        synchronized (pending) {
            pending.setLength(0);
            flushScheduled = false;
        }

        tvOut.setText("");

        final Output out = new Output() {

            @Override
            public void print(String s) {
                append(s);
            }

            @Override
            public void println(String s) {
                append(s + "\n");
            }

            @Override
            public boolean isCancelled() {
                return cancelled || Thread.currentThread().isInterrupted();
            }
        };

        try {

            Bg.IO.execute(() -> {

                try {

                    tool.run(
                            getApplicationContext(),
                            in,
                            out
                    );

                    if (cancelled) {
                        out.println("\n[Detenido por el usuario]");
                    }

                } catch (Exception e) {

                    String message = e.getMessage();

                    if (message == null || message.trim().isEmpty()) {
                        message = e.getClass().getSimpleName();
                    }

                    out.println(
                            "\n✖ Error ("
                                    + e.getClass().getSimpleName()
                                    + "): "
                                    + message
                    );
                }

                Bg.MAIN.post(() -> {

                    if (isFinishing() || isDestroyed()) {
                        return;
                    }

                    flush();

                    running = false;

                    btnRun.setEnabled(true);
                    btnRun.setText("Ejecutar");
                    btnRun.setIconResource(R.drawable.ic_play);

                    progress.setVisibility(View.GONE);
                });
            });

        } catch (RejectedExecutionException e) {

            running = false;

            btnRun.setText("Ejecutar");
            btnRun.setIconResource(R.drawable.ic_play);

            progress.setVisibility(View.GONE);

            Ui.toast(
                    this,
                    "No se pudo iniciar la tarea. Inténtalo nuevamente."
            );
        }
    }

    /**
     * Solicita la detención de la herramienta.
     * La herramienta debe comprobar Output.isCancelled()
     * para interrumpir sus operaciones.
     */
    private void stopRun() {

        if (!running) {
            return;
        }

        cancelled = true;

        btnRun.setText("Deteniendo...");
        btnRun.setEnabled(false);
    }

    private void append(String s) {

        if (isFinishing() || isDestroyed()) {
            return;
        }

        synchronized (pending) {

            pending.append(s);

            if (flushScheduled) {
                return;
            }

            flushScheduled = true;
        }

        Bg.MAIN.postDelayed(flushRunnable, 80);
    }

    private void flush() {

        if (isFinishing() || isDestroyed()) {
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

        tvOut.append(chunk);

        if (tvOut.length() > MAX_CHARS) {

            CharSequence t = tvOut.getText();

            tvOut.setText(
                    t.subSequence(
                            t.length() - MAX_CHARS / 2,
                            t.length()
                    )
            );
        }

        scroll.post(() -> {

            if (!isFinishing() && !isDestroyed()) {
                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    @Override
    protected void onDestroy() {

        cancelled = true;

        Bg.MAIN.removeCallbacks(flushRunnable);

        synchronized (pending) {
            pending.setLength(0);
            flushScheduled = false;
        }

        super.onDestroy();
    }
}
