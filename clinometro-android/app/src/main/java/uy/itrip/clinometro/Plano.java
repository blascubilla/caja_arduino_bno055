package uy.itrip.clinometro;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Plano de estiba de contenedores leído de un PDF (formato de columnas "BAY 1 … BAY 21").
 * La parte de análisis trabaja sobre palabras con su posición, sin depender de la librería de PDF,
 * para poder probarla también fuera de Android.
 */
final class Plano {

    /** Una palabra del PDF con su caja (coordenadas de página, y hacia abajo). */
    static final class Palabra {
        final String t;
        final float x0, x1, top;

        Palabra(String t, float x0, float x1, float top) {
            this.t = t;
            this.x0 = x0;
            this.x1 = x1;
            this.top = top;
        }

        float cx() { return (x0 + x1) / 2; }
    }

    /** Un contenedor (o un peso sin identificar). bay es par para los de 40' (ocupan dos bays). */
    static final class Unidad {
        final String id, tipo;
        String pol = "", pod = "";
        final int bay, pagina;
        final double peso;
        final boolean sinId;

        Unidad(String id, String tipo, int bay, double peso, int pagina, boolean sinId) {
            this.id = id;
            this.tipo = tipo;
            this.bay = bay;
            this.peso = peso;
            this.pagina = pagina;
            this.sinId = sinId;
        }
    }

    String nombre = "";
    final List<Unidad> unidades = new ArrayList<>();

    private static final Pattern ID = Pattern.compile("^[A-Z]{4}\\d{6}-?\\d$");
    private static final Pattern NUM = Pattern.compile("^\\d{1,2}([.,]\\d{1,3})?$");
    private static final Pattern TIPO = Pattern.compile("^[24L][0-9L][A-Z0-9]{2}$");

    static double numero(String s) {
        return Double.parseDouble(s.replace(',', '.'));
    }

    /** Analiza las palabras de cada página. Lanza IllegalArgumentException si no parece un plano de bays. */
    static Plano analizar(List<List<Palabra>> paginas, String nombre) {
        Plano p = new Plano();
        p.nombre = nombre;
        for (int pg = 0; pg < paginas.size(); pg++) {
            List<Palabra> w = paginas.get(pg);
            // Columnas: cabeceras "BAY n" de la fila más alta de la página
            List<float[]> cab = new ArrayList<>(); // {top, bay, cx}
            for (int i = 0; i + 1 < w.size(); i++) {
                Palabra a = w.get(i), b = w.get(i + 1);
                if (a.t.equalsIgnoreCase("BAY") && b.t.matches("\\d{1,3}") && Math.abs(a.top - b.top) < 2) {
                    cab.add(new float[]{a.top, Integer.parseInt(b.t), (a.x0 + b.x1) / 2});
                }
            }
            if (cab.size() < 2) continue;
            float top0 = Float.MAX_VALUE;
            for (float[] c : cab) top0 = Math.min(top0, c[0]);
            TreeMap<Float, Integer> col = new TreeMap<>();
            for (float[] c : cab) if (Math.abs(c[0] - top0) < 2) col.put(c[2], (int) c[1]);
            if (col.size() < 2) continue;
            float ancho = (col.lastKey() - col.firstKey()) / (col.size() - 1);

            boolean[] usado = new boolean[w.size()];
            for (Palabra id : w) {
                if (!ID.matcher(id.t).matches()) continue;
                Integer b = columna(col, ancho, id.x0 + ancho * 0.45f);
                if (b == null) continue;
                // La fila de debajo tiene el tipo (22G1, 40G1…) y el peso
                String tipo = "";
                for (Palabra u : w) {
                    float dy = u.top - id.top;
                    if (dy > 3 && dy < 12 && TIPO.matcher(u.t).matches() && b.equals(columna(col, ancho, u.cx()))) {
                        tipo = u.t;
                        break;
                    }
                }
                boolean cuarenta = tipo.startsWith("4") || tipo.startsWith("L");
                double peso = 0;
                for (int k = 0; k < w.size(); k++) {
                    Palabra u = w.get(k);
                    float dy = u.top - id.top;
                    if (usado[k] || dy <= 3 || dy >= 12 || !NUM.matcher(u.t).matches()) continue;
                    Integer bu = columna(col, ancho, u.cx());
                    if (bu == null) continue;
                    if (bu.equals(b) || (cuarenta && bu == b + 2)) {
                        peso += numero(u.t);
                        usado[k] = true;
                    }
                }
                Unidad un = new Unidad(id.t, tipo, cuarenta ? b + 1 : b, peso, pg + 1, false);
                // La fila de encima tiene puerto de carga y de descarga (p. ej. ARZAE UYMVD)
                List<Palabra> puertos = new ArrayList<>();
                for (Palabra u : w) {
                    float dy = id.top - u.top;
                    if (dy > 2 && dy < 10 && u.t.matches("^[A-Z]{5}$") && b.equals(columna(col, ancho, u.cx()))) puertos.add(u);
                }
                puertos.sort((x, y) -> Float.compare(x.x0, y.x0));
                if (puertos.size() >= 2) {
                    un.pol = puertos.get(0).t;
                    un.pod = puertos.get(1).t;
                } else if (puertos.size() == 1) {
                    un.pod = puertos.get(0).t;
                }
                p.unidades.add(un);
            }
            // Pesos sueltos (con decimales) que no pertenecen a ningún contenedor identificado
            for (int k = 0; k < w.size(); k++) {
                Palabra u = w.get(k);
                if (usado[k] || !NUM.matcher(u.t).matches() || !(u.t.contains(",") || u.t.contains("."))) continue;
                if (u.top <= top0 + 4) continue;
                Integer b = columna(col, ancho, u.cx());
                if (b == null) continue;
                p.unidades.add(new Unidad("sin identificar", "", b, numero(u.t), pg + 1, true));
            }
        }
        if (p.unidades.isEmpty()) {
            throw new IllegalArgumentException("No se encontraron contenedores con columnas «BAY n» en el PDF");
        }
        return p;
    }

