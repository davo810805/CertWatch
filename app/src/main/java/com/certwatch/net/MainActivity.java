package com.certwatch.net;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.certwatch.net.ui.CertsFragment;
import com.certwatch.net.ui.EventsFragment;
import com.certwatch.net.ui.MonitorFragment;
import com.certwatch.net.ui.ToolsFragment;
import com.certwatch.net.ui.VerifyFragment;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;

public class MainActivity extends AppCompatActivity {

    private ActivityResultLauncher<String> notifPermission;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Registrar solicitud de permisos
        notifPermission = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (granted) {
                        // Notificaciones autorizadas
                    } else {
                        // El usuario no autorizó las notificaciones
                    }
                }
        );

        // Inicializar interfaz
        final MaterialToolbar toolbar = findViewById(R.id.toolbar);
        BottomNavigationView nav = findViewById(R.id.bottomNav);

        // Navegación inferior
        nav.setOnItemSelectedListener(item -> {

            Fragment f;
            int id = item.getItemId();

            if (id == R.id.nav_monitor) {
                f = new MonitorFragment();
            } else if (id == R.id.nav_certs) {
                f = new CertsFragment();
            } else if (id == R.id.nav_verify) {
                f = new VerifyFragment();
            } else if (id == R.id.nav_events) {
                f = new EventsFragment();
            } else {
                f = new ToolsFragment();
            }

            toolbar.setTitle(
                    getString(R.string.app_name) + " · " + item.getTitle()
            );

            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.container, f)
                    .commit();

            return true;
        });

        // Pantalla inicial
        if (savedInstanceState == null) {
            nav.setSelectedItemId(R.id.nav_monitor);
        }

        // Solicitar permiso de notificaciones
        solicitarPermisosNotificaciones();
    }

    private void solicitarPermisosNotificaciones() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {

            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) {

                notifPermission.launch(
                        Manifest.permission.POST_NOTIFICATIONS
                );
            }
        }
    }
}
