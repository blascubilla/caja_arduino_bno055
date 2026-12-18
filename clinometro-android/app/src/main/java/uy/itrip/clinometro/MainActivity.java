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
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements SensorEventListener, PanelPlano.Anfitrion {
    private static final int PEDIR_PDF = 7;
    private ScrollView svPanel, svPlano;
    private PanelPlano panelPlano;
    private boolean verPlano;
    private LinearLayout.LayoutParams paramsPanel;
    private long ultimoPlano;
    private static final String[] MODOS = {"Superficie", "Canto", "Escora", "Calados"};
    private static final String[] SUAVIZADO = {"Rápido", "Normal", "Estable"};
    private static final double[] ALFA = {0.35, 0.12, 0.035};
    private static final String[] GIRO = {"horizontal", "vertical", "automática"};
    private static final double UMBRAL_NIVEL = 0.2;
    private static final int M_SUP = 1, M_CANTO = 2, M_ESC = 4, M_CAL = 8, TODOS = 15;

    private SharedPreferences pref;
    private SensorManager sm;
    private Sensor sensor;
    private ToneGenerator tono;

    private ClinoView vista;
    private LinearLayout fila, panel, cajaBotones;
    private TextView valor1, valor2, valor3, info;
    private final Button[] botonesModo = new Button[MODOS.length];
    private Button btnFijar, btnUnidad, btnSuave, btnSonido, btnGiro, btnAlarma;
    private final List<Button> botones = new ArrayList<>();
    private final List<Integer> mascaras = new ArrayList<>();

    // Gravedad filtrada en el sistema del dispositivo (unidades de g)
    private double gx = Double.NaN, gy, gz;
    private int modo, unidad, suave;
    private boolean fijado, estabaNivelado;

    // Escora
    private double maxBabor, maxEstribor;
    private final ArrayDeque<double[]> historial = new ArrayDeque<>();
    // Cabeceo (para calados): {tiempo, cabeceo}
    private final ArrayDeque<double[]> cabeceos = new ArrayDeque<>();

    // Calibración de dos posiciones
    private int pasoCalibracion;
    private double cal1x, cal1y;

    private long ultimoDibujo, ultimaAlarma;
    private int nivelAlarma;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pref = getSharedPreferences("clino", MODE_PRIVATE);
        modo = Math.min(pref.getInt("modo", 0), MODOS.length - 1);
        // La versión 1.5 suponía las marcas de proa a 89 m del espejo; las reales están a 90,57 m
        if (Math.abs(pref.getFloat("xProa", 0) - 89f) < 0.001f) {
            pref.edit().putFloat("xProa", 90.57f).remove("esloraEf").apply();
        }
        unidad = pref.getInt("unidad", 0);
        suave = pref.getInt("suave", 1);
        sm = getSystemService(SensorManager.class);
        // El sensor de gravedad (acelerómetro + giróscopo) es más estable con movimiento, p. ej. en un barco.
        sensor = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (sensor == null && sm != null) sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        try {
            tono = new ToneGenerator(AudioManager.STREAM_ALARM, 90);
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

    private Button boton(String s, int mascara, View.OnClickListener l) {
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
        if (mascara != 0) {
            botones.add(b);
            mascaras.add(mascara);
        }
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
        for (int i = 0; i < MODOS.length; i++) {
            final int m = i;
            Button b = boton(MODOS[i], 0, v -> cambiarModo(m));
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
        valor1 = texto("—", 44, ClinoView.TEXTO, true);
        valor2 = texto("", 20, ClinoView.TEXTO, false);
        valor3 = texto("", 16, ClinoView.TEXTO2, false);
        info = texto("", 13, ClinoView.TEXTO2, false);
        info.setPadding(0, dp(8), 0, dp(4));
        panel.addView(valor1);
        panel.addView(valor2);
        panel.addView(valor3);
        panel.addView(info);
        cajaBotones = new LinearLayout(this);
        cajaBotones.setOrientation(LinearLayout.VERTICAL);
        panel.addView(cajaBotones);

        // Calados
        boton("Leer calados (referencia)", M_CAL, v -> dialogoReferencia());
        boton("Datos del buque", M_CAL, v -> dialogoBuque());
        boton("Carga embarcada", M_CAL, v -> dialogoCarga());
        boton("Plano de carga (PDF)", M_CAL, v -> mostrarPlano(true));
        btnAlarma = boton("", M_CAL, v -> {
            pref.edit().putBoolean("alarmaCal", !pref.getBoolean("alarmaCal", true)).apply();
            actualizarBotones();
        });

        btnFijar = boton("Fijar lectura", TODOS, v -> {
            fijado = !fijado;
            btnFijar.setText(fijado ? "Soltar" : "Fijar lectura");
            vista.fijado = fijado;
            vista.invalidate();
        });
        boton("Poner a cero aquí", M_SUP | M_CANTO | M_ESC, v -> ponerCero());
        boton("Quitar cero", M_SUP | M_CANTO | M_ESC, v -> quitarCero());
        boton("Calibrar sensor", M_SUP | M_CANTO | M_ESC, v -> calibrar());
        btnUnidad = boton("", M_SUP | M_CANTO, v -> {
            unidad = (unidad + 1) % 3;
            pref.edit().putInt("unidad", unidad).apply();
            actualizarBotones();
        });
        btnSuave = boton("", TODOS, v -> {
            suave = (suave + 1) % 3;
            pref.edit().putInt("suave", suave).apply();
            actualizarBotones();
        });
        btnSonido = boton("", M_SUP | M_CANTO, v -> {
            pref.edit().putBoolean("sonido", !pref.getBoolean("sonido", true)).apply();
            actualizarBotones();
        });
        btnGiro = boton("", TODOS, v -> {
            pref.edit().putInt("giro", (pref.getInt("giro", 0) + 1) % GIRO.length).apply();
            aplicarGiro();
            actualizarBotones();
        });
        boton("Reiniciar máximos", M_ESC, v -> {
            maxBabor = maxEstribor = 0;
            historial.clear();
        });
        boton("Pantalla mira a proa / popa", M_ESC | M_CAL, v -> {
            boolean inv = !pref.getBoolean("invertir", false);
            pref.edit().putBoolean("invertir", inv).apply();
            maxBabor = maxEstribor = 0;
            cabeceos.clear();
            Toast.makeText(this, inv ? "Ahora: pantalla mirando a PROA" : "Ahora: pantalla mirando a POPA",
                    Toast.LENGTH_LONG).show();
            if (pref.contains("cRef")) {
                Toast.makeText(this, "Vuelve a leer los calados para fijar una referencia nueva", Toast.LENGTH_LONG).show();
                pref.edit().remove("cRef").apply();
            }
        });

        svPanel = new ScrollView(this);
        svPanel.addView(panel);
        fila.addView(svPanel);
        panelPlano = new PanelPlano(this, this);
        svPlano = new ScrollView(this);
        svPlano.addView(panelPlano);
        raiz.addView(fila, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(raiz);
        orientar(getResources().getConfiguration());
        cambiarModo(modo);
    }

    /** Coloca de dos en dos los botones que tienen sentido en el modo actual. */
    private void ponerBotones() {
        cajaBotones.removeAllViews();
        LinearLayout f = null;
        int enFila = 0;
        for (int i = 0; i < botones.size(); i++) {
            Button b = botones.get(i);
            if (b.getParent() != null) ((LinearLayout) b.getParent()).removeView(b);
            if ((mascaras.get(i) & (1 << modo)) == 0) continue;
            if (f == null || enFila == 2) {
                f = new LinearLayout(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = dp(8);
                cajaBotones.addView(f, lp);
                enFila = 0;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (enFila > 0) lp.setMarginStart(dp(8));
            f.addView(b, lp);
            enFila++;
        }
        if (f != null && enFila == 1) f.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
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
        paramsPanel = ps;
        sv.setLayoutParams(ps);
    }

    /** Cambia el panel derecho entre los datos del clinómetro y el plano de carga. */
    private void mostrarPlano(boolean ver) {
        if (verPlano == ver) return;
        verPlano = ver;
        fila.removeViewAt(1);
        ScrollView sv = ver ? svPlano : svPanel;
        fila.addView(sv, paramsPanel);
        if (ver) panelPlano.actualizar();
    }

    private void cambiarModo(int m) {
        if (m != 3 && verPlano) mostrarPlano(false);
        modo = m;
        pref.edit().putInt("modo", m).apply();
        vista.modo = m;
        pasoCalibracion = 0;
        for (int i = 0; i < MODOS.length; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(i == m ? 0xFF8BE36B : 0xFF22303A);
            g.setCornerRadius(dp(22));
            botonesModo[i].setBackground(g);
            botonesModo[i].setTextColor(i == m ? 0xFF0F1418 : ClinoView.TEXTO);
        }
        ponerBotones();
        valor1.setTextColor(ClinoView.TEXTO);
        info.setText(m == 0 ? "Apoya la tablet tumbada sobre la superficie. La burbuja va hacia el lado más alto."
                : m == 1 ? "Apoya la tablet de canto (de pie) sobre su borde largo o corto, o contra la superficie a medir."
                : m == 2 ? "Fija la tablet vertical en un mamparo con la pantalla mirando a popa. "
                + "Con el barco adrizado en puerto, pulsa «Poner a cero aquí»."
                : "");
        actualizarBotones();
        vista.invalidate();
    }

    private void actualizarBotones() {
        btnUnidad.setText("Unidad: " + Inclinacion.UNIDADES[unidad]);
        btnSuave.setText("Filtro: " + SUAVIZADO[suave]);
        btnSonido.setText(pref.getBoolean("sonido", true) ? "Aviso al nivelar: sí" : "Aviso al nivelar: no");
        btnGiro.setText("Pantalla: " + GIRO[pref.getInt("giro", 0)]);
        btnAlarma.setText(pref.getBoolean("alarmaCal", true) ? "Alarma de calado: sí" : "Alarma de calado: no");
    }

    /** Por defecto horizontal fija (no gira sola al mover la tablet, importante en un clinómetro). */
    private void aplicarGiro() {
        int g = pref.getInt("giro", 0);
        setRequestedOrientation(g == 0 ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                : g == 1 ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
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
        long ahora = SystemClock.uptimeMillis();
        if (modo == 2) registrarEscora();
        if (modo == 3) registrarCabeceo(ahora);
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

    /** Cabeceo positivo = proa arriba (apopado), teniendo en cuenta hacia dónde mira la pantalla. */
    private double cabeceoActual() {
        double[] s = pantalla();
        double c = Inclinacion.cabeceo(s[0], s[1], s[2]);
        return pref.getBoolean("invertir", false) ? -c : c;
    }

    private void registrarEscora() {
        double h = escoraActual();
        if (h > maxEstribor) maxEstribor = h;
        if (-h > maxBabor) maxBabor = -h;
        long ahora = SystemClock.uptimeMillis();
        historial.addLast(new double[]{ahora, h});
        while (!historial.isEmpty() && ahora - historial.peekFirst()[0] > 30_000) historial.removeFirst();
    }

    private void registrarCabeceo(long ahora) {
        cabeceos.addLast(new double[]{ahora, cabeceoActual()});
        long ventana = Math.round(pref.getFloat("promedio", 15) * 1000);
        while (!cabeceos.isEmpty() && ahora - cabeceos.peekFirst()[0] > ventana) cabeceos.removeFirst();
    }

    /** {media, desviación típica, segundos acumulados} del cabeceo en la ventana de promedio. */
    private double[] cabeceoMedio() {
        if (cabeceos.isEmpty()) return new double[]{Double.NaN, 0, 0};
        double s = 0, s2 = 0;
        for (double[] m : cabeceos) {
            s += m[1];
            s2 += m[1] * m[1];
        }
        int n = cabeceos.size();
        double media = s / n;
        double seg = (cabeceos.peekLast()[0] - cabeceos.peekFirst()[0]) / 1000.0;
        return new double[]{media, Math.sqrt(Math.max(0, s2 / n - media * media)), seg};
    }

    private void mostrar() {
        if (Double.isNaN(gx)) return;
        if (modo == 3) {
            mostrarCalados();
            return;
        }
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
            double cab = cabeceoActual() - pref.getFloat("ceroCabeceo", 0);
            valor1.setText(String.format(Locale.getDefault(), "%.1f°", Math.abs(h)));
            valor1.setTextColor(Math.abs(h) < 0.5 ? ClinoView.TEXTO : h > 0 ? ClinoView.VERDE : ClinoView.ROJO);
            valor2.setText(Math.abs(h) < 0.5 ? "Adrizado" : (h > 0 ? "Escora a estribor" : "Escora a babor")
                    + (Double.isNaN(media) ? "" : String.format(Locale.getDefault(), " · media 30 s: %.1f° %s",
                    Math.abs(media), Math.abs(media) < 0.5 ? "" : media > 0 ? "Er" : "Br")));
            valor3.setText(String.format(Locale.getDefault(), "Cabeceo %.1f° %s · máx. Br %.0f° / Er %.0f°",
                    Math.abs(cab), Math.abs(cab) < 0.1 ? "" : cab > 0 ? "proa arriba" : "proa abajo",
                    maxBabor, maxEstribor));
            vista.escora = h;
            vista.media = media;
            vista.maxBabor = maxBabor;
            vista.maxEstribor = maxEstribor;
        }
        if (modo != 2) valor1.setTextColor(nivelado ? ClinoView.VERDE : ClinoView.TEXTO);
        vista.nivelado = nivelado;
        vista.invalidate();

        if (nivelado && !estabaNivelado && pref.getBoolean("sonido", true) && modo != 2) avisar(false);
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

    private void avisar(boolean alarma) {
        if (tono != null) tono.startTone(alarma ? ToneGenerator.TONE_CDMA_HIGH_L : ToneGenerator.TONE_PROP_BEEP,
                alarma ? 900 : 120);
        Vibrator v = getSystemService(Vibrator.class);
        if (v != null && v.hasVibrator()) {
            v.vibrate(VibrationEffect.createOneShot(alarma ? 700 : 60, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    // ================================================================ Calados




    /**
     * TPC estimado del Incansable con sus características principales: Lpp 79,20 m × manga 18,00 m,
     * coeficiente de flotación ≈ 0,85 (popa ancha de rampa), agua de mar 1,025 t/m³:
     * 79,2 × 18 × 0,85 × 1,025 / 100 ≈ 12,4 t/cm. Se sustituye por el calculado con lecturas reales.
     */
    private static final double TPC_ESTIMADO = 12.4;


    /** Calado medio máximo por francobordo: puntal 7,90 − francobordo 3,98 = 3,92 m (aprox.). */

    /** Toneladas (con signo: + cargadas, − descargadas) desde la última lectura de calados. */
    private double toneladasDesdeReferencia() {
        return panelPlano != null && panelPlano.activo() ? panelPlano.pesoDesdeReferencia() : pref.getFloat("cargaT", 0);
    }

    private double hundimiento() {
        double tpc = tpc(), t = toneladasDesdeReferencia();
        return tpc > 0 ? t / (tpc * 100) : 0;
    }

    // ---------------------------------------------------------------- Anfitrión del panel del plano

    @Override public SharedPreferences pref() { return pref; }
    // Posición de las marcas de calado desde el espejo de popa (Incansable: eslora total 92,07 m)
    private static final String[] CLAVE_X = {"xProa", "xMedio", "xPopa", "xRampa"};
    // Proa: marcas en el bulbo a 1,5 m de la proa → 92,07 − 1,5 = 90,57 m del espejo
    private static final float[] X_DEFECTO = {90.57f, 46.04f, 10f, 4f};
    private static final String[] NOMBRE_MARCA = {"Proa (bulbo)", "Medio", "Popa", "Rampa"};

    /** Posiciones {proa, medio, popa, rampa} desde el espejo de popa (m). */
    @Override public double[] posiciones() {
        double[] x = new double[4];
        for (int i = 0; i < 4; i++) x[i] = pref.getFloat(CLAVE_X[i], X_DEFECTO[i]);
        return x;
    }

    /** Distancia entre las marcas de proa y popa, o la eficaz deducida de lecturas reales. */
    @Override public double eslora() {
        double[] x = posiciones();
        return pref.contains("esloraEf") ? pref.getFloat("esloraEf", 0) : x[0] - x[2];
    }

    /** Centro de flotación desde el espejo de popa; por defecto, a mitad entre las marcas de proa y popa. */
    @Override public double xF() {
        double[] x = posiciones();
        return pref.contains("xF") ? pref.getFloat("xF", 0) : (x[0] + x[2]) / 2;
    }

    private double maxRampa() { return pref.getFloat("maxRampa", -1); }
    @Override public double tpc() { return pref.contains("tpc") ? pref.getFloat("tpc", 0) : TPC_ESTIMADO; }
    @Override public double maxPopa() { return pref.getFloat("maxPopa", 4.30f); }
    @Override public double maxMedio() { return pref.getFloat("maxMedio", 3.92f); }
    @Override public double[] estimarAhora() { return estimar(); }
    @Override public void cerrarPlano() { mostrarPlano(false); }

    /** MCTC (t·m/cm): el guardado o uno aproximado con el TPC y la manga de 18 m. */
    @Override public double mctc() {
        return pref.contains("mctc") ? pref.getFloat("mctc", 0) : Inclinacion.mctcAproximado(tpc(), pref.getFloat("manga", 18f));
    }

    @Override public double cambioCabeceo() {
        double[] m = cabeceoMedio();
        return pref.contains("cRef") && !Double.isNaN(m[0]) ? m[0] - pref.getFloat("cRef", 0) : Double.NaN;
    }

    @Override public void abrirPdf() {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        try {
            startActivityForResult(i, PEDIR_PDF);
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "No hay un gestor de archivos para elegir el PDF", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PEDIR_PDF || res != RESULT_OK || data == null || data.getData() == null) return;
        android.net.Uri uri = data.getData();
        String nombre = uri.getLastPathSegment() == null ? "plano.pdf" : uri.getLastPathSegment();
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int k = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (k >= 0) nombre = c.getString(k);
            }
        } catch (Exception ignored) {
        }
        final String n = nombre;
        Toast.makeText(this, "Leyendo el plano…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String error = null;
            Plano p = null;
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());
                p = Plano.analizar(ExtractorPdf.leer(in), n);
                PanelPlano.guardar(this, p);
            } catch (Throwable e) {
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final Plano plano = p;
            final String err = error;
            runOnUiThread(() -> {
                if (plano == null) {
                    new AlertDialog.Builder(this).setTitle("No se pudo leer el plano")
                            .setMessage(err + "\n\nLa app reconoce planos con columnas «BAY 1, BAY 3…» y, en cada "
                                    + "contenedor, su número (ABCU1234567) con el tipo y el peso debajo.")
                            .setPositiveButton("Entendido", null).show();
                    return;
                }
                panelPlano.nuevoPlano(plano);
                if (pref.contains("cRef")) {
                    Toast.makeText(this, "Plano cargado. Marca lo ya hecho y vuelve a leer los calados.", Toast.LENGTH_LONG).show();
                }
                new AlertDialog.Builder(this).setTitle("Plano leído")
                        .setMessage(String.format(Locale.getDefault(), "%d contenedores, %s%s.\n\nRevisa los pesos por bay "
                                        + "comparándolos con el plano en papel.", plano.totalContenedores(),
                                Plano.formato(plano.pesoTotal(new Plano.Filtro()) - plano.pesoSinId()),
                                plano.pesoSinId() > 0 ? " y " + Plano.formato(plano.pesoSinId()) + " de pesos sin contenedor identificado" : ""))
                        .setPositiveButton("Entendido", null).show();
            });
        }).start();
    }

    /** Calados leídos en la referencia {proa, medio, popa, rampa} (NaN si no se leyó). */
    private double[] referencia() {
        double[] d = new double[4];
        String[] k = {"cProa0", "cMedio0", "cPopa0", "cRampa0"};
        for (int i = 0; i < 4; i++) d[i] = pref.contains(k[i]) ? pref.getFloat(k[i], 0) : Double.NaN;
        // Si la rampa no se leyó pero sí en otra ocasión, se usa la diferencia que tenía con la prolongación del casco
        if (Double.isNaN(d[3]) && pref.contains("offRampa")) {
            double[] x = posiciones();
            d[3] = Inclinacion.completar(new double[]{d[0], d[1], d[2], Double.NaN}, x)[3] + pref.getFloat("offRampa", 0);
        }
        return d;
    }

    /** Calados estimados ahora {proa, popa, asiento, medio, rampa, flecha}, o null si falta la referencia. */
    private double[] estimar() {
        double[] m = cabeceoMedio();
        if (!pref.contains("cRef") || eslora() <= 0 || Double.isNaN(m[0])) return null;
        double dc = m[0] - pref.getFloat("cRef", 0);
        return Inclinacion.calados(referencia(), posiciones(), xF(), dc, hundimiento());
    }

    private static String m2(double v) {
        return String.format(Locale.getDefault(), "%.2f", v);
    }

    /** Texto del calado de rampa: por debajo de 4 m no hay marcas. */
    private static String textoRampa(double r) {
        return r < 4.0 ? "< 4,00 (≈" + m2(r) + ")" : m2(r);
    }

    private void mostrarCalados() {
        double[] m = cabeceoMedio();
        double max = maxPopa();
        vista.maxPopa = max;
        vista.posiciones = posiciones();
        if (!pref.contains("cRef")) {
            valor1.setText("Sin referencia");
            valor1.setTextColor(ClinoView.AMBAR);
            valor2.setText("Lee los calados en las marcas (proa, medio, popa y rampa) y pulsa «Leer calados».");
            valor3.setText(Double.isNaN(m[0]) ? "" : String.format(Locale.getDefault(),
                    "Cabeceo medio %.2f° (±%.2f°) en %.0f s", m[0], m[1], m[2]));
            valor3.setTextColor(ClinoView.TEXTO2);
            info.setText(ayudaCalados());
            vista.calados = null;
            vista.invalidate();
            return;
        }
        double[] c = estimar();
        if (c == null) return;
        double[] x = posiciones();
        double[] ref = referencia();
        double dc = m[0] - pref.getFloat("cRef", 0);
        double margen = max - c[1];
        double mr = maxRampa();
        double margenRampa = mr > 0 ? mr - c[4] : Double.NaN;
        double angMax = Inclinacion.cabeceoPara(max, Inclinacion.completar(ref, x)[2], x[2], xF(), hundimiento());

        valor1.setText("Popa " + m2(c[1]) + " m");
        valor1.setTextColor(margen > 0.30 ? ClinoView.VERDE : margen > 0.10 ? ClinoView.AMBAR : ClinoView.ROJO);
        valor2.setText(String.format(Locale.getDefault(), "Rampa %s · Medio %s · Proa %s m\nAsiento %s m %s",
                textoRampa(c[4]), m2(c[3]), m2(c[0]), m2(Math.abs(c[2])),
                Math.abs(c[2]) < 0.01 ? "(aguas iguales)" : c[2] > 0 ? "por popa" : "por proa"));
        StringBuilder v3 = new StringBuilder(margen <= 0 ? "⚠ CALADO MÁXIMO DE POPA SUPERADO"
                : String.format(Locale.getDefault(), "Margen de popa hasta %.2f m: %.2f m", max, margen));
        if (mr > 0) {
            v3.append(margenRampa <= 0 ? "\n⚠ CALADO MÁXIMO DE RAMPA SUPERADO"
                    : String.format(Locale.getDefault(), "\nMargen de rampa hasta %.2f m: %.2f m", mr, margenRampa));
        }
        boolean sobreFrancobordo = c[3] > maxMedio();
        v3.append(String.format(Locale.getDefault(), "\nCalado medio %.2f m %s (francobordo: máx. ≈ %.2f m)",
                c[3], sobreFrancobordo ? "⚠ SUPERA" : "", maxMedio()));
        if (Math.abs(c[5]) >= 0.02) {
            v3.append(String.format(Locale.getDefault(), "\n%s %.0f cm (el medio está %s de la recta proa–popa)",
                    c[5] > 0 ? "Arrufo" : "Quebranto", Math.abs(c[5]) * 100, c[5] > 0 ? "por debajo" : "por encima"));
        }
        v3.append(String.format(Locale.getDefault(), "\nΔ cabeceo %+.2f° (%s) · la popa llega a %.2f m con %+.2f°",
                dc, dc > 0.02 ? "se apopa" : dc < -0.02 ? "se aproa" : "sin cambio", max, angMax));
        valor3.setText(v3);
        boolean peligro = margen <= 0.10 || sobreFrancobordo || (mr > 0 && margenRampa <= 0.10);
        valor3.setTextColor(peligro ? ClinoView.ROJO : ClinoView.TEXTO2);
        double[] fin = panelPlano.proyeccion();
        if (fin != null) {
            boolean malFin = fin[1] > max || fin[3] > maxMedio() || (mr > 0 && fin[4] > mr);
            valor3.append(String.format(Locale.getDefault(), "\nAl terminar (plano): popa %s · rampa %s · medio %s · proa %s m%s",
                    m2(fin[1]), textoRampa(fin[4]), m2(fin[3]), m2(fin[0]), malFin ? "  ⚠" : ""));
            if (malFin) valor3.setTextColor(ClinoView.ROJO);
        }
        long ahoraP = SystemClock.uptimeMillis();
        if (verPlano && ahoraP - ultimoPlano > 1000) {
            ultimoPlano = ahoraP;
            panelPlano.actualizar();
        }

        StringBuilder sb = new StringBuilder();
        double h = hundimiento();
        boolean conPlano = panelPlano.activo();
        if (h != 0 || conPlano) {
            sb.append(String.format(Locale.getDefault(), "Incluye hundimiento %s: %+.2f m (%+.0f t, TPC %.1f t/cm%s).",
                    conPlano ? "según lo marcado en el plano" : "por carga", h, toneladasDesdeReferencia(), tpc(),
                    pref.contains("tpc") ? "" : " estimado"));
        } else {
            sb.append(String.format(Locale.getDefault(), "Sin hundimiento: solo se calcula el cambio de asiento. Al cargar, "
                    + "el barco también se hunde entero (≈ 1 cm por cada %.0f t), así que el calado real será algo "
                    + "MAYOR. Indica las toneladas en «Carga embarcada» o vuelve a leer los calados de vez en cuando.", tpc()));
        }
        if (Double.isNaN(ref[3])) {
            sb.append("\nRampa sin lectura: calculada prolongando el casco desde popa y medio.");
        }
        sb.append(String.format(Locale.getDefault(), "\nLectura: media de %.0f s, ±%.2f° %s",
                m[2], m[1], m[1] < 0.05 ? "(estable)" : m[1] < 0.2 ? "(algo de movimiento)" : "(mucho movimiento, poco fiable)"));
        long minutos = (System.currentTimeMillis() - pref.getLong("cRefT", 0)) / 60_000;
        sb.append(String.format(Locale.getDefault(), "\nReferencia hace %d min: proa %s · medio %s · popa %s · rampa %s m.",
                minutos, m2(ref[0]), Double.isNaN(pref.getFloat("cMedio0", Float.NaN)) ? "—" : m2(ref[1]), m2(ref[2]),
                pref.contains("cRampa0") ? m2(ref[3]) : "—"));
        sb.append(String.format(Locale.getDefault(), "\nMarcas desde el espejo: rampa %.1f, popa %.1f, medio %.1f, proa %.1f m. "
                + "F a %.1f m. Eslora entre marcas %.1f m%s.", x[3], x[2], x[1], x[0], xF(), eslora(),
                pref.contains("esloraEf") ? " (ajustada con lecturas)" : ""));
        info.setText(sb);

        vista.calados = c;
        vista.invalidate();

        // Alarma: aviso al entrar en los últimos 10 cm y alarma repetida al superar el máximo (popa o rampa)
        double peor = mr > 0 ? Math.min(margen, margenRampa) : margen;
        int nivel = peor <= 0 ? 2 : peor <= 0.10 ? 1 : 0;
        long ahora = SystemClock.uptimeMillis();
        if (pref.getBoolean("alarmaCal", true) && m[2] >= 3) {
            if (nivel == 2 && ahora - ultimaAlarma > 3000) {
                ultimaAlarma = ahora;
                avisar(true);
            } else if (nivel == 1 && nivelAlarma == 0) {
                avisar(false);
            }
        }
        nivelAlarma = nivel;
    }

    private String ayudaCalados() {
        return "Cómo usarlo:\n"
                + "1. Fija la tablet vertical (de canto, en horizontal) sobre la consola, en la línea de crujía, con la "
                + "pantalla mirando a popa y bien perpendicular a crujía. Que no se mueva durante la carga.\n"
                + "2. «Datos del buque»: revisa la posición de las marcas desde el espejo de popa (rampa 4 m, popa 10 m, "
                + "medio 46 m, proa/bulbo 90,57 m), el calado máximo de popa (4,30 m), el TPC y el francobordo.\n"
                + "3. Lee los calados reales en las cuatro marcas y pulsa «Leer calados». La rampa puede quedar en "
                + "blanco mientras no llegue a 4 m.\n"
                + "4. Mientras se carga, la app calcula cuánto se apopa y estima los cuatro calados. "
                + "Vuelve a leer los calados de vez en cuando para corregir; si escribes las toneladas cargadas entre "
                + "dos lecturas, la app calcula el TPC del barco.";
    }

    private EditText campo(LinearLayout padre, String etiqueta, double valor, String pista) {
        TextView t = texto(etiqueta, 14, 0xFFB0BEC5, false);
        t.setPadding(0, dp(10), 0, 0);
        padre.addView(t);
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (!Double.isNaN(valor)) e.setText(String.format(Locale.getDefault(), "%.2f", valor));
        e.setHint(pista);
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

    private LinearLayout marco() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(22), dp(4), dp(22), 0);
        return l;
    }

    private void dialogoBuque() {
        LinearLayout l = marco();
        double[] x = posiciones();
        l.addView(texto("Posición de las marcas de calado, medida desde el espejo de popa (m):", 14, ClinoView.TEXTO, true));
        EditText[] eX = new EditText[4];
        int[] orden = {3, 2, 1, 0};
        for (int i : orden) eX[i] = campo(l, NOMBRE_MARCA[i], x[i], String.valueOf(X_DEFECTO[i]));
        EditText eF = campo(l, "Centro de flotación (F) desde el espejo de popa (m). Vacío = a mitad entre proa y popa",
                pref.contains("xF") ? xF() : Double.NaN, "opcional, del cuadernillo de estabilidad");
        EditText eM = campo(l, "Calado máximo de popa (m)", maxPopa(), "4.30");
        EditText eR = campo(l, "Calado máximo de rampa (m). Vacío = sin límite", maxRampa() > 0 ? maxRampa() : Double.NaN, "opcional");
        EditText eT = campo(l, "TPC: toneladas por centímetro de inmersión (t/cm)"
                + (pref.contains("tpc") ? "" : ". Ahora: estimado con eslora y manga"), tpc(), "12.4");
        EditText eMed = campo(l, "Calado medio máximo por francobordo (m)", maxMedio(), "3.92");
        EditText eP = campo(l, "Promedio de la lectura (segundos)", pref.getFloat("promedio", 15), "15");
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        new AlertDialog.Builder(this).setTitle("Datos del buque").setView(sv)
                .setPositiveButton("Guardar", (d, w) -> {
                    SharedPreferences.Editor e = pref.edit();
                    double[] nx = new double[4];
                    for (int i = 0; i < 4; i++) {
                        double v = leer(eX[i]);
                        nx[i] = v >= 0 && v < 300 ? v : x[i];
                    }
                    if (nx[0] > nx[1] && nx[1] > nx[2] && nx[2] > nx[3]) {
                        boolean cambia = false;
                        for (int i = 0; i < 4; i++) {
                            cambia |= Math.abs(nx[i] - x[i]) > 0.005;
                            e.putFloat(CLAVE_X[i], (float) nx[i]);
                        }
                        if (cambia) e.remove("esloraEf"); // la eslora ajustada con lecturas ya no vale
                    } else {
                        Toast.makeText(this, "Las marcas deben ir en orden: rampa < popa < medio < proa", Toast.LENGTH_LONG).show();
                    }
                    double vF = leer(eF), vM = leer(eM), vR = leer(eR), vT = leer(eT), vP = leer(eP), vMed = leer(eMed);
                    if (vF > 0 && vF < 300) e.putFloat("xF", (float) vF); else e.remove("xF");
                    if (vM > 0.5 && vM < 30) e.putFloat("maxPopa", (float) vM);
                    if (vR > 0.5 && vR < 30) e.putFloat("maxRampa", (float) vR); else e.remove("maxRampa");
                    if (vT > 0 && (pref.contains("tpc") || Math.abs(vT - TPC_ESTIMADO) > 0.05)) e.putFloat("tpc", (float) vT);
                    else if (!(vT > 0)) e.remove("tpc");
                    if (vMed > 0.5 && vMed < 30) e.putFloat("maxMedio", (float) vMed);
                    if (vP >= 2 && vP <= 120) e.putFloat("promedio", (float) vP);
                    e.apply();
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void dialogoReferencia() {
        double[] m = cabeceoMedio();
        if (Double.isNaN(m[0]) || m[2] < 3) {
            Toast.makeText(this, "Espera unos segundos a que se estabilice la lectura", Toast.LENGTH_LONG).show();
            return;
        }
        double[] est = estimar();
        LinearLayout l = marco();
        l.addView(texto("Lee los calados en las marcas ahora. La app guarda el cabeceo actual como referencia.",
                14, 0xFFB0BEC5, false));
        EditText eProa = campo(l, "Calado de proa, en el bulbo (m)", est != null ? est[0] : Double.NaN, "p. ej. 3.60");
        EditText eMedio = campo(l, "Calado medio, a mitad de eslora (m)", est != null ? est[3] : Double.NaN, "p. ej. 3.40");
        EditText ePopa = campo(l, "Calado de popa, a 10 m del espejo (m)", est != null ? est[1] : Double.NaN, "p. ej. 3.20");
        EditText eRampa = campo(l, "Calado de rampa, a 4 m del espejo (m). En blanco si no llega a las marcas (4 m)",
                est != null && est[4] >= 4.0 ? est[4] : Double.NaN, "en blanco si < 4,00");
        double tonPlano = panelPlano.activo() ? Math.abs(panelPlano.pesoDesdeReferencia()) : Double.NaN;
        EditText eTon = pref.contains("cRef") ? campo(l, (panelPlano.activo() && panelPlano.signo() < 0
                ? "Toneladas descargadas" : "Toneladas cargadas") + " desde la lectura anterior "
                + "(opcional: con esto la app calcula el TPC del barco)", tonPlano > 0 ? tonPlano : Double.NaN, "opcional") : null;
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        new AlertDialog.Builder(this).setTitle("Leer calados").setView(sv)
                .setPositiveButton("Guardar", (d, w) -> {
                    double[] lect = {leer(eProa), leer(eMedio), leer(ePopa), leer(eRampa)};
                    if (!(lect[0] > 0 && lect[0] < 30 && lect[2] > 0 && lect[2] < 30)) {
                        Toast.makeText(this, "Hacen falta al menos los calados de proa y popa", Toast.LENGTH_LONG).show();
                        return;
                    }
                    for (int i : new int[]{1, 3}) if (!(lect[i] > 0 && lect[i] < 30)) lect[i] = Double.NaN;
                    double ton = eTon == null ? Double.NaN : leer(eTon);
                    if (panelPlano.activo() && panelPlano.signo() < 0) ton = -ton;
                    guardarReferencia(lect, cabeceoMedio()[0], ton);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    /**
     * Guarda una lectura real de calados como nueva referencia. Si ya había una anterior, compara:
     *  - el cambio de asiento proa–popa con el cambio de cabeceo → eslora eficaz (corrige medida y alineación);
     *  - el hundimiento en el centro de flotación con las toneladas → TPC del barco.
     */
    private void guardarReferencia(double[] lect, double cab, double toneladas) {
        StringBuilder msg = new StringBuilder();
        double nuevaEslora = Double.NaN, nuevoTpc = Double.NaN;
        if (pref.contains("cRef") && eslora() > 0) {
            double[] ant = referencia(), x = posiciones();
            double dc = cab - pref.getFloat("cRef", 0);
            double dAsiento = (lect[2] - lect[0]) - (ant[2] - ant[0]);
            double le = Inclinacion.esloraEfectiva(dAsiento, dc);
            if (Math.abs(dc) >= 0.15 && Math.abs(dAsiento) >= 0.08 && le > eslora() * 0.6 && le < eslora() * 1.5
                    && Math.abs(le - eslora()) > eslora() * 0.03) {
                nuevaEslora = le;
                msg.append(String.format(Locale.getDefault(),
                        "• El asiento proa–popa cambió %.2f m con %.2f° de cabeceo: eslora eficaz %.1f m (ahora %.1f m). "
                                + "Corrige errores de medida y de alineación de la tablet.\n\n", dAsiento, dc, le, eslora()));
            }
            if (!Double.isNaN(toneladas) && toneladas != 0) {
                // Hundimiento = cambio del calado en el centro de flotación (allí el giro no cambia el calado)
                double hund = Inclinacion.caladoEn(lect, x, xF()) - Inclinacion.caladoEn(ant, x, xF());
                if (Math.abs(hund) >= 0.03 && Math.signum(hund) == Math.signum(toneladas)) {
                    nuevoTpc = toneladas / (hund * 100);
                    msg.append(String.format(Locale.getDefault(),
                            "• Con %.0f t el calado en el centro de flotación cambió %.1f cm: TPC ≈ %.1f t/cm.\n\n",
                            Math.abs(toneladas), hund * 100, nuevoTpc));
                } else {
                    Toast.makeText(this, "El calado apenas cambió: hace falta más carga para calcular el TPC",
                            Toast.LENGTH_LONG).show();
                }
            }
        }
        if (msg.length() == 0) {
            fijarReferencia(lect, cab);
            return;
        }
        final double le = nuevaEslora, tpc = nuevoTpc;
        new AlertDialog.Builder(this).setTitle("Ajustes deducidos de la lectura")
                .setMessage(msg.append("¿Aplicar?").toString())
                .setPositiveButton("Aplicar", (d, w) -> {
                    SharedPreferences.Editor e = pref.edit();
                    if (!Double.isNaN(le)) e.putFloat("esloraEf", (float) le);
                    if (!Double.isNaN(tpc)) e.putFloat("tpc", (float) tpc);
                    e.apply();
                    fijarReferencia(lect, cab);
                })
                .setNegativeButton("No", (d, w) -> fijarReferencia(lect, cab)).show();
    }

    private void fijarReferencia(double[] lect, double cab) {
        SharedPreferences.Editor e = pref.edit();
        String[] k = {"cProa0", "cMedio0", "cPopa0", "cRampa0"};
        for (int i = 0; i < 4; i++) {
            if (Double.isNaN(lect[i])) e.remove(k[i]); else e.putFloat(k[i], (float) lect[i]);
        }
        if (!Double.isNaN(lect[3])) {
            // Diferencia de la rampa con la prolongación del casco, para estimarla cuando no se pueda leer
            double ext = Inclinacion.completar(new double[]{lect[0], lect[1], lect[2], Double.NaN}, posiciones())[3];
            e.putFloat("offRampa", (float) (lect[3] - ext));
        }
        e.putFloat("cRef", (float) cab).putLong("cRefT", System.currentTimeMillis()).putFloat("cargaT", 0).apply();
        panelPlano.marcarReferencia();
        Toast.makeText(this, panelPlano.activo() ? "Referencia guardada con lo marcado en el plano hasta ahora."
                : "Referencia guardada. La carga embarcada vuelve a 0.", Toast.LENGTH_LONG).show();
    }

    private void dialogoCarga() {
        LinearLayout l = marco();
        EditText e = campo(l, "Toneladas embarcadas desde la última lectura de calados (t)",
                pref.getFloat("cargaT", 0), "0");
        TextView nota = texto(String.format(Locale.getDefault(), "TPC %.1f t/cm %s: %.0f t hunden el barco ≈ 1 cm.",
                tpc(), pref.contains("tpc") ? "" : "(estimado con eslora y manga; la app lo afina al volver a leer calados)",
                tpc()), 13, 0xFFB0BEC5, false);
        nota.setPadding(0, dp(8), 0, 0);
        l.addView(nota);
        new AlertDialog.Builder(this).setTitle("Carga embarcada").setView(l)
                .setPositiveButton("Guardar", (d, w) -> {
                    double t = leer(e);
                    if (t >= 0 && t < 100000) pref.edit().putFloat("cargaT", (float) t).apply();
                })
                .setNegativeButton("Cancelar", null).show();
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
            double a = Inclinacion.borde(s[0], s[1]);
            e.putFloat("ceroBorde", (float) Inclinacion.desvioEje(a));
        } else {
            double c = Inclinacion.cabeceo(s[0], s[1], s[2]);
            e.putFloat("ceroEscora", (float) Inclinacion.escora(s[0], s[1]));
            e.putFloat("ceroCabeceo", (float) (pref.getBoolean("invertir", false) ? -c : c));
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
