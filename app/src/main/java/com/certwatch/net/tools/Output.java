
package com.certwatch.net.tools;

/**
 * Canal de salida de una herramienta.
 *
 * Permite mostrar resultados progresivamente y comprobar
 * si el usuario ha solicitado cancelar la operación.
 */
public interface Output {

    /**
     * Escribe texto sin añadir un salto de línea.
     */
    void print(String s);

    /**
     * Escribe texto añadiendo un salto de línea.
     */
    void println(String s);

    /**
     * Indica si la operación ha sido cancelada
     * o si el hilo de ejecución ha sido interrumpido.
     *
     * Las herramientas deben consultar este método
     * periódicamente durante operaciones largas.
     */
    boolean isCancelled();
}
