package com.certwatch.net.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Bundle;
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
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.certwatch.net.R;
import com.certwatch.net.core.ServiceMonitorService;
import com.certwatch.net.core.ServiceProbe;
import com.certwatch.net.data.ServiceEntry;
import com.certwatch.net.data.ServiceStore;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.SiteStore;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** Módulo Servicios: configuración, monitoreo, estadísticas e historial local. */
public class ServicesFragment extends Fragment {
    private LinearLayout content;
    private String section = "HOME";
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (isAdded()) showSection(); }
    };

    @Nullable @Override public View onCreateView(@NonNull android.view.LayoutInflater inflater,
            @Nullable ViewGroup parent, @Nullable Bundle state) {
        ScrollView scroll = new ScrollView(requireContext());
        content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14); content.setPadding(pad, pad, pad, pad);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        showSection();
        return scroll;
    }
    @Override public void onStart() {
        super.onStart();
        ContextCompat.registerReceiver(requireContext(), receiver, new IntentFilter(ServiceMonitorService.ACTION_UPDATED), ContextCompat.RECEIVER_NOT_EXPORTED);
        showSection();
    }
    @Override public void onStop() { super.onStop(); try { requireContext().unregisterReceiver(receiver); } catch (Exception ignored) { } }

    private void showSection() {
        if (content == null || !isAdded()) return;
        content.removeAllViews();
        if ("HOME".equals(section)) showHome();
        else if ("CONFIG".equals(section)) showConfig();
        else if ("MONITOR".equals(section)) showMonitor();
        else if ("STATS".equals(section)) showStats();
        else if ("EVENTS".equals(section)) showEvents();
    }
    private void showHome() {
        heading("Servicios", "Supervisión de puertos y servicios TCP/UDP");
        List<ServiceEntry> entries = ServiceStore.load(requireContext());
        int up = 0, down = 0;
        for (ServiceEntry e : entries) { if (e.status == ServiceEntry.UP) up++; if (e.status == ServiceEntry.DOWN) down++; }
        card("Resumen actual", entries.size() + " servicios · " + up + " arriba · " + down + " caídos");
        action("Configuración de servicio", "Agregar, editar y administrar servicios", "CONFIG", android.R.drawable.ic_menu_preferences);
        action("Monitoreo de servicios", "Ver estado, bombillo y tiempo de respuesta", "MONITOR", android.R.drawable.ic_menu_view);
        action("Estadísticas", "Disponibilidad, verificaciones y fallos", "STATS", android.R.drawable.ic_menu_sort_by_size);
        action("Eventos y alertas", "Historial de comprobaciones", "EVENTS", android.R.drawable.ic_menu_recent_history);
        TextView state = text("Monitoreo automático: " + stateLabel(ServiceStore.state(requireContext())), 14, true);
        content.addView(state);
        buttons(new String[]{"Iniciar", "Pausar", "Detener"}, new Runnable[]{
                () -> { if (ServiceStore.load(requireContext()).isEmpty()) { toast("Agrega al menos un servicio"); return; } ServiceMonitorService.send(requireContext(), ServiceMonitorService.ACTION_START); toast("Monitoreo iniciado"); },
                () -> { ServiceMonitorService.send(requireContext(), ServiceMonitorService.ACTION_PAUSE); toast("Monitoreo pausado"); },
                () -> { ServiceMonitorService.send(requireContext(), ServiceMonitorService.ACTION_STOP); toast("Monitoreo detenido"); }
        });
    }
    private void showConfig() {
        toolbarBack("Configuración de servicio", "HOME");
        MaterialButton add = button("＋ Agregar servicio"); add.setOnClickListener(v -> editService(null)); content.addView(add);
        MaterialButton interval = button("Intervalo de verificación: " + ServiceStore.intervalSeconds(requireContext()) + " segundos");
        interval.setOnClickListener(v -> chooseInterval()); content.addView(interval);
        for (ServiceEntry e : ServiceStore.load(requireContext())) {
            MaterialCardView c = cardView(); LinearLayout box = vertical(); box.setPadding(dp(12), dp(10), dp(12), dp(10));
            box.addView(text(e.name, 16, true)); box.addView(text(e.host + ":" + e.port + " · " + e.protocol, 13, false));
            buttonsInto(box, new String[]{"Editar", "Eliminar"}, new Runnable[]{() -> editService(e), () -> new MaterialAlertDialogBuilder(requireContext()).setTitle("Eliminar servicio").setMessage("¿Eliminar " + e.name + "?").setNegativeButton("Cancelar", null).setPositiveButton("Eliminar", (d,w) -> { List<ServiceEntry> all = ServiceStore.load(requireContext()); removeById(all, e.id); ServiceStore.save(requireContext(), all); showSection(); }).show()});
            c.addView(box); content.addView(c);
        }
        if (ServiceStore.load(requireContext()).isEmpty()) content.addView(text("Todavía no hay servicios configurados.", 14, false));
    }
    private void showMonitor() {
        toolbarBack("Monitoreo de servicios", "HOME");
        List<ServiceEntry> all = ServiceStore.load(requireContext());
        int up=0, down=0, uncertain=0;
        for (ServiceEntry e:all) { if(e.status==ServiceEntry.UP)up++; else if(e.status==ServiceEntry.DOWN)down++; else uncertain++; }
        card("Estado general", "🟢 " + up + " arriba     🔴 " + down + " caídos     ⚪ " + uncertain + " sin confirmar");
        buttons(new String[]{"Verificar ahora", "Iniciar", "Pausar", "Detener"}, new Runnable[]{this::checkAll,
                () -> { ServiceMonitorService.send(requireContext(), ServiceMonitorService.ACTION_START); toast("Monitoreo iniciado"); },
                () -> ServiceMonitorService.send(requireContext(), ServiceMonitorService.ACTION_PAUSE),
                () -> ServiceMonitorService.send(requireContext(), ServiceMonitorService.ACTION_STOP)});
        for (ServiceEntry e:all) {
            MaterialCardView c=cardView(); LinearLayout row=horizontal(); row.setPadding(dp(12),dp(10),dp(12),dp(10));
            TextView lamp=text(lamp(e.status),24,true); lamp.setTextColor(statusColor(e.status)); row.addView(lamp);
            LinearLayout info=vertical(); info.setPadding(dp(10),0,0,0); info.addView(text(e.name,15,true));
            info.addView(text(e.host+":"+e.port+" · "+e.protocol,13,false));
            String latency=e.responseMs>=0?e.responseMs+" ms":"—";
            info.addView(text(statusText(e.status)+" · "+latency,13,true));
            info.addView(text(e.lastCheck>0?"Última comprobación: "+DateFormat.getDateTimeInstance().format(new Date(e.lastCheck)):"Sin comprobar",11,false));
            row.addView(info,new LinearLayout.LayoutParams(0,-2,1)); c.addView(row); content.addView(c);
        }
        if(all.isEmpty()) content.addView(text("Configura servicios para comenzar el monitoreo.",14,false));
    }
    private void showStats() {
        toolbarBack("Estadísticas", "HOME");
        List<ServiceEntry> all=ServiceStore.load(requireContext()); int up=0,down=0,unknown=0,checks=0,failures=0;
        for(ServiceEntry e:all){if(e.status==ServiceEntry.UP)up++;else if(e.status==ServiceEntry.DOWN)down++;else unknown++;checks+=e.checks;failures+=e.failures;}
        int percent=all.isEmpty()?0:(up*100/all.size());
        card("Disponibilidad actual", percent+"%\nServicios configurados: "+all.size()+"\nArriba: "+up+" · Caídos: "+down+" · Sin confirmar: "+unknown);
        card("Actividad", "Comprobaciones realizadas: "+checks+"\nFallos detectados: "+failures);
        for(ServiceEntry e:all) card(e.name, "Comprobaciones: "+e.checks+" · Fallos: "+e.failures);
    }
    private void showEvents() {
        toolbarBack("Eventos de servicios", "HOME");
        List<EventItem> events=SiteStore.events(requireContext());
        int shown=0;
        for(int i=events.size()-1;i>=0;i--){EventItem e=events.get(i);if(e.site!=null && e.site.startsWith("Servicio:")){card(DateFormat.getDateTimeInstance().format(new Date(e.time))+" · "+e.site,e.message);shown++;}}
        if(shown==0) content.addView(text("Todavía no hay cambios de estado registrados. Inicia el monitoreo para comenzar.",14,false));
    }
    private void checkAll() {
        Context context=requireContext();
        List<ServiceEntry> all=ServiceStore.load(context);
        if(all.isEmpty()){toast("No hay servicios configurados");return;}
        toast("Comprobando servicios…");
        new Thread(() -> {
            for(ServiceEntry e:all){int previous=e.status;ServiceProbe.Result r=ServiceProbe.check(e,5000);e.status=r.status;e.responseMs=r.elapsed;e.lastCheck=System.currentTimeMillis();e.checks++;if(r.status==ServiceEntry.DOWN)e.failures++;
                if(previous!=r.status && r.status!=ServiceEntry.INCONCLUSIVE){SiteStore.addEvent(context,r.status==ServiceEntry.DOWN?EventItem.CRIT:EventItem.OK,"Servicio: "+e.name,e.host+":"+e.port+" "+e.protocol+" · "+statusText(r.status));}}
            ServiceStore.save(context,all);
            if(isAdded()) requireActivity().runOnUiThread(this::showSection);
        }).start();
    }
    private void editService(@Nullable ServiceEntry old) {
        Context c=requireContext(); LinearLayout form=vertical(); form.setPadding(dp(8),dp(4),dp(8),0);
        EditText name=input(c,"Nombre del servicio",InputType.TYPE_CLASS_TEXT); EditText host=input(c,"Dirección IP o nombre DNS",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText port=input(c,"Puerto (1-65535)",InputType.TYPE_CLASS_NUMBER); Spinner protocol=new Spinner(c);
        protocol.setAdapter(new ArrayAdapter<>(c,android.R.layout.simple_spinner_dropdown_item,new String[]{"TCP","UDP"}));
        if(old!=null){name.setText(old.name);host.setText(old.host);port.setText(String.valueOf(old.port));protocol.setSelection(ServiceEntry.UDP.equals(old.protocol)?1:0);}
        form.addView(name);form.addView(host);form.addView(port);form.addView(text("Protocolo",13,true));form.addView(protocol);
        new MaterialAlertDialogBuilder(c).setTitle(old==null?"Agregar servicio":"Editar servicio").setView(form)
                .setNegativeButton("Cancelar",null).setPositiveButton("Guardar",(d,w)->{
                    String n=name.getText().toString().trim(),h=host.getText().toString().trim(),p=port.getText().toString().trim();
                    int number; try{number=Integer.parseInt(p);}catch(Exception ex){toast("Puerto inválido");return;}
                    if(n.isEmpty()||h.isEmpty()||number<1||number>65535){toast("Completa nombre, dirección y un puerto válido");return;}
                    List<ServiceEntry> list=ServiceStore.load(c); ServiceEntry e=old==null?new ServiceEntry(UUID.randomUUID().toString(),n,h,number,protocol.getSelectedItem().toString()):old;
                    e.name=n;e.host=h;e.port=number;e.protocol=protocol.getSelectedItem().toString();
                    if(old==null)list.add(e); ServiceStore.save(c,list); showSection();
                }).show();
    }
    private void chooseInterval(){String[] values={"15 segundos","30 segundos","60 segundos","2 minutos","5 minutos","10 minutos","30 minutos","60 minutos"};int[] seconds={15,30,60,120,300,600,1800,3600};new MaterialAlertDialogBuilder(requireContext()).setTitle("Intervalo de verificación").setSingleChoiceItems(values,-1,(d,w)->{ServiceStore.setIntervalSeconds(requireContext(),seconds[w]);d.dismiss();showSection();}).setNegativeButton("Cancelar",null).show();}
    private void heading(String title,String sub){content.addView(text(title,22,true));content.addView(text(sub,13,false));}
    private void toolbarBack(String title,String target){MaterialButton b=button("‹  "+title);b.setOnClickListener(v->{section=target;showSection();});content.addView(b);}
    private void action(String title,String desc,String target,int icon){MaterialCardView c=cardView();LinearLayout l=vertical();l.setPadding(dp(14),dp(12),dp(14),dp(12));TextView t=text(title+"   ›",17,true);l.addView(t);l.addView(text(desc,12,false));c.addView(l);c.setOnClickListener(v->{section=target;showSection();});content.addView(c);}
    private void card(String title,String body){MaterialCardView c=cardView();LinearLayout l=vertical();l.setPadding(dp(14),dp(12),dp(14),dp(12));l.addView(text(title,16,true));l.addView(text(body,14,false));c.addView(l);content.addView(c);}
    private MaterialCardView cardView(){MaterialCardView c=new MaterialCardView(requireContext());LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);c.setLayoutParams(p);c.setRadius(dp(12));c.setCardElevation(dp(2));return c;}
    private void buttons(String[] labels,Runnable[] actions){LinearLayout row=horizontal();for(int i=0;i<labels.length;i++){final Runnable r=actions[i];MaterialButton b=button(labels[i]);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(2),dp(4),dp(2),dp(8));row.addView(b,p);b.setOnClickListener(v->r.run());}content.addView(row);}
    private void buttonsInto(LinearLayout parent,String[] labels,Runnable[] actions){LinearLayout row=horizontal();for(int i=0;i<labels.length;i++){final Runnable action=actions[i];MaterialButton b=button(labels[i]);row.addView(b,new LinearLayout.LayoutParams(0,-2,1));b.setOnClickListener(v->action.run());}parent.addView(row);}
    private MaterialButton button(String label){MaterialButton b=new MaterialButton(requireContext());b.setText(label);return b;}
    private LinearLayout vertical(){LinearLayout l=new LinearLayout(requireContext());l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout horizontal(){LinearLayout l=new LinearLayout(requireContext());l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView text(String value,int size,boolean bold){TextView t=new TextView(requireContext());t.setText(value);t.setTextSize(size);if(bold)t.setTypeface(null,1);t.setPadding(0,dp(3),0,dp(3));return t;}
    private EditText input(Context c,String hint,int type){EditText e=new EditText(c);e.setSingleLine(true);e.setHint(hint);e.setInputType(type);return e;}
    private int dp(int v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}
    private int statusColor(int s){return ContextCompat.getColor(requireContext(),s==ServiceEntry.UP?R.color.st_ok:s==ServiceEntry.DOWN?R.color.st_bad:s==ServiceEntry.INCONCLUSIVE?R.color.st_warn:R.color.st_unknown);}
    private String lamp(int s){return s==ServiceEntry.UP?"●":s==ServiceEntry.DOWN?"●":"○";}
    private String statusText(int s){return s==ServiceEntry.UP?"ARRIBA":s==ServiceEntry.DOWN?"CAÍDO":s==ServiceEntry.INCONCLUSIVE?"SIN RESPUESTA / NO CONCLUYENTE":"SIN COMPROBAR";}
    private String stateLabel(String s){return "RUNNING".equals(s)?"En ejecución":"PAUSED".equals(s)?"Pausado":"Detenido";}
    private void toast(String s){android.widget.Toast.makeText(requireContext(),s,android.widget.Toast.LENGTH_SHORT).show();}
    private void removeById(List<ServiceEntry> list,String id){for(int i=list.size()-1;i>=0;i--)if(list.get(i).id.equals(id))list.remove(i);}
}
