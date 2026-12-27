# 🛡️ CertWatch
### Monitorización de certificados SSL/TLS y diagnóstico avanzado de redes para Android

**CertWatch** es una aplicación Android desarrollada en Java que permite supervisar la caducidad y validez de certificados digitales SSL/TLS, recibir alertas antes de su vencimiento y disponer de un conjunto de herramientas para analizar redes, servicios y conexiones.

Integra funciones de monitorización, verificación de certificados, diagnóstico de infraestructura de red, comprobaciones de correo electrónico y supervisión de servicios desde un único dispositivo Android.

<p align="center">
  <strong>Seguridad · Monitorización · Diagnóstico · Redes</strong>
</p>

---

## 📱 Información del proyecto

| Característica | Especificación |
|---|---|
| Aplicación | CertWatch |
| Paquete | `com.certwatch.net` |
| Plataforma | Android |
| Lenguaje | Java 8 |
| compileSdk | 34 |
| targetSdk | 34 |
| minSdk | 24 (Android 7.0) |
| Android Gradle Plugin | 8.2.2 |
| Gradle | 8.2 |
| JDK | 17 |
| Interfaz | Material Components 1.11 |
| Persistencia | SharedPreferences y JSON |
| Compilación | Android Studio / GitHub Actions |

---

# 🚀 1. Funcionalidades principales

CertWatch organiza sus funciones en seis secciones principales.

## 🖥️ Monitorización

Permite administrar los sitios web cuyos certificados digitales se desean supervisar.

- Agregar, editar y eliminar sitios.
- Importar y exportar listas de direcciones.
- Comprobar disponibilidad TCP y HTTPS.
- Consultar certificados SSL/TLS.
- Supervisar fechas de vencimiento.
- Iniciar, pausar y detener la monitorización.
- Configurar intervalos de comprobación.
- Establecer umbrales de aviso y estado crítico.
- Recibir notificaciones ante cambios de estado.
- Consultar estadísticas generales.

Los avisos se generan antes de que un certificado caduque, de acuerdo con los umbrales configurados.

## 🔐 Certificados

Información detallada de los certificados digitales:

- Sujeto y emisor.
- Fecha de inicio y finalización de vigencia.
- Días restantes.
- Número de serie.
- Algoritmo de firma.
- Tipo y tamaño de clave.
- Nombres alternativos SAN.
- Huellas digitales SHA-256 y SHA-1.
- Protocolo TLS y cifrado.
- Consulta de la cadena completa de certificados.

## ✅ Verificar

Vista organizada de los certificados registrados, con información sobre:

- Estado SSL.
- Fecha de expiración.
- Días restantes.
- Emisor.
- Última verificación.
- Identificación del sitio.

Los resultados se organizan para facilitar la identificación de certificados próximos a vencer o con problemas.

## 📋 Eventos

Registro histórico de las actividades de monitorización:

- Cambios de estado.
- Caídas y recuperaciones de sitios.
- Inicio, pausa y detención del monitoreo.
- Resultados y resúmenes de los ciclos de comprobación.

El historial conserva hasta 300 eventos.

## 🌐 Redes

Conjunto de herramientas para realizar comprobaciones y diagnósticos de infraestructura de red.

### Herramientas disponibles

| Herramienta | Función |
|---|---|
| Calculadora IP | Cálculos IPv4, IPv6 y subredes. |
| Geolocalización IP | Consulta de información geográfica de direcciones IP. |
| Analizador WiFi | Información y análisis de redes inalámbricas. |
| Velocidad | Pruebas de conectividad y velocidad. |
| DNS | Consultas DNS con servidor configurable. |
| Escáner de puertos | Comprobación de puertos TCP. |
| Escáner LAN | Descubrimiento de dispositivos de la red local. |
| Ping | Pruebas de conectividad. |
| Traceroute | Análisis de rutas de red. |
| Telnet | Comprobación de conexiones a servicios TCP. |
| Nmap Lite | Exploración de puertos y servicios. |
| Conversor IP / Host | Conversión y resolución de direcciones. |
| Whois | Consulta de información de dominios y direcciones IP. |
| Correo / Relay | Diagnóstico de servidores y configuración de correo. |
| Diagnóstico de red | Análisis avanzado de conectividad, DNS, puertos y conexiones. |

### 📧 Correo / Relay

Módulo de diagnóstico de infraestructura de correo electrónico.

Incluye comprobaciones de:

- Registros MX.
- Políticas SPF.
- Configuración DMARC.
- Registros DKIM mediante selector.
- MTA-STS.
- TLS-RPT.
- Conectividad con servidores SMTP.
- Configuración de relay.

La herramienta está orientada a realizar comprobaciones técnicas y no al envío de mensajes: no ejecuta la fase SMTP DATA ni envía correos.

