package com.certwatch.net.ui;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import com.certwatch.net.ProxySettings;
import com.certwatch.net.R;
import com.certwatch.net.core.Bg;
import com.certwatch.net.tools.DnsblChecker;
import com.certwatch.net.tools.DnsblHistoryStore;
import com.certwatch.net.tools.DnsblReputation;
import com.certwatch.net.tools.Field;
import com.certwatch.net.tools.NetTool;
import com.certwatch.net.tools.Output;
import com.certwatch.net.tools.ToolRegistry;
import com.certwatch.net.tools.WifiTool;
import com.certwatch.net.ui.WifiSignalChartView;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONException;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * Pantalla de herramientas de CertWatch.
 *
 * Incluye:
 * - Herramientas generales.
 * - Pruebas externas de velocidad.
 * - Pestañas Correo / Relay y Listas negras.
 * - Comprobaciones DNSBL.
 * - Puntuación de reputación.
 * - Historial local DNSBL.
 * - Exportación TXT y PDF.
 * - Alertas de detecciones.
 * - Indicadores visuales de estado.
 *
 * Compatible con Java 8 y Android API 24+.
 */
public class ToolActivity extends AppCompatActivity {

    public static final String EXTRA_TOOL = "tool";

    private static final int MAX_CHARS = 250_000;

    private static final int BG_RED = 0xFFFFE0E0;
    private static final int BG_GREEN = 0xFFE0F2E4;
    private static final int BG_YELLOW = 0xFFFFF2CC;

    private static final String URL_FAST =
            "https://fast.com/";

    private static final String URL_OOKLA =
            "https://www.speedtest.net/";

    private static final String URL_CLOUDFLARE =
            "https://speed.cloudflare.com/";

    private NetTool tool;

    private final Map<String, View> inputs = new HashMap<>();

    private TextView tvOut;
    private ScrollView scroll;
    private View progress;
    private MaterialButton btnRun;

    private View mailTabs;
    private View tabMail;
    private View tabBlacklist;
    private View panelMail;
    private View panelBlacklist;

    // Pestañas exclusivas del módulo Wi-Fi.
    private View wifiTabs;
    private View tabWifiDiagnostic;
    private View tabWifiChannels;
    private View panelWifiChannels;
    // Controles de la pestaña Canales Wi-Fi.
    private View btnWifiChannelScan;
    private View wifiChannelProgress;
    private TextView tvWifiChannelSummary;
    private LinearLayout wifiChannelResults;
    private TextView tvWifiChannelRecommendation;

    // Gráfico de intensidad de señal del diagnóstico Wi-Fi.
    private View wifiSignalChartContainer;
    private WifiSignalChartView wifiSignalChart;
    
// Indica si los permisos se solicitaron para analizar canales Wi-Fi.
// =========================================================
// PESTAÑA CANALES WI-FI
// =========================================================

private boolean pendingWifiChannelScan = false;

// Botones de acciones del análisis de canales.
private View btnWifiChannelSave;
private View btnWifiChannelHistory;
private View btnWifiChannelExportTxt;
private View btnWifiChannelExportPdf;

// Resultados del último análisis.
private List<WifiTool.WifiNetwork> lastWifiChannelResults =
        new ArrayList<>();

// Estado del escaneo.
private volatile boolean wifiChannelScanning = false;

// Historial de análisis.
private static final String WIFI_CHANNEL_HISTORY_PREFS =
        "wifi_channel_history";

private static final String WIFI_CHANNEL_HISTORY_KEY =
        "saved_scans";
    
    // Pestañas exclusivas de la herramienta Velocidad.
    // No comparten controles ni estado con Correo / Relay.
    private View speedTabs;
    private View tabSpeedLatency;
    private View tabSpeedTest;
    private View panelSpeedTest;

    private SpeedGaugeView speedGauge;
    private TextView tvSpeedStatus;
    private TextView tvSpeedDownload;
    private TextView tvSpeedUpload;
    private TextView tvSpeedLatency;
    private TextView tvSpeedReport;
    private Spinner spSpeedMode;
    private EditText etSpeedDuration;
    private View btnSpeedStart;
    private View btnSpeedStop;
    private View btnSpeedCopy;
    private View btnSpeedClear;
    private View btnSpeedFastTest;
    private View btnSpeedOoklaTest;
    private View btnSpeedCloudflareTest;

    private volatile boolean speedTestRunning;
    private volatile boolean speedTestCancelled;
    private volatile Thread speedTestWorker;
    private final StringBuilder speedTestReport = new StringBuilder();

    private LinearLayout blacklistForm;
    private View btnBlacklistRun;
    private View blacklistProgress;
    private TextView tvBlacklistSummary;
    private LinearLayout blacklistResults;

    private TextInputEditText blacklistTarget;
    private TextInputEditText blacklistResolver;

    private boolean blacklistRunning;

    private String blacklistReport = "";

    private String pendingExportContent = "";

    private String pendingPdfContent = "";

    private volatile boolean cancelled;
    private volatile boolean uiDestroyed;

    private volatile Thread workerThread;

    private boolean running;

    private final StringBuilder pending = new StringBuilder();

    private boolean flushScheduled;

    private final Runnable flushRunnable = this::flush;

    // =========================================================
    // PRUEBAS EXTERNAS DE VELOCIDAD
    // =========================================================

    private View mainScroll;
    private View speedExternalPanel;
    private View speedOptionsCard;
    private View speedProviderButtons;
    private WebView speedWebView;
    private ProgressBar speedWebProgress;
    private SwipeRefreshLayout speedWebSwipe;

    private MaterialToolbar toolbar;

    private String originalToolbarTitle = "CertWatch";

    private boolean speedPanelVisible;

    // Control de solicitudes y proxy del WebView.
    private int speedProxyRequestId = 0;
    private boolean speedProxyOverrideActive = false;

    // =========================================================
    // SELECTORES DE ARCHIVOS
    // =========================================================

    private final ActivityResultLauncher<String[]> permLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    this::onPermissionResult
            );

    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("text/plain"),
                    this::writeExportFile
            );

    private final ActivityResultLauncher<String> pdfExportLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.CreateDocument("application/pdf"),
                    this::writePdfFile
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

        toolbar = findViewById(R.id.toolbar);

        if (toolbar != null) {
            toolbar.setTitle(tool.title());
            originalToolbarTitle = tool.title();
            toolbar.setNavigationIcon(R.drawable.ic_back);
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        initializeMailTabs();
        initializeGenericTool();

        if (isWifiTool()) {
            initializeWifiTabs();
        }
        
        if (isEmailRelayTool()) {
            initializeBlacklist();
        }

        if (isSpeedTool()) {
            initializeSpeedExternalPanel();
            initializeSpeedTabs();
        }
    }

    private boolean isEmailRelayTool() {
        return tool != null
                && "emailrelay".equalsIgnoreCase(tool.id());
    }

    private boolean isSpeedTool() {
        return tool != null
                && "speed".equalsIgnoreCase(tool.id());
    }

    private boolean isWifiTool() {
        return tool != null
                && "wifi".equalsIgnoreCase(tool.id());
    }

    
private void initializeWifiTabs() {

    wifiTabs = findViewById(R.id.wifiTabs);
    tabWifiDiagnostic = findViewById(R.id.tabWifiDiagnostic);
    tabWifiChannels = findViewById(R.id.tabWifiChannels);
    panelWifiChannels = findViewById(R.id.panelWifiChannels);

    btnWifiChannelScan = findViewById(R.id.btnWifiChannelScan);
    wifiChannelProgress = findViewById(R.id.wifiChannelProgress);
    tvWifiChannelSummary = findViewById(R.id.tvWifiChannelSummary);
    wifiChannelResults = findViewById(R.id.wifiChannelResults);
    tvWifiChannelRecommendation =
            findViewById(R.id.tvWifiChannelRecommendation);

    // NUEVOS BOTONES DE CANALES WIFI
    btnWifiChannelSave =
            findViewById(R.id.btnWifiChannelSave);

    btnWifiChannelHistory =
            findViewById(R.id.btnWifiChannelHistory);

    btnWifiChannelExportTxt =
            findViewById(R.id.btnWifiChannelExportTxt);

    btnWifiChannelExportPdf =
            findViewById(R.id.btnWifiChannelExportPdf);

    if (wifiTabs == null
            || tabWifiDiagnostic == null
            || tabWifiChannels == null
            || panelMail == null
            || panelWifiChannels == null
            || btnWifiChannelScan == null
            || btnWifiChannelSave == null
            || btnWifiChannelHistory == null
            || btnWifiChannelExportTxt == null
            || btnWifiChannelExportPdf == null) {

        Ui.toast(
                this,
                "No se pudieron inicializar las pestañas Wi-Fi."
        );

        return;
    }

    wifiTabs.setVisibility(View.VISIBLE);

    tabWifiDiagnostic.setOnClickListener(
            v -> showWifiTab(false)
    );

    tabWifiChannels.setOnClickListener(
            v -> showWifiTab(true)
    );

    btnWifiChannelScan.setOnClickListener(
            v -> requestWifiChannelScan()
    );

    // GUARDAR ANALISIS
    btnWifiChannelSave.setOnClickListener(
            v -> saveWifiChannelAnalysis()
    );

    // CONSULTAR HISTORIAL
    btnWifiChannelHistory.setOnClickListener(
            v -> showWifiChannelHistory()
    );

    // EXPORTAR TXT
    btnWifiChannelExportTxt.setOnClickListener(
            v -> exportWifiChannelTxt()
    );

    // EXPORTAR PDF
    btnWifiChannelExportPdf.setOnClickListener(
            v -> exportWifiChannelPdf()
    );

    showWifiTab(false);
}


private void showWifiTab(boolean channels) {

    if (!isWifiTool()) {
        return;
    }

    if (panelMail != null) {
        panelMail.setVisibility(channels ? View.GONE : View.VISIBLE);
    }

    if (panelWifiChannels != null) {
        panelWifiChannels.setVisibility(
                channels ? View.VISIBLE : View.GONE
        );
    }

    styleWifiTab(tabWifiDiagnostic, !channels);
    styleWifiTab(tabWifiChannels, channels);

    if (toolbar != null) {
        toolbar.setTitle(
                channels ? "Canales Wi-Fi" : "Diagnóstico Wi-Fi"
        );
    }
}    

