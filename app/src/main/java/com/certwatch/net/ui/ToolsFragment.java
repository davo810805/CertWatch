package com.certwatch.net.ui;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.certwatch.net.ProxySettings;
import com.certwatch.net.R;
import com.certwatch.net.tools.NetTool;
import com.certwatch.net.tools.SshTool;
import com.certwatch.net.tools.ToolRegistry;

import java.util.ArrayList;
import java.util.List;

/**
 * Pestaña "Redes": configuración general del proxy y cuadrícula
 * con las herramientas de red disponibles.
 *
 * SSH permanece temporalmente oculto.
 */
public class ToolsFragment extends Fragment {

    private RecyclerView recyclerView;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup parent,
            @Nullable Bundle savedInstanceState
    ) {

        LinearLayout container = new LinearLayout(requireContext());
        container.setOrientation(LinearLayout.VERTICAL);
        container.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        TextView proxyButton = new TextView(requireContext());
        proxyButton.setText("Configuración de proxy  ⚙");
        proxyButton.setTextSize(16);
        proxyButton.setTextColor(0xFF0B5FA5);
        proxyButton.setGravity(android.view.Gravity.CENTER_VERTICAL);
        proxyButton.setPadding(dp(16), dp(13), dp(16), dp(13));
        proxyButton.setBackgroundResource(android.R.drawable.list_selector_background);
        proxyButton.setOnClickListener(v -> showProxySettings());
        container.addView(proxyButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        View content = inflater.inflate(R.layout.fragment_tools, container, false);
        if (!(content instanceof RecyclerView)) {
            throw new IllegalStateException(
                    "fragment_tools debe tener un RecyclerView como vista raíz"
            );
        }

        recyclerView = (RecyclerView) content;
        recyclerView.setLayoutManager(
                new GridLayoutManager(requireContext(), 2)
        );

        // Obtener herramientas y ocultar SSH temporalmente.
        final List<NetTool> tools = new ArrayList<>();

        for (NetTool tool : ToolRegistry.all()) {
            if (!SshTool.ID.equals(tool.id())) {
                tools.add(tool);
            }
        }

        recyclerView.setAdapter(new RecyclerView.Adapter<VH>() {

            @NonNull
            @Override
            public VH onCreateViewHolder(
                    @NonNull ViewGroup parent,
                    int viewType
            ) {

                View item = LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_tool, parent, false);

                return new VH(item);
            }

            @Override
            public void onBindViewHolder(
                    @NonNull VH holder,
                    int position
            ) {

                if (position < 0 || position >= tools.size()) {
                    return;
                }

                final NetTool tool = tools.get(position);

                int icon = tool.iconRes();

                if (icon > 0) {
                    holder.ivIcon.setImageResource(icon);
                    holder.ivIcon.setVisibility(View.VISIBLE);
                } else {
                    holder.ivIcon.setImageDrawable(null);
                    holder.ivIcon.setVisibility(View.INVISIBLE);
                }

                holder.tvName.setText(tool.title());
                holder.tvDesc.setText(tool.shortDesc());

                holder.itemView.setOnClickListener(v -> {

                    if (!isAdded()) {
                        return;
                    }

                    Intent intent = new Intent(
                            v.getContext(),
                            ToolActivity.class
                    );

                    intent.putExtra(
                            ToolActivity.EXTRA_TOOL,
                            tool.id()
                    );

                    startActivity(intent);
                });
            }

            @Override
            public int getItemCount() {
                return tools.size();
            }
        });

        container.addView(recyclerView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
        ));

        return container;
    }

    private void showProxySettings() {
        if (!isAdded()) return;

        final android.content.Context context = requireContext();
        final String profile = ProxySettings.PROFILE_NETWORK;

        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(8));

        TextView modeTitle = sectionTitle("Modo de conexión");
        form.addView(modeTitle);

        RadioGroup modeGroup = new RadioGroup(context);
        modeGroup.setOrientation(RadioGroup.VERTICAL);
        RadioButton noProxy = new RadioButton(context);
        noProxy.setText("No usar proxy");
        noProxy.setId(View.generateViewId());
        RadioButton manual = new RadioButton(context);
        manual.setText("Configuración manual");
        manual.setId(View.generateViewId());
        modeGroup.addView(noProxy);
        modeGroup.addView(manual);
        form.addView(modeGroup);

        TextView typeTitle = sectionTitle("Tipo de proxy");
        form.addView(typeTitle);
        RadioGroup typeGroup = new RadioGroup(context);
        typeGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton httpType = new RadioButton(context);
        httpType.setText("HTTP / HTTPS");
        httpType.setId(View.generateViewId());
        RadioButton socksType = new RadioButton(context);
        socksType.setText("SOCKS");
        socksType.setId(View.generateViewId());
        typeGroup.addView(httpType);
        typeGroup.addView(socksType);
        form.addView(typeGroup);

        form.addView(sectionTitle("Proxy HTTP"));
        EditText httpHost = field("Host o dirección IP", InputType.TYPE_CLASS_TEXT);
        EditText httpPort = field("Puerto (por defecto 8080)", InputType.TYPE_CLASS_NUMBER);
        form.addView(httpHost);
        form.addView(httpPort);

        form.addView(sectionTitle("Proxy HTTPS"));
        EditText httpsHost = field("Host o dirección IP", InputType.TYPE_CLASS_TEXT);
        EditText httpsPort = field("Puerto (por defecto 8080)", InputType.TYPE_CLASS_NUMBER);
        form.addView(httpsHost);
        form.addView(httpsPort);

        form.addView(sectionTitle("Proxy SOCKS"));
        EditText socksHost = field("Host o dirección IP", InputType.TYPE_CLASS_TEXT);
        EditText socksPort = field("Puerto (por defecto 1080)", InputType.TYPE_CLASS_NUMBER);
        form.addView(socksHost);
        form.addView(socksPort);

        form.addView(sectionTitle("No usar proxy para"));
        EditText bypass = field("Ejemplo: *.desoft.cu, localhost, 192.168.1.10",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        form.addView(bypass);

        String currentMode = ProxySettings.getMode(context, profile);
        String currentType = ProxySettings.getProxyType(context, profile);
        modeGroup.check(ProxySettings.MODE_MANUAL.equals(currentMode)
                ? manual.getId() : noProxy.getId());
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
                .setTitle("Proxy de Redes")
                .setView(scroll)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", null)
                .create();

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    boolean manualSelected = modeGroup.getCheckedRadioButtonId()
                            == manual.getId();
                    boolean socksSelected = typeGroup.getCheckedRadioButtonId()
                            == socksType.getId();

                    String httpHostValue = httpHost.getText().toString().trim();
                    String httpsHostValue = httpsHost.getText().toString().trim();
                    String socksHostValue = socksHost.getText().toString().trim();

                    if (manualSelected && socksSelected && socksHostValue.isEmpty()) {
                        Toast.makeText(context, "Escribe el host del proxy SOCKS",
                                Toast.LENGTH_LONG).show();
                        return;
                    }

                    if (manualSelected && !socksSelected
                            && (httpHostValue.isEmpty() || httpsHostValue.isEmpty())) {
                        Toast.makeText(context,
                                "Escribe los hosts de los proxies HTTP y HTTPS",
                                Toast.LENGTH_LONG).show();
                        return;
                    }

                    int hp = readPort(httpPort, 8080);
                    int hsp = readPort(httpsPort, 8080);
                    int sp = readPort(socksPort, 1080);

                    if (hp < 1 || hp > 65535 || hsp < 1 || hsp > 65535
                            || sp < 1 || sp > 65535) {
                        Toast.makeText(context, "Los puertos deben estar entre 1 y 65535",
                                Toast.LENGTH_LONG).show();
                        return;
                    }

                    ProxySettings.setHttpProxy(context, profile,
                            httpHost.getText().toString(), hp);
                    ProxySettings.setHttpsProxy(context, profile,
                            httpsHost.getText().toString(), hsp);
                    ProxySettings.setSocksProxy(context, profile,
                            socksHost.getText().toString(), sp);
                    ProxySettings.setBypassList(context, profile,
                            bypass.getText().toString());
                    ProxySettings.setProxyType(context, profile,
                            socksSelected ? ProxySettings.TYPE_SOCKS : ProxySettings.TYPE_HTTP);
                    ProxySettings.setMode(context, profile,
                            manualSelected ? ProxySettings.MODE_MANUAL : ProxySettings.MODE_NONE);

                    Toast.makeText(context, manualSelected
                                    ? "Configuración de proxy guardada"
                                    : "Proxy desactivado: conexión directa",
                            Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                }));

        dialog.show();
    }

    private TextView sectionTitle(String text) {
        TextView title = new TextView(requireContext());
        title.setText(text);
        title.setTextSize(14);
        title.setTextColor(0xFF0B5FA5);
        title.setPadding(0, dp(12), 0, dp(4));
        return title;
    }

    private EditText field(String hint, int inputType) {
        EditText edit = new EditText(requireContext());
        edit.setSingleLine((inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0);
        edit.setInputType(inputType);
        edit.setTextSize(15);
        edit.setHint(hint);
        edit.setPadding(dp(10), dp(8), dp(10), dp(8));
        return edit;
    }

    private int readPort(EditText edit, int fallback) {
        String value = edit.getText().toString().trim();
        if (value.isEmpty()) return fallback;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onDestroyView() {
        if (recyclerView != null) {
            recyclerView.setAdapter(null);
            recyclerView.setLayoutManager(null);
            recyclerView = null;
        }

        super.onDestroyView();
    }

    /** ViewHolder de cada herramienta. */
    static class VH extends RecyclerView.ViewHolder {

        final ImageView ivIcon;
        final TextView tvName;
        final TextView tvDesc;

        VH(@NonNull View view) {
            super(view);
            ivIcon = view.findViewById(R.id.ivIcon);
            tvName = view.findViewById(R.id.tvName);
            tvDesc = view.findViewById(R.id.tvDesc);
        }
    }
}
