package uy.itrip.calistenia;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;

/** Perfil, progresión y registros guardados en el dispositivo. */
final class Datos {
    final SharedPreferences p;

    Datos(Context c) {
        p = c.getSharedPreferences("datos", Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- Perfil

    boolean configurado() { return p.getFloat("altura", 0) > 0 && pesoActual() > 0; }

    double altura() { return p.getFloat("altura", 0); }
    void altura(double cm) { p.edit().putFloat("altura", (float) cm).apply(); }

    int edad() { return p.getInt("edad", 0); }
    void edad(int v) { p.edit().putInt("edad", v).apply(); }

    double pesoObjetivo() {
        double v = p.getFloat("objetivo", 0);
        if (v > 0) return v;
        double m = altura() / 100.0;
        return Math.round(24.9 * m * m * 10) / 10.0; // límite superior del peso normal
    }
    void pesoObjetivo(double v) { p.edit().putFloat("objetivo", (float) v).apply(); }

    /** Días de entrenamiento: bit 0 = lunes … bit 6 = domingo. Por defecto lunes, miércoles y viernes. */
    int dias() { return p.getInt("dias", 0b0010101); }
    void dias(int v) { p.edit().putInt("dias", v).apply(); }

    static int indiceDia(Calendar c) {
        return (c.get(Calendar.DAY_OF_WEEK) + 5) % 7; // lunes = 0
    }

    boolean diaDeEntreno(Calendar c) { return (dias() & (1 << indiceDia(c))) != 0; }

    boolean recordatorio() { return p.getBoolean("recordatorio", true); }
    void recordatorio(boolean v) { p.edit().putBoolean("recordatorio", v).apply(); }

    int horaRecordatorio() { return p.getInt("horaRec", 18); }
    void horaRecordatorio(int h) { p.edit().putInt("horaRec", h).apply(); }

    long inicio() {
        long v = p.getLong("inicio", 0);
        if (v == 0) {
            v = System.currentTimeMillis();
            p.edit().putLong("inicio", v).apply();
        }
        return v;
    }

    /** Semana del programa (1, 2, 3…). */
    int semana() {
        return (int) ((System.currentTimeMillis() - inicio()) / (7 * 86_400_000L)) + 1;
    }

    // ---------------------------------------------------------------- Peso

    JSONArray pesos() { return arr("pesos"); }

    double pesoActual() {
        JSONArray a = pesos();
        if (a.length() == 0) return 0;
        return a.optJSONArray(a.length() - 1).optDouble(1, 0);
    }

    double pesoInicial() {
        JSONArray a = pesos();
        return a.length() == 0 ? 0 : a.optJSONArray(0).optDouble(1, 0);
    }

    void registrarPeso(double kg) {
        JSONArray a = pesos();
        long ahora = System.currentTimeMillis();
        // Un solo registro por día: si ya hay uno hoy, se sustituye.
        if (a.length() > 0 && mismoDia(a.optJSONArray(a.length() - 1).optLong(0), ahora)) a.remove(a.length() - 1);
        try {
            a.put(new JSONArray().put(ahora).put(kg));
        } catch (JSONException ignored) {
        }
        p.edit().putString("pesos", a.toString()).apply();
    }

    double imc() {
        double m = altura() / 100.0;
        return m > 0 ? pesoActual() / (m * m) : 0;
    }

    static String categoriaImc(double imc) {
        if (imc < 18.5) return "Bajo peso";
        if (imc < 25) return "Normal";
        if (imc < 30) return "Sobrepeso";
        return "Obesidad";
    }

    // ---------------------------------------------------------------- Progresión

    /** Nivel inicial pensado para "nivel básico" e IMC cercano a 30: poco impacto y progresiones asequibles. */
    private static int nivelInicial(String fam) {
        switch (fam) {
            case "empuje": return 1;   // flexiones inclinadas en mesa
            case "piernas": return 0;  // sentadilla a silla
            case "tiron": return 0;    // remo con toalla
            case "cadera": return 0;   // puente de glúteo
            case "core": return 0;     // dead bug
            default: return 0;         // marcha
        }
    }

    int nivel(String fam) { return p.getInt("nivel_" + fam, nivelInicial(fam)); }

    void nivel(String fam, int n) {
        int max = Ejercicios.familia(fam).niveles.length - 1;
        n = Math.max(0, Math.min(max, n));
        p.edit().putInt("nivel_" + fam, n).putInt("obj_" + fam, base(Ejercicios.familia(fam).niveles[n], fam)).apply();
    }

    static int base(Ejercicios.Ej e, String fam) {
        if (fam.equals("cardio")) return 45;
        return e.tiempo ? 20 : 6;
    }

    static int tope(Ejercicios.Ej e, String fam) {
        if (fam.equals("cardio")) return 150;
        return e.tiempo ? 60 : 15;
    }

    static int paso(Ejercicios.Ej e, String fam) {
        if (fam.equals("cardio")) return 15;
        return e.tiempo ? 5 : 1;
    }

    Ejercicios.Ej ejercicio(String fam) {
        return Ejercicios.familia(fam).niveles[nivel(fam)];
    }

    /** Objetivo de repeticiones o segundos por serie. */
    int objetivo(String fam) {
        return p.getInt("obj_" + fam, base(ejercicio(fam), fam));
    }

    /**
     * Ajusta la progresión según cómo fue: 0 = difícil, 1 = bien, 2 = fácil.
     * Al llegar al tope de repeticiones/segundos, pasa a la siguiente variante.
     * @return texto con el cambio, o null si no cambia nada.
     */
    String valorar(String fam, int valoracion) {
        Ejercicios.Ej e = ejercicio(fam);
        int obj = objetivo(fam), paso = paso(e, fam);
        int nuevo = valoracion == 0 ? Math.max(base(e, fam) - paso * 2, obj - paso)
                : valoracion == 1 ? obj + paso : obj + paso * 2;
        Ejercicios.Familia f = Ejercicios.familia(fam);
        if (nuevo > tope(e, fam) && nivel(fam) < f.niveles.length - 1) {
            nivel(fam, nivel(fam) + 1);
            return "¡Subes de nivel! Ahora: " + ejercicio(fam).nombre;
        }
        nuevo = Math.min(nuevo, tope(e, fam) + (nivel(fam) == f.niveles.length - 1 ? 100 : 0));
        if (nuevo == obj) return null;
        p.edit().putInt("obj_" + fam, nuevo).apply();
        return e.nombre + ": " + obj + " → " + nuevo + (e.tiempo ? " s" : " reps");
    }

    // ---------------------------------------------------------------- Sesiones

    JSONArray sesiones() { return arr("sesiones"); }

    void guardarSesion(String tipo, long inicio, long duracionMs, int series, double kcal) {
        JSONArray a = sesiones();
        try {
            a.put(new JSONObject().put("t", inicio).put("tipo", tipo).put("dur", duracionMs)
                    .put("series", series).put("kcal", kcal));
        } catch (JSONException ignored) {
        }
        p.edit().putString("sesiones", a.toString()).putInt("siguiente", (siguienteTipo() + 1) % 3).apply();
    }

    /** Rutina siguiente en la rotación A → B → C. */
    int siguienteTipo() { return p.getInt("siguiente", 0); }

    boolean entrenadoHoy() {
        JSONArray a = sesiones();
        return a.length() > 0 && mismoDia(a.optJSONObject(a.length() - 1).optLong("t"), System.currentTimeMillis());
    }

    /** Días de esta semana (lunes = 0) en los que hubo sesión. */
    int diasHechosSemana() {
        Calendar lunes = Calendar.getInstance();
        lunes.set(Calendar.HOUR_OF_DAY, 0);
        lunes.set(Calendar.MINUTE, 0);
        lunes.set(Calendar.SECOND, 0);
        lunes.set(Calendar.MILLISECOND, 0);
        lunes.add(Calendar.DAY_OF_MONTH, -indiceDia(lunes));
        long desde = lunes.getTimeInMillis();
        int bits = 0;
        JSONArray a = sesiones();
        Calendar c = Calendar.getInstance();
        for (int i = 0; i < a.length(); i++) {
            long t = a.optJSONObject(i).optLong("t");
            if (t < desde) continue;
            c.setTimeInMillis(t);
            bits |= 1 << indiceDia(c);
        }
        return bits;
    }

    /** Semanas seguidas (incluida la actual si ya hay sesión) con al menos 2 entrenamientos. */
    int racha() {
        JSONArray a = sesiones();
        if (a.length() == 0) return 0;
        long semanaMs = 7 * 86_400_000L;
        Calendar lunes = Calendar.getInstance();
        lunes.set(Calendar.HOUR_OF_DAY, 0);
        lunes.set(Calendar.MINUTE, 0);
        lunes.set(Calendar.SECOND, 0);
        lunes.set(Calendar.MILLISECOND, 0);
        lunes.add(Calendar.DAY_OF_MONTH, -indiceDia(lunes));
        long inicioSemana = lunes.getTimeInMillis();
        int racha = 0;
        for (int s = 0; s < 520; s++) {
            long desde = inicioSemana - s * semanaMs, hasta = desde + semanaMs;
            int n = 0;
            for (int i = 0; i < a.length(); i++) {
                long t = a.optJSONObject(i).optLong("t");
                if (t >= desde && t < hasta) n++;
            }
            if (n >= 2) racha++;
            else if (s > 0) break; // la semana actual aún puede completarse
        }
        return racha;
    }

    void borrarTodo() {
        p.edit().clear().apply();
    }

    // ---------------------------------------------------------------- Utilidades

    private JSONArray arr(String clave) {
        try {
            return new JSONArray(p.getString(clave, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    static boolean mismoDia(long a, long b) {
        Calendar x = Calendar.getInstance(), y = Calendar.getInstance();
        x.setTimeInMillis(a);
        y.setTimeInMillis(b);
        return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR);
    }
}