private void styleWifiTab(View view, boolean selected) {

    if (!(view instanceof MaterialButton)) {
        return;
    }

    MaterialButton button = (MaterialButton) view;

    int fill = Color.parseColor(
            selected ? "#0B5FA5" : "#FFFFFF"
    );

    int text = Color.parseColor(
            selected ? "#FFFFFF" : "#31516B"
    );

    int stroke = Color.parseColor(
            selected ? "#0B5FA5" : "#C9D9E6"
    );

    button.setAlpha(1f);
    button.setBackgroundTintList(ColorStateList.valueOf(fill));
    button.setTextColor(text);
    button.setStrokeColor(ColorStateList.valueOf(stroke));
    button.setStrokeWidth(Ui.dp(this, 1));
    button.setCornerRadius(Ui.dp(this, 14));
    button.setElevation(selected ? Ui.dp(this, 2) : 0f);
}    
       
    // =========================================================
    // PESTAÑAS
    // =========================================================

    private void initializeMailTabs() {

        mailTabs = findViewById(R.id.mailTabs);
        tabMail = findViewById(R.id.tabMail);
        tabBlacklist = findViewById(R.id.tabBlacklist);
        panelMail = findViewById(R.id.panelMail);
        panelBlacklist = findViewById(R.id.panelBlacklist);

        if (!isEmailRelayTool()) {

            if (mailTabs != null) {
                mailTabs.setVisibility(View.GONE);
            }

            if (panelBlacklist != null) {
                panelBlacklist.setVisibility(View.GONE);
            }

            if (panelMail != null) {
                panelMail.setVisibility(View.VISIBLE);
            }

            return;
        }

        if (mailTabs != null) {
            mailTabs.setVisibility(View.VISIBLE);
        }

        if (tabMail != null) {
            tabMail.setOnClickListener(v -> showMailTab(false));
        }

        if (tabBlacklist != null) {
            tabBlacklist.setOnClickListener(v -> showMailTab(true));
        }

        showMailTab(false);
    }

    private void showMailTab(boolean blacklist) {

        if (panelMail != null) {
            panelMail.setVisibility(
                    blacklist ? View.GONE : View.VISIBLE
            );
        }

        if (panelBlacklist != null) {
            panelBlacklist.setVisibility(
                    blacklist ? View.VISIBLE : View.GONE
            );
        }

        if (tabMail != null) {
            tabMail.setAlpha(blacklist ? 0.65f : 1.0f);
        }

        if (tabBlacklist != null) {
            tabBlacklist.setAlpha(blacklist ? 1.0f : 0.65f);
        }
    }

    // =========================================================
    // PESTAÑAS Y MEDIDOR DE VELOCIDAD
    // =========================================================

    /**
     * La versión actual de activity_tool.xml no contiene las pestañas de velocidad.
     * Se crea la barra de pestañas y se reutiliza el diseño activity_speed.xml
     * que ya forma parte del proyecto. Correo / Relay y Listas negras no se alteran.
     */
    private void ensureSpeedTabViews() {

        speedTabs = findSpeedView("speedTabs");
        tabSpeedLatency = findSpeedView("tabSpeedLatency");
        tabSpeedTest = findSpeedView("tabSpeedTest");
        panelSpeedTest = findSpeedView("panelSpeedTest");

        if (speedTabs == null) {

            if (mainScroll == null
                    || !(mainScroll.getParent() instanceof ViewGroup)) {
                return;
            }

            LinearLayout tabs = new LinearLayout(this);
            tabs.setOrientation(LinearLayout.HORIZONTAL);
            tabs.setGravity(Gravity.CENTER);
            tabs.setPadding(
                    Ui.dp(this, 12),
                    Ui.dp(this, 6),
                    Ui.dp(this, 12),
                    Ui.dp(this, 6)
            );

            MaterialButton latencyButton = new MaterialButton(this);
            latencyButton.setText("Mide latencia");
            latencyButton.setTextSize(13);

            MaterialButton speedButton = new MaterialButton(this);
            speedButton.setText("Mide velocidad");
            speedButton.setTextSize(13);

            tabs.addView(
                    latencyButton,
                    new LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f
                    )
            );

            LinearLayout.LayoutParams secondTabParams =
                    new LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f
                    );
            secondTabParams.leftMargin = Ui.dp(this, 8);

            tabs.addView(speedButton, secondTabParams);

            ViewGroup root = (ViewGroup) mainScroll.getParent();
            int index = root.indexOfChild(mainScroll);
            root.addView(tabs, Math.max(0, index));

            speedTabs = tabs;
            tabSpeedLatency = latencyButton;
            tabSpeedTest = speedButton;
        }

        if (panelSpeedTest == null) {

            if (!(mainScroll instanceof ScrollView)) {
                return;
            }

            ScrollView main = (ScrollView) mainScroll;
            if (main.getChildCount() == 0
                    || !(main.getChildAt(0) instanceof LinearLayout)) {
                return;
            }

            // Reutiliza el velocímetro y el diseño que ya se utilizaban
            // en SpeedActivity, evitando duplicar su XML en Java.
            View oldSpeedLayout = getLayoutInflater().inflate(
                    R.layout.activity_speed,
                    null,
                    false
            );

            if (!(oldSpeedLayout instanceof ScrollView)) {
                return;
            }

            ScrollView oldSpeedScroll = (ScrollView) oldSpeedLayout;
            if (oldSpeedScroll.getChildCount() == 0) {
                return;
            }

            View speedContent = oldSpeedScroll.getChildAt(0);
            oldSpeedScroll.removeView(speedContent);

            View oldBackButton = speedContent.findViewById(R.id.btnSpeedBack);
            if (oldBackButton != null) {
                oldBackButton.setVisibility(View.GONE);
            }

            speedContent.setVisibility(View.GONE);
            speedContent.setBackgroundColor(0xFF06142E);
            panelSpeedTest = speedContent;

            LinearLayout content = (LinearLayout) main.getChildAt(0);
            int insertAt = content.getChildCount();

            if (panelBlacklist != null
                    && content.indexOfChild(panelBlacklist) >= 0) {
                insertAt = content.indexOfChild(panelBlacklist) + 1;
            } else if (panelMail != null
                    && content.indexOfChild(panelMail) >= 0) {
                insertAt = content.indexOfChild(panelMail) + 1;
            }

            content.addView(
                    panelSpeedTest,
                    insertAt,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    )
            );
        }

        if (panelSpeedTest == null) {
            return;
        }

        panelSpeedTest.setBackgroundColor(Color.parseColor("#F3F7FB"));
        panelSpeedTest.setPadding(
                0,
                Ui.dp(this, 8),
                0,
                Ui.dp(this, 16)
        );

        speedGauge = (SpeedGaugeView) panelSpeedTest.findViewById(R.id.speedGauge);
        tvSpeedStatus = (TextView) panelSpeedTest.findViewById(R.id.tvSpeedStatus);
        tvSpeedDownload = (TextView) panelSpeedTest.findViewById(R.id.tvSpeedDownload);
        tvSpeedUpload = (TextView) panelSpeedTest.findViewById(R.id.tvSpeedUpload);
        tvSpeedLatency = (TextView) panelSpeedTest.findViewById(R.id.tvSpeedLatency);
        tvSpeedReport = (TextView) panelSpeedTest.findViewById(R.id.tvSpeedReport);
        spSpeedMode = (Spinner) panelSpeedTest.findViewById(R.id.spSpeedMode);
        etSpeedDuration = (EditText) panelSpeedTest.findViewById(R.id.etSpeedDuration);
        btnSpeedStart = panelSpeedTest.findViewById(R.id.btnSpeedStart);
        btnSpeedStop = panelSpeedTest.findViewById(R.id.btnSpeedStop);
        btnSpeedCopy = panelSpeedTest.findViewById(R.id.btnSpeedCopy);
        btnSpeedClear = panelSpeedTest.findViewById(R.id.btnSpeedClear);
        btnSpeedFastTest = panelSpeedTest.findViewById(R.id.btnFastCom);
        btnSpeedOoklaTest = panelSpeedTest.findViewById(R.id.btnOokla);
        btnSpeedCloudflareTest = panelSpeedTest.findViewById(R.id.btnCloudflare);
    }

    private View findSpeedView(String idName) {

        int id = getResources().getIdentifier(
                idName,
                "id",
                getPackageName()
        );

        return id == 0 ? null : findViewById(id);
    }

    private void initializeSpeedTabs() {

        ensureSpeedTabViews();


        if (speedTabs == null || tabSpeedLatency == null
                || tabSpeedTest == null || panelSpeedTest == null
                || speedGauge == null || tvSpeedStatus == null
                || tvSpeedDownload == null || tvSpeedUpload == null
                || tvSpeedLatency == null || tvSpeedReport == null
                || spSpeedMode == null || etSpeedDuration == null
                || btnSpeedStart == null || btnSpeedStop == null) {

            Ui.toast(this,
                    "No se encontraron todos los controles de las pestañas de velocidad.");
            return;
        }

        speedTabs.setVisibility(View.VISIBLE);
        configureSpeedModeSpinner();

        // El formulario genérico pertenece a la antigua prueba combinada.
        // En esta distribución, la pestaña principal se dedica solo a latencia.
        View genericForm = findViewById(R.id.form);
        if (genericForm != null) {
            genericForm.setVisibility(View.GONE);
        }

        // Los proveedores externos quedan disponibles desde Mide velocidad.
        // Se ocultan sus botones antiguos para evitar duplicarlos en Mide latencia.
        if (speedOptionsCard != null) {
            speedOptionsCard.setVisibility(View.GONE);
        }
        if (speedProviderButtons != null) {
            speedProviderButtons.setVisibility(View.GONE);
        }

        tabSpeedLatency.setOnClickListener(v -> showSpeedTab(false));
        tabSpeedTest.setOnClickListener(v -> showSpeedTab(true));

        btnSpeedStart.setOnClickListener(v -> startSpeedTest());
        btnSpeedStop.setOnClickListener(v -> stopSpeedTest());
        btnSpeedStop.setEnabled(false);

        if (btnSpeedCopy == null) {
            btnSpeedCopy = findSpeedView("btnSpeedCopy");
        }
        if (btnSpeedCopy != null) {
            btnSpeedCopy.setOnClickListener(v -> copySpeedTestReport());
        }

        if (btnSpeedClear == null) {
            btnSpeedClear = findSpeedView("btnSpeedClear");
        }
        if (btnSpeedClear != null) {
            btnSpeedClear.setOnClickListener(v -> clearSpeedTestReport());
        }

        if (btnSpeedFastTest == null) {
            btnSpeedFastTest = findSpeedView("btnFastCom");
        }
        if (btnSpeedOoklaTest == null) {
            btnSpeedOoklaTest = findSpeedView("btnOokla");
        }
        if (btnSpeedCloudflareTest == null) {
            btnSpeedCloudflareTest = findSpeedView("btnCloudflare");
        }
        View fast = btnSpeedFastTest;
        View ookla = btnSpeedOoklaTest;
        View cloudflare = btnSpeedCloudflareTest;

        if (fast != null) {
            fast.setOnClickListener(v ->
                    openSpeedProvider("Fast", URL_FAST));
        }
        if (ookla != null) {
            ookla.setOnClickListener(v ->
                    openSpeedProvider("Speedtest de Ookla", URL_OOKLA));
        }
        if (cloudflare != null) {
            cloudflare.setOnClickListener(v ->
                    openSpeedProvider("Cloudflare", URL_CLOUDFLARE));
        }

        if (etSpeedDuration.getText() == null
                || etSpeedDuration.getText().toString().trim().isEmpty()) {
            etSpeedDuration.setText("8");
        }

        speedGauge.setMaxSpeed(100f);
        speedGauge.reset();
        resetSpeedTestValues();

        showSpeedTab(false);
    }

    /**
     * Configura el selector con filas propias para mantener contraste
     * tanto en la opción seleccionada como en el menú desplegable.
     */
    private void configureSpeedModeSpinner() {

        if (spSpeedMode == null) {
            return;
        }

        String[] modes = getResources().getStringArray(
                R.array.speed_test_modes
        );

        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this,
                R.layout.item_speed_spinner,
                modes
        );

        adapter.setDropDownViewResource(
                R.layout.item_speed_spinner_dropdown
        );

        spSpeedMode.setAdapter(adapter);
        spSpeedMode.setSelection(0);
    }

    /**
     * La pestaña activa queda rellena en azul; la inactiva
     * permanece clara y delineada. No dependemos de transparencia.
     */
    private void updateSpeedTabAppearance(boolean speedTest) {

        styleSpeedTab(tabSpeedLatency, !speedTest);
        styleSpeedTab(tabSpeedTest, speedTest);
    }

    private void styleSpeedTab(View view, boolean selected) {

        if (!(view instanceof MaterialButton)) {
            return;
        }

        MaterialButton button = (MaterialButton) view;
        int fill = Color.parseColor(
                selected ? "#0B5FA5" : "#FFFFFF"
        );
        int text = Color.parseColor(
                selected ? "#FFFFFF" : "#31516B"
        );
        int stroke = Color.parseColor(
                selected ? "#0B5FA5" : "#C9D9E6"
        );

        button.setAlpha(1f);
        button.setBackgroundTintList(
                ColorStateList.valueOf(fill)
        );
        button.setTextColor(text);
        button.setStrokeColor(
                ColorStateList.valueOf(stroke)
        );
        button.setStrokeWidth(Ui.dp(this, 1));
        button.setCornerRadius(Ui.dp(this, 14));
        button.setElevation(selected ? Ui.dp(this, 2) : 0f);
    }

    private void showSpeedTab(boolean speedTest) {

        if (!isSpeedTool()) {
            return;
        }

        if (panelMail != null) {
            panelMail.setVisibility(speedTest ? View.GONE : View.VISIBLE);
        }

        if (panelSpeedTest != null) {
            panelSpeedTest.setVisibility(speedTest ? View.VISIBLE : View.GONE);
        }

        updateSpeedTabAppearance(speedTest);

        if (toolbar != null && !speedPanelVisible) {
            toolbar.setTitle(speedTest
                    ? "Mide velocidad"
                    : "Mide latencia");
        }
    }

    private void startSpeedTest() {

        if (running) {
            Ui.toast(this, "Detén la medición de latencia antes de iniciar esta prueba.");
            return;
        }

        if (speedTestRunning || uiDestroyed
                || isFinishing() || isDestroyed()) {
            return;
        }

        if (spSpeedMode == null || etSpeedDuration == null
                || tvSpeedReport == null || btnSpeedStart == null
                || btnSpeedStop == null) {
            Ui.toast(this, "No se pudo inicializar la prueba de velocidad.");
            return;
        }

        Object selected = spSpeedMode.getSelectedItem();
        final String mode = selected == null
                ? "Completa" : selected.toString();

        final int duration;
        try {
            String value = etSpeedDuration.getText() == null
                    ? "" : etSpeedDuration.getText().toString().trim();
            duration = Integer.parseInt(value);
        } catch (Exception ignored) {
            etSpeedDuration.setError("Introduce un número entre 3 y 30.");
            etSpeedDuration.requestFocus();
            Ui.toast(this, "Introduce una duración válida.");
            return;
        }

        if (duration < 3 || duration > 30) {
            etSpeedDuration.setError("La duración debe estar entre 3 y 30 segundos.");
            etSpeedDuration.requestFocus();
            Ui.toast(this, "La duración debe estar entre 3 y 30 segundos.");
            return;
        }

        etSpeedDuration.setError(null);
        final int testDuration = duration;

        speedTestRunning = true;
        speedTestCancelled = false;
        speedTestReport.setLength(0);
        tvSpeedReport.setText("");
        resetSpeedTestValues();

        tvSpeedStatus.setText("Preparando prueba...");
        btnSpeedStart.setEnabled(false);
        if (btnSpeedStart instanceof MaterialButton) {
            ((MaterialButton) btnSpeedStart).setText("Ejecutando...");
        }
        btnSpeedStop.setEnabled(true);

        final Map<String, String> values = new HashMap<>();
        values.put("mode", mode);
        values.put("dur", String.valueOf(testDuration));

        final Output output = new Output() {
            @Override
            public void print(String text) {
                postSpeedTestOutput(text);
            }

            @Override
            public void println(String text) {
                postSpeedTestOutput(text + "\n");
            }

            @Override
            public boolean isCancelled() {
                return speedTestCancelled
                        || Thread.currentThread().isInterrupted();
            }
        };

        try {
            Bg.IO.execute(() -> {
                speedTestWorker = Thread.currentThread();
                try {
                    tool.run(getApplicationContext(), values, output);
                } catch (Exception e) {
                    if (output.isCancelled()) {
                        output.println("\n[Prueba detenida por el usuario]");
                    } else {
                        String message = e.getMessage();
                        if (message == null || message.trim().isEmpty()) {
                            message = e.getClass().getSimpleName();
                        }
                        output.println("\nError: " + message);
                    }
                } finally {
                    speedTestWorker = null;
                    Bg.MAIN.post(() -> finishSpeedTest());
                }
            });
        } catch (RejectedExecutionException e) {
            speedTestRunning = false;
            btnSpeedStart.setEnabled(true);
            if (btnSpeedStart instanceof MaterialButton) {
                ((MaterialButton) btnSpeedStart).setText("Iniciar prueba");
            }
            btnSpeedStop.setEnabled(false);
            tvSpeedStatus.setText("No se pudo iniciar la prueba.");
            Ui.toast(this, "No se pudo iniciar la prueba de velocidad.");
        }
    }

    private void stopSpeedTest() {

        if (!speedTestRunning) {
            return;
        }

        speedTestCancelled = true;
        if (tvSpeedStatus != null) {
            tvSpeedStatus.setText("Deteniendo prueba...");
        }
        if (btnSpeedStop != null) {
            btnSpeedStop.setEnabled(false);
        }

        Thread worker = speedTestWorker;
        if (worker != null) {
            worker.interrupt();
        }
    }

    private void postSpeedTestOutput(String text) {

        if (text == null || text.isEmpty() || uiDestroyed) {
            return;
        }

        Bg.MAIN.post(() -> {
            if (!uiDestroyed && !isFinishing() && !isDestroyed()) {
                appendSpeedTestOutput(text);
            }
        });
    }

    private void appendSpeedTestOutput(String text) {

        if (text == null || text.isEmpty() || uiDestroyed) {
            return;
        }

        speedTestReport.append(text);
        if (tvSpeedReport != null) {
            tvSpeedReport.append(text);
        }

        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            updateSpeedTestMetrics(line);
        }

        if (tvSpeedReport != null) {
            tvSpeedReport.post(() -> {
                if (!uiDestroyed) {
                    // Mantener visible la salida más reciente del informe.
                    ViewParentCleanup.scrollToBottom(tvSpeedReport);
                }
            });
        }
    }

    private void updateSpeedTestMetrics(String line) {

        if (line == null) {
            return;
        }

        String value = line.trim();
        String lower = value.toLowerCase(Locale.ROOT);

        if (lower.startsWith("descarga promedio:")) {
            double mbps = extractNumberBeforeMbps(value);
            if (!Double.isNaN(mbps) && tvSpeedDownload != null) {
                tvSpeedDownload.setText(String.format(
                        Locale.getDefault(), "%.2f", mbps));
                setSpeedGaugeValue(mbps);
            }
            return;
        }

        if (lower.startsWith("subida promedio:")) {
            double mbps = extractNumberBeforeMbps(value);
            if (!Double.isNaN(mbps) && tvSpeedUpload != null) {
                tvSpeedUpload.setText(String.format(
                        Locale.getDefault(), "%.2f", mbps));
                setSpeedGaugeValue(mbps);
            }
            return;
        }

        if (lower.startsWith("tcp:")) {
            int average = lower.indexOf("promedio");
            if (average >= 0) {
                String tail = value.substring(average + "promedio".length()).trim();
                int separator = tail.indexOf('·');
                if (separator >= 0) {
                    tail = tail.substring(0, separator).trim();
                }
                tail = tail.replace("ms", "").trim();
                double milliseconds = parseSpeedNumber(tail);
                if (!Double.isNaN(milliseconds) && tvSpeedLatency != null) {
                    tvSpeedLatency.setText(String.format(
                            Locale.getDefault(), "%.1f", milliseconds));
                }
            }
            return;
        }

        // Las líneas de intervalo son emitidas por SpeedTool cada segundo.
        if (lower.endsWith("mbps")
                && !lower.startsWith("descarga promedio:")
                && !lower.startsWith("subida promedio:")) {
            double mbps = extractNumberBeforeMbps(value);
            if (!Double.isNaN(mbps)) {
                setSpeedGaugeValue(mbps);
                if (tvSpeedStatus != null) {
                    tvSpeedStatus.setText(String.format(
                            Locale.getDefault(), "Velocidad actual: %.1f Mbps", mbps));
                }
            }
        }
    }

    private double extractNumberBeforeMbps(String text) {

        if (text == null) {
            return Double.NaN;
        }

        int unit = text.toLowerCase(Locale.ROOT).indexOf("mbps");
        if (unit < 0) {
            return Double.NaN;
        }

        String before = text.substring(0, unit).trim();
        int space = before.lastIndexOf(' ');
        if (space >= 0) {
            before = before.substring(space + 1).trim();
        }
        return parseSpeedNumber(before);
    }

    private double parseSpeedNumber(String value) {

        if (value == null) {
            return Double.NaN;
        }

        try {
            return Double.parseDouble(value.trim().replace(',', '.'));
        } catch (Exception ignored) {
            return Double.NaN;
        }
    }

    private void setSpeedGaugeValue(double mbps) {

        if (speedGauge == null || Double.isNaN(mbps)
                || Double.isInfinite(mbps) || mbps < 0) {
            return;
        }

        float value = (float) Math.min(mbps, 10000.0);
        float maximum = Math.max(100f,
                (float) (Math.ceil(value / 100f) * 100f));
        speedGauge.setMaxSpeed(maximum);
        speedGauge.setSpeed(value);
    }

    private void finishSpeedTest() {

        if (uiDestroyed || isFinishing() || isDestroyed()) {
            return;
        }

        speedTestRunning = false;
        if (btnSpeedStart != null) {
            btnSpeedStart.setEnabled(true);
            if (btnSpeedStart instanceof MaterialButton) {
                ((MaterialButton) btnSpeedStart).setText("Iniciar prueba");
            }
        }
        if (btnSpeedStop != null) {
            btnSpeedStop.setEnabled(false);
        }

        if (tvSpeedStatus != null) {
            tvSpeedStatus.setText(speedTestCancelled
                    ? "Prueba detenida."
                    : "Prueba finalizada.");
        }
    }

    private void resetSpeedTestValues() {

        if (tvSpeedDownload != null) {
            tvSpeedDownload.setText("—");
        }
        if (tvSpeedUpload != null) {
            tvSpeedUpload.setText("—");
        }
        if (tvSpeedLatency != null) {
            tvSpeedLatency.setText("—");
        }
        if (tvSpeedStatus != null) {
            tvSpeedStatus.setText("Listo para medir la conexión.");
        }
        if (speedGauge != null) {
            speedGauge.setMaxSpeed(100f);
            speedGauge.reset();
        }
    }

    private void copySpeedTestReport() {

        if (speedTestRunning) {
            Ui.toast(this, "Espera a que termine la prueba.");
            return;
        }

        String report = speedTestReport.toString();
        if (report.trim().isEmpty()) {
            Ui.toast(this, "No hay informe para copiar.");
            return;
        }

        Ui.copy(this, "Informe de velocidad", report);
    }

    private void clearSpeedTestReport() {

        if (speedTestRunning) {
            Ui.toast(this, "Detén la prueba antes de limpiar el informe.");
            return;
        }

        speedTestReport.setLength(0);
        if (tvSpeedReport != null) {
            tvSpeedReport.setText("");
        }
        speedTestCancelled = false;
        resetSpeedTestValues();
        Ui.toast(this, "Informe de velocidad limpiado.");
    }

    // =========================================================
    // HERRAMIENTA GENERAL
    // =========================================================

   
