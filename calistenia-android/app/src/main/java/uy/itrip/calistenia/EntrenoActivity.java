package uy.itrip.calistenia;

import android.app.Activity;
import android.app.AlertDialog;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Guía paso a paso del entreno: calentamiento, series con descansos, valoración y estiramientos. */
public class EntrenoActivity extends Activity {
    private enum Tipo { CALENTAMIENTO, EJERCICIO, DESCANSO, VALORAR, ESTIRAMIENTO }

    private static final class Paso {
        final Tipo tipo;
        final Ejercicios.Ej ej;
        final String fam;
        final int serie, series, valor; // valor: repeticiones o segundos
        final String siguiente;
        Ejercicios.Ej sigEj;

        Paso(Tipo tipo, Ejercicios.Ej ej, String fam, int serie, int series, int valor, String siguiente) {
            this.tipo = tipo;
            this.ej = ej;
            this.fam = fam;
            this.serie = serie;
            this.series = series;
            this.valor = valor;
            this.siguiente = siguiente;
        }

        boolean cronometrado() {
            return tipo == Tipo.CALENTAMIENTO || tipo == Tipo.ESTIRAMIENTO || tipo == Tipo.DESCANSO
                    || (tipo == Tipo.EJERCICIO && ej.tiempo);
        }
    }

    private static final int PREPARACION = 5;

    private Datos datos;
    private int tipoRutina;
    private final List<Paso> pasos = new ArrayList<>();
    private final Map<String, Integer> valoraciones = new LinkedHashMap<>();
    private int actual = -1;
    private int seriesHechas;
    private long inicioMs, inicioSesion;

    // Cronómetro
    private final Handler h = new Handler(Looper.getMainLooper());
    private long restanteMs, ultimoTick;
    private boolean pausado, enPreparacion;
    private int ultimoPitido = -1;
    private ToneGenerator tono;

    private TextView txtPaso, txtTiempo, etiqueta, nombre, grande, descripcion;
    private AnimacionView animacion;
    private ProgressBar barra;
    private LinearLayout botones;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long ahora = SystemClock.elapsedRealtime();
            if (!pausado && actual >= 0 && actual < pasos.size() && pasos.get(actual).cronometrado()) {
                restanteMs -= ahora - ultimoTick;
                int seg = (int) Math.ceil(restanteMs / 1000.0);
                if (seg <= 3 && seg >= 1 && seg != ultimoPitido) {
                    ultimoPitido = seg;
                    pitar(false);
                }
                if (restanteMs <= 0) {
                    if (enPreparacion) {
                        enPreparacion = false;
                        restanteMs = pasos.get(actual).valor * 1000L;
                        ultimoPitido = -1;
                        pitar(true);
                        pintar();
                    } else {
                        pitar(true);
                        completarPaso();
                    }
                } else {
                    grande.setText(enPreparacion ? "Prepárate · " + seg : formatoSeg(seg));
                }
            }
            ultimoTick = ahora;
            long trans = (System.currentTimeMillis() - inicioSesion) / 1000;
            txtTiempo.setText(String.format(Locale.getDefault(), "%d:%02d", trans / 60, trans % 60));
            h.postDelayed(this, 200);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        datos = new Datos(this);
        tipoRutina = getIntent().getIntExtra("tipo", datos.siguienteTipo());
        try {
            tono = new ToneGenerator(AudioManager.STREAM_MUSIC, 90);
        } catch (RuntimeException ignored) {
        }
        construir();
        crearVista();
        inicioSesion = System.currentTimeMillis();
        ultimoTick = SystemClock.elapsedRealtime();
        avanzar();
        h.post(tick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacks(tick);
        if (tono != null) tono.release();
    }

    @Override
    public void onBackPressed() {
        if (actual >= pasos.size()) {
            super.onBackPressed();
            return;
        }
        new AlertDialog.Builder(this).setMessage("¿Salir del entreno? No se guardará.")
                .setPositiveButton("Salir", (d, w) -> finish())
                .setNegativeButton("Seguir entrenando", null).show();
    }

