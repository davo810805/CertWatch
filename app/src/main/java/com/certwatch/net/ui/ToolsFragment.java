
package com.certwatch.net.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.certwatch.net.R;
import com.certwatch.net.tools.NetTool;
import com.certwatch.net.tools.SshTool;
import com.certwatch.net.tools.ToolRegistry;

import java.util.ArrayList;
import java.util.List;

/**
 * Pestaña "Redes":
 * cuadrícula con las herramientas de red disponibles.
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

        View view = inflater.inflate(
                R.layout.fragment_tools,
                parent,
                false
        );

        recyclerView = (RecyclerView) view;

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

        return view;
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

    /**
     * ViewHolder de cada herramienta.
     */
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