private void initializeGenericTool() {

    TextView description = findViewById(R.id.tvDesc);

    if (description != null) {
        if (isSpeedTool()) {
            description.setText(
                    "Mide la latencia TCP directa hasta speed.cloudflare.com. "
                            + "Realiza seis intentos y muestra el mínimo, promedio, máximo "
                            + "y variación de respuesta. Esta pestaña no realiza descargas ni subidas."
            );
        } else {
            description.setText(tool.help());
        }
    }

    tvOut = findViewById(R.id.tvOut);
    scroll = findViewById(R.id.scroll);
    progress = findViewById(R.id.progress);
    btnRun = findViewById(R.id.btnRun);

    // INICIALIZAR GRAFICO DEL DIAGNOSTICO WIFI
    wifiSignalChartContainer =
            findViewById(R.id.wifiSignalChartContainer);

    wifiSignalChart =
            findViewById(R.id.wifiSignalChart);

    if (wifiSignalChartContainer != null) {
        wifiSignalChartContainer.setVisibility(View.GONE);
    }

    if (wifiSignalChart != null) {
        wifiSignalChart.setNetworks(null);
    }

    if (isSpeedTool() && btnRun instanceof MaterialButton) {
        ((MaterialButton) btnRun).setText("Medir latencia");
    }

    View resultHint = findViewById(R.id.tvResultHint);

    View.OnClickListener openResult =
            v -> showFullOutputDialog();

    if (tvOut != null) {
        tvOut.setOnClickListener(openResult);
    }

    if (scroll != null) {
        scroll.setOnClickListener(openResult);
    }

    if (resultHint != null) {
        resultHint.setOnClickListener(openResult);
        resultHint.setClickable(true);
    }

    LinearLayout form = findViewById(R.id.form);

    if (form != null) {

        List<Field> fields = tool.fields();

        if (fields != null) {
            for (Field field : fields) {
                if (field != null) {
                    form.addView(buildField(field));
                }
            }
        }
    }

    if (btnRun != null) {

        btnRun.setOnClickListener(v -> {

            if (running) {
                stopRun();
            } else {
                requestAndRun();
            }
        });
    }

    View copy = findViewById(R.id.btnCopy);

    if (copy != null) {

        copy.setOnClickListener(v -> {

            if (running) {
                Ui.toast(
                        this,
                        "Espera a que termine la prueba."
                );
                return;
            }

            flush();

            if (tvOut == null || tvOut.length() == 0) {
                Ui.toast(this, "No hay salida para copiar");
            } else {
                Ui.copy(
                        this,
                        tool.title(),
                        tvOut.getText().toString()
                );
            }
        });
    }

    View export = findViewById(R.id.btnExport);

    if (export != null) {
        export.setOnClickListener(v -> exportGenericReport());
    }

    View share = findViewById(R.id.btnShare);

    if (share != null) {
        share.setOnClickListener(v -> shareGenericReport());
    }

    View clear = findViewById(R.id.btnClear);

    if (clear != null) {
        clear.setOnClickListener(v -> clearGenericResults());
    }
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

        // La pestaña Mide latencia conserva la comprobación TCP actual.
        // La descarga y la subida se ejecutan desde la pestaña Mide velocidad.
        if (isSpeedTool()) {
            values.put("mode", "Solo latencia");
            values.put("dur", "8");
        }

        return values;
    }

    private void requestAndRun() {

        if (isSpeedTool() && speedTestRunning) {
            Ui.toast(this, "Detén la prueba de velocidad antes de medir la latencia.");
            return;
        }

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

        if (pendingWifiChannelScan) {
            pendingWifiChannelScan = false;
            startWifiChannelScan();
        } else {
            startRun();
        }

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

        pendingWifiChannelScan = false;

        Ui.toast(
                this,
                "No se puede ejecutar la herramienta: "
                        + "faltan permisos necesarios."
        );

        return;
    }

    if (pendingWifiChannelScan) {
        pendingWifiChannelScan = false;
        startWifiChannelScan();
    } else {
        startRun();
    }
}
    
