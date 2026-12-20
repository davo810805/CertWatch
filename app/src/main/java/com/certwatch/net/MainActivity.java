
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
import androidx.fragment.app.FragmentManager;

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

        // Registrar solicitud de permisos de notificaciones.
        notifPermission = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (granted) {
                        // Permiso concedido.
                    } else {
                        // El usuario denegó el permiso.
                    }
                }
        );

        // Inicializar interfaz.
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        BottomNavigationView nav = findViewById(R.id.bottomNav);

        // Configurar navegación inferior.
        nav.setOnItemSelectedListener(item -> {

            Fragment fragment;
            int id = item.getItemId();

            if (id == R.id.nav_monitor) {
                fragment = new MonitorFragment();
            } else if (id == R.id.nav_certs) {
                fragment = new CertsFragment();
            } else if (id == R.id.nav_verify) {
                fragment = new VerifyFragment();
            } else if (id == R.id.nav_events) {
                fragment = new EventsFragment();
            } else {
                fragment = new ToolsFragment();
            }

            // Actualizar título.
            toolbar.setTitle(
                    getString(R.string.app_name) + " · " + item.getTitle()
            );

            // Evitar recrear el fragmento si ya está visible.
            FragmentManager fragmentManager = getSupportFragmentManager();
            Fragment current = fragmentManager.findFragmentById(R.id.container);

            if (current != null &&
                    current.getClass().equals(fragment.getClass())) {
                return true;
            }

            fragmentManager.beginTransaction()
                    .replace(R.id.container, fragment)
                    .commit();

            return true;
        });

        // Pantalla inicial.
        if (savedInstanceState == null) {
            nav.setSelectedItemId(R.id.nav_monitor);
        }

        // Solicitar permiso de notificaciones.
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
