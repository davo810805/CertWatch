package com.certwatch.net.tools;

/** Canal de salida de una herramienta (se muestra en pantalla a medida que llega). */
public interface Output {
    void print(String s);

    void println(String s);

    boolean isCancelled();
}