private void startRun() {

    if (running || isFinishing() || isDestroyed()) {
        return;
    }

    if (btnRun == null || progress == null || tvOut == null) {
        Ui.toast(this, "No se pudo inicializar la herramienta.");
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

                    // ACTUALIZAR GRAFICO DEL DIAGNOSTICO WIFI
                    if (isWifiTool()
                            && wifiSignalChart != null
                            && wifiSignalChartContainer != null
                            && tool instanceof WifiTool) {

                        List<WifiTool.WifiNetwork> networks =
                                ((WifiTool) tool).getLastScanResults();

                        wifiSignalChart.setNetworks(networks);

                        wifiSignalChartContainer.setVisibility(
                                networks != null && !networks.isEmpty()
                                        ? View.VISIBLE
                                        : View.GONE
                        );
                    }

                    running = false;

                    if (btnRun != null) {
                        btnRun.setEnabled(true);
                        btnRun.setText("Ejecutar");
                        btnRun.setIconResource(R.drawable.ic_play);
                    }

                    if (progress != null) {
                        progress.setVisibility(View.GONE);
                    }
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

        if (btnRun != null) {
            btnRun.setText("Deteniendo...");
            btnRun.setEnabled(false);
        }

        Thread worker = workerThread;

        if (worker != null) {
            worker.interrupt();
        }
    }

   

private void startWifiChannelScan() {

    if (isFinishing() || isDestroyed() || uiDestroyed) {
        return;
    }

    if (running) {
        Ui.toast(
                this,
                "Detén el diagnóstico actual antes de analizar canales."
        );
        return;
    }

    if (wifiChannelScanning) {
        Ui.toast(this, "Ya hay un análisis de canales en ejecución.");
        return;
    }

    if (wifiChannelProgress == null ||
            wifiChannelResults == null ||
            tvWifiChannelSummary == null ||
            tvWifiChannelRecommendation == null) {

        Ui.toast(this, "No se pudo inicializar el analizador de canales.");
        return;
    }

    wifiChannelScanning = true;

    wifiChannelProgress.setVisibility(View.VISIBLE);
    wifiChannelResults.removeAllViews();

    tvWifiChannelSummary.setText(
            "Analizando redes Wi-Fi cercanas..."
    );

    tvWifiChannelRecommendation.setText("");

    Output scanOutput = new Output() {

        @Override
        public void print(String s) {
        }

        @Override
        public void println(String s) {
        }

        @Override
        public boolean isCancelled() {
            return Thread.currentThread().isInterrupted();
        }
    };

    try {

        Bg.IO.execute(() -> {

            List<WifiTool.WifiNetwork> networks = null;
            String error = null;

            try {

                networks = WifiTool.scanNearbyNetworks(
                        getApplicationContext(),
                        scanOutput
                );

            } catch (Exception e) {

                error = e.getMessage();

                if (error == null || error.trim().isEmpty()) {
                    error = e.getClass().getSimpleName();
                }
            }

            final List<WifiTool.WifiNetwork> results =
                    networks == null
                            ? new ArrayList<>()
                            : new ArrayList<>(networks);

            final String scanError = error;

            Bg.MAIN.post(() -> {

                if (isFinishing() || isDestroyed() || uiDestroyed) {
                    return;
                }

                wifiChannelScanning = false;

                wifiChannelProgress.setVisibility(View.GONE);
                wifiChannelResults.removeAllViews();

                if (scanError != null) {

                    lastWifiChannelResults = new ArrayList<>();

                    tvWifiChannelSummary.setText(
                            "No se pudo completar el análisis."
                    );

                    tvWifiChannelRecommendation.setText(scanError);
                    return;
                }

                if (results.isEmpty()) {

                    lastWifiChannelResults = new ArrayList<>();

                    tvWifiChannelSummary.setText(
                            "No se encontraron redes Wi-Fi."
                    );

                    tvWifiChannelRecommendation.setText(
                            "Comprueba que el Wi-Fi y los permisos estén activados."
                    );

                    return;
                }

                // CONSERVAR RESULTADOS DEL ULTIMO ANALISIS
                lastWifiChannelResults =
                        new ArrayList<>(results);

                int band24 = 0;
                int band5 = 0;
                int band6 = 0;

                Map<Integer, Integer> channelCounts =
                        new HashMap<>();

                for (WifiTool.WifiNetwork network : results) {

                    if ("2.4 GHz".equals(network.band)) {

                        band24++;

                        if (network.channel == 1 ||
                                network.channel == 6 ||
                                network.channel == 11) {

                            int count =
                                    channelCounts.containsKey(network.channel)
                                            ? channelCounts.get(network.channel)
                                            : 0;

                            channelCounts.put(
                                    network.channel,
                                    count + 1
                            );
                        }

                    } else if ("5 GHz".equals(network.band)) {

                        band5++;

                    } else if ("6 GHz".equals(network.band)) {

                        band6++;
                    }

                    String ssid = network.ssid == null ||
                            network.ssid.trim().isEmpty()
                            ? "Red oculta"
                            : network.ssid;

                    TextView item = new TextView(ToolActivity.this);

                    item.setText(
                            "SSID: " + ssid
                                    + "\nBSSID: " + network.bssid
                                    + "\nSeñal: " + network.signal + " dBm"
                                    + "\nCalidad: " + network.quality
                                    + "\nBanda: " + network.band
                                    + "\nCanal: " + network.channel
                                    + "\nFrecuencia: " + network.frequency + " MHz"
                                    + "\nSeguridad: " + network.security
                                    + "\nAncho: " + network.channelWidth
                    );

                    item.setPadding(
                            Ui.dp(ToolActivity.this, 12),
                            Ui.dp(ToolActivity.this, 12),
                            Ui.dp(ToolActivity.this, 12),
                            Ui.dp(ToolActivity.this, 12)
                    );

                    wifiChannelResults.addView(item);
                }

                tvWifiChannelSummary.setText(
                        "Redes encontradas: " + results.size()
                                + "\n2.4 GHz: " + band24
                                + "\n5 GHz: " + band5
                                + "\n6 GHz: " + band6
                );

                int bestChannel = 1;
                int minimum = Integer.MAX_VALUE;

                int[] candidates = {1, 6, 11};

                for (int channel : candidates) {

                    int count =
                            channelCounts.containsKey(channel)
                                    ? channelCounts.get(channel)
                                    : 0;

                    if (count < minimum) {
                        minimum = count;
                        bestChannel = channel;
                    }
                }

                if (band24 > 0) {

                    tvWifiChannelRecommendation.setText(
                            "Recomendación estimada para 2.4 GHz: canal "
                                    + bestChannel
                                    + "\nRedes observadas en ese canal: "
                                    + minimum
                                    + "\nLa recomendación se basa en las redes detectadas, "
                                    + "no en una medición directa de interferencias."
                    );

                } else {

                    tvWifiChannelRecommendation.setText(
                            "No se detectaron redes en la banda de 2.4 GHz "
                                    + "para calcular una recomendación."
                    );
                }
            });
        });

    } catch (RejectedExecutionException e) {

        wifiChannelScanning = false;

        wifiChannelProgress.setVisibility(View.GONE);

        tvWifiChannelSummary.setText(
                "No se pudo iniciar el análisis."
        );

        Ui.toast(this, "Inténtalo nuevamente.");
    }
}


private String buildWifiChannelReport() {

    if (lastWifiChannelResults == null ||
            lastWifiChannelResults.isEmpty()) {
        return "";
    }

    StringBuilder report = new StringBuilder();

    report.append("CERTWATCH - ANALISIS DE CANALES WIFI\n");
    report.append("Fecha: ")
            .append(new java.text.SimpleDateFormat(
                    "dd/MM/yyyy HH:mm:ss",
                    java.util.Locale.getDefault()
            ).format(new java.util.Date()))
            .append("\n\n");

    report.append("RESUMEN\n");

    if (tvWifiChannelSummary != null) {
        report.append(tvWifiChannelSummary.getText())
                .append("\n\n");
    }

    report.append("REDES DETECTADAS\n\n");

    for (WifiTool.WifiNetwork network : lastWifiChannelResults) {

        report.append("SSID: ")
                .append(network.ssid)
                .append("\nBSSID: ")
                .append(network.bssid)
                .append("\nSeñal: ")
                .append(network.signal)
                .append(" dBm")
                .append("\nCalidad: ")
                .append(network.quality)
                .append("\nBanda: ")
                .append(network.band)
                .append("\nCanal: ")
                .append(network.channel)
                .append("\nFrecuencia: ")
                .append(network.frequency)
                .append(" MHz")
                .append("\nSeguridad: ")
                .append(network.security)
                .append("\nAncho: ")
                .append(network.channelWidth)
                .append("\n\n");
    }

    report.append("RECOMENDACION\n");

    if (tvWifiChannelRecommendation != null) {
        report.append(tvWifiChannelRecommendation.getText());
    }

    return report.toString();
}


private void exportWifiChannelTxt() {

    if (wifiChannelScanning) {
        Ui.toast(this, "Espera a que termine el análisis.");
        return;
    }

    String report = buildWifiChannelReport();

    if (report.trim().isEmpty()) {
        Ui.toast(this, "No hay resultados para exportar.");
        return;
    }

    exportReport(
            "CertWatch_Canales_WiFi",
            report
    );
}


private void exportWifiChannelPdf() {

    if (wifiChannelScanning) {
        Ui.toast(this, "Espera a que termine el análisis.");
        return;
    }

    String report = buildWifiChannelReport();

    if (report.trim().isEmpty()) {
        Ui.toast(this, "No hay resultados para exportar.");
        return;
    }

    pendingPdfContent = report;

    exportPdfReport(
            "CertWatch_Canales_WiFi",
            report
    );
}
    
    
private void saveWifiChannelAnalysis() {

    if (wifiChannelScanning) {
        Ui.toast(this, "Espera a que termine el análisis.");
        return;
    }

    String report = buildWifiChannelReport();

    if (report.trim().isEmpty()) {
        Ui.toast(this, "No hay resultados para guardar.");
        return;
    }

    try {

        android.content.SharedPreferences preferences =
                getSharedPreferences(
                        WIFI_CHANNEL_HISTORY_PREFS,
                        MODE_PRIVATE
                );

        String savedData = preferences.getString(
                WIFI_CHANNEL_HISTORY_KEY,
                "[]"
        );

        org.json.JSONArray oldHistory =
                new org.json.JSONArray(savedData);

        org.json.JSONArray newHistory =
                new org.json.JSONArray();

        org.json.JSONObject entry =
                new org.json.JSONObject();

        long timestamp = System.currentTimeMillis();

        entry.put("timestamp", timestamp);
        entry.put("report", report);

        newHistory.put(entry);

        for (int i = 0;
             i < oldHistory.length() && i < 19;
             i++) {

            newHistory.put(oldHistory.getJSONObject(i));
        }

        boolean saved = preferences.edit()
                .putString(
                        WIFI_CHANNEL_HISTORY_KEY,
                        newHistory.toString()
                )
                .commit();

        if (saved) {
            Ui.toast(this, "Análisis guardado correctamente.");
        } else {
            Ui.toast(this, "No se pudo guardar el análisis.");
        }

    } catch (Exception e) {

        Ui.toast(this, "Error al guardar el análisis.");
    }
}


private void showWifiChannelHistory() {

    try {

        android.content.SharedPreferences preferences =
                getSharedPreferences(
                        WIFI_CHANNEL_HISTORY_PREFS,
                        MODE_PRIVATE
                );

        String savedData = preferences.getString(
                WIFI_CHANNEL_HISTORY_KEY,
                "[]"
        );

        org.json.JSONArray history =
                new org.json.JSONArray(savedData);

        if (history.length() == 0) {
            Ui.toast(this, "Todavía no hay análisis guardados.");
            return;
        }

        java.util.ArrayList<String> labels =
                new java.util.ArrayList<>();

        java.util.ArrayList<String> reports =
                new java.util.ArrayList<>();

        java.text.SimpleDateFormat dateFormat =
                new java.text.SimpleDateFormat(
                        "dd/MM/yyyy HH:mm:ss",
                        java.util.Locale.getDefault()
                );

        for (int i = 0; i < history.length(); i++) {

            org.json.JSONObject entry =
                    history.getJSONObject(i);

            long timestamp = entry.getLong("timestamp");

            String report = entry.getString("report");

            labels.add(
                    "Análisis " + (i + 1)
                            + " - "
                            + dateFormat.format(
                                    new java.util.Date(timestamp)
                            )
            );

            reports.add(report);
        }

        String[] items = labels.toArray(new String[0]);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Historial de canales Wi-Fi")
                .setItems(items, (dialog, which) -> {

                    TextView content = new TextView(this);

                    content.setText(reports.get(which));
                    content.setTextIsSelectable(true);

                    int padding = Ui.dp(this, 16);

                    content.setPadding(
                            padding,
                            padding,
                            padding,
                            padding
                    );

                    android.widget.ScrollView scroll =
                            new android.widget.ScrollView(this);

                    scroll.addView(content);

                    new MaterialAlertDialogBuilder(this)
                            .setTitle(labels.get(which))
                            .setView(scroll)
                            .setPositiveButton("Cerrar", null)
                            .show();
                })
                .setNegativeButton("Cerrar", null)
                .show();

    } catch (Exception e) {

        Ui.toast(this, "No se pudo consultar el historial.");
    }
}
    

    
 // cambio aqui
private void requestWifiChannelScan() {

    if (!isWifiTool() || isFinishing() || isDestroyed()) {
        return;
    }

    if (running) {
        Ui.toast(
                this,
                "Detén el diagnóstico actual antes de analizar canales."
        );
        return;
    }

    if (pendingWifiChannelScan) {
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
        startWifiChannelScan();
        return;
    }

    pendingWifiChannelScan = true;

    permLauncher.launch(
            required.toArray(new String[0])
    );
}
// fin del cambio
    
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

        if (chunk.isEmpty() || tvOut == null) {
            return;
        }

        tvOut.append(chunk);

        if (tvOut.length() > MAX_CHARS) {

            CharSequence text = tvOut.getText();

            tvOut.setText(
                    text.subSequence(
                            text.length() - MAX_CHARS / 2,
                            text.length()
                    )
            );
        }

        if (scroll != null) {

            scroll.post(() -> {

                if (!uiDestroyed &&
                        !isFinishing() &&
                        !isDestroyed()) {

                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    // =========================================================
    // PRUEBAS EXTERNAS DE VELOCIDAD
    // =========================================================

    private void initializeSpeedExternalPanel() {

        mainScroll = findViewById(R.id.mainScroll);
        speedExternalPanel = findViewById(R.id.speedExternalPanel);
        speedOptionsCard = findViewById(R.id.speedOptionsCard);
        speedProviderButtons = findViewById(R.id.speedProviderButtons);
        speedWebView = findViewById(R.id.speedWebView);
        speedWebProgress = findViewById(R.id.speedWebProgress);
        speedWebSwipe = findViewById(R.id.speedWebSwipe);

        if (mainScroll == null
                || speedExternalPanel == null
                || speedOptionsCard == null
                || speedProviderButtons == null
                || speedWebView == null
                || speedWebProgress == null
                || speedWebSwipe == null) {

            Ui.toast(
                    this,
                    "No se encontró el panel de pruebas externas."
            );

            return;
        }

        speedOptionsCard.setVisibility(View.VISIBLE);
        speedProviderButtons.setVisibility(View.VISIBLE);

        int primaryColor = MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorPrimary,
                Color.BLUE
        );

        int onPrimaryColor = MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorOnPrimary,
                Color.WHITE
        );

        View fast = findViewById(R.id.btnSpeedFast);
        View ookla = findViewById(R.id.btnSpeedOokla);
        View cloudflare = findViewById(R.id.btnSpeedCloudflare);
        View back = findViewById(R.id.btnSpeedBack);

        applySpeedButtonStyle(fast, primaryColor, onPrimaryColor);
        applySpeedButtonStyle(ookla, primaryColor, onPrimaryColor);
        applySpeedButtonStyle(cloudflare, primaryColor, onPrimaryColor);
        applySpeedButtonStyle(back, primaryColor, onPrimaryColor);

        if (back != null) {
            back.setOnClickListener(v -> closeSpeedExternalPanel());
        }

        if (fast != null) {
            fast.setOnClickListener(v ->
                    openSpeedProvider("Fast", URL_FAST)
            );
        }

        if (ookla != null) {
            ookla.setOnClickListener(v ->
                    openSpeedProvider("Speedtest de Ookla", URL_OOKLA)
            );
        }

        if (cloudflare != null) {
            cloudflare.setOnClickListener(v ->
                    openSpeedProvider("Cloudflare", URL_CLOUDFLARE)
            );
        }

        configureSpeedWebView();

        speedExternalPanel.setVisibility(View.GONE);
        speedPanelVisible = false;
    }

    private void applySpeedButtonStyle(
            View view,
            int backgroundColor,
            int textColor
    ) {

        if (!(view instanceof MaterialButton)) {
            return;
        }

        MaterialButton button = (MaterialButton) view;

        int[][] states = new int[][]{
                new int[]{-android.R.attr.state_enabled},
                new int[]{android.R.attr.state_pressed},
                new int[]{android.R.attr.state_focused},
                new int[]{}
        };

        int[] colors = new int[]{
                backgroundColor,
                backgroundColor,
                backgroundColor,
                backgroundColor
        };

        ColorStateList solidBackground =
                new ColorStateList(states, colors);

        button.setBackgroundTintMode(PorterDuff.Mode.SRC_IN);
        button.setBackgroundTintList(solidBackground);
        button.setTextColor(textColor);

        button.setIconTint(
                ColorStateList.valueOf(textColor)
        );

        button.setStrokeWidth(0);

        button.setRippleColor(
                ColorStateList.valueOf(
                        (textColor & 0x00FFFFFF) | 0x30000000
                )
        );

        button.setAlpha(1.0f);
        button.setEnabled(true);
    }

    private void configureSpeedWebView() {

        if (speedWebView == null) {
            return;
        }

        WebSettings settings = speedWebView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(
                WebSettings.MIXED_CONTENT_NEVER_ALLOW
        );

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(speedWebView, true);

        speedWebSwipe.setColorSchemeColors(
                MaterialColors.getColor(
                        this,
                        com.google.android.material.R.attr.colorPrimary,
                        Color.BLUE
                )
        );

        speedWebSwipe.setOnRefreshListener(() -> {

            if (speedWebView != null && speedPanelVisible) {
                speedWebView.reload();
            } else {
                speedWebSwipe.setRefreshing(false);
            }
        });

        speedWebView.setWebChromeClient(new WebChromeClient() {

            @Override
            public void onProgressChanged(WebView view, int newProgress) {

                if (speedWebProgress == null) {
                    return;
                }

                speedWebProgress.setProgress(newProgress);

                speedWebProgress.setVisibility(
                        newProgress >= 100
                                ? View.GONE
                                : View.VISIBLE
                );
            }
        });

        speedWebView.setWebViewClient(new WebViewClient() {

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view,
                    WebResourceRequest request
            ) {

                if (request == null || request.getUrl() == null) {
                    return true;
                }

                return !isAllowedWebUrl(
                        request.getUrl().toString()
                );
            }

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view,
                    String url
            ) {
                return !isAllowedWebUrl(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);

                if (speedWebSwipe != null) {
                    speedWebSwipe.setRefreshing(false);
                }

                if (speedWebProgress != null) {
                    speedWebProgress.setVisibility(View.GONE);
                }
            }

            @Override
            public void onReceivedError(
                    WebView view,
                    WebResourceRequest request,
                    WebResourceError error
            ) {
                super.onReceivedError(view, request, error);

                if (request != null && request.isForMainFrame()) {

                    if (speedWebSwipe != null) {
                        speedWebSwipe.setRefreshing(false);
                    }

                    if (speedWebProgress != null) {
                        speedWebProgress.setVisibility(View.GONE);
                    }

                    Ui.toast(
                            ToolActivity.this,
                            "No se pudo cargar la página. Comprueba tu conexión."
                    );
                }
            }

            @Override
            public void onReceivedSslError(
                    WebView view,
                    SslErrorHandler handler,
                    SslError error
            ) {
                handler.cancel();

                if (speedWebSwipe != null) {
                    speedWebSwipe.setRefreshing(false);
                }

                if (speedWebProgress != null) {
                    speedWebProgress.setVisibility(View.GONE);
                }

                Ui.toast(
                        ToolActivity.this,
                        "La página presentó un error de certificado."
                );
            }
        });
    }

    private boolean isAllowedWebUrl(String url) {

        if (url == null) {
            return false;
        }

        Uri uri = Uri.parse(url);

        String scheme = uri.getScheme();

        return "https".equalsIgnoreCase(scheme)
                || "http".equalsIgnoreCase(scheme);
    }

    private void openSpeedProvider(String name, String url) {

        showSpeedExternalPanel();
        loadSpeedProvider(name, url);
    }

    private void showSpeedExternalPanel() {

        if (!isSpeedTool()
                || speedExternalPanel == null
                || mainScroll == null) {
            return;
        }

        mainScroll.setVisibility(View.GONE);
        speedExternalPanel.setVisibility(View.VISIBLE);
        if (speedTabs != null) {
            speedTabs.setVisibility(View.GONE);
        }

        speedPanelVisible = true;

        if (toolbar != null) {
            toolbar.setTitle("Pruebas externas de velocidad");
        }

        if (speedWebProgress != null) {
            speedWebProgress.setProgress(0);
            speedWebProgress.setVisibility(View.GONE);
        }

        if (speedWebSwipe != null) {
            speedWebSwipe.setRefreshing(false);
        }
    }

    /**
     * Carga el proveedor después de aplicar el proxy del perfil Redes.
     *
     * NONE:
     *   Conexión directa, sin proxy.
     *
     * SYSTEM:
     *   Utiliza la configuración de proxy del sistema Android.
     *
     * MANUAL:
     *   Utiliza HTTP, HTTPS o SOCKS configurado en ProxySettings.
     */
    private void loadSpeedProvider(String name, String url) {

        if (!speedPanelVisible || speedWebView == null) {
            return;
        }

        if (!isAllowedWebUrl(url)) {
            Ui.toast(this, "Dirección web no permitida.");
            return;
        }

        if (toolbar != null) {
            toolbar.setTitle(name);
        }

        if (speedWebSwipe != null) {
            speedWebSwipe.setRefreshing(false);
        }

        if (speedWebProgress != null) {
            speedWebProgress.setProgress(0);
            speedWebProgress.setVisibility(View.VISIBLE);
        }

        if (!WebViewFeature.isFeatureSupported(
                WebViewFeature.PROXY_OVERRIDE
        )) {

            if (speedWebProgress != null) {
                speedWebProgress.setVisibility(View.GONE);
            }

            Ui.toast(
                    this,
                    "El componente WebView instalado no admite "
                            + "la configuración de proxy requerida."
            );

            return;
        }

        final int requestId = ++speedProxyRequestId;

        final String mode = ProxySettings.getMode(
                getApplicationContext(),
                ProxySettings.PROFILE_NETWORK
        );

        final Executor executor =
                ContextCompat.getMainExecutor(this);

        final ProxyController controller =
                ProxyController.getInstance();

        Runnable loadPage = () -> {

            if (uiDestroyed
                    || isFinishing()
                    || isDestroyed()
                    || !speedPanelVisible
                    || requestId != speedProxyRequestId
                    || speedWebView == null) {
                return;
            }

            speedWebView.loadUrl(url);
        };

        try {

            // Proxy del sistema: retirar el override de WebView.
            if (ProxySettings.MODE_SYSTEM.equalsIgnoreCase(mode)) {

                speedProxyOverrideActive = false;

                controller.clearProxyOverride(
                        executor,
                        loadPage
                );

                return;
            }

            ProxyConfig.Builder builder =
                    new ProxyConfig.Builder();

            // Sin proxy: configuración vacía para conexión directa.
            if (ProxySettings.MODE_NONE.equalsIgnoreCase(mode)) {

                ProxyConfig config = builder.build();

                speedProxyOverrideActive = true;

                controller.setProxyOverride(
                        config,
                        executor,
                        loadPage
                );

                return;
            }

            // Configuración manual.
            if (!ProxySettings.MODE_MANUAL.equalsIgnoreCase(mode)) {

                if (speedWebProgress != null) {
                    speedWebProgress.setVisibility(View.GONE);
                }

                Ui.toast(
                        this,
                        "El modo de proxy configurado no es válido."
                );

                return;
            }

            String proxyType = ProxySettings.getProxyType(
                    getApplicationContext(),
                    ProxySettings.PROFILE_NETWORK
            );

            if (ProxySettings.TYPE_SOCKS.equalsIgnoreCase(proxyType)) {

                String host = ProxySettings.getSocksHost(
                        getApplicationContext(),
                        ProxySettings.PROFILE_NETWORK
                );

                int port = ProxySettings.getSocksPort(
                        getApplicationContext(),
                        ProxySettings.PROFILE_NETWORK
                );

                if (host == null || host.trim().isEmpty()
                        || port < 1 || port > 65535) {

                    if (speedWebProgress != null) {
                        speedWebProgress.setVisibility(View.GONE);
                    }

                    Ui.toast(
                            this,
                            "Configura un servidor SOCKS válido en el perfil Redes."
                    );

                    return;
                }

                builder.addProxyRule(
                        "socks://"
                                + formatProxyHost(host)
                                + ":"
                                + port
                );

            } else if (ProxySettings.TYPE_HTTP.equalsIgnoreCase(proxyType)) {

                String httpHost = ProxySettings.getHttpHost(
                        getApplicationContext(),
                        ProxySettings.PROFILE_NETWORK
                );

                int httpPort = ProxySettings.getHttpPort(
                        getApplicationContext(),
                        ProxySettings.PROFILE_NETWORK
                );

                String httpsHost = ProxySettings.getHttpsHost(
                        getApplicationContext(),
                        ProxySettings.PROFILE_NETWORK
                );

                int httpsPort = ProxySettings.getHttpsPort(
                        getApplicationContext(),
                        ProxySettings.PROFILE_NETWORK
                );

                if (httpHost != null
                        && !httpHost.trim().isEmpty()
                        && httpPort >= 1
                        && httpPort <= 65535) {

                    builder.addProxyRule(
                            formatProxyHost(httpHost) + ":" + httpPort,
                            ProxyConfig.MATCH_HTTP
                    );
                }

                if (httpsHost != null
                        && !httpsHost.trim().isEmpty()
                        && httpsPort >= 1
                        && httpsPort <= 65535) {

                    builder.addProxyRule(
                            formatProxyHost(httpsHost) + ":" + httpsPort,
                            ProxyConfig.MATCH_HTTPS
                    );
                }

                if ((httpHost == null || httpHost.trim().isEmpty()
                        || httpPort < 1 || httpPort > 65535)
                        && (httpsHost == null || httpsHost.trim().isEmpty()
                        || httpsPort < 1 || httpsPort > 65535)) {

                    if (speedWebProgress != null) {
                        speedWebProgress.setVisibility(View.GONE);
                    }

                    Ui.toast(
                            this,
                            "Configura al menos un proxy HTTP o HTTPS válido."
                    );

                    return;
                }

            } else {

                if (speedWebProgress != null) {
                    speedWebProgress.setVisibility(View.GONE);
                }

                Ui.toast(
                        this,
                        "El tipo de proxy manual no es válido."
                );

                return;
            }

            addSpeedProxyBypassRules(builder);

            ProxyConfig config = builder.build();

            speedProxyOverrideActive = true;

            controller.setProxyOverride(
                    config,
                    executor,
                    loadPage
            );

        } catch (Exception e) {

            if (speedWebProgress != null) {
                speedWebProgress.setVisibility(View.GONE);
            }

            String message = e.getMessage();

            if (message == null || message.trim().isEmpty()) {
                message = e.getClass().getSimpleName();
            }

            Ui.toast(
                    this,
                    "No se pudo configurar el proxy: " + message
            );
        }
    }

    /**
     * Normaliza direcciones IPv6 para usarlas en una regla de proxy.
     */
    private String formatProxyHost(String host) {

        if (host == null) {
            return "";
        }

        String value = host.trim();

        if (value.startsWith("[") && value.endsWith("]")) {
            return value;
        }

        if (value.contains(":")) {
            return "[" + value + "]";
        }

        return value;
    }

    /**
     * Incorpora las exclusiones configuradas en ProxySettings.
     *
     * Ejemplos:
     *   *.desoft.cu
     *   .desoft.cu
     *   servidor.local
     *   192.168.1.10
     */
    private void addSpeedProxyBypassRules(
            ProxyConfig.Builder builder
    ) {

        String bypassList = ProxySettings.getBypassList(
                getApplicationContext(),
                ProxySettings.PROFILE_NETWORK
        );

        if (bypassList == null || bypassList.trim().isEmpty()) {
            return;
        }

        String[] patterns = bypassList.split("[,;\\s]+");

        for (String item : patterns) {

            if (item == null) {
                continue;
            }

            String pattern = item.trim();

            if (pattern.isEmpty()) {
                continue;
            }

            // Normalizar el formato .dominio para convertirlo
            // en una exclusión de subdominios.
            if (pattern.startsWith(".") && pattern.length() > 1) {
                pattern = "*" + pattern;
            }

            try {
                builder.addBypassRule(pattern);
            } catch (IllegalArgumentException ignored) {
                // Una regla inválida no debe impedir cargar
                // el resto de las exclusiones configuradas.
            }
        }
    }

    /**
     * Retira el proxy específico de WebView.
     *
     * Se ejecuta al cerrar el panel y al destruir la actividad.
     * También invalida cualquier carga pendiente.
     */
    private void clearSpeedProxyOverride() {

        speedProxyRequestId++;

        speedProxyOverrideActive = false;

        if (!WebViewFeature.isFeatureSupported(
                WebViewFeature.PROXY_OVERRIDE
        )) {
            return;
        }

        try {

            ProxyController.getInstance().clearProxyOverride(
                    ContextCompat.getMainExecutor(this),
                    () -> {
                        // El proxy del sistema vuelve a ser el comportamiento
                        // utilizado por WebView después de retirar el override.
                    }
            );

        } catch (Exception ignored) {
            // La actividad puede estar finalizando.
        }
    }

    private void closeSpeedExternalPanel() {

        // Retirar el override antes de abandonar las pruebas externas.
        clearSpeedProxyOverride();

        if (speedWebView != null) {
            speedWebView.stopLoading();
        }

        if (speedWebSwipe != null) {
            speedWebSwipe.setRefreshing(false);
        }

        if (speedExternalPanel != null) {
            speedExternalPanel.setVisibility(View.GONE);
        }

        if (mainScroll != null) {
            mainScroll.setVisibility(View.VISIBLE);
        }
        if (speedTabs != null) {
            speedTabs.setVisibility(View.VISIBLE);
        }

        speedPanelVisible = false;

        if (toolbar != null) {
            if (isSpeedTool() && panelSpeedTest != null
                    && panelSpeedTest.getVisibility() == View.VISIBLE) {
                toolbar.setTitle("Mide velocidad");
            } else if (isSpeedTool()) {
                toolbar.setTitle("Mide latencia");
            } else {
                toolbar.setTitle(originalToolbarTitle);
            }
        }

        if (speedWebProgress != null) {
            speedWebProgress.setVisibility(View.GONE);
        }
    }

    @Override
    public void onBackPressed() {

        if (speedPanelVisible) {

            if (speedWebView != null &&
                    speedWebView.canGoBack()) {

                speedWebView.goBack();

            } else {

                closeSpeedExternalPanel();
            }

            return;
        }

        super.onBackPressed();
    }

    // =========================================================
    // RESULTADOS COMPLETOS Y EXPORTACIÓN GENERAL
    // =========================================================

    private void showFullOutputDialog() {

        if (tvOut == null || isFinishing() || isDestroyed()) {
            return;
        }

        flush();

        final String result = tvOut.getText().toString();

        if (result.trim().isEmpty()
                || "Los resultados aparecerán aquí.".equals(result.trim())) {

            Ui.toast(this, "Todavía no hay resultados para mostrar");
            return;
        }

        ScrollView dialogScroll = new ScrollView(this);
        dialogScroll.setFillViewport(true);
        dialogScroll.setVerticalScrollBarEnabled(true);
        dialogScroll.setHorizontalScrollBarEnabled(false);

        TextView fullText = new TextView(this);

        fullText.setText(result);
        fullText.setTextSize(14);
        fullText.setTextIsSelectable(true);
        fullText.setGravity(Gravity.START);
        fullText.setTypeface(Typeface.MONOSPACE);
        fullText.setLineSpacing(Ui.dp(this, 2), 1.0f);

        int textColor = MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorOnSurface,
                Color.BLACK
        );

        fullText.setTextColor(textColor);

        fullText.setPadding(
                Ui.dp(this, 16),
                Ui.dp(this, 16),
                Ui.dp(this, 16),
                Ui.dp(this, 16)
        );

        dialogScroll.addView(
                fullText,
                new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Resultado completo")
                .setNeutralButton("Copiar", (d, which) ->
                        Ui.copy(this, tool.title(), result)
                )
                .setNegativeButton("Limpiar", (d, which) ->
                        clearGenericResults()
                )
                .setPositiveButton("Exportar", (d, which) ->
                        exportReport(
                                tool.title(),
                                result
                        )
                )
                .create();

        dialog.setView(
                dialogScroll,
                Ui.dp(this, 8),
                Ui.dp(this, 4),
                Ui.dp(this, 8),
                Ui.dp(this, 4)
        );

        dialog.setOnShowListener(d -> {

            if (dialog.getWindow() != null) {

                int screenHeight = getResources()
                        .getDisplayMetrics()
                        .heightPixels;

                int dialogHeight = (int) (screenHeight * 0.78f);

                dialog.getWindow().setLayout(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dialogHeight
                );
            }
        });

        dialog.show();
    }

   
private void clearGenericResults() {

    if (running) {
        Ui.toast(
                this,
                "Detén la prueba antes de limpiar los resultados."
        );
        return;
    }

    Bg.MAIN.removeCallbacks(flushRunnable);

    synchronized (pending) {
        pending.setLength(0);
        flushScheduled = false;
    }

    if (tvOut != null) {
        tvOut.setText("");
    }

    // LIMPIAR GRAFICO DEL DIAGNOSTICO WIFI
    if (wifiSignalChart != null) {
        wifiSignalChart.setNetworks(null);
    }

    if (wifiSignalChartContainer != null) {
        wifiSignalChartContainer.setVisibility(View.GONE);
    }

    Ui.toast(this, "Resultados limpiados");
}
 

    private void shareGenericReport() {

        if (running) {
            Ui.toast(
                    this,
                    "Espera a que termine la prueba para compartir el informe completo."
            );
            return;
        }

        if (tvOut == null) {
            Ui.toast(this, "No hay resultados para compartir");
            return;
        }

        flush();

        String content = tvOut.getText().toString();

        if (content.trim().isEmpty()
                || "Los resultados aparecerán aquí.".equals(content.trim())) {

            Ui.toast(this, "No hay resultados para compartir");
            return;
        }

        shareReport(tool.title(), content);
    }

    
private void exportGenericReport() {

    if (running) {
        Ui.toast(
                this,
                "Espera a que termine la prueba para exportar el informe."
        );
        return;
    }

    if (tvOut == null) {
        Ui.toast(this, "No hay resultados para exportar");
        return;
    }

    flush();

    String content = tvOut.getText().toString();

    if (content.trim().isEmpty()) {
        Ui.toast(this, "No hay resultados para exportar");
        return;
    }

    if (isWifiTool()) {

        new MaterialAlertDialogBuilder(this)
                .setTitle("Exportar diagnóstico Wi-Fi")
                .setMessage("Selecciona el formato del informe.")
                .setPositiveButton("PDF", (dialog, which) -> {

                    pendingPdfContent = content;

                    exportPdfReport(
                            "CertWatch_Diagnostico_WiFi",
                            content
                    );
                })
                .setNegativeButton("TXT", (dialog, which) -> {
                    exportReport(tool.title(), content);
                })
                .setNeutralButton("Cancelar", null)
                .show();

        return;
    }

    exportReport(tool.title(), content);
}


    private void exportReport(String title, String content) {

        if (content == null || content.trim().isEmpty()) {
            Ui.toast(this, "No hay contenido para exportar");
            return;
        }

        pendingExportContent = content;

        try {

            exportLauncher.launch(
                    createFileName(title)
            );

        } catch (Exception e) {

            pendingExportContent = "";

            Ui.toast(
                    this,
                    "No se pudo abrir el selector para guardar el archivo."
            );
        }
    }

    private String createFileName(String title) {

        String name = title == null ? "CertWatch" : title.trim();

        name = name.replaceAll("[^a-zA-Z0-9_-]", "_");

        if (name.isEmpty()) {
            name = "CertWatch";
        }

        return name + "_Informe.txt";
    }

    private void writeExportFile(Uri uri) {

        if (uri == null) {
            pendingExportContent = "";
            return;
        }

        if (pendingExportContent == null ||
                pendingExportContent.trim().isEmpty()) {

            Ui.toast(this, "No hay contenido para exportar");
            return;
        }

        try (OutputStream outputStream =
                     getContentResolver().openOutputStream(uri, "w")) {

            if (outputStream == null) {
                throw new IllegalStateException(
                        "No se pudo abrir el archivo"
                );
            }

            outputStream.write(
                    pendingExportContent.getBytes(StandardCharsets.UTF_8)
            );

            outputStream.flush();

            Ui.toast(this, "Informe TXT guardado correctamente");

        } catch (Exception e) {

            Ui.toast(
                    this,
                    "Error al guardar el informe: "
                            + (e.getMessage() == null
                            ? "error de escritura"
                            : e.getMessage())
            );

        } finally {

            pendingExportContent = "";
        }
    }

    // =========================================================
    // LISTAS NEGRAS DNSBL
    // =========================================================

    private void initializeBlacklist() {

        blacklistForm = findViewById(R.id.blacklistForm);
        btnBlacklistRun = findViewById(R.id.btnBlacklistRun);
        blacklistProgress = findViewById(R.id.blacklistProgress);
        tvBlacklistSummary = findViewById(R.id.tvBlacklistSummary);
        blacklistResults = findViewById(R.id.blacklistResults);

        if (blacklistForm == null
                || btnBlacklistRun == null
                || blacklistProgress == null
                || tvBlacklistSummary == null
                || blacklistResults == null) {
            return;
        }

        blacklistForm.removeAllViews();

        blacklistTarget = createBlacklistInput(
                "IP o dominio",
                "Ejemplo: 8.8.8.8 o ejemplo.com",
                InputType.TYPE_CLASS_TEXT
        );

        blacklistResolver = createBlacklistInput(
                "Servidor DNS",
                "8.8.8.8",
                InputType.TYPE_CLASS_TEXT
        );

        blacklistResolver.setText("8.8.8.8");

        addBlacklistActionButtons();

        btnBlacklistRun.setOnClickListener(v -> runBlacklist());

        blacklistProgress.setVisibility(View.GONE);

        tvBlacklistSummary.setText(
                "Introduce una IP o dominio para consultar las listas negras."
        );

        blacklistResults.removeAllViews();
    }

    private TextInputEditText createBlacklistInput(
            String hint,
            String placeholder,
            int inputType
    ) {

        TextInputLayout layout = new TextInputLayout(
                this,
                null,
                com.google.android.material.R.attr.textInputOutlinedStyle
        );

        layout.setHint(hint);
        layout.setPlaceholderText(placeholder);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        params.topMargin = Ui.dp(this, 8);

        layout.setLayoutParams(params);

        TextInputEditText editText =
                new TextInputEditText(layout.getContext());

        editText.setSingleLine(true);
        editText.setInputType(inputType);
        editText.setHint(null);

        layout.addView(editText);
        blacklistForm.addView(layout);

        return editText;
    }

    // =========================================================
    // BOTONES DNSBL
    // =========================================================

    private void addBlacklistActionButtons() {

        // FILA 1: COPIAR | COMPARTIR

        LinearLayout firstRow = new LinearLayout(this);
        firstRow.setOrientation(LinearLayout.HORIZONTAL);
        firstRow.setGravity(Gravity.CENTER);
        firstRow.setPadding(
                0,
                Ui.dp(this, 8),
                0,
                Ui.dp(this, 3)
        );

        MaterialButton copy = new MaterialButton(this);
        copy.setText("Copiar");

        copy.setOnClickListener(v -> {

            if (blacklistRunning) {
                Ui.toast(this, "Espera a que termine la comprobación.");
                return;
            }

            if (blacklistReport.trim().isEmpty()) {
                Ui.toast(this, "Todavía no hay un informe disponible");
            } else {
                Ui.copy(
                        this,
                        "Informe de listas negras",
                        blacklistReport
                );
            }
        });

        MaterialButton share = new MaterialButton(this);
        share.setText("Compartir");

        share.setOnClickListener(v -> {

            if (blacklistRunning) {
                Ui.toast(this, "Espera a que termine la comprobación.");
                return;
            }

            shareReport(
                    "Informe de listas negras",
                    blacklistReport
            );
        });

        firstRow.addView(copy, createActionButtonParams());
        firstRow.addView(share, createActionButtonParams());

        blacklistForm.addView(firstRow);

        // FILA 2: EXPORTAR TXT | LIMPIAR

        LinearLayout secondRow = new LinearLayout(this);
        secondRow.setOrientation(LinearLayout.HORIZONTAL);
        secondRow.setGravity(Gravity.CENTER);
        secondRow.setPadding(
                0,
                Ui.dp(this, 3),
                0,
                Ui.dp(this, 3)
        );

        MaterialButton export = new MaterialButton(this);
        export.setText("Exportar TXT");

        export.setOnClickListener(v -> {

            if (blacklistRunning) {
                Ui.toast(this, "Espera a que termine la comprobación.");
                return;
            }

            exportReport(
                    "CertWatch_Listas_Negras",
                    blacklistReport
            );
        });

        MaterialButton clear = new MaterialButton(this);
        clear.setText("Limpiar");

        clear.setOnClickListener(v -> clearBlacklistResults());

        secondRow.addView(export, createActionButtonParams());
        secondRow.addView(clear, createActionButtonParams());

        blacklistForm.addView(secondRow);

        // FILA 3: HISTORIAL | EXPORTAR PDF

        LinearLayout thirdRow = new LinearLayout(this);
        thirdRow.setOrientation(LinearLayout.HORIZONTAL);
        thirdRow.setGravity(Gravity.CENTER);
        thirdRow.setPadding(
                0,
                Ui.dp(this, 3),
                0,
                Ui.dp(this, 8)
        );

        MaterialButton history = new MaterialButton(this);
        history.setText("Historial");
        history.setIconResource(R.drawable.ic_event);

        history.setOnClickListener(v -> showBlacklistHistory());

        MaterialButton exportPdf = new MaterialButton(this);
        exportPdf.setText("Exportar PDF");

        exportPdf.setOnClickListener(v -> {

            if (blacklistRunning) {
                Ui.toast(this, "Espera a que termine la comprobación.");
                return;
            }

            exportPdfReport(
                    "CertWatch_Listas_Negras",
                    blacklistReport
            );
        });

        thirdRow.addView(
                history,
                createActionButtonParams()
        );

        thirdRow.addView(
                exportPdf,
                createActionButtonParams()
        );

        blacklistForm.addView(thirdRow);
    }

    private LinearLayout.LayoutParams createActionButtonParams() {

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );

        params.setMargins(
                Ui.dp(this, 3),
                0,
                Ui.dp(this, 3),
                0
        );

        return params;
    }

    // =========================================================
    // LIMPIAR RESULTADOS DNSBL
    // =========================================================

    private void clearBlacklistResults() {

        if (blacklistRunning) {
            Ui.toast(
                    this,
                    "Espera a que termine la comprobación antes de limpiar."
            );
            return;
        }

        blacklistReport = "";

        if (blacklistResults != null) {
            blacklistResults.removeAllViews();
        }

        if (tvBlacklistSummary != null) {
            tvBlacklistSummary.setText(
                    "Introduce una IP o dominio para consultar las listas negras."
            );
        }

        Ui.toast(this, "Resultados de listas negras limpiados");
    }

    // =========================================================
    // EJECUTAR COMPROBACIÓN DNSBL
    // =========================================================

    private void runBlacklist() {

        if (blacklistRunning || uiDestroyed) {
            return;
        }

        if (blacklistTarget == null
                || blacklistResolver == null
                || btnBlacklistRun == null
                || blacklistProgress == null
                || tvBlacklistSummary == null
                || blacklistResults == null) {

            Ui.toast(this, "No se pudo inicializar la comprobación DNSBL");
            return;
        }

        String target = blacklistTarget.getText() == null
                ? ""
                : blacklistTarget.getText().toString().trim();

        String resolver = blacklistResolver.getText() == null
                ? ""
                : blacklistResolver.getText().toString().trim();

        if (target.isEmpty()) {
            blacklistTarget.setError("Introduce una IP o dominio");
            blacklistTarget.requestFocus();
            return;
        }

        if (resolver.isEmpty()) {
            resolver = "8.8.8.8";
        }

        final String finalTarget = target;
        final String finalResolver = resolver;

        blacklistRunning = true;

        btnBlacklistRun.setEnabled(false);
        btnBlacklistRun.setAlpha(0.6f);

        if (btnBlacklistRun instanceof MaterialButton) {
            ((MaterialButton) btnBlacklistRun)
                    .setText("Comprobando...");
        }

        blacklistProgress.setVisibility(View.VISIBLE);

        tvBlacklistSummary.setText(
                "Consultando las listas negras. Espera un momento..."
        );

        blacklistResults.removeAllViews();
        blacklistReport = "";

        try {

            Bg.IO.execute(() -> {

                DnsblChecker.Result result = null;
                String error = null;

                try {

                    result = DnsblChecker.check(
                            finalTarget,
                            finalResolver,
                            5000
                    );

                } catch (Exception e) {

                    error = e.getMessage();

                    if (error == null || error.trim().isEmpty()) {
                        error = e.getClass().getSimpleName();
                    }
                }

                final DnsblChecker.Result finalResult = result;
                final String finalError = error;

                Bg.MAIN.post(() -> {

                    if (uiDestroyed ||
                            isFinishing() ||
                            isDestroyed()) {
                        return;
                    }

                    blacklistRunning = false;

                    btnBlacklistRun.setEnabled(true);
                    btnBlacklistRun.setAlpha(1.0f);

                    if (btnBlacklistRun instanceof MaterialButton) {
                        ((MaterialButton) btnBlacklistRun)
                                .setText("Comprobar listas negras");
                    }

                    blacklistProgress.setVisibility(View.GONE);

                    if (finalResult != null) {

                        showBlacklistResult(finalResult);

                    } else {

                        blacklistReport = "";

                        tvBlacklistSummary.setText(
                                "No se pudo completar la comprobación.\n"
                                        + finalError
                        );

                        addBlacklistMessage(
                                "NO CONCLUYENTE",
                                "No se obtuvo información suficiente para emitir un resultado.",
                                BG_YELLOW
                        );
                    }
                });
            });

        } catch (RejectedExecutionException e) {

            blacklistRunning = false;

            btnBlacklistRun.setEnabled(true);
            btnBlacklistRun.setAlpha(1.0f);

            if (btnBlacklistRun instanceof MaterialButton) {
                ((MaterialButton) btnBlacklistRun)
                        .setText("Comprobar listas negras");
            }

            blacklistProgress.setVisibility(View.GONE);

            Ui.toast(
                    this,
                    "No se pudo iniciar la comprobación."
            );
        }
    }

    // =========================================================
    // RESULTADO DNSBL Y REPUTACIÓN
    // =========================================================

    private void showBlacklistResult(DnsblChecker.Result result) {

        DnsblReputation.Score score =
                DnsblReputation.calculate(result);

        blacklistReport =
                result.toText()
                        + "\n\n"
                        + "========================================\n"
                        + "REPUTACIÓN DNSBL\n"
                        + "========================================\n\n"
                        + score.toText();

        StringBuilder summary = new StringBuilder();

        summary.append(result.getSummary());
        summary.append("\n\n");

        summary.append("Direcciones comprobadas: ")
                .append(result.addresses.size());

        summary.append("\nEn lista negra: ")
                .append(result.listed);

        summary.append("\nNo en lista negra: ")
                .append(result.notListed);

        summary.append("\nNo concluyente: ")
                .append(result.inconclusive);

        summary.append("\n\nREPUTACIÓN DNSBL: ");

        if (score.isAvailable()) {
            summary.append(score.value)
                    .append("/100");
        } else {
            summary.append("Sin datos suficientes");
        }

        summary.append("\n")
                .append(score.label);

        if (score.partial) {
            summary.append("\nEvaluación parcial");
        }

        tvBlacklistSummary.setText(summary.toString());

        blacklistResults.removeAllViews();

        if (result.entries.isEmpty()) {

            addBlacklistMessage(
                    "NO CONCLUYENTE",
                    "No se recibieron resultados de los proveedores consultados.",
                    BG_YELLOW
            );

        } else {

            addBlacklistLegend();

            for (DnsblChecker.Entry entry : result.entries) {

                if (entry.status == DnsblChecker.Status.LISTED) {

                    addBlacklistEntry(
                            "EN LISTA NEGRA",
                            entry.ip,
                            entry.provider,
                            BG_RED
                    );

                } else if (entry.status == DnsblChecker.Status.NOT_LISTED) {

                    addBlacklistEntry(
                            "NO EN LISTA NEGRA",
                            entry.ip,
                            entry.provider,
                            BG_GREEN
                    );

                } else {

                    addBlacklistEntry(
                            "NO CONCLUYENTE",
                            entry.ip,
                            entry.provider,
                            BG_YELLOW
                    );
                }
            }
        }

        try {

            DnsblHistoryStore.save(
                    getApplicationContext(),
                    result
            );

        } catch (JSONException e) {

            Ui.toast(
                    this,
                    "No se pudo guardar esta comprobación en el historial."
            );
        }

        if (result.listed > 0) {
            showBlacklistAlert(result, score);
        }
    }

    // =========================================================
    // ALERTA DE DETECCIÓN
    // =========================================================

    private void showBlacklistAlert(
            DnsblChecker.Result result,
            DnsblReputation.Score score
    ) {

        if (isFinishing() || isDestroyed()) {
            return;
        }

        String message =
                "Se detectaron direcciones incluidas en listas negras.\n\n"
                        + "Direcciones detectadas: "
                        + result.listed
                        + "\n\n"
                        + "Reputación DNSBL: "
                        + (score.isAvailable()
                        ? score.value + "/100"
                        : "Sin datos suficientes")
                        + "\n\n"
                        + "Revisa el informe completo para identificar "
                        + "las direcciones y los proveedores que notificaron "
                        + "las detecciones.";

        new AlertDialog.Builder(this)
                .setTitle("⚠ Atención: detección DNSBL")
                .setMessage(message)
                .setPositiveButton("Ver informe", (dialog, which) ->
                        showBlacklistReportDialog(blacklistReport)
                )
                .setNegativeButton("Cerrar", null)
                .show();
    }

    // =========================================================
    // INFORME COMPLETO DNSBL
    // =========================================================

    private void showBlacklistReportDialog(String report) {

        if (report == null || report.trim().isEmpty()) {
            Ui.toast(this, "No hay informe disponible");
            return;
        }

        ScrollView dialogScroll = new ScrollView(this);
        dialogScroll.setFillViewport(true);

        TextView text = new TextView(this);

        text.setText(report);
        text.setTextSize(13);
        text.setTextIsSelectable(true);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextColor(
                MaterialColors.getColor(
                        this,
                        com.google.android.material.R.attr.colorOnSurface,
                        Color.BLACK
                )
        );

        text.setPadding(
                Ui.dp(this, 14),
                Ui.dp(this, 14),
                Ui.dp(this, 14),
                Ui.dp(this, 14)
        );

        dialogScroll.addView(text);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Informe DNSBL completo")
                .setView(dialogScroll)
                .setPositiveButton("Cerrar", null)
                .setNeutralButton("Copiar", (d, which) ->
                        Ui.copy(
                                this,
                                "Informe DNSBL",
                                report
                        )
                )
                .setNegativeButton("Exportar TXT", (d, which) ->
                        exportReport(
                                "CertWatch_Listas_Negras",
                                report
                        )
                )
                .create();

        dialog.show();

        if (dialog.getWindow() != null) {

            int screenHeight = getResources()
                    .getDisplayMetrics()
                    .heightPixels;

            dialog.getWindow().setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (screenHeight * 0.78f)
            );
        }
    }

    // =========================================================
    // HISTORIAL DNSBL
    // =========================================================

    private void showBlacklistHistory() {

        List<DnsblHistoryStore.HistoryEntry> entries =
                DnsblHistoryStore.load(getApplicationContext());

        if (entries == null || entries.isEmpty()) {

            new AlertDialog.Builder(this)
                    .setTitle("Historial DNSBL")
                    .setMessage(
                            "Todavía no hay comprobaciones guardadas.\n\n"
                                    + "Las consultas realizadas se guardarán "
                                    + "automáticamente en este dispositivo."
                    )
                    .setPositiveButton("Cerrar", null)
                    .show();

            return;
        }

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(
                Ui.dp(this, 8),
                Ui.dp(this, 8),
                Ui.dp(this, 8),
                Ui.dp(this, 8)
        );

        scrollView.addView(container);

        TextView information = new TextView(this);

        information.setText(
                "Comprobaciones guardadas: " + entries.size()
                        + "\nSelecciona un registro para consultar su informe."
        );

        information.setTextSize(13);
        information.setPadding(
                Ui.dp(this, 8),
                Ui.dp(this, 8),
                Ui.dp(this, 8),
                Ui.dp(this, 12)
        );

        container.addView(information);

        for (DnsblHistoryStore.HistoryEntry entry : entries) {

            MaterialButton item = new MaterialButton(this);

            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);

            String target = entry.target == null
                    ? "Destino desconocido"
                    : entry.target;

            item.setText(
                    target
                            + "\n"
                            + entry.getDateText()
                            + "\nReputación: "
                            + entry.getScoreText()
            );

            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    );

            params.setMargins(
                    Ui.dp(this, 2),
                    Ui.dp(this, 4),
                    Ui.dp(this, 2),
                    Ui.dp(this, 4)
            );

            item.setLayoutParams(params);

            item.setOnClickListener(v ->
                    showBlacklistHistoryReport(entry)
            );

            container.addView(item);
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Historial DNSBL")
                .setView(scrollView)
                .setPositiveButton("Cerrar", null)
                .setNeutralButton("Borrar historial", null)
                .create();

        dialog.setOnShowListener(d -> {

            dialog.getButton(
                    AlertDialog.BUTTON_NEUTRAL
            ).setOnClickListener(v -> {

                new AlertDialog.Builder(this)
                        .setTitle("Borrar historial")
                        .setMessage(
                                "¿Deseas borrar todas las comprobaciones "
                                        + "guardadas?\n\n"
                                        + "Esta acción no se puede deshacer."
                        )
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Borrar", (confirm, which) -> {

                            DnsblHistoryStore.clear(
                                    getApplicationContext()
                            );

                            dialog.dismiss();

                            Ui.toast(
                                    this,
                                    "Historial DNSBL eliminado"
                            );
                        })
                        .show();
            });
        });

        dialog.show();

        if (dialog.getWindow() != null) {

            int screenHeight = getResources()
                    .getDisplayMetrics()
                    .heightPixels;

            dialog.getWindow().setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (screenHeight * 0.82f)
            );
        }
    }

    // =========================================================
    // INFORME DE UN REGISTRO DEL HISTORIAL
    // =========================================================

    private void showBlacklistHistoryReport(
            DnsblHistoryStore.HistoryEntry entry
    ) {

        if (entry == null) {
            return;
        }

        String report = entry.report == null
                ? "No hay contenido disponible para este registro."
                : entry.report;

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);

        TextView text = new TextView(this);

        text.setText(report);
        text.setTextSize(13);
        text.setTextIsSelectable(true);
        text.setTypeface(Typeface.MONOSPACE);

        text.setPadding(
                Ui.dp(this, 14),
                Ui.dp(this, 14),
                Ui.dp(this, 14),
                Ui.dp(this, 14)
        );

        text.setTextColor(
                MaterialColors.getColor(
                        this,
                        com.google.android.material.R.attr.colorOnSurface,
                        Color.BLACK
                )
        );

        scrollView.addView(text);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Informe histórico DNSBL")
                .setView(scrollView)
                .setPositiveButton("Cerrar", null)
                .setNeutralButton("Copiar", (d, which) ->
                        Ui.copy(
                                this,
                                "Informe histórico DNSBL",
                                report
                        )
                )
                .setNegativeButton("Exportar TXT", (d, which) ->
                        exportReport(
                                "CertWatch_DNSBL_Historico",
                                report
                        )
                )
                .create();

        dialog.show();

        if (dialog.getWindow() != null) {

            int screenHeight = getResources()
                    .getDisplayMetrics()
                    .heightPixels;

            dialog.getWindow().setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (screenHeight * 0.78f)
            );
        }
    }

    // =========================================================
    // EXPORTAR INFORME PDF
    // =========================================================

    private void exportPdfReport(String title, String content) {

        if (content == null || content.trim().isEmpty()) {
            Ui.toast(this, "No hay contenido para exportar");
            return;
        }

        pendingPdfContent = content;

        String fileName = title == null
                ? "CertWatch_Listas_Negras"
                : title.trim();

        fileName = fileName.replaceAll(
                "[^a-zA-Z0-9_-]",
                "_"
        );

        if (fileName.isEmpty()) {
            fileName = "CertWatch";
        }

        try {

            pdfExportLauncher.launch(
                    fileName + "_Informe.pdf"
            );

        } catch (Exception e) {

            pendingPdfContent = "";

            Ui.toast(
                    this,
                    "No se pudo abrir el selector para guardar el PDF."
            );
        }
    }


