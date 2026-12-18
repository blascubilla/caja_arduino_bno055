package uy.itrip.clinometro;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Plano de carga: lista de bays con su peso y posición, marcado de lo que ya está cargado
 * (o descargado) y proyección de los calados al terminar.
 */
class PanelPlano extends LinearLayout {

    /** Lo que el panel necesita de la pantalla principal. */
    interface Anfitrion {
        SharedPreferences pref();
        double eslora();
        /** Centro de flotación desde el espejo de popa (m). */
        double xF();
        /** Marcas de calado {proa, medio, popa, rampa} desde el espejo de popa (m). */
        double[] posiciones();
        double tpc();
        double mctc();
        double maxPopa();
        double maxMedio();
        /** Calados estimados ahora con el clinómetro {proa, popa, asiento, medio}, o null. */
        double[] estimarAhora();
        /** Cambio de cabeceo medido desde la referencia (grados), o NaN. */
        double cambioCabeceo();
        void abrirPdf();
        void cerrarPlano();
    }

    static final String ARCHIVO = "plano.json";

    private final Anfitrion a;
    private final SharedPreferences pref;
    private Plano plano;
    private TextView txtResumen, txtProyeccion, txtNotas;
    private LinearLayout listaBays;
    private final float d;

    PanelPlano(Context c, Anfitrion a) {
        super(c);
        this.a = a;
        this.pref = a.pref();
        d = getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        plano = cargar(c);
        construir();
    }

    // ================================================================ Datos

