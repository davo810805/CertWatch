# Política de seguridad

## Reportar una vulnerabilidad

No publiques detalles de una vulnerabilidad sin coordinar previamente su corrección.
Abre un aviso privado al propietario del repositorio mediante la función **Report a
vulnerability** de GitHub (si está habilitada). Si no está disponible, contacta al
mantenedor por un canal privado indicado en el perfil del repositorio.

Incluye, cuando sea posible:

- Versión de CertWatch y versión de Android afectadas.
- Pasos para reproducir el problema.
- Impacto observado y registros relevantes, eliminando datos personales.
- Una posible mitigación, si la conoces.

## Alcance y uso seguro

CertWatch incluye herramientas de diagnóstico de red. Utilízalas únicamente en
sistemas y redes propios o para los que tengas autorización expresa.

La aplicación puede consultar certificados de servidores remotos. No introduzcas
credenciales ni información privada en destinos que no controles.

## Validación TLS

Las conexiones HTTPS de monitorización utilizan la validación estándar de Android.
Las herramientas Telnet y Nmap-lite también validan certificados y nombres de host
por defecto. Ambas ofrecen una opción explícita de diagnóstico sin validación para
examinar servidores con certificados vencidos, autofirmados o no confiables.

El modo de diagnóstico sin validación no autentica al servidor y puede exponer la
conexión a ataques de intermediario. Debe limitarse a pruebas autorizadas; no se
deben enviar contraseñas, tokens ni otros datos sensibles en ese modo.