private void writePdfFile(Uri uri) {

    if (uri == null) {
        pendingPdfContent = "";
        return;
    }

    if (pendingPdfContent == null ||
            pendingPdfContent.trim().isEmpty()) {

        Ui.toast(this, "No hay contenido para exportar");
        return;
    }

    PdfDocument document = new PdfDocument();

    try {

        final int pageWidth = 595;
        final int pageHeight = 842;
        final int margin = 40;
        final int contentWidth = pageWidth - (margin * 2);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.BLACK);
        paint.setTextSize(10);
        paint.setTypeface(Typeface.MONOSPACE);

        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setColor(Color.BLACK);
        titlePaint.setTextSize(16);
        titlePaint.setTypeface(Typeface.DEFAULT_BOLD);

        boolean wifiChannelReport =
                pendingPdfContent.startsWith(
                        "CERTWATCH - ANALISIS DE CANALES WIFI"
                );

        String reportTitle = wifiChannelReport
                ? "CertWatch - Canales Wi-Fi"
                : isWifiTool()
                ? "CertWatch - Diagnóstico Wi-Fi"
                : "CertWatch - Informe DNSBL";

        List<String> lines = wrapPdfText(
                pendingPdfContent,
                paint,
                contentWidth
        );

        int pageNumber = 1;

        PdfDocument.Page page = null;
        Canvas canvas = null;
        int y = 0;

        // CONTENIDO DE TEXTO
        for (String line : lines) {

            if (page == null || y > pageHeight - margin) {

                if (page != null) {
                    document.finishPage(page);
                }

                PdfDocument.PageInfo pageInfo =
                        new PdfDocument.PageInfo.Builder(
                                pageWidth,
                                pageHeight,
                                pageNumber
                        ).create();

                page = document.startPage(pageInfo);
                canvas = page.getCanvas();

                canvas.drawText(
                        reportTitle,
                        margin,
                        margin,
                        titlePaint
                );

                Paint pagePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                pagePaint.setColor(Color.GRAY);
                pagePaint.setTextSize(9);

                canvas.drawText(
                        "Página " + pageNumber,
                        pageWidth - margin - 60,
                        pageHeight - 18,
                        pagePaint
                );

                y = margin + 35;
                pageNumber++;
            }

            canvas.drawText(line, margin, y, paint);
            y += 15;
        }

        if (page != null) {
            document.finishPage(page);
        }

        // GRAFICO DE LOS INFORMES WI-FI
        if (isWifiTool() && tool instanceof WifiTool) {

            List<WifiTool.WifiNetwork> networks =
                    wifiChannelReport
                            ? new ArrayList<>(lastWifiChannelResults)
                            : ((WifiTool) tool).getLastScanResults();

            if (networks != null && !networks.isEmpty()) {

                PdfDocument.PageInfo chartPageInfo =
                        new PdfDocument.PageInfo.Builder(
                                pageWidth,
                                pageHeight,
                                pageNumber
                        ).create();

                PdfDocument.Page chartPage =
                        document.startPage(chartPageInfo);

                Canvas chartCanvas = chartPage.getCanvas();

                Paint heading = new Paint(Paint.ANTI_ALIAS_FLAG);
                heading.setColor(Color.BLACK);
                heading.setTextSize(16);
                heading.setTypeface(Typeface.DEFAULT_BOLD);

                chartCanvas.drawText(
                        wifiChannelReport
                                ? "Gráfico de intensidad - Canales Wi-Fi"
                                : "Gráfico de intensidad Wi-Fi",
                        margin,
                        65,
                        heading
                );

                Paint subtitle = new Paint(Paint.ANTI_ALIAS_FLAG);
                subtitle.setColor(Color.DKGRAY);
                subtitle.setTextSize(10);

                chartCanvas.drawText(
                        "Intensidad de señal recibida en dBm",
                        margin,
                        88,
                        subtitle
                );

                int maxNetworks = Math.min(networks.size(), 14);

                Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                labelPaint.setColor(Color.BLACK);
                labelPaint.setTextSize(9);

                Paint detailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                detailPaint.setColor(Color.DKGRAY);
                detailPaint.setTextSize(8);

                Paint barBackground = new Paint(Paint.ANTI_ALIAS_FLAG);
                barBackground.setColor(Color.LTGRAY);

                Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

                int rowY = 135;

                for (int i = 0; i < maxNetworks; i++) {

                    WifiTool.WifiNetwork network = networks.get(i);

                    String ssid = network.ssid == null
                            ? "(red desconocida)"
                            : network.ssid;

                    if (ssid.length() > 25) {
                        ssid = ssid.substring(0, 22) + "...";
                    }

                    chartCanvas.drawText(
                            ssid,
                            margin,
                            rowY,
                            labelPaint
                    );

                    chartCanvas.drawText(
                            network.signal + " dBm  |  Canal "
                                    + network.channel
                                    + "  |  "
                                    + network.band,
                            margin,
                            rowY + 13,
                            detailPaint
                    );

                    float barX = 265;
                    float barY = rowY - 10;
                    float barWidth = 230;
                    float barHeight = 12;

                    chartCanvas.drawRect(
                            barX,
                            barY,
                            barX + barWidth,
                            barY + barHeight,
                            barBackground
                    );

                    float normalized =
                            (network.signal + 100f) / 70f;

                    normalized = Math.max(
                            0f,
                            Math.min(1f, normalized)
                    );

                    barPaint.setColor(
                            network.signal >= -60
                                    ? Color.rgb(46, 160, 67)
                                    : network.signal >= -75
                                    ? Color.rgb(230, 170, 35)
                                    : Color.rgb(210, 65, 65)
                    );

                    chartCanvas.drawRect(
                            barX,
                            barY,
                            barX + (barWidth * normalized),
                            barY + barHeight,
                            barPaint
                    );

                    rowY += 42;
                }

                Paint footer = new Paint(Paint.ANTI_ALIAS_FLAG);
                footer.setColor(Color.GRAY);
                footer.setTextSize(9);

                chartCanvas.drawText(
                        "Página " + pageNumber,
                        pageWidth - margin - 60,
                        pageHeight - 18,
                        footer
                );

                document.finishPage(chartPage);
            }
        }

        try (OutputStream outputStream =
                     getContentResolver().openOutputStream(uri, "w")) {

            if (outputStream == null) {
                throw new IllegalStateException(
                        "No se pudo abrir el archivo PDF"
                );
            }

            document.writeTo(outputStream);
            outputStream.flush();
        }

        Ui.toast(
                this,
                "Informe PDF guardado correctamente"
        );

    } catch (Exception e) {

        Ui.toast(
                this,
                "Error al generar el PDF: "
                        + (e.getMessage() == null
                        ? "error de escritura"
                        : e.getMessage())
        );

    } finally {

        document.close();
        pendingPdfContent = "";
    }
}


        // GRÁFICO EXCLUSIVO DE LOS INFORMES WI-FI
