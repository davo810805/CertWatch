
package com.certwatch.net.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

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
        proxyButton.setBackgroundResource(
                android.R.drawable.list_selector_background
        );
        proxyButton.setOnClickListener(v -> showProxySettings());

        container.addView(proxyButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        View content = inflater.inflate(
                R.layout.fragment_tools,
                container,
                false
        );

        if (!(content instanceof RecyclerView)) {
            throw new IllegalStateException(
                    "fragment_tools debe tener un RecyclerView como vista raíz"
            );
        }

        recyclerView = (RecyclerView) content;

        recyclerView.setLayoutManager(
                new GridLayoutManager(requireContext(), 2)
        );

        // Mostrar todas las herramientas, incluida SSH.
        final List<NetTool> tools = new ArrayList<>(
                ToolRegistry.all()
        );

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

                    // SSH abre su actividad independiente.
                    if (SshTool.ID.equals(tool.id())) {
                        Intent sshIntent = new Intent(
                                requireContext(),
                                SshTerminalActivity.class
                        );

                        startActivity(sshIntent);
                        return;
                    }

                    // Las demás herramientas conservan
                    // su funcionamiento habitual.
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
        if (!isAdded()) {
            return;
        }

        ProxyConfigDialog.show(
                requireContext(),
                ProxySettings.PROFILE_NETWORK
        );
    }

    private int dp(int value) {
        return Math.round(
                value * getResources().getDisplayMetrics().density
        );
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