    private static Integer columna(TreeMap<Float, Integer> col, float ancho, float x) {
        Float a = col.floorKey(x), b = col.ceilingKey(x);
        Float mejor = a == null ? b : b == null ? a : (x - a <= b - x ? a : b);
        if (mejor == null || Math.abs(mejor - x) > ancho / 2) return null;
        return col.get(mejor);
    }

    // ------------------------------------------------------------------ Resúmenes

    /** Qué unidades cuentan: con o sin los pesos sin identificar, y sin los puertos de descarga excluidos. */
    static final class Filtro {
        boolean sinId = true;
        java.util.Set<String> puertosFuera = new java.util.HashSet<>();

        boolean vale(Unidad u) {
            return (sinId || !u.sinId) && (u.sinId || !puertosFuera.contains(u.pod));
        }
    }

    List<Unidad> de(int bay, Filtro f) {
        List<Unidad> r = new ArrayList<>();
        for (Unidad u : unidades) if (u.bay == bay && f.vale(u)) r.add(u);
        return r;
    }

    /** Bays con alguna unidad, de proa (número bajo) a popa. */
    List<Integer> bays(Filtro f) {
        TreeMap<Integer, Boolean> m = new TreeMap<>();
        for (Unidad u : unidades) if (f.vale(u)) m.put(u.bay, true);
        return new ArrayList<>(m.keySet());
    }

    static double suma(List<Unidad> l) {
        double t = 0;
        for (Unidad u : l) t += u.peso;
        return t;
    }

    double pesoTotal(Filtro f) {
        double t = 0;
        for (Unidad u : unidades) if (f.vale(u)) t += u.peso;
        return t;
    }

    int totalContenedores() {
        int n = 0;
        for (Unidad u : unidades) if (!u.sinId) n++;
        return n;
    }

    double pesoSinId() {
        double t = 0;
        for (Unidad u : unidades) if (u.sinId) t += u.peso;
        return t;
    }

    /** Puertos de descarga presentes, con su peso. */
    TreeMap<String, Double> puertos() {
        TreeMap<String, Double> m = new TreeMap<>();
        for (Unidad u : unidades) {
            if (u.sinId || u.pod.isEmpty()) continue;
            m.put(u.pod, m.getOrDefault(u.pod, 0.0) + u.peso);
        }
        return m;
    }

    // ------------------------------------------------------------------ Guardado

    String aJson() {
        try {
            JSONObject o = new JSONObject().put("nombre", nombre);
            JSONArray a = new JSONArray();
            for (Unidad u : unidades) {
                a.put(new JSONObject().put("id", u.id).put("tipo", u.tipo).put("bay", u.bay)
                        .put("peso", u.peso).put("pag", u.pagina).put("sinId", u.sinId)
                        .put("pol", u.pol).put("pod", u.pod));
            }
            return o.put("unidades", a).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    static Plano deJson(String s) {
        try {
            JSONObject o = new JSONObject(s);
            Plano p = new Plano();
            p.nombre = o.optString("nombre");
            JSONArray a = o.getJSONArray("unidades");
            for (int i = 0; i < a.length(); i++) {
                JSONObject u = a.getJSONObject(i);
                Unidad un = new Unidad(u.optString("id"), u.optString("tipo"), u.getInt("bay"),
                        u.getDouble("peso"), u.optInt("pag"), u.optBoolean("sinId"));
                un.pol = u.optString("pol");
                un.pod = u.optString("pod");
                p.unidades.add(un);
            }
            return p.unidades.isEmpty() ? null : p;
        } catch (Exception e) {
            return null;
        }
    }

    static String formato(double t) {
        return String.format(Locale.getDefault(), "%.1f t", t);
    }
}