if (isWifiTool() && tool instanceof WifiTool) {

    List<WifiTool.WifiNetwork> networks =
            wifiChannelReport
                    ? new ArrayList<>(lastWifiChannelResults)
                    : ((WifiTool) tool).getLastScanResults();

    if (networks != null && !networks.isEmpty()) {

        PdfDocument.PageInfo chartPageInfo =
                new PdfDocument.PageInfo.Builder(
                        pageWidth,
                        pageHeight,
                        pageNumber
                ).create();

        PdfDocument.Page chartPage =
                document.startPage(chartPageInfo);

        Canvas chartCanvas = chartPage.getCanvas();

        Paint heading = new Paint(Paint.ANTI_ALIAS_FLAG);
        heading.setColor(Color.BLACK);
        heading.setTextSize(16);
        heading.setTypeface(Typeface.DEFAULT_BOLD);

        chartCanvas.drawText(
                wifiChannelReport
                        ? "Gráfico de intensidad - Canales Wi-Fi"
                        : "Gráfico de intensidad Wi-Fi",
                margin,
                65,
                heading
        );

        Paint subtitle = new Paint(Paint.ANTI_ALIAS_FLAG);
        subtitle.setColor(Color.DKGRAY);
        subtitle.setTextSize(10);

        chartCanvas.drawText(
                "Intensidad de señal recibida en dBm",
                margin,
                88,
                subtitle
        );

        int maxNetworks = Math.min(networks.size(), 14);

        Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        labelPaint.setColor(Color.BLACK);
        labelPaint.setTextSize(9);

        Paint detailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        detailPaint.setColor(Color.DKGRAY);
        detailPaint.setTextSize(8);

        Paint barBackground = new Paint(Paint.ANTI_ALIAS_FLAG);
        barBackground.setColor(Color.LTGRAY);

        Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        int rowY = 135;

        for (int i = 0; i < maxNetworks; i++) {

            WifiTool.WifiNetwork network = networks.get(i);

            String ssid = network.ssid == null
                    ? "(red desconocida)"
                    : network.ssid;

            if (ssid.length() > 25) {
                ssid = ssid.substring(0, 22) + "...";
            }

            chartCanvas.drawText(
                    ssid,
                    margin,
                    rowY,
                    labelPaint
            );

            chartCanvas.drawText(
                    network.signal + " dBm  |  Canal "
                            + network.channel
                            + "  |  "
                            + network.band,
                    margin,
                    rowY + 13,
                    detailPaint
            );

            float barX = 265;
            float barY = rowY - 10;
            float barWidth = 230;
            float barHeight = 12;

            chartCanvas.drawRect(
                    barX,
                    barY,
                    barX + barWidth,
                    barY + barHeight,
                    barBackground
            );

            float normalized =
                    (network.signal + 100f) / 70f;

            normalized = Math.max(
                    0f,
                    Math.min(1f, normalized)
            );

            barPaint.setColor(
                    network.signal >= -60
                            ? Color.rgb(46, 160, 67)
                            : network.signal >= -75
                            ? Color.rgb(230, 170, 35)
                            : Color.rgb(210, 65, 65)
            );

            chartCanvas.drawRect(
                    barX,
                    barY,
                    barX + (barWidth * normalized),
                    barY + barHeight,
                    barPaint
            );

            rowY += 42;
        }

        Paint footer = new Paint(Paint.ANTI_ALIAS_FLAG);
        footer.setColor(Color.GRAY);
        footer.setTextSize(9);

        chartCanvas.drawText(
                "Página " + pageNumber,
                pageWidth - margin - 60,
                pageHeight - 18,
                footer
        );

        document.finishPage(chartPage);
    }
}

        try (OutputStream outputStream =
                     getContentResolver().openOutputStream(uri, "w")) {

            if (outputStream == null) {
                throw new IllegalStateException(
                        "No se pudo abrir el archivo PDF"
                );
            }

            document.writeTo(outputStream);
            outputStream.flush();
        }

        Ui.toast(
                this,
                "Informe PDF guardado correctamente"
        );

    } catch (Exception e) {

        Ui.toast(
                this,
                "Error al generar el PDF: "
                        + (e.getMessage() == null
                        ? "error de escritura"
                        : e.getMessage())
        );

    } finally {

        document.close();
        pendingPdfContent = "";
    }
}

    private List<String> wrapPdfText(
            String content,
            Paint paint,
            int maxWidth
    ) {

        List<String> result = new ArrayList<>();

        if (content == null) {
            return result;
        }

        String[] originalLines = content.split("\\n", -1);

        for (String original : originalLines) {

            if (original.isEmpty()) {
                result.add("");
                continue;
            }

            String remaining = original;

            while (!remaining.isEmpty()) {

                int length = remaining.length();

                int fit = paint.breakText(
                        remaining,
                        true,
                        maxWidth,
                        null
                );

                if (fit <= 0) {
                    fit = 1;
                }

                if (fit >= length) {
                    result.add(remaining);
                    break;
                }

                int breakAt = remaining.lastIndexOf(
                        ' ',
                        fit
                );

                if (breakAt <= 0) {
                    breakAt = fit;
                }

                result.add(
                        remaining.substring(0, breakAt)
                );

                remaining = remaining.substring(
                        breakAt
                ).trim();
            }
        }

        return result;
    }

    // =========================================================
    // PRESENTACIÓN VISUAL DNSBL
    // =========================================================

    private void addBlacklistLegend() {

        LinearLayout legend = new LinearLayout(this);
        legend.setOrientation(LinearLayout.HORIZONTAL);
        legend.setGravity(Gravity.CENTER);
        legend.setPadding(
                Ui.dp(this, 4),
                Ui.dp(this, 10),
                Ui.dp(this, 4),
                Ui.dp(this, 10)
        );

        addLegendItem(
                legend,
                "En lista negra",
                0xFFE53935
        );

        addLegendItem(
                legend,
                "No en lista negra",
                0xFF2E9D50
        );

        addLegendItem(
                legend,
                "No concluyente",
                0xFFFFC107
        );

        blacklistResults.addView(legend);
    }

    private void addLegendItem(
            LinearLayout parent,
            String label,
            int bulbColor
    ) {

        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(
                Ui.dp(this, 3),
                Ui.dp(this, 3),
                Ui.dp(this, 3),
                Ui.dp(this, 3)
        );

        View bulb = createBulb(bulbColor, 17);

        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(Color.BLACK);
        text.setTextSize(10);
        text.setGravity(Gravity.CENTER);
        text.setPadding(
                Ui.dp(this, 2),
                Ui.dp(this, 5),
                Ui.dp(this, 2),
                0
        );

        item.addView(bulb);
        item.addView(text);

        parent.addView(
                item,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                )
        );
    }

    private View createBulb(int color, int sizeDp) {

        View bulb = new View(this);

        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(color);
        drawable.setStroke(
                Ui.dp(this, 1),
                Color.BLACK
        );

        bulb.setBackground(drawable);

        bulb.setLayoutParams(
                new LinearLayout.LayoutParams(
                        Ui.dp(this, sizeDp),
                        Ui.dp(this, sizeDp)
                )
        );

        return bulb;
    }

    private void addBlacklistEntry(
            String status,
            String ip,
            String provider,
            int backgroundColor
    ) {

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);

        card.setPadding(
                Ui.dp(this, 14),
                Ui.dp(this, 12),
                Ui.dp(this, 14),
                Ui.dp(this, 12)
        );

        LinearLayout.LayoutParams cardParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        cardParams.setMargins(
                0,
                Ui.dp(this, 5),
                0,
                Ui.dp(this, 5)
        );

        card.setLayoutParams(cardParams);

        GradientDrawable background = new GradientDrawable();
        background.setColor(backgroundColor);
        background.setCornerRadius(Ui.dp(this, 9));
        background.setStroke(
                Ui.dp(this, 1),
                Color.BLACK
        );

        card.setBackground(background);

        int bulbColor;

        if (backgroundColor == BG_RED) {
            bulbColor = 0xFFE53935;
        } else if (backgroundColor == BG_GREEN) {
            bulbColor = 0xFF2E9D50;
        } else {
            bulbColor = 0xFFFFC107;
        }

        card.addView(createBulb(bulbColor, 24));

        LinearLayout textContainer = new LinearLayout(this);
        textContainer.setOrientation(LinearLayout.VERTICAL);

        LinearLayout.LayoutParams textParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );

        textParams.leftMargin = Ui.dp(this, 12);
        textContainer.setLayoutParams(textParams);

        TextView statusView = new TextView(this);

        statusView.setText(status);
        statusView.setTextColor(Color.BLACK);
        statusView.setTextSize(16);
        statusView.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        textContainer.addView(statusView);

        if (ip != null && !ip.trim().isEmpty()) {

            TextView ipView = new TextView(this);

            ipView.setText("IP: " + ip.trim());
            ipView.setTextColor(Color.BLACK);
            ipView.setTextSize(14);
            ipView.setPadding(
                    0,
                    Ui.dp(this, 4),
                    0,
                    0
            );

            textContainer.addView(ipView);
        }

        // Se conserva el emisor/proveedor en cada resultado.
        String providerName =
                provider == null || provider.trim().isEmpty()
                        ? "Proveedor no identificado"
                        : provider.trim();

        TextView providerView = new TextView(this);

        providerView.setText("Proveedor: " + providerName);
        providerView.setTextColor(Color.BLACK);
        providerView.setTextSize(13);
        providerView.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        providerView.setPadding(
                0,
                Ui.dp(this, 4),
                0,
                0
        );

        textContainer.addView(providerView);

        card.addView(textContainer);

        blacklistResults.addView(card);
    }

    private void addBlacklistMessage(
            String message,
            String detail,
            int backgroundColor
    ) {

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);

        card.setPadding(
                Ui.dp(this, 14),
                Ui.dp(this, 12),
                Ui.dp(this, 14),
                Ui.dp(this, 12)
        );

        LinearLayout.LayoutParams cardParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        cardParams.setMargins(
                0,
                Ui.dp(this, 5),
                0,
                Ui.dp(this, 5)
        );

        card.setLayoutParams(cardParams);

        GradientDrawable background = new GradientDrawable();
        background.setColor(backgroundColor);
        background.setCornerRadius(Ui.dp(this, 9));
        background.setStroke(
                Ui.dp(this, 1),
                Color.BLACK
        );

        card.setBackground(background);

        int bulbColor;

        if (backgroundColor == BG_RED) {
            bulbColor = 0xFFE53935;
        } else if (backgroundColor == BG_GREEN) {
            bulbColor = 0xFF2E9D50;
        } else {
            bulbColor = 0xFFFFC107;
        }

        card.addView(createBulb(bulbColor, 24));

        LinearLayout textContainer = new LinearLayout(this);
        textContainer.setOrientation(LinearLayout.VERTICAL);

        LinearLayout.LayoutParams textParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                );

        textParams.leftMargin = Ui.dp(this, 12);

        textContainer.setLayoutParams(textParams);

        TextView statusView = new TextView(this);
        statusView.setText(message);
        statusView.setTextColor(Color.BLACK);
        statusView.setTextSize(16);
        statusView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        textContainer.addView(statusView);

        if (detail != null && !detail.trim().isEmpty()) {

            TextView detailView = new TextView(this);

            detailView.setText(detail);
            detailView.setTextColor(Color.BLACK);
            detailView.setTextSize(14);
            detailView.setPadding(
                    0,
                    Ui.dp(this, 4),
                    0,
                    0
            );

            textContainer.addView(detailView);
        }

        card.addView(textContainer);
        blacklistResults.addView(card);
    }

    // =========================================================
    // COMPARTIR INFORMES
    // =========================================================

    private void shareReport(String title, String content) {

        if (content == null || content.trim().isEmpty()) {
            Ui.toast(this, "No hay ningún informe para compartir");
            return;
        }

        Intent intent = new Intent(Intent.ACTION_SEND);

        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, title);
        intent.putExtra(Intent.EXTRA_TEXT, content);

        try {

            startActivity(
                    Intent.createChooser(
                            intent,
                            "Compartir informe"
                    )
            );

        } catch (Exception e) {

            Ui.toast(
                    this,
                    "No se pudo abrir la opción para compartir."
            );
        }
    }

    // =========================================================
    // DESTRUCCIÓN DE LA ACTIVIDAD
    // =========================================================

    @Override
    protected void onDestroy() {

        uiDestroyed = true;
        cancelled = true;
        speedTestCancelled = true;

        Thread speedWorker = speedTestWorker;
        if (speedWorker != null) {
            speedWorker.interrupt();
        }

        // Retirar el proxy de WebView antes de destruir el componente.
        clearSpeedProxyOverride();

        Thread worker = workerThread;

        if (worker != null) {
            worker.interrupt();
        }

        Bg.MAIN.removeCallbacks(flushRunnable);

        synchronized (pending) {
            pending.setLength(0);
            flushScheduled = false;
        }

        if (speedWebSwipe != null) {
            speedWebSwipe.setOnRefreshListener(null);
            speedWebSwipe.setRefreshing(false);
        }

        if (speedWebView != null) {

            speedWebView.stopLoading();
            speedWebView.loadUrl("about:blank");
            speedWebView.setWebChromeClient(null);
            speedWebView.setWebViewClient(null);

            ViewParentCleanup.removeFromParent(speedWebView);

            speedWebView.removeAllViews();
            speedWebView.destroy();

            speedWebView = null;
        }

        super.onDestroy();
    }

    private static class ViewParentCleanup {

        static void scrollToBottom(View view) {
            if (view == null) {
                return;
            }
            android.view.ViewParent parent = view.getParent();
            while (parent != null && !(parent instanceof ScrollView)) {
                parent = parent.getParent();
            }
            if (parent instanceof ScrollView) {
                ((ScrollView) parent).fullScroll(View.FOCUS_DOWN);
            }
        }

        static void removeFromParent(View view) {

            if (view == null) {
                return;
            }

            android.view.ViewParent parent = view.getParent();

            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(view);
            }
        }
    }
}
