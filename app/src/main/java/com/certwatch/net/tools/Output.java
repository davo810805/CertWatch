
package com.certwatch.net.tools;

/**
 * Canal de salida de una herramienta.
 *
 * Permite mostrar resultados progresivamente y comprobar
 * si el usuario ha solicitado cancelar la operación.
 */
public interface Output {

    enum Status {
        LISTED,
        NOT_LISTED,
        NOT_VERIFIED
    }

    /**
     * Escribe texto sin añadir un salto de línea.
     */
    void print(String s);

    /**
     * Escribe texto añadiendo un salto de línea.
     */
    void println(String s);

    /**
     * Muestra un estado especial.
     *
     * La implementación de la interfaz puede representar
     * visualmente cada estado mediante una bombilla de color.
     * La implementación predeterminada mantiene compatibilidad
     * con las herramientas que solo muestran texto.
     */
    default void status(String label, Status status) {
        println(label);
    }

    /**
     * Indica si la operación ha sido cancelada
     * o si el hilo de ejecución ha sido interrumpido.
     */
    boolean isCancelled();
}
