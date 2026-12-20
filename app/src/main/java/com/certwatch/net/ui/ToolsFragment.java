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
import com.certwatch.net.tools.ToolRegistry;

import java.util.List;

/** Pestaña "Redes": cuadrícula con todas las herramientas de red. */
public class ToolsFragment extends Fragment {
    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_tools, parent, false);
        RecyclerView rv = (RecyclerView) v;
        rv.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        final List<NetTool> tools = ToolRegistry.all();
        rv.setAdapter(new RecyclerView.Adapter<VH>() {
            @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int t) {
                return new VH(LayoutInflater.from(p.getContext()).inflate(R.layout.item_tool, p, false));
            }

            @Override public void onBindViewHolder(@NonNull VH h, int i) {
                final NetTool t = tools.get(i);
                h.ivIcon.setImageResource(t.iconRes());
                h.tvName.setText(t.title());
                h.tvDesc.setText(t.shortDesc());
                h.itemView.setOnClickListener(x -> {
                    Intent it = new Intent(requireContext(), ToolActivity.class);
                    it.putExtra(ToolActivity.EXTRA_TOOL, t.id());
                    startActivity(it);
                });
            }

            @Override public int getItemCount() { return tools.size(); }
        });
        return v;
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView ivIcon;
        final TextView tvName, tvDesc;
        VH(View v) {
            super(v);
            ivIcon = v.findViewById(R.id.ivIcon);
            tvName = v.findViewById(R.id.tvName);
            tvDesc = v.findViewById(R.id.tvDesc);
        }
    }
}
