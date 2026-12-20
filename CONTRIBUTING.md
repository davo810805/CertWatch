# Cómo contribuir

¡Gracias por tu interés en contribuir a CertWatch!

## Antes de comenzar

1. Revisa el `README.md` para conocer las funciones y limitaciones.
2. Comprueba si ya existe una incidencia o propuesta relacionada.
3. Para cambios grandes, abre primero una incidencia y describe la solución propuesta.

## Flujo recomendado

1. Crea una bifurcación (*fork*) del repositorio.
2. Crea una rama descriptiva, por ejemplo `fix/ssl-timeout` o `feature/csv-report`.
3. Realiza cambios pequeños y enfocados.
4. Comprueba que el proyecto sincroniza y compila con Android Studio.
5. Ejecuta las pruebas disponibles y prueba el cambio en un dispositivo o emulador.
6. Abre un *Pull Request* explicando el problema, la solución y las pruebas realizadas.

## Criterios

- Mantén Java 8 como compatibilidad de código, salvo que el proyecto acuerde cambiarla.
- Respeta `minSdk`, `targetSdk` y las dependencias existentes, o explica por qué deben cambiar.
- No incluyas contraseñas, tokens, claves privadas, `local.properties`, keystores ni datos personales.
- No desactives la validación TLS para resolver errores de conexión.
- Documenta las nuevas funciones, permisos y limitaciones.
- Mantén los textos de la interfaz en español, salvo que se acuerde añadir internacionalización.

## Compilación local

Desde la carpeta raíz del proyecto:

```bash
./gradlew assembleDebug
```

En Windows:

```bat
gradlew.bat assembleDebug
```

La compilación requiere JDK 17 y Android SDK Platform 34.
