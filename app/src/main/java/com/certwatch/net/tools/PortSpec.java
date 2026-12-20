package com.certwatch.net.tools;

import java.util.Arrays;
import java.util.TreeSet;

/** Interpreta especificaciones de puertos: "22,80,443", "1-1024", "top25", "top100", "all". */
final class PortSpec {
    private PortSpec() {}

    static int[] parse(String spec) {
        String s = spec.trim().toLowerCase();
        if (s.isEmpty()) throw new IllegalArgumentException("Indique los puertos (ej: 22,80,443 o 1-1024)");
        TreeSet<Integer> set = new TreeSet<>();
        for (String tok : s.split("[,\\s;]+")) {
            if (tok.isEmpty()) continue;
            if (tok.equals("top25")) { for (int p : Services.TOP25) set.add(p); continue; }
            if (tok.equals("top100")) { for (int p : Services.TOP100) set.add(p); continue; }
            if (tok.equals("all") || tok.equals("todos")) { for (int p = 1; p <= 65535; p++) set.add(p); continue; }
            try {
                if (tok.contains("-")) {
                    String[] r = tok.split("-");
                    int a = Integer.parseInt(r[0]), b = Integer.parseInt(r[1]);
                    if (a > b) { int t = a; a = b; b = t; }
                    check(a); check(b);
                    for (int p = a; p <= b; p++) set.add(p);
                } else {
                    int p = Integer.parseInt(tok);
                    check(p);
                    set.add(p);
                }
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                throw new IllegalArgumentException("Puerto no válido: " + tok);
            }
        }
        int[] out = new int[set.size()];
        int i = 0;
        for (int p : set) out[i++] = p;
        return out;
    }

    private static void check(int p) {
        if (p < 1 || p > 65535) throw new IllegalArgumentException("Puerto fuera de rango (1-65535): " + p);
    }

    static String describe(int[] ports) {
        if (ports.length <= 12) return Arrays.toString(ports);
        return ports.length + " puertos (" + ports[0] + "…" + ports[ports.length - 1] + ")";
    }
}