### 🚫 Comprobación de listas negras DNSBL

Permite consultar si una dirección IP o un dominio aparece en listas negras DNSBL.

Incluye:

- Consulta mediante servidor DNS configurable.
- Comprobación de direcciones IP y dominios.
- Indicador visual de resultados.
- Estado de inclusión en listas negras.
- Identificación de resultados negativos.
- Resultados no concluyentes.
- Generación de informes de comprobación.

Los resultados permiten identificar posibles problemas de reputación de direcciones IP y servidores de correo.

### 📊 Diagnóstico avanzado de redes

Módulo destinado a investigar problemas de conectividad y comportamiento de servicios.

Incluye cuatro modalidades:

**1. Solo conectividad**
- Comprobación de conectividad con el destino.
- Medición de tiempos de respuesta.
- Información del resultado de conexión.

**2. Comparar DNS**
- Consultas DNS.
- Comparación de respuestas.
- Evaluación de tiempos de resolución.

**3. Puertos y servicios**
- Comprobación de puertos TCP.
- Identificación orientativa de servicios conocidos.
- Clasificación de resultados.
- Generación de informes.

**4. Comparar conexión**
- Comparación de resultados de conectividad.
- Evaluación de diferencias entre pruebas.
- Información para analizar posibles problemas de red.

*Estado: las modalidades de Puertos y servicios y Comparar conexión se encuentran en proceso de validación y corrección de incidencias.*

## 🖧 Servicio

Módulo independiente para supervisar servicios de red configurados por el usuario.

Permite registrar:

- Nombre del servicio.
- Dirección IP o nombre de host.
- Puerto.
- Protocolo TCP o UDP.

Funciones:

- Supervisión automática.
- Inicio, pausa y detención.
- Configuración del intervalo de comprobación.
- Visualización del estado del servicio.
- Identificación visual de servicios disponibles y no disponibles.
- Estadísticas de monitorización.

---

# ⚙️ 2. Estados de los certificados

CertWatch utiliza los siguientes estados:

| Estado | Descripción |
|---|---|
| 🟢 Válido | Certificado vigente y correctamente validado. |
| 🟡 Por vencer | Se encuentra dentro del umbral de aviso. |
| 🟠 Crítico | Se encuentra dentro del umbral crítico. |
| 🔴 Vencido | Certificado fuera de su período de validez. |
| 🔴 Inválido | Problemas de confianza, nombre de host o vigencia. |
| ⚪ Error | Problemas de conexión, timeout o negociación TLS. |

Configuración predeterminada:

- Aviso: 30 días.
- Crítico: 7 días.
- Repetición de alertas: cada 24 horas mientras continúe la situación de alerta.

Los umbrales pueden modificarse desde la configuración de monitorización.

---

# 🧰 3. Tecnologías y arquitectura

CertWatch utiliza tecnologías nativas de Android y Java.

| Tecnología | Aplicación |
|---|---|
| Java 8 | Desarrollo de la aplicación. |
| Android SDK | Plataforma Android. |
| AndroidX | Componentes de interfaz y compatibilidad. |
| Material Components | Diseño de interfaz. |
| Gradle | Construcción del proyecto. |
| GitHub Actions | Automatización de compilaciones. |
| SharedPreferences | Persistencia local de preferencias y datos. |
| JSON | Almacenamiento estructurado. |
| Sockets TCP | Comprobaciones de conectividad y servicios. |
| TLS/SSL | Análisis de certificados digitales. |
| DNS | Consultas y diagnóstico de resolución de nombres. |

### Estructura general del proyecto

```text
CertWatch/
│
├── app/
│   └── src/main/
│       ├── java/com/certwatch/net/
│       │   ├── App.java
│       │   ├── MainActivity.java
│       │   ├── Prefs.java
│       │   │
│       │   ├── data/
│       │   ├── core/
│       │   ├── ui/
│       │   └── tools/
│       │
│       └── res/
│           ├── drawable/
│           ├── layout/
│           ├── mipmap/
│           └── values/
│
├── .github/
│   └── workflows/
│       └── build-apk.yml
│
├── gradle/
├── build.gradle
├── settings.gradle
├── gradlew
└── README.md
```

La carpeta `tools` contiene las herramientas de diagnóstico y sus utilidades compartidas.

Las nuevas herramientas se integran mediante la clase base `NetTool` y el registro correspondiente en `ToolRegistry`.

---

# 🏗️ 4. Instalación y compilación

### Requisitos

- Android Studio Hedgehog (2023.1.1) o posterior.
- JDK 17.
- Android SDK Platform 34.
- Conexión a Internet para descargar las dependencias iniciales.

### Abrir el proyecto