    static Plano cargar(Context c) {
        File f = new File(c.getFilesDir(), ARCHIVO);
        if (!f.exists()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) {
                int r = in.read(b, n, b.length - n);
                if (r < 0) break;
                n += r;
            }
            return Plano.deJson(new String(b, 0, n, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    static void guardar(Context c, Plano p) throws java.io.IOException {
        try (FileOutputStream out = new FileOutputStream(new File(c.getFilesDir(), ARCHIVO))) {
            out.write(p.aJson().getBytes(StandardCharsets.UTF_8));
        }
    }

    void nuevoPlano(Plano p) {
        plano = p;
        pref.edit().putBoolean("planActivo", true).remove("planHechos").remove("planFuera")
                .putFloat("planRefW", 0).putFloat("planRefM", 0).apply();
        construir();
    }

    boolean activo() {
        return plano != null && pref.getBoolean("planActivo", false);
    }

    Plano.Filtro filtro() {
        Plano.Filtro f = new Plano.Filtro();
        f.sinId = pref.getBoolean("planSinId", true);
        String fuera = pref.getString("planFuera", "");
        if (!fuera.isEmpty()) f.puertosFuera = new HashSet<>(java.util.Arrays.asList(fuera.split(",")));
        return f;
    }

    /** +1 carga, −1 descarga. */
    int signo() {
        return pref.getInt("planOperacion", 0) == 0 ? 1 : -1;
    }

    /** Distancia de la bay al espejo de popa (m). La BAY 21 es la de más a popa. */
    double posicion(int bay) {
        return bay21() + (21 - bay) / 2.0 * pref.getFloat("pasoBay", 6.5f);
    }

    /** Centro de la BAY 21 desde el espejo de popa (por defecto 24 m: 14 m a proa de las marcas de popa). */
    private double bay21() {
        return pref.getFloat("bay21e", 24f);
    }

    int hechos(int bay) {
        try {
            return new JSONObject(pref.getString("planHechos", "{}")).optInt(String.valueOf(bay), 0);
        } catch (Exception e) {
            return 0;
        }
    }

    private void hechos(int bay, int n) {
        try {
            JSONObject o = new JSONObject(pref.getString("planHechos", "{}"));
            o.put(String.valueOf(bay), n);
            pref.edit().putString("planHechos", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Peso ya cargado/descargado según lo marcado (sin signo). */
    double pesoHecho() {
        double t = 0;
        Plano.Filtro f = filtro();
        for (int b : plano.bays(f)) t += hechoBay(b, f);
        return t;
    }

    /** Momento respecto al centro de flotación de lo ya hecho (t·m, + apopa), sin signo de operación. */
    double momentoHecho() {
        double m = 0, xf = a.xF();
        Plano.Filtro f = filtro();
        for (int b : plano.bays(f)) m += hechoBay(b, f) * (xf - posicion(b));
        return m;
    }

    private double hechoBay(int b, Plano.Filtro f) {
        List<Plano.Unidad> l = plano.de(b, f);
        if (l.isEmpty()) return 0;
        int k = Math.min(hechos(b), l.size());
        return k == l.size() ? Plano.suma(l) : Plano.suma(l) / l.size() * k;
    }

    double pesoTotal() {
        return plano.pesoTotal(filtro());
    }

    double momentoTotal() {
        double m = 0, xf = a.xF();
        Plano.Filtro f = filtro();
        for (int b : plano.bays(f)) m += Plano.suma(plano.de(b, f)) * (xf - posicion(b));
        return m;
    }

    /** Peso (con signo) cargado o descargado desde la última lectura de calados. */
    double pesoDesdeReferencia() {
        return signo() * (pesoHecho() - pref.getFloat("planRefW", 0));
    }

    void marcarReferencia() {
        if (plano == null) return;
        pref.edit().putFloat("planRefW", (float) pesoHecho()).putFloat("planRefM", (float) momentoHecho()).apply();
    }

    /** Calados al terminar {proa, popa, asiento, medio}, o null si falta la lectura de calados. */
    double[] proyeccion() {
        double[] ahora = a.estimarAhora();
        if (ahora == null || !activo()) return null;
        int s = signo();
        double wr = s * (pesoTotal() - pesoHecho()), mr = s * (momentoTotal() - momentoHecho());
        return Inclinacion.proyectar(ahora, a.posiciones(), a.xF(), a.eslora(), wr, mr, a.tpc(), a.mctc());
    }

    /** Efecto en el calado de popa de 100 t en una bay (cm). */
    double efectoPopa100(int bay) {
        double xf = a.xF();
        double[] r = Inclinacion.proyectar(new double[6], a.posiciones(), xf, a.eslora(), 100,
                100 * (xf - posicion(bay)), a.tpc(), a.mctc());
        return r[Inclinacion.R_POPA] * 100;
    }

    // ================================================================ Interfaz

    private int dp(float v) {
        return Math.round(v * d);
    }

    private TextView texto(String s, float sp, int color, boolean negrita) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (negrita) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button boton(String s, OnClickListener l) {
        Button b = new Button(getContext());
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(ClinoView.TEXTO);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF22303A);
        g.setCornerRadius(dp(20));
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(42));
        b.setMinimumWidth(dp(44));
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout fila(View... vs) {
        LinearLayout f = new LinearLayout(getContext());
        f.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < vs.length; i++) {
            LayoutParams lp = new LayoutParams(0, -2, 1);
            if (i > 0) lp.setMarginStart(dp(8));
            f.addView(vs[i], lp);
        }
        LayoutParams lp = new LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        f.setLayoutParams(lp);
        return f;
    }

    private LinearLayout tarjeta() {
        LinearLayout t = new LinearLayout(getContext());
        t.setOrientation(VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(ClinoView.TARJETA);
        g.setCornerRadius(dp(14));
        t.setBackground(g);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        LayoutParams lp = new LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        t.setLayoutParams(lp);
        return t;
    }

    void construir() {
        removeAllViews();
        LinearLayout cab = new LinearLayout(getContext());
        cab.setGravity(Gravity.CENTER_VERTICAL);
        cab.addView(texto("Plano de carga", 22, ClinoView.TEXTO, true), new LayoutParams(0, -2, 1));
        cab.addView(boton("Volver", v -> a.cerrarPlano()));
        addView(cab);

        if (plano == null) {
            TextView t = texto("Abre el plano de estiba en PDF (columnas «BAY 1 … BAY 21» con el peso de cada "
                    + "contenedor). La app suma los pesos por bay y proyecta los calados al terminar.", 15, ClinoView.TEXTO2, false);
            t.setPadding(0, dp(10), 0, 0);
            addView(t);
            addView(fila(boton("Abrir PDF", v -> a.abrirPdf())));
            return;
        }

        LinearLayout r = tarjeta();
        txtResumen = texto("", 15, ClinoView.TEXTO, false);
        r.addView(texto(plano.nombre, 13, ClinoView.TEXTO2, false));
        r.addView(txtResumen);
        boolean act = activo();
        int op = pref.getInt("planOperacion", 0);
        r.addView(fila(
                boton(act ? "Usando el plano" : "Plano desactivado", v -> {
                    pref.edit().putBoolean("planActivo", !activo()).apply();
                    construir();
                }),
                boton(op == 0 ? "Operación: CARGA" : "Operación: DESCARGA", v -> {
                    pref.edit().putInt("planOperacion", 1 - pref.getInt("planOperacion", 0)).apply();
                    construir();
                })));
        // Puertos de descarga
        Map<String, Double> pts = plano.puertos();
        if (pts.size() > 1) {
            r.addView(texto("Contar contenedores con destino:", 13, ClinoView.TEXTO2, false));
            LinearLayout fp = new LinearLayout(getContext());
            fp.setGravity(Gravity.CENTER_VERTICAL);
            Plano.Filtro f = filtro();
            for (Map.Entry<String, Double> e : pts.entrySet()) {
                boolean dentro = !f.puertosFuera.contains(e.getKey());
                Button b = boton((dentro ? "✔ " : "✕ ") + e.getKey() + " · " + Plano.formato(e.getValue()), v -> {
                    Plano.Filtro ff = filtro();
                    if (!ff.puertosFuera.remove(e.getKey())) ff.puertosFuera.add(e.getKey());
                    pref.edit().putString("planFuera", String.join(",", ff.puertosFuera)).apply();
                    construir();
                });
                if (!dentro) b.setTextColor(ClinoView.TEXTO2);
                LayoutParams lp = new LayoutParams(0, -2, 1);
                lp.setMarginEnd(dp(8));
                fp.addView(b, lp);
            }
            LayoutParams lp = new LayoutParams(-1, -2);
            lp.topMargin = dp(4);
            r.addView(fp, lp);
        }
        if (plano.pesoSinId() > 0) {
            boolean con = pref.getBoolean("planSinId", true);
            r.addView(fila(boton((con ? "✔ Incluye " : "✕ Sin ") + Plano.formato(plano.pesoSinId())
                    + " de pesos sin contenedor identificado", v -> {
                pref.edit().putBoolean("planSinId", !pref.getBoolean("planSinId", true)).apply();
                construir();
            })));
        }
        addView(r);

        LinearLayout p = tarjeta();
        p.addView(texto("AL TERMINAR (ESTIMADO)", 12, ClinoView.TEXTO2, true));
        txtProyeccion = texto("", 20, ClinoView.TEXTO, true);
        p.addView(txtProyeccion);
        txtNotas = texto("", 13, ClinoView.TEXTO2, false);
        txtNotas.setPadding(0, dp(6), 0, 0);
        p.addView(txtNotas);
        p.addView(fila(boton("Posición de bays y MCTC", v -> dialogoPosiciones()),
                boton("Calibrar MCTC", v -> calibrarMctc())));
        p.addView(fila(boton(op == 0 ? "Nada cargado" : "Nada descargado", v -> todo(false)),
                boton(op == 0 ? "Todo cargado" : "Todo descargado", v -> todo(true)),
                boton("Abrir otro PDF", v -> a.abrirPdf())));
        addView(p);

        listaBays = new LinearLayout(getContext());
        listaBays.setOrientation(VERTICAL);
        addView(listaBays);
        construirBays();
        actualizar();
    }

    private void construirBays() {
        listaBays.removeAllViews();
        Plano.Filtro f = filtro();
        boolean carga = signo() > 0;
        List<Integer> bays = plano.bays(f);
        // De popa a proa: la BAY 21 primero
        for (int i = bays.size() - 1; i >= 0; i--) {
            int b = bays.get(i);
            List<Plano.Unidad> l = plano.de(b, f);
            LinearLayout t = tarjeta();
            int n = l.size(), k = Math.min(hechos(b), n);
            double ef = efectoPopa100(b);
            t.addView(texto(String.format(Locale.getDefault(), "BAY %d%s · %s", b, b % 2 == 0 ? " (40')" : "",
                    Plano.formato(Plano.suma(l))), 17, ClinoView.TEXTO, true));
            t.addView(texto(String.format(Locale.getDefault(),
                    "%d unidades · a %.1f m del espejo de popa · 100 t aquí: popa %+.0f cm",
                    n, posicion(b), ef), 13, ef > 0 ? 0xFFF2C14E : ClinoView.TEXTO2, false));
            TextView cont = texto(String.format(Locale.getDefault(), "%s: %d de %d", carga ? "Cargados" : "Descargados", k, n),
                    15, k == n ? ClinoView.VERDE : ClinoView.TEXTO, true);
            LinearLayout f2 = new LinearLayout(getContext());
            f2.setGravity(Gravity.CENTER_VERTICAL);
            f2.addView(cont, new LayoutParams(0, -2, 1));
            f2.addView(boton("−", v -> cambiar(b, -1, n)));
            LayoutParams lp = new LayoutParams(-2, -2);
            lp.setMarginStart(dp(8));
            f2.addView(boton("+", v -> cambiar(b, 1, n)), lp);
            LayoutParams lp2 = new LayoutParams(-2, -2);
            lp2.setMarginStart(dp(8));
            f2.addView(boton(k == n ? "Ninguno" : "Todos", v -> {
                hechos(b, hechos(b) >= n ? 0 : n);
                construirBays();
                actualizar();
            }), lp2);
            LayoutParams lp3 = new LayoutParams(-1, -2);
            lp3.topMargin = dp(6);
            t.addView(f2, lp3);
            listaBays.addView(t);
        }
    }

    private void cambiar(int bay, int delta, int max) {
        hechos(bay, Math.max(0, Math.min(max, hechos(bay) + delta)));
        construirBays();
        actualizar();
    }

    private void todo(boolean hecho) {
        Plano.Filtro f = filtro();
        try {
            JSONObject o = new JSONObject();
            if (hecho) for (int b : plano.bays(f)) o.put(String.valueOf(b), plano.de(b, f).size());
            pref.edit().putString("planHechos", o.toString()).apply();
        } catch (Exception ignored) {
        }
        construirBays();
        actualizar();
    }

    /** Refresca los textos de resumen y proyección (se llama a menudo). */
    void actualizar() {
        if (plano == null || txtResumen == null) return;
        boolean carga = signo() > 0;
        double total = pesoTotal(), hecho = pesoHecho();
        txtResumen.setText(String.format(Locale.getDefault(), "%d contenedores en el plano · cuentan %s\n%s: %s · faltan %s",
                plano.totalContenedores(), Plano.formato(total), carga ? "Cargado" : "Descargado",
                Plano.formato(hecho), Plano.formato(total - hecho)));
        double[] fin = proyeccion();
        StringBuilder n = new StringBuilder();
        if (!activo()) {
            txtProyeccion.setText("Plano desactivado");
            txtProyeccion.setTextColor(ClinoView.TEXTO2);
        } else if (fin == null) {
            txtProyeccion.setText("Lee primero los calados");
            txtProyeccion.setTextColor(ClinoView.AMBAR);
            n.append("En la pantalla de calados pulsa «Leer calados» con los calados reales. Si ya hay contenedores ")
                    .append(carga ? "cargados" : "descargados").append(", márcalos antes de leer.");
        } else {
            double margen = a.maxPopa() - fin[1];
            boolean medio = fin[3] > a.maxMedio();
            txtProyeccion.setText(String.format(Locale.getDefault(), "Popa %.2f m · rampa %s\nMedio %.2f m · proa %.2f m\n"
                            + "Asiento %.2f m %s", fin[1], fin[4] < 4 ? "< 4,00" : String.format(Locale.getDefault(), "%.2f m", fin[4]),
                    fin[3], fin[0], Math.abs(fin[2]), fin[2] >= 0 ? "por popa" : "por proa"));
            txtProyeccion.setTextColor(margen < 0 || medio ? ClinoView.ROJO : margen < 0.10 ? ClinoView.AMBAR : ClinoView.VERDE);
            n.append(margen < 0 ? String.format(Locale.getDefault(), "⚠ La popa superaría %.2f m en %.2f m.", a.maxPopa(), -margen)
                    : String.format(Locale.getDefault(), "Margen de popa hasta %.2f m: %.2f m.", a.maxPopa(), margen));
            if (medio) n.append(String.format(Locale.getDefault(), "\n⚠ El calado medio superaría el máximo por francobordo (%.2f m).",
                    a.maxMedio()));
        }
        n.append(String.format(Locale.getDefault(), "\n\nSupuestos: TPC %.1f t/cm%s, MCTC %.0f t·m/cm%s, eslora entre marcas %.1f m, "
                        + "F a %.1f m del espejo, BAY 21 a %.1f m del espejo y %.1f m entre bays. "
                        + "Lo ya %s se mide con el clinómetro; solo lo que falta se calcula con estos datos.",
                a.tpc(), pref.contains("tpc") ? "" : " (estimado)", a.mctc(), pref.contains("mctc") ? "" : " (estimado)",
                a.eslora(), a.xF(), bay21(), pref.getFloat("pasoBay", 6.5f),
                carga ? "cargado" : "descargado"));
        txtNotas.setText(n);
    }

    // ================================================================ Diálogos

    private EditText campo(LinearLayout padre, String etiqueta, double valor) {
        TextView t = texto(etiqueta, 14, 0xFFB0BEC5, false);
        t.setPadding(0, dp(10), 0, 0);
        padre.addView(t);
        EditText e = new EditText(getContext());
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (!Double.isNaN(valor)) e.setText(String.format(Locale.getDefault(), "%.1f", valor));
        e.setSelectAllOnFocus(true);
        padre.addView(e);
        return e;
    }

    private static double leer(EditText e) {
        try {
            return Double.parseDouble(e.getText().toString().trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private void dialogoPosiciones() {
        LinearLayout l = new LinearLayout(getContext());
        l.setOrientation(VERTICAL);
        l.setPadding(dp(22), dp(4), dp(22), 0);
        l.addView(texto("La posición de cada bay decide si apopa o aproa. Mídela en el plano de disposición general "
                + "(cuadernas × 615 mm) o con cinta en cubierta.", 13, 0xFFB0BEC5, false));
        EditText e21 = campo(l, "Centro de la BAY 21 (la de más a popa): distancia al espejo de popa (m)", bay21());
        EditText ePaso = campo(l, "Distancia entre bays consecutivas (BAY 19 → BAY 21) (m)", pref.getFloat("pasoBay", 6.5f));
        EditText eMctc = campo(l, "MCTC: momento para variar el asiento 1 cm (t·m/cm). Vacío = estimado", 
                pref.contains("mctc") ? pref.getFloat("mctc", 0) : Double.NaN);
        android.widget.ScrollView sv = new android.widget.ScrollView(getContext());
        sv.addView(l);
        new AlertDialog.Builder(getContext()).setTitle("Posición de bays y MCTC").setView(sv)
                .setPositiveButton("Guardar", (dd, w) -> {
                    SharedPreferences.Editor e = pref.edit();
                    double v21 = leer(e21), vp = leer(ePaso), vm = leer(eMctc);
                    if (v21 > 0 && v21 < 200) e.putFloat("bay21e", (float) v21);
                    if (vp > 2 && vp < 20) e.putFloat("pasoBay", (float) vp);
                    if (vm > 5 && vm < 2000) e.putFloat("mctc", (float) vm); else if (Double.isNaN(vm)) e.remove("mctc");
                    e.apply();
                    construir();
                })
                .setNegativeButton("Cancelar", null).show();
    }

    /**
     * Con lo marcado desde la última lectura y el cambio de cabeceo medido, deduce el MCTC real:
     * asiento medido (m) = L · tan(Δθ) ; MCTC = Δmomento / (100 · asiento).
     */
    private void calibrarMctc() {
        double dc = a.cambioCabeceo();
        double dm = signo() * (momentoHecho() - pref.getFloat("planRefM", 0));
        double dt = a.eslora() * Math.tan(Math.toRadians(dc));
        String msg;
        if (Double.isNaN(dc)) {
            msg = "Hace falta una lectura de calados de referencia y que el clinómetro esté midiendo.";
        } else if (Math.abs(dt) < 0.08 || Math.abs(dm) < 200) {
            msg = String.format(Locale.getDefault(), "Todavía hay poco cambio (asiento %.2f m, momento %.0f t·m). "
                    + "Marca más contenedores %s y vuelve a intentarlo.", dt, dm, signo() > 0 ? "cargados" : "descargados");
        } else {
            double mctc = dm / (100 * dt);
            if (mctc < 15 || mctc > 500) {
                msg = String.format(Locale.getDefault(), "El resultado (%.0f t·m/cm) no es razonable: revisa la posición "
                        + "de las bays, lo marcado o la referencia.", mctc);
            } else {
                new AlertDialog.Builder(getContext()).setTitle("Calibrar MCTC")
                        .setMessage(String.format(Locale.getDefault(), "Desde la última lectura: momento %.0f t·m y asiento "
                                + "medido %.2f m → MCTC ≈ %.0f t·m/cm (ahora %.0f).\n\n¿Usarlo?", dm, dt, mctc, a.mctc()))
                        .setPositiveButton("Usar", (dd, w) -> {
                            pref.edit().putFloat("mctc", (float) mctc).apply();
                            construir();
                        })
                        .setNegativeButton("No", null).show();
                return;
            }
        }
        new AlertDialog.Builder(getContext()).setMessage(msg).setPositiveButton("Entendido", null).show();
    }
}
