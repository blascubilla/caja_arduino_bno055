package uy.itrip.clinometro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.Locale;

public class MainActivity extends Activity implements SensorEventListener {
    private static final String[] MODOS = {"Superficie", "Canto", "Escora"};
    private static final String[] SUAVIZADO = {"Rápido", "Normal", "Estable"};
    private static final double[] ALFA = {0.35, 0.12, 0.035};
    private static final double UMBRAL_NIVEL = 0.2;

    private SharedPreferences pref;
    private SensorManager sm;
    private Sensor sensor;
    private ToneGenerator tono;

    private ClinoView vista;
    private LinearLayout fila, panel;
    private TextView valor1, valor2, valor3, info;
    private final Button[] botonesModo = new Button[3];
    private Button btnFijar, btnUnidad, btnSuave, btnSonido, btnGiro;

    // Gravedad filtrada en el sistema del dispositivo (unidades de g)
    private double gx = Double.NaN, gy, gz;
    private int modo, unidad, suave;
    private boolean fijado, estabaNivelado;

    // Escora
    private double maxBabor, maxEstribor;
    private final ArrayDeque<double[]> historial = new ArrayDeque<>();

    // Calibración de dos posiciones
    private int pasoCalibracion;
    private double cal1x, cal1y;

    private long ultimoDibujo;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pref = getSharedPreferences("clino", MODE_PRIVATE);
        modo = pref.getInt("modo", 0);
        unidad = pref.getInt("unidad", 0);
        suave = pref.getInt("suave", 1);
        sm = getSystemService(SensorManager.class);
        // El sensor de gravedad (acelerómetro + giróscopo) es más estable con movimiento, p. ej. en un barco.
        sensor = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (sensor == null && sm != null) sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        try {
            tono = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
        } catch (RuntimeException ignored) {
        }
        construir();
        aplicarGiro();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (sensor == null) info.setText("Este dispositivo no tiene acelerómetro.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sensor != null) sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sensor != null) sm.unregisterListener(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tono != null) tono.release();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        orientar(c);
    }

