# Informe de pruebas de CertWatch

Fecha de revisión: 2026-12-19

## Comprobaciones ejecutadas

| Comprobación | Resultado |
|---|---|
| Integridad del ZIP de entrada | Correcta |
| Integridad de `gradle-wrapper.jar` | Correcta |
| Análisis XML (56 archivos) | 56 correctos, 0 errores de sintaxis |
| Permiso de ejecución de `gradlew` | Correcto (0755) |
| Revisión de usos de TLS permisivo | Limitados a la selección explícita de diagnóstico en Telnet y Nmap-lite |
| Comprobación de referencias de recursos | No se identificaron referencias locales ausentes; los estilos Material y layouts `android.R` pertenecen a dependencias/plataforma |

## Comprobaciones pendientes

No fue posible ejecutar `./gradlew clean assembleDebug` en el entorno de revisión porque:

1. No hay Android SDK (`ANDROID_HOME`, `ANDROID_SDK_ROOT`, `sdkmanager` y `aapt`) instalado.
2. El Gradle Wrapper necesita descargar Gradle 8.2 desde `services.gradle.org`.
3. La resolución DNS/conectividad hacia ese servidor falla (`UnknownHostException`).

Por ese motivo no se generó un APK y no se afirma que la aplicación compile correctamente. Tampoco se realizaron pruebas funcionales en un dispositivo o emulador Android.

## Cómo completar la compilación

Al subir el proyecto a GitHub, el workflow `.github/workflows/build-apk.yml` compilará `assembleDebug` en cada push o pull request a `main`/`master`. El APK estará disponible en **Actions → ejecución del workflow → Artifacts → CertWatch-debug-apk**.

También puede ejecutarse localmente desde la carpeta raíz del proyecto:

```bash
./gradlew clean assembleDebug
```

En Windows:

```bat
gradlew.bat clean assembleDebug
```

Se requiere JDK 17, Android SDK Platform 34, Build Tools 34.0.0 y acceso a los repositorios de Gradle/Google/Maven para descargar dependencias.