1. Descargar o clonar el repositorio.
2. Descomprimir el proyecto si se ha descargado como ZIP.
3. Abrir Android Studio.
4. Seleccionar **File → Open**.
5. Elegir la carpeta que contiene `settings.gradle`.
6. Esperar a que finalice Gradle Sync.
7. Conectar un dispositivo Android o iniciar un emulador.
8. Ejecutar la aplicación.

### Generar APK desde Android Studio

Seleccionar:

`Build → Build Bundle(s) / APK(s) → Build APK(s)`

El APK de depuración se genera normalmente en:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### Compilar mediante terminal

Linux:

```bash
./gradlew assembleDebug
```

Windows:

```bat
gradlew.bat assembleDebug
```

### Compilar desde GitHub Actions

El proyecto dispone de automatización para generar APK mediante GitHub Actions.

1. Subir los cambios al repositorio.
2. Entrar en la pestaña **Actions**.
3. Seleccionar el flujo de compilación.
4. Esperar a que termine correctamente.
5. Descargar el APK desde los artefactos de la ejecución.

Repositorio:

https://github.com/davo810805/CertWatch

---

# 🔒 5. Seguridad y limitaciones técnicas

### Certificados SSL/TLS

La lectura de certificados permite examinar certificados vencidos o no confiables mediante un mecanismo de captura. La validación de la cadena y del nombre del servidor se realiza por separado.

La captura de un certificado no significa que la conexión esté autenticada.

Las comprobaciones HTTPS de disponibilidad utilizan la validación estándar.

### Nmap Lite

No se utiliza el binario original de Nmap. Se trata de un escáner propio basado en conexiones TCP, comprobación de servicios y análisis de banners.

No equivale a todas las capacidades de Nmap tradicional.

### Ping y Traceroute

Utilizan los mecanismos disponibles en el sistema Android. Algunos fabricantes restringen las pruebas ICMP, por lo que determinados resultados pueden variar según el dispositivo y la red.

### Escáner LAN

Android 10 y versiones posteriores restringen el acceso a determinadas tablas de red, por lo que la información de direcciones MAC puede no estar disponible.

### Analizador WiFi

Puede requerir permisos de ubicación y que la ubicación del dispositivo esté activada. Android también establece límites de frecuencia para los escaneos.

### Monitorización en segundo plano

Utiliza servicios y mecanismos de programación de Android. Para mejorar su fiabilidad puede ser necesario permitir que CertWatch funcione sin restricciones de batería.

En Android 13 o posterior debe concederse el permiso de notificaciones para recibir alertas.

### Privacidad

Los datos de sitios y eventos se almacenan localmente en el dispositivo mediante SharedPreferences y JSON.

No se requiere un servidor propio para almacenar los registros de monitorización.

### Uso responsable

Las herramientas de exploración y diagnóstico deben utilizarse exclusivamente en redes, servidores y dispositivos propios o con autorización expresa.

---

# 🧪 6. Estado del proyecto

CertWatch se encuentra en desarrollo y mejora continua.

| Área | Estado |
|---|---|
| Monitorización SSL/TLS | Implementada |
| Gestión de certificados | Implementada |
| Verificación | Implementada |
| Eventos | Implementada |
| Herramientas de redes | Implementadas |
| Correo / Relay | Incorporado |
| Listas negras DNSBL | Incorporadas |
| Monitorización de servicios | Incorporada |
| Diagnóstico avanzado | En validación |
| Puertos y servicios | Pendiente de corrección y pruebas |
| Comparar conexión | Pendiente de corrección y pruebas |

Las funciones indicadas como pendientes no deben considerarse verificadas hasta completar las pruebas en dispositivos reales.

---

# 🛠️ 7. Desarrollo y mejoras futuras

Entre las posibles ampliaciones del proyecto se encuentran:

- Supervisión de certificados de servidores de correo.
- Comprobaciones OCSP y CRL.
- Historial gráfico de vencimientos.
- Exportación de informes técnicos.
- Respaldo cifrado de configuraciones.
- Mejoras de diagnóstico de servicios y conectividad.
- Ampliación de las herramientas de análisis de red.

---

# 📜 8. Licencia

Este repositorio no declara actualmente una licencia de distribución.

El propietario deberá establecer expresamente las condiciones de uso, modificación y distribución mediante un archivo `LICENSE`.

---

# 👨‍💻 9. Proyecto

**CertWatch**

Monitorización de certificados digitales, diagnóstico de redes y supervisión de servicios desde Android.

Desarrollado en Java.

Repositorio oficial:

https://github.com/davo810805/CertWatch

---

<p align="center">
  🛡️ <strong>CertWatch — Control, seguridad y visibilidad de tu infraestructura.</strong>
</p>
