# CertWatch – Monitor de certificados SSL y herramientas de red (Android, Java)

Aplicación Android (Java, Android Studio) cuya función principal es **vigilar la caducidad de los certificados SSL/TLS**
de los sitios que usted registre y avisarle con notificaciones antes de que venzan. Incluye además una caja de
**herramientas de red**.

- Paquete: `com.certwatch.net` · Nombre: **CertWatch** · Icono: escudo con check (adaptativo + PNG para Android 7).
- Lenguaje: Java 8 · minSdk 24 (Android 7.0) · targetSdk/compileSdk 34 (Android 14).
- Dependencias: AndroidX (AppCompat, RecyclerView, Fragment, Activity, Core) y Material Components 1.11. Nada más.

---------------------------------------------------------------------------------------------------

## 1. Cómo abrir y compilar en Android Studio

**Requisitos:** Android Studio Hedgehog (2023.1.1) o más reciente y conexión a Internet la primera vez
(descarga Gradle 8.2, el plugin de Android 8.2.2 y las librerías). Android Studio ya trae el JDK 17 necesario.

1. Descomprima `CertWatch.zip`.
2. Android Studio → **File ▸ Open** → seleccione la carpeta `CertWatch` (la que contiene `settings.gradle`).
3. Espere a que termine **Gradle Sync**. Si pide instalar «Android SDK Platform 34» o «Build-Tools», acepte (enlace *Install*).
4. Conecte un teléfono con *Depuración USB* (o cree un emulador con API 24+) y pulse **Run ▶**.

**Generar un APK para instalar:**
- Menú **Build ▸ Build Bundle(s) / APK(s) ▸ Build APK(s)**. El archivo queda en
  `app/build/outputs/apk/debug/app-debug.apk`. Cópielo al teléfono y ábralo (permita «instalar apps desconocidas»).