    // ---------------------------------------------------------------- Plan del día

    private void construir() {
        int semana = datos.semana();
        String[] fams = Rutinas.FAMILIAS[tipoRutina];
        String primerEj = datos.ejercicio(fams[0]).nombre;

        for (int i = 0; i < Ejercicios.CALENTAMIENTO.length; i++) {
            pasos.add(new Paso(Tipo.CALENTAMIENTO, Ejercicios.CALENTAMIENTO[i], null, i + 1,
                    Ejercicios.CALENTAMIENTO.length, 30, i == Ejercicios.CALENTAMIENTO.length - 1 ? primerEj : null));
        }
        for (int f = 0; f < fams.length; f++) {
            String fam = fams[f];
            Ejercicios.Ej e = datos.ejercicio(fam);
            int series = Rutinas.series(fam, semana), obj = datos.objetivo(fam);
            for (int s = 1; s <= series; s++) {
                pasos.add(new Paso(Tipo.EJERCICIO, e, fam, s, series, obj, null));
                if (s < series) {
                    Paso d = new Paso(Tipo.DESCANSO, e, fam, s, series, Rutinas.descanso(fam), e.nombre + " · serie " + (s + 1));
                    d.sigEj = e;
                    pasos.add(d);
                }
            }
            pasos.add(new Paso(Tipo.VALORAR, e, fam, 0, 0, 0, null));
            if (f < fams.length - 1) {
                Paso d = new Paso(Tipo.DESCANSO, e, fam, 0, 0, 45, datos.ejercicio(fams[f + 1]).nombre);
                d.sigEj = datos.ejercicio(fams[f + 1]);
                pasos.add(d);
            }
        }
        for (int i = 0; i < Ejercicios.ESTIRAMIENTOS.length; i++) {
            pasos.add(new Paso(Tipo.ESTIRAMIENTO, Ejercicios.ESTIRAMIENTOS[i], null, i + 1,
                    Ejercicios.ESTIRAMIENTOS.length, 30, null));
        }
    }

    // ---------------------------------------------------------------- Vista