    // ================================================================ Interfaz

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private TextView texto(String s, float sp, int color, boolean negrita) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (negrita) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button boton(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(ClinoView.TEXTO);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF22303A);
        g.setCornerRadius(dp(22));
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(46));
        b.setOnClickListener(l);
        return b;
    }

    private void construir() {
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setPadding(dp(14), dp(10), dp(14), dp(10));
        raiz.setBackgroundColor(0xFF0F1418);

        LinearLayout arriba = new LinearLayout(this);
        arriba.setGravity(Gravity.CENTER_VERTICAL);
        arriba.addView(texto("Clinómetro", 22, ClinoView.TEXTO, true), new LinearLayout.LayoutParams(0, -2, 1));
        for (int i = 0; i < 3; i++) {
            final int m = i;
            Button b = boton(MODOS[i], v -> cambiarModo(m));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(42));
            lp.setMarginStart(dp(6));
            arriba.addView(b, lp);
            botonesModo[i] = b;
        }
        raiz.addView(arriba);

        fila = new LinearLayout(this);
        vista = new ClinoView(this);
        fila.addView(vista);

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        valor1 = texto("—", 46, ClinoView.TEXTO, true);
        valor2 = texto("", 20, ClinoView.TEXTO, false);
        valor3 = texto("", 16, ClinoView.TEXTO2, false);
        info = texto("", 13, ClinoView.TEXTO2, false);
        info.setPadding(0, dp(8), 0, dp(8));
        panel.addView(valor1);
        panel.addView(valor2);
        panel.addView(valor3);
        panel.addView(info);

        btnFijar = boton("Fijar lectura", v -> {
            fijado = !fijado;
            btnFijar.setText(fijado ? "Soltar" : "Fijar lectura");
            vista.fijado = fijado;
            vista.invalidate();
        });
        Button btnCero = boton("Poner a cero aquí", v -> ponerCero());
        Button btnQuitarCero = boton("Quitar cero", v -> quitarCero());
        Button btnCal = boton("Calibrar sensor", v -> calibrar());
        btnUnidad = boton("", v -> {
            unidad = (unidad + 1) % 3;
            pref.edit().putInt("unidad", unidad).apply();
            actualizarBotones();
        });
        btnSuave = boton("", v -> {
            suave = (suave + 1) % 3;
            pref.edit().putInt("suave", suave).apply();
            actualizarBotones();
        });
        btnSonido = boton("", v -> {
            pref.edit().putBoolean("sonido", !pref.getBoolean("sonido", true)).apply();
            actualizarBotones();
        });
        btnGiro = boton("", v -> {
            pref.edit().putBoolean("bloqueo", !pref.getBoolean("bloqueo", true)).apply();
            aplicarGiro();
            actualizarBotones();
        });
        Button btnMax = boton("Reiniciar máximos", v -> {
            maxBabor = maxEstribor = 0;
            historial.clear();
        });
        Button btnLado = boton("Invertir babor/estribor", v -> {
            pref.edit().putBoolean("invertir", !pref.getBoolean("invertir", false)).apply();
            maxBabor = maxEstribor = 0;
            Toast.makeText(this, "Babor y estribor invertidos", Toast.LENGTH_SHORT).show();
        });
        Button[][] filas = {{btnFijar, btnCero}, {btnQuitarCero, btnCal}, {btnUnidad, btnSuave},
                {btnSonido, btnGiro}, {btnMax, btnLado}};
        for (Button[] par : filas) {
            LinearLayout f = new LinearLayout(this);
            for (int i = 0; i < par.length; i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                if (i > 0) lp.setMarginStart(dp(8));
                f.addView(par[i], lp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            panel.addView(f, lp);
            if (par[0] == btnMax) f.setTag("escora");
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(panel);
        fila.addView(sv);
        raiz.addView(fila, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(raiz);
        orientar(getResources().getConfiguration());
        cambiarModo(modo);
    }

    private void orientar(Configuration c) {
        boolean apaisado = c.orientation == Configuration.ORIENTATION_LANDSCAPE;
        fila.setOrientation(apaisado ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        View sv = fila.getChildAt(1);
        LinearLayout.LayoutParams pv, ps;
        if (apaisado) {
            pv = new LinearLayout.LayoutParams(0, -1, 1.25f);
            ps = new LinearLayout.LayoutParams(0, -1, 1f);
            ps.setMarginStart(dp(14));
        } else {
            pv = new LinearLayout.LayoutParams(-1, 0, 1.2f);
            ps = new LinearLayout.LayoutParams(-1, 0, 1f);
            ps.topMargin = dp(12);
        }
        pv.topMargin = dp(10);
        vista.setLayoutParams(pv);
        sv.setLayoutParams(ps);
    }

    private void cambiarModo(int m) {
        modo = m;
        pref.edit().putInt("modo", m).apply();
        vista.modo = m;
        pasoCalibracion = 0;
        for (int i = 0; i < 3; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(i == m ? 0xFF8BE36B : 0xFF22303A);
            g.setCornerRadius(dp(22));
            botonesModo[i].setBackground(g);
            botonesModo[i].setTextColor(i == m ? 0xFF0F1418 : ClinoView.TEXTO);
        }
        for (int i = 0; i < panel.getChildCount(); i++) {
            View v = panel.getChildAt(i);
            if ("escora".equals(v.getTag())) v.setVisibility(m == 2 ? View.VISIBLE : View.GONE);
        }
        info.setText(m == 0 ? "Apoya la tablet tumbada sobre la superficie. La burbuja va hacia el lado más alto."
                : m == 1 ? "Apoya la tablet de canto (de pie) sobre su borde largo o corto, o contra la superficie a medir."
                : "Fija la tablet vertical en un mamparo con la pantalla mirando a popa. "
                + "Con el barco adrizado en puerto, pulsa «Poner a cero aquí».");
        actualizarBotones();
        vista.invalidate();
    }

    private void actualizarBotones() {
        btnUnidad.setText("Unidad: " + Inclinacion.UNIDADES[modo == 2 ? 0 : unidad]);
        btnUnidad.setEnabled(modo != 2);
        btnSuave.setText("Filtro: " + SUAVIZADO[suave]);
        btnSonido.setText(pref.getBoolean("sonido", true) ? "Aviso al nivelar: sí" : "Aviso al nivelar: no");
        btnGiro.setText(pref.getBoolean("bloqueo", true) ? "Giro bloqueado" : "Giro automático");
    }

    private void aplicarGiro() {
        setRequestedOrientation(pref.getBoolean("bloqueo", true)
                ? ActivityInfo.SCREEN_ORIENTATION_LOCKED : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    // ================================================================ Sensor

    @Override
    public void onSensorChanged(SensorEvent e) {
        double n = Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
        if (n < 1) return;
        double x = e.values[0] / n, y = e.values[1] / n, z = e.values[2] / n;
        if (Double.isNaN(gx)) {
            gx = x; gy = y; gz = z;
        } else {
            double a = ALFA[suave];
            gx += a * (x - gx);
            gy += a * (y - gy);
            gz += a * (z - gz);
        }
        if (modo == 2) registrarEscora();
        long ahora = SystemClock.uptimeMillis();
        if (ahora - ultimoDibujo >= 50 && !fijado) {
            ultimoDibujo = ahora;
            mostrar();
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int a) {}

    private int rotacion() {
        int r;
        if (Build.VERSION.SDK_INT >= 30 && getDisplay() != null) r = getDisplay().getRotation();
        else r = getWindowManager().getDefaultDisplay().getRotation();
        switch (r) {
            case Surface.ROTATION_90: return 1;
            case Surface.ROTATION_180: return 2;
            case Surface.ROTATION_270: return 3;
            default: return 0;
        }
    }

    /** Gravedad corregida (sesgo de calibración) en coordenadas de pantalla: {sx, sy, sz}. */
    private double[] pantalla() {
        double bx = pref.getFloat("sesgoX", 0), by = pref.getFloat("sesgoY", 0);
        double[] s = Inclinacion.aPantalla(gx - bx, gy - by, rotacion());
        return new double[]{s[0], s[1], gz};
    }

    private double escoraActual() {
        double[] s = pantalla();
        double h = Inclinacion.normalizar(Inclinacion.escora(s[0], s[1]) - pref.getFloat("ceroEscora", 0));
        return pref.getBoolean("invertir", false) ? -h : h;
    }

    private void registrarEscora() {
        double h = escoraActual();
        if (h > maxEstribor) maxEstribor = h;
        if (-h > maxBabor) maxBabor = -h;
        long ahora = SystemClock.uptimeMillis();
        historial.addLast(new double[]{ahora, h});
        while (!historial.isEmpty() && ahora - historial.peekFirst()[0] > 30_000) historial.removeFirst();
    }

    private void mostrar() {
        if (Double.isNaN(gx)) return;
        double[] s = pantalla();
        boolean nivelado = false;
        if (modo == 0) {
            double x = Inclinacion.superficieX(s[0], s[1], s[2]) - pref.getFloat("ceroX", 0);
            double y = Inclinacion.superficieY(s[0], s[1], s[2]) - pref.getFloat("ceroY", 0);
            double total = Math.toDegrees(Math.atan(Math.hypot(Math.tan(Math.toRadians(x)), Math.tan(Math.toRadians(y)))));
            if (s[2] < 0.5) {
                valor1.setText("—");
                valor2.setText("La tablet no está tumbada");
                valor3.setText("Usa el modo «Canto» para medir con la tablet de pie.");
                vista.x = vista.y = 0;
                vista.total = 0;
            } else {
                nivelado = total < UMBRAL_NIVEL;
                valor1.setText(Inclinacion.texto(total, unidad));
                valor2.setText(String.format(Locale.getDefault(), "↔ %s   ↕ %s",
                        Inclinacion.texto(x, unidad), Inclinacion.texto(y, unidad)));
                valor3.setText(nivelado ? "✔ Nivelado" : lados(x, y));
                vista.x = x;
                vista.y = y;
                vista.total = total;
            }
        } else if (modo == 1) {
            double a = Inclinacion.normalizar(Inclinacion.borde(s[0], s[1]) - pref.getFloat("ceroBorde", 0));
            double dv = Inclinacion.desvioEje(a);
            nivelado = Math.abs(dv) < UMBRAL_NIVEL;
            double mostrado = Math.abs(a) <= 90 ? a : (a > 0 ? 180 - a : -180 - a);
            valor1.setText(Inclinacion.texto(mostrado, unidad));
            boolean vertical = Math.abs(Math.abs(a) - 90) < 45;
            valor2.setText(nivelado ? (vertical ? "✔ Aplomado (vertical)" : "✔ Nivelado (horizontal)")
                    : String.format(Locale.getDefault(), "A %s de la %s", Inclinacion.texto(Math.abs(dv), unidad),
                    vertical ? "vertical" : "horizontal"));
            valor3.setText(String.format(Locale.getDefault(), "Giro en el plano: %.1f°", a));
            if (s[2] > 0.9) valor3.setText("La tablet está casi tumbada: usa el modo «Superficie».");
            vista.angulo = a;
            vista.desvio = dv;
        } else {
            double h = escoraActual();
            double media = Double.NaN;
            if (historial.size() > 10) {
                double suma = 0;
                for (double[] m : historial) suma += m[1];
                media = suma / historial.size();
            }
            double cab = Inclinacion.cabeceo(s[0], s[1], s[2]) - pref.getFloat("ceroCabeceo", 0);
            valor1.setText(String.format(Locale.getDefault(), "%.1f°", Math.abs(h)));
            valor1.setTextColor(Math.abs(h) < 0.5 ? ClinoView.TEXTO : h > 0 ? ClinoView.VERDE : ClinoView.ROJO);
            valor2.setText(Math.abs(h) < 0.5 ? "Adrizado" : (h > 0 ? "Escora a estribor" : "Escora a babor")
                    + (Double.isNaN(media) ? "" : String.format(Locale.getDefault(), " · media 30 s: %.1f° %s",
                    Math.abs(media), Math.abs(media) < 0.5 ? "" : media > 0 ? "Er" : "Br")));
            valor3.setText(String.format(Locale.getDefault(), "Cabeceo %.1f° %s · máx. Br %.0f° / Er %.0f°",
                    Math.abs(cab), Math.abs(cab) < 0.5 ? "" : cab > 0 ? "proa arriba" : "proa abajo",
                    maxBabor, maxEstribor));
            vista.escora = h;
            vista.media = media;
            vista.maxBabor = maxBabor;
            vista.maxEstribor = maxEstribor;
        }
        if (modo != 2) valor1.setTextColor(nivelado ? ClinoView.VERDE : ClinoView.TEXTO);
        vista.nivelado = nivelado;
        vista.invalidate();

        if (nivelado && !estabaNivelado && pref.getBoolean("sonido", true) && modo != 2) avisar();
        estabaNivelado = nivelado;
    }

    private static String lados(double x, double y) {
        StringBuilder sb = new StringBuilder("Más alto: ");
        boolean algo = false;
        if (Math.abs(x) >= 0.1) {
            sb.append(x > 0 ? "derecha" : "izquierda");
            algo = true;
        }
        if (Math.abs(y) >= 0.1) {
            sb.append(algo ? " y " : "").append(y > 0 ? "arriba" : "abajo");
        }
        return sb.toString();
    }

    private void avisar() {
        if (tono != null) tono.startTone(ToneGenerator.TONE_PROP_BEEP, 120);
        Vibrator v = getSystemService(Vibrator.class);
        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    // ================================================================ Cero y calibración

    private void ponerCero() {
        if (Double.isNaN(gx)) return;
        double[] s = pantalla();
        SharedPreferences.Editor e = pref.edit();
        if (modo == 0) {
            e.putFloat("ceroX", (float) Inclinacion.superficieX(s[0], s[1], s[2]));
            e.putFloat("ceroY", (float) Inclinacion.superficieY(s[0], s[1], s[2]));
        } else if (modo == 1) {
            // Cero relativo al eje más cercano, para poder medir respecto a una referencia
            double a = Inclinacion.borde(s[0], s[1]);
            e.putFloat("ceroBorde", (float) Inclinacion.desvioEje(a));
        } else {
            e.putFloat("ceroEscora", (float) Inclinacion.escora(s[0], s[1]));
            e.putFloat("ceroCabeceo", (float) Inclinacion.cabeceo(s[0], s[1], s[2]));
            maxBabor = maxEstribor = 0;
            historial.clear();
        }
        e.apply();
        Toast.makeText(this, modo == 0 ? "Cero relativo: ahora mides respecto a esta superficie"
                : "Puesto a cero", Toast.LENGTH_LONG).show();
    }

    private void quitarCero() {
        SharedPreferences.Editor e = pref.edit();
        if (modo == 0) e.remove("ceroX").remove("ceroY");
        else if (modo == 1) e.remove("ceroBorde");
        else e.remove("ceroEscora").remove("ceroCabeceo");
        e.apply();
        Toast.makeText(this, "Cero quitado", Toast.LENGTH_SHORT).show();
    }

    /**
     * Calibración en dos posiciones: mide, gira la tablet 180° sobre la misma superficie y vuelve
     * a medir. La media de ambas lecturas es el error propio del sensor, que se resta siempre.
     */
    private void calibrar() {
        new AlertDialog.Builder(this).setTitle("Calibrar sensor")
                .setMessage("1. Pon la tablet tumbada sobre una superficie firme y más o menos plana (no hace falta que esté nivelada).\n"
                        + "2. Marca con lápiz o cinta la posición de un borde y pulsa «Medir 1».\n"
                        + "3. Gira la tablet 180° y colócala exactamente en el mismo sitio. Pulsa «Medir 2».\n\n"
                        + "Así se elimina el error del propio sensor. No la toques mientras mide.")
                .setPositiveButton("Medir 1", (d, w) -> medirCalibracion(1))
                .setNeutralButton("Borrar calibración", (d, w) -> {
                    pref.edit().remove("sesgoX").remove("sesgoY").apply();
                    Toast.makeText(this, "Calibración borrada", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void medirCalibracion(int paso) {
        Toast.makeText(this, "Midiendo… no toques la tablet", Toast.LENGTH_SHORT).show();
        final double[] suma = new double[3];
        final int[] n = {0};
        SensorEventListener l = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent e) {
                double m = Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
                if (m < 1) return;
                suma[0] += e.values[0] / m;
                suma[1] += e.values[1] / m;
                suma[2] += e.values[2] / m;
                n[0]++;
            }

            @Override
            public void onAccuracyChanged(Sensor s, int a) {}
        };
        sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_GAME);
        vista.postDelayed(() -> {
            sm.unregisterListener(l);
            if (n[0] < 10) {
                Toast.makeText(this, "No llegaron lecturas del sensor", Toast.LENGTH_LONG).show();
                return;
            }
            double x = suma[0] / n[0], y = suma[1] / n[0], z = suma[2] / n[0];
            if (z < 0.9) {
                Toast.makeText(this, "La tablet tiene que estar tumbada (pantalla hacia arriba)", Toast.LENGTH_LONG).show();
                return;
            }
            if (paso == 1) {
                cal1x = x;
                cal1y = y;
                pasoCalibracion = 1;
                new AlertDialog.Builder(this).setMessage("Ahora gira la tablet 180° y ponla en el mismo sitio.")
                        .setPositiveButton("Medir 2", (d, w) -> medirCalibracion(2))
                        .setNegativeButton("Cancelar", null).show();
            } else if (pasoCalibracion == 1) {
                // Al girar 180°, la pendiente real cambia de signo y el error del sensor no.
                double bx = (cal1x + x) / 2, by = (cal1y + y) / 2;
                pasoCalibracion = 0;
                if (Math.toDegrees(Math.asin(Math.min(1, Math.hypot(bx, by)))) > 5) {
                    Toast.makeText(this, "Resultado demasiado grande: ¿se movió la tablet? Repite.", Toast.LENGTH_LONG).show();
                    return;
                }
                pref.edit().putFloat("sesgoX", (float) bx).putFloat("sesgoY", (float) by).apply();
                Toast.makeText(this, String.format(Locale.getDefault(), "Calibrado. Corrección: %.2f° / %.2f°",
                        Math.toDegrees(Math.asin(bx)), Math.toDegrees(Math.asin(by))), Toast.LENGTH_LONG).show();
            }
        }, 3000);
    }
}