- Por terminal (en la carpeta del proyecto): `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`).
  También hay `assembleRelease` (queda firmado con la clave *debug*; para Play Store cree su propio keystore en
  **Build ▸ Generate Signed Bundle / APK** y utilice una clave propia protegida. El APK release generado sin configurar firma será unsigned.

**Sin instalar Android Studio:** suba la carpeta a un repositorio de GitHub; el archivo `.github/workflows/build-apk.yml`
compila el APK automáticamente (pestaña *Actions ▸ Build APK*, se descarga como artefacto).

**Problemas frecuentes**
| Síntoma | Solución |
|---|---|
| `SDK location not found` | Android Studio crea `local.properties` solo; si no, *File ▸ Project Structure ▸ SDK Location*. |
| `Unsupported class file major version` | Use el JDK embebido: *Settings ▸ Build ▸ Gradle ▸ Gradle JDK = jbr-17*. |
| Falla la descarga de dependencias | Revise proxy/VPN; reintente *File ▸ Sync Project with Gradle Files*. |

---------------------------------------------------------------------------------------------------

## 2. Qué hace la aplicación (pestañas inferiores)

### Monitoreo
- **Gestión de URLs:** *Agregar*, *Editar* (lápiz), *Eliminar* (papelera), *Importar* y *Exportar*.
  Acepta `https://sitio.com:8443/ruta`, `sitio.com`, `1.2.3.4:443`, `[::1]:443`. Evita duplicados.
  Importar lee un archivo de texto/CSV con una URL por línea (`url` o `url,nombre`; las líneas con `#` se ignoran).
  Exportar crea `certwatch_urls.txt` con el mismo formato.
- **Control de monitoreo:** *Iniciar / Pausar / Detener* (servicio en primer plano con notificación),
  *Verificar All* (disponibilidad TCP+HTTPS de todos), *SSL All* (lee el certificado de todos), botón de actualizar
  por sitio (**SSL**), **Modo oscuro**, **Intervalo** (1 min a 24 h), **Timeout**, umbrales de **Aviso** y **Crítico** (días)
  y **Aplicar**.
- **Estadísticas:** totales, válidos, por vencer, críticos, vencidos/inválidos/error, caídos y el próximo a vencer.

### Certificados
Un recuadro por sitio (sujeto, emisor, vigencia, días). Al tocarlo se ve el **certificado completo**: toda la cadena,
número de serie, algoritmo de firma, tipo y tamaño de clave, nombres alternativos (SAN), huellas SHA-256/SHA-1,
protocolo TLS y cifrado. «Ver todos» reúne todos los certificados.

### Verificar
Tabla (desplazable) con: **# de sitio · URL · Estado del SSL · Expiración · Días restantes · Emisor · Última verificación**,
ordenada por urgencia. Tocar una fila abre el detalle.

### Eventos
Bitácora (últimos 300): cambios de estado, caídas/recuperaciones, inicio/pausa/parada y resumen de cada ciclo.

### Redes (13 herramientas, todas con icono)
Calculadora IP (IPv4/IPv6 y subredes) · Geolocalizar IP · Analizador WiFi · Velocidad (WiFi/Internet) ·
DNS/nslookup **con servidor DNS a elegir** · Escáner de puertos · Escáner LAN · Ping · Traceroute · Telnet ·
Nmap (lite) · Conversor IP⇄Host · Whois.

### Estados del certificado
`Válido` · `Por vencer` (≤ días de aviso, por defecto 30) · `Crítico` (≤ 7) · `Vencido` · `Inválido`
(cadena no confiable, nombre que no coincide o aún no vigente) · `Error` (sin conexión, timeout, TLS).
Se notifica al cambiar de estado y se repite el aviso cada 24 h mientras siga en alerta.

---------------------------------------------------------------------------------------------------

## 3. Notas y límites importantes (sea consciente de esto)

- **Nmap:** el binario real `nmap` no puede ejecutarse en Android sin root. La herramienta incluida es un escáner
  propio (TCP connect, detección de servicio/versión por banner, descubrimiento de hosts, CIDR de hasta 256 equipos).
  No hace escaneos SYN/UDP/detección de SO.
- **Traceroute y Ping** usan el comando `ping` del sistema (con TTL creciente). Los tiempos del traceroute incluyen un
  pequeño retraso del sistema (marcados con `~`). Algunos fabricantes restringen ICMP: el ping cae a ping TCP.
- **Escáner LAN:** en Android 10+ no se puede leer la tabla ARP, así que normalmente no se muestran direcciones MAC.
- **Analizador WiFi:** exige permiso de ubicación y la ubicación del teléfono activada; Android limita los escaneos
  (~4 cada 2 min).
- **Monitoreo en segundo plano:** usa servicio en primer plano + AlarmManager. Para máxima fiabilidad desactive la
  optimización de batería para CertWatch (Ajustes ▸ Apps ▸ CertWatch ▸ Batería ▸ Sin restricciones). En Android 13+
  acepte el permiso de notificaciones. El servicio **no se reinicia solo tras reiniciar el teléfono**: abra la app e
  inicie el monitoreo (Android 14 prohíbe arrancar servicios `dataSync` desde el arranque).
- Si sube `targetSdk` a 35 o más, los servicios `dataSync` tienen un límite de 6 h diarias; en ese caso migre a WorkManager.
- La lectura del certificado usa un TrustManager de captura para poder mostrar certificados vencidos o no confiables;
  después valida la cadena contra las CA del sistema y comprueba el nombre del host por separado. Esta captura no debe
  confundirse con una conexión autenticada. Las comprobaciones HTTPS de disponibilidad usan la validación estándar.
- Use el escáner de puertos, LAN y Nmap **sólo en redes y equipos propios o con autorización**.
- Los datos (sitios y eventos) se guardan localmente en el teléfono (SharedPreferences, JSON). No hay servidores propios.

## 4. Sugerencias ya incorporadas / recomendadas para trabajo de redes

Incorporadas: SNI (imprescindible en hosting compartido), validación de cadena y de nombre de host, doble umbral aviso/crítico,
re-aviso cada 24 h, verificación en paralelo (4 hilos), detección de caída del sitio, lectura de la cadena completa y SAN,
resolución DNS con servidor elegible (UDP con reintento TCP), exportación/importación de la lista.

Recomendadas como siguiente paso: monitorear también certificados de correo (puertos 465/993/995; ya puede probar
`host:993`), agregar verificación OCSP/CRL, grabar el historial de días restantes para gráficas, exportar un informe CSV,
widget de pantalla de inicio y respaldo cifrado de la lista.

## 5. Estructura del código

```
app/src/main/java/com/certwatch/net/
  App.java, MainActivity.java, Prefs.java, Fmt.java
  data/   SiteEntry, EventItem, SiteStore (persistencia JSON)
  core/   SslChecker, HttpChecker, CheckRunner, MonitorService, Notifier, TrustAll, Bg
  ui/     MonitorFragment, CertsFragment, VerifyFragment, EventsFragment, ToolsFragment, ToolActivity, Ui
  tools/  NetTool + 13 herramientas (IpCalc, IpGeo, Wifi, Speed, Dns, PortScan, LanScan, Ping, Traceroute,
          Telnet, Nmap, Convert, Whois) y utilidades (DnsClient propio, Probe, PortSpec, Services…)
app/src/main/res/  layouts, 34 iconos vectoriales, iconos de la app (adaptativo + PNG)
```
Para añadir una herramienta nueva: cree una clase que extienda `NetTool` y regístrela en `ToolRegistry`.

## 6. Estado de verificación de este paquete

Se realizaron comprobaciones estáticas del código y del paquete fuente:

- Los 56 archivos XML del proyecto se analizaron correctamente.
- El archivo ZIP y `gradle-wrapper.jar` superaron la prueba de integridad.
- Se verificaron las referencias locales a recursos Android; las referencias a estilos de Material Components y layouts del framework se resuelven desde sus dependencias/plataforma.
- Se revisaron las llamadas a TLS permisivo: sólo quedan detrás de la opción explícita de diagnóstico de Telnet y Nmap-lite.
- Se verificó que `gradlew` tiene permiso de ejecución para Linux.

**La compilación Gradle y las pruebas instrumentadas no se pudieron ejecutar en este entorno.** No hay Android SDK instalado y la descarga de Gradle 8.2 desde `services.gradle.org` falla por falta de resolución DNS/red. Por tanto, este paquete no incluye un APK y no se declara compilado. Al subirlo a GitHub, el flujo de Actions intentará generar el APK en un runner con Android SDK.


## 7. Preparación para GitHub

El repositorio incluye `CONTRIBUTING.md`, `SECURITY.md`, `.gitattributes`,
`.gitignore` y el flujo de GitHub Actions ubicado en
`.github/workflows/build-apk.yml`. Al hacer *push* a `main` o `master`, o al
ejecutar manualmente el flujo desde **Actions**, GitHub intentará generar un APK
de depuración y publicarlo como artefacto descargable.

**Licencia:** este paquete no declara una licencia de distribución. Antes de
publicarlo, el propietario debe elegir expresamente una licencia y añadir el
archivo `LICENSE`. Sin una licencia, el código queda protegido por los derechos
de autor y no se concede automáticamente permiso para reutilizarlo o distribuirlo.

**Seguridad:** revisa `SECURITY.md` antes de usar la aplicación en entornos
sensibles. En particular, el proyecto contiene usos de TLS permisivo en ciertas
funciones de diagnóstico; no deben considerarse una autenticación segura del
servidor ni utilizarse para enviar datos sensibles.

## Seguridad TLS

Las comprobaciones HTTPS de monitorización y las conexiones TLS de las herramientas
utilizan validación de certificados y del nombre del servidor por defecto. Telnet y
Nmap-lite incluyen una opción separada de diagnóstico sin validación para examinar
servidores con certificados defectuosos. Esa opción muestra una advertencia y no debe
usarse con credenciales ni datos sensibles.