    private void crearVista() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20);
        raiz.setPadding(p, p, p, p);
        sv.addView(raiz);

        LinearLayout arriba = Ui.fila(this);
        TextView cerrar = Ui.texto(this, "✕", 24, Ui.TEXTO, false);
        cerrar.setPadding(0, 0, Ui.dp(this, 16), 0);
        cerrar.setOnClickListener(v -> onBackPressed());
        arriba.addView(cerrar);
        txtPaso = Ui.texto(this, "", 14, Ui.TEXTO2, false);
        arriba.addView(txtPaso, new LinearLayout.LayoutParams(0, -2, 1));
        txtTiempo = Ui.texto(this, "0:00", 16, Ui.TEXTO, true);
        arriba.addView(txtTiempo);
        raiz.addView(arriba);

        barra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barra.setMax(pasos.size());
        barra.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.NARANJA));
        raiz.addView(barra, Ui.ancho(this, 10));

        etiqueta = Ui.etiqueta(this, "");
        etiqueta.setGravity(Gravity.CENTER);
        raiz.addView(etiqueta, Ui.ancho(this, 32));

        nombre = Ui.texto(this, "", 30, Ui.TEXTO, true);
        nombre.setGravity(Gravity.CENTER);
        raiz.addView(nombre, Ui.ancho(this, 8));

        animacion = new AnimacionView(this);
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(-1, Ui.dp(this, 230));
        la.topMargin = Ui.dp(this, 12);
        raiz.addView(animacion, la);

        grande = Ui.texto(this, "", 64, Ui.NARANJA, true);
        grande.setGravity(Gravity.CENTER);
        raiz.addView(grande, Ui.ancho(this, 16));

        descripcion = Ui.texto(this, "", 16, Ui.TEXTO2, false);
        descripcion.setGravity(Gravity.CENTER);
        raiz.addView(descripcion, Ui.ancho(this, 12));

        botones = new LinearLayout(this);
        botones.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = Ui.ancho(this, 28);
        raiz.addView(botones, lp);

        setContentView(sv);
        sv.setBackgroundColor(Ui.FONDO);
    }

    private void pintar() {
        if (actual >= pasos.size()) return;
        Paso p = pasos.get(actual);
        txtPaso.setText("Paso " + (actual + 1) + " de " + pasos.size());
        barra.setProgress(actual);
        botones.removeAllViews();
        grande.setTextColor(Ui.NARANJA);
        grande.setTextSize(64);
        Ejercicios.Ej verEj = p.tipo == Tipo.DESCANSO ? p.sigEj : p.ej;
        animacion.setVisibility(animacion.mostrar(verEj) ? android.view.View.VISIBLE : android.view.View.GONE);

        switch (p.tipo) {
            case CALENTAMIENTO:
                etiqueta.setText("CALENTAMIENTO · " + p.serie + "/" + p.series);
                nombre.setText(p.ej.nombre);
                descripcion.setText(p.ej.descripcion + (p.siguiente != null ? "\n\nDespués: " + p.siguiente : ""));
                grande.setText(formatoSeg(p.valor));
                botonesCrono();
                break;
            case ESTIRAMIENTO:
                etiqueta.setText("ESTIRAMIENTOS · " + p.serie + "/" + p.series);
                nombre.setText(p.ej.nombre);
                descripcion.setText(p.ej.descripcion);
                grande.setText(formatoSeg(p.valor));
                botonesCrono();
                break;
            case EJERCICIO:
                etiqueta.setText("SERIE " + p.serie + " DE " + p.series);
                nombre.setText(p.ej.nombre);
                descripcion.setText(p.ej.descripcion);
                if (p.ej.tiempo) {
                    grande.setText(enPreparacion ? "Prepárate · " + PREPARACION : formatoSeg(p.valor));
                    if (enPreparacion) grande.setTextSize(40);
                    botonesCrono();
                } else {
                    grande.setText(p.valor + (p.ej.porLado ? " por lado" : " reps"));
                    if (p.ej.porLado) grande.setTextSize(48);
                    botones.addView(Ui.boton(this, "Hecho", true, v -> completarPaso()), Ui.ancho(this, 0));
                    botones.addView(Ui.texto(this, "Si no llegas, haz las que puedas con buena técnica "
                            + "y márcalo como «Difícil» al final.", 13, Ui.TEXTO2, false), Ui.ancho(this, 12));
                }
                break;
            case DESCANSO:
                etiqueta.setText("DESCANSO");
                nombre.setText("Respira y recupera");
                grande.setTextColor(Ui.VERDE);
                grande.setText(formatoSeg(p.valor));
                descripcion.setText("Siguiente: " + p.siguiente);
                LinearLayout f = Ui.fila(this);
                f.addView(Ui.boton(this, "+15 s", false, v -> restanteMs += 15_000), new LinearLayout.LayoutParams(0, -2, 1));
                f.addView(Ui.boton(this, "Saltar", false, v -> completarPaso()), Ui.peso(this, 12));
                botones.addView(f);
                break;
            case VALORAR:
                etiqueta.setText("¿QUÉ TAL?");
                nombre.setText(p.ej.nombre);
                grande.setText("");
                grande.setTextSize(8);
                descripcion.setText("Tu respuesta ajusta el objetivo del próximo entreno.");
                botones.addView(Ui.boton(this, "😮‍💨  Difícil · no llegué o perdí la técnica", false, v -> valorar(p.fam, 0)),
                        Ui.ancho(this, 0));
                botones.addView(Ui.boton(this, "🙂  Bien · justo con buena técnica", false, v -> valorar(p.fam, 1)),
                        Ui.ancho(this, 10));
                botones.addView(Ui.boton(this, "💪  Fácil · me sobraban repeticiones", false, v -> valorar(p.fam, 2)),
                        Ui.ancho(this, 10));
                break;
        }
    }

    private void botonesCrono() {
        LinearLayout f = Ui.fila(this);
        Button pausa = Ui.boton(this, pausado ? "Seguir" : "Pausa", false, null);
        pausa.setOnClickListener(v -> {
            pausado = !pausado;
            pausa.setText(pausado ? "Seguir" : "Pausa");
        });
        f.addView(pausa, new LinearLayout.LayoutParams(0, -2, 1));
        f.addView(Ui.boton(this, "Saltar", false, v -> completarPaso()), Ui.peso(this, 12));
        botones.addView(f);
    }

    // ---------------------------------------------------------------- Flujo

    private void valorar(String fam, int v) {
        valoraciones.put(fam, v);
        completarPaso();
    }

    private void completarPaso() {
        if (actual >= 0 && actual < pasos.size() && pasos.get(actual).tipo == Tipo.EJERCICIO) seriesHechas++;
        avanzar();
    }

    private void avanzar() {
        actual++;
        pausado = false;
        ultimoPitido = -1;
        if (actual >= pasos.size()) {
            terminar();
            return;
        }
        Paso p = pasos.get(actual);
        enPreparacion = p.tipo == Tipo.EJERCICIO && p.ej.tiempo;
        restanteMs = (enPreparacion ? PREPARACION : p.valor) * 1000L;
        if (p.tipo == Tipo.EJERCICIO && p.serie == 1) inicioMs = System.currentTimeMillis();
        pintar();
    }

    private void terminar() {
        h.removeCallbacks(tick);
        long dur = System.currentTimeMillis() - inicioSesion;
        double kg = datos.pesoActual();
        // MET ≈ 4 para calistenia moderada (Compendium of Physical Activities).
        double kcal = 4.0 * kg * dur / 3_600_000.0;

        List<String> cambios = new ArrayList<>();
        for (Map.Entry<String, Integer> e : valoraciones.entrySet()) {
            String c = datos.valorar(e.getKey(), e.getValue());
            if (c != null) cambios.add(c);
        }
        datos.guardarSesion(Rutinas.NOMBRES[tipoRutina], inicioSesion, dur, seriesHechas, kcal);
        Recordatorio.programar(this);

        barra.setProgress(pasos.size());
        animacion.setVisibility(android.view.View.GONE);
        txtPaso.setText("Completado");
        etiqueta.setText("¡ENTRENO COMPLETADO!");
        nombre.setText(Rutinas.NOMBRES[tipoRutina]);
        grande.setTextSize(40);
        grande.setTextColor(Ui.VERDE);
        grande.setText(String.format(Locale.getDefault(), "%d min", Math.round(dur / 60_000.0)));
        StringBuilder sb = new StringBuilder();
        sb.append(seriesHechas).append(" series · ≈ ").append(Math.round(kcal)).append(" kcal");
        if (!cambios.isEmpty()) {
            sb.append("\n\nPróximo entreno:");
            for (String c : cambios) sb.append("\n• ").append(c);
        }
        sb.append("\n\nComo proteína en las próximas horas, bebe agua y descansa. ¡Buen trabajo!");
        descripcion.setText(sb);
        botones.removeAllViews();
        botones.addView(Ui.boton(this, "Terminar", true, v -> finish()), Ui.ancho(this, 0));
        if (tono != null) tono.startTone(ToneGenerator.TONE_PROP_ACK, 400);
        vibrar(400);
    }

    // ---------------------------------------------------------------- Sonido

    private void pitar(boolean fin) {
        if (tono != null) tono.startTone(fin ? ToneGenerator.TONE_PROP_BEEP2 : ToneGenerator.TONE_PROP_BEEP, fin ? 300 : 120);
        if (fin) vibrar(250);
    }

    private void vibrar(long ms) {
        Vibrator v = getSystemService(Vibrator.class);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private static String formatoSeg(int s) {
        return s >= 60 ? String.format(Locale.getDefault(), "%d:%02d", s / 60, s % 60) : s + " s";
    }
}
