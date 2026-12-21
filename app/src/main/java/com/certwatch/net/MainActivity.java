package com.certwatch.net;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import com.certwatch.net.ui.CertsFragment;
import com.certwatch.net.ui.EventsFragment;
import com.certwatch.net.ui.MonitorFragment;
import com.certwatch.net.ui.ServicesFragment;
import com.certwatch.net.ui.ToolsFragment;
import com.certwatch.net.ui.VerifyFragment;
import com.google.android.material.appbar.MaterialToolbar;

/** Navegación inferior propia para conservar las seis pestañas en una sola fila. */
public class MainActivity extends AppCompatActivity {
    private static final String KEY_SELECTED_ITEM = "selected_navigation_item";
    private static final int[] IDS = {R.id.nav_monitor,R.id.nav_certs,R.id.nav_verify,R.id.nav_events,R.id.nav_tools,R.id.nav_services};
    private static final String[] TITLES = {"Monitoreo","Certificados","Verificar","Eventos","Redes","Servicio"};
    private static final int[] ICONS = {R.drawable.ic_dashboard,R.drawable.ic_shield,R.drawable.ic_check,R.drawable.ic_history,R.drawable.ic_tools,R.drawable.ic_computer};
    private int selected = R.id.nav_monitor;
    private LinearLayout nav;
    private MaterialToolbar toolbar;
    private ActivityResultLauncher<String> notifPermission;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState); setContentView(R.layout.activity_main);
        notifPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> { });
        toolbar = findViewById(R.id.toolbar); nav = findViewById(R.id.bottomNav);
        buildNavigation();
        selected = savedInstanceState != null ? savedInstanceState.getInt(KEY_SELECTED_ITEM,R.id.nav_monitor) : R.id.nav_monitor;
        selectTab(selected);
        requestNotificationPermission();
    }
    private void buildNavigation() {
        nav.removeAllViews();
        for(int i=0;i<IDS.length;i++) {
            final int id=IDS[i];
            LinearLayout item=new LinearLayout(this); item.setOrientation(LinearLayout.VERTICAL); item.setGravity(Gravity.CENTER);
            item.setPadding(0,dp(4),0,dp(2)); item.setClickable(true); item.setFocusable(true); item.setId(id);
            ImageView icon=new ImageView(this); icon.setImageResource(ICONS[i]);
            LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(23),dp(23)); item.addView(icon,ip);
            TextView label=new TextView(this); label.setText(TITLES[i]); label.setTextSize(9); label.setGravity(Gravity.CENTER); label.setSingleLine(true); item.addView(label);
            item.setTag(new View[]{icon,label}); item.setOnClickListener(v->selectTab(id));
            nav.addView(item,new LinearLayout.LayoutParams(0,-1,1));
        }
    }
    private void selectTab(int id) {
        Fragment fragment=createFragment(id); if(fragment==null)return;
        FragmentManager fm=getSupportFragmentManager(); if(fm.isStateSaved())return;
        Fragment current=fm.findFragmentById(R.id.container);
        if(current==null || !current.getClass().equals(fragment.getClass()))
            fm.beginTransaction().replace(R.id.container,fragment).commit();
        selected=id;
        int index=0; for(int i=0;i<IDS.length;i++)if(IDS[i]==id)index=i;
        toolbar.setTitle(getString(R.string.app_name)+" · "+TITLES[index]);
        for(int i=0;i<nav.getChildCount();i++) {
            View item=nav.getChildAt(i); View[] parts=(View[])item.getTag(); boolean active=item.getId()==id;
            int color=ContextCompat.getColor(this,active?R.color.brand:R.color.st_unknown);
            Drawable d=DrawableCompat.wrap(((ImageView)parts[0]).getDrawable().mutate()); DrawableCompat.setTint(d,color);
            ((ImageView)parts[0]).setImageDrawable(d); ((TextView)parts[1]).setTextColor(color);
            item.setBackgroundColor(active?0x142196F3:Color.TRANSPARENT);
        }
    }
    private Fragment createFragment(int id) {
        if(id==R.id.nav_monitor)return new MonitorFragment();
        if(id==R.id.nav_certs)return new CertsFragment();
        if(id==R.id.nav_verify)return new VerifyFragment();
        if(id==R.id.nav_events)return new EventsFragment();
        if(id==R.id.nav_tools)return new ToolsFragment();
        if(id==R.id.nav_services)return new ServicesFragment();
        return null;
    }
    private void requestNotificationPermission(){
        if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
    }
    private int dp(int v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}
    @Override protected void onSaveInstanceState(Bundle out){out.putInt(KEY_SELECTED_ITEM,selected);super.onSaveInstanceState(out);}
}
