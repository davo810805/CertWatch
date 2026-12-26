package com.certwatch.net.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.certwatch.net.ProxySettings;

/** Diálogo compartido para configurar los perfiles de proxy de CertWatch. */
public final class ProxyConfigDialog {
    private ProxyConfigDialog() { }

    public static void show(Context context, String profile) {
        if (context == null) return;

        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(context, 20), dp(context, 8), dp(context, 20), dp(context, 8));

        TextView modeTitle = title(context, "Modo de conexión");
        form.addView(modeTitle);
        RadioGroup modeGroup = new RadioGroup(context);
        modeGroup.setOrientation(RadioGroup.VERTICAL);
        RadioButton system = radio(context, "Usar proxy del sistema");
        RadioButton noProxy = radio(context, "No usar proxy (conexión directa)");
        RadioButton manual = radio(context, "Configurar proxy manualmente");
        modeGroup.addView(system);
        modeGroup.addView(noProxy);
        modeGroup.addView(manual);
        form.addView(modeGroup);

        form.addView(title(context, "Tipo de proxy manual"));
        RadioGroup typeGroup = new RadioGroup(context);
        typeGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton httpType = radio(context, "HTTP / HTTPS");
        RadioButton socksType = radio(context, "SOCKS");
        typeGroup.addView(httpType);
        typeGroup.addView(socksType);
        form.addView(typeGroup);

        form.addView(title(context, "Proxy HTTP"));
        EditText httpHost = field(context, "Host o dirección IP", InputType.TYPE_CLASS_TEXT);
        EditText httpPort = field(context, "Puerto (por defecto 8080)", InputType.TYPE_CLASS_NUMBER);
        form.addView(httpHost); form.addView(httpPort);

        form.addView(title(context, "Proxy HTTPS"));
        EditText httpsHost = field(context, "Host o dirección IP", InputType.TYPE_CLASS_TEXT);
        EditText httpsPort = field(context, "Puerto (por defecto 8080)", InputType.TYPE_CLASS_NUMBER);
        form.addView(httpsHost); form.addView(httpsPort);

        form.addView(title(context, "Proxy SOCKS"));
        EditText socksHost = field(context, "Host o dirección IP", InputType.TYPE_CLASS_TEXT);
        EditText socksPort = field(context, "Puerto (por defecto 1080)", InputType.TYPE_CLASS_NUMBER);
        form.addView(socksHost); form.addView(socksPort);

        form.addView(title(context, "No usar proxy para estos destinos (solo manual)"));
        EditText bypass = field(context, "Ejemplo: *.desoft.cu, localhost, 192.168.1.10",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        form.addView(bypass);

        String currentMode = ProxySettings.getMode(context, profile);
        String currentType = ProxySettings.getProxyType(context, profile);
        if (ProxySettings.MODE_MANUAL.equals(currentMode)) modeGroup.check(manual.getId());
        else if (ProxySettings.MODE_SYSTEM.equals(currentMode)) modeGroup.check(system.getId());
        else modeGroup.check(noProxy.getId());
        typeGroup.check(ProxySettings.TYPE_SOCKS.equals(currentType)
                ? socksType.getId() : httpType.getId());

        httpHost.setText(ProxySettings.getHttpHost(context, profile));
        httpPort.setText(String.valueOf(ProxySettings.getHttpPort(context, profile)));
        httpsHost.setText(ProxySettings.getHttpsHost(context, profile));
        httpsPort.setText(String.valueOf(ProxySettings.getHttpsPort(context, profile)));
        socksHost.setText(ProxySettings.getSocksHost(context, profile));
        socksPort.setText(String.valueOf(ProxySettings.getSocksPort(context, profile)));
        bypass.setText(ProxySettings.getBypassList(context, profile));

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(ProxySettings.PROFILE_CERTS.equals(profile)
                        ? "Proxy de Certificados" : "Proxy de Redes")
                .setView(scroll)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", null)
                .create();

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    boolean manualSelected = modeGroup.getCheckedRadioButtonId() == manual.getId();
                    boolean socksSelected = typeGroup.getCheckedRadioButtonId() == socksType.getId();
                    String hh = httpHost.getText().toString().trim();
                    String sh = httpsHost.getText().toString().trim();
                    String so = socksHost.getText().toString().trim();
                    if (manualSelected && socksSelected && so.isEmpty()) {
                        Toast.makeText(context, "Escribe el host del proxy SOCKS", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (manualSelected && !socksSelected && (hh.isEmpty() || sh.isEmpty())) {
                        Toast.makeText(context, "Escribe los hosts de los proxies HTTP y HTTPS", Toast.LENGTH_LONG).show();
                        return;
                    }
                    int hp = port(httpPort, 8080);
                    int sp = port(httpsPort, 8080);
                    int sop = port(socksPort, 1080);
                    if (hp < 1 || hp > 65535 || sp < 1 || sp > 65535 || sop < 1 || sop > 65535) {
                        Toast.makeText(context, "Los puertos deben estar entre 1 y 65535", Toast.LENGTH_LONG).show();
                        return;
                    }
                    ProxySettings.setHttpProxy(context, profile, hh, hp);
                    ProxySettings.setHttpsProxy(context, profile, sh, sp);
                    ProxySettings.setSocksProxy(context, profile, so, sop);
                    ProxySettings.setBypassList(context, profile, bypass.getText().toString());
                    ProxySettings.setProxyType(context, profile,
                            socksSelected ? ProxySettings.TYPE_SOCKS : ProxySettings.TYPE_HTTP);
                    int selected = modeGroup.getCheckedRadioButtonId();
                    String mode = selected == manual.getId() ? ProxySettings.MODE_MANUAL
                            : selected == system.getId() ? ProxySettings.MODE_SYSTEM
                            : ProxySettings.MODE_NONE;
                    ProxySettings.setMode(context, profile, mode);
                    String message = ProxySettings.MODE_SYSTEM.equals(mode)
                            ? "Se utilizará el proxy configurado en Android"
                            : ProxySettings.MODE_MANUAL.equals(mode)
                            ? "Configuración manual guardada" : "Conexión directa: sin proxy";
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private static RadioButton radio(Context c, String label) {
        RadioButton b = new RadioButton(c); b.setText(label); b.setId(View.generateViewId()); return b;
    }
    private static TextView title(Context c, String label) {
        TextView t = new TextView(c); t.setText(label); t.setTextSize(14); t.setTextColor(0xFF0B5FA5);
        t.setPadding(0, dp(c, 12), 0, dp(c, 4)); return t;
    }
    private static EditText field(Context c, String hint, int inputType) {
        EditText e = new EditText(c); e.setSingleLine((inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0);
        e.setInputType(inputType); e.setTextSize(15); e.setHint(hint);
        e.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8)); return e;
    }
    private static int port(EditText e, int fallback) {
        try { String v = e.getText().toString().trim(); return v.isEmpty() ? fallback : Integer.parseInt(v); }
        catch (Exception ex) { return -1; }
    }
    private static int dp(Context c, int value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }
}
