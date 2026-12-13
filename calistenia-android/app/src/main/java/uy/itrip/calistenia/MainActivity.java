package uy.itrip.calistenia;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String[] DIAS = {"L", "M", "X", "J", "V", "S", "D"};
    private static final String[] CONSEJOS = {
            "Proteína en cada comida (carne, pescado, huevos, legumbres, lácteos): ayuda a ganar músculo mientras pierdes grasa.",
            "Para bajar de peso, un déficit moderado (300–500 kcal al día) es sostenible. Medio kilo por semana es un ritmo excelente.",
            "Camina: 7.000–10.000 pasos al día queman más calorías que cualquier rutina corta. Los días de descanso, sal a caminar.",
            "Duerme 7–9 horas. Dormir poco aumenta el hambre y empeora la recuperación muscular.",
            "Bebe agua antes de las comidas y durante el entreno. Las bebidas azucaradas son calorías que no sacian.",
            "La técnica primero: una repetición bien hecha vale más que tres mal hechas. Si duele una articulación (no el músculo), para.",
            "Las agujetas son normales las primeras semanas. Moverse suave (caminar, estirar) ayuda a que pasen antes.",
            "La constancia gana: tres entrenos por semana durante meses cambian el cuerpo mucho más que una semana perfecta.",
            "Llena medio plato de verdura, un cuarto de proteína y un cuarto de hidratos (arroz, papa, pan, pasta).",
            "Mide tu progreso también con la cintura y con fotos: el peso puede estancarse mientras pierdes grasa y ganas músculo.",
            "Respira: suelta el aire en el esfuerzo (al empujar o subir) y tómalo al bajar. No aguantes la respiración.",
            "Si un ejercicio es demasiado difícil, marca «Difícil»: la app bajará el objetivo. Si es fácil, subirá más rápido.",
    };

    private Datos datos;
    private LinearLayout contenido;
    private ScrollView scroll;
    private final Button[] pestanas = new Button[3];
    private int pestana = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        datos = new Datos(this);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Ui.FONDO);

        scroll = new ScrollView(this);
        contenido = new LinearLayout(this);
        contenido.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        contenido.setPadding(p, p, p, p * 2);
        scroll.addView(contenido);
        raiz.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout barra = Ui.fila(this);
        barra.setBackgroundColor(0xFF1B1916);
        barra.setPadding(p / 2, p / 2, p / 2, p / 2);
        String[] nombres = {"Hoy", "Progreso", "Perfil"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            Button bt = new Button(this);
            bt.setText(nombres[i]);
            bt.setAllCaps(false);
            bt.setTextSize(16);
            bt.setStateListAnimator(null);
            bt.setOnClickListener(v -> mostrar(idx));
            pestanas[i] = bt;
            barra.addView(bt, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        }
        raiz.addView(barra);
        setContentView(raiz);

        if (b != null) pestana = b.getInt("pestana", 0);
        pedirNotificaciones();
        Recordatorio.programar(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("pestana", pestana);
    }

    @Override
    protected void onResume() {
        super.onResume();
        mostrar(pestana);
    }

    private void mostrar(int idx) {
        pestana = idx;
        for (int i = 0; i < 3; i++) {
            boolean sel = i == idx;
            pestanas[i].setTextColor(sel ? 0xFF141210 : Ui.TEXTO2);
            pestanas[i].setBackground(Ui.fondo(sel ? Ui.CREMA : 0x00000000, Ui.dp(this, 24), 0));
        }
        contenido.removeAllViews();
        if (!datos.configurado()) bienvenida();
        else if (idx == 0) hoy();
        else if (idx == 1) progreso();
        else perfil();
        scroll.scrollTo(0, 0);
    }

    // ================================================================ Bienvenida

    private void bienvenida() {
        contenido.addView(Ui.titulo(this, "Tu plan de calistenia"));
        contenido.addView(Ui.texto(this, "Rutinas de cuerpo completo con el peso de tu cuerpo, adaptadas a nivel básico: "
                + "poco impacto para rodillas y espalda, y una progresión que sube sola según cómo te vaya.", 15, Ui.TEXTO2, false));

        LinearLayout t = Ui.tarjeta(this);
        t.addView(Ui.etiqueta(this, "Tus datos"));
        EditText altura = campo(t, "Altura (cm)", "");
        EditText peso = campo(t, "Peso actual (kg)", "");
        EditText edad = campo(t, "Edad (opcional)", "");
        TextView vista = Ui.texto(this, "Con tu IMC de 29.76 partimos de nivel básico.", 14, Ui.TEXTO2, false);
        vista.setPadding(0, Ui.dp(this, 10), 0, 0);
        t.addView(vista);
        contenido.addView(t);

        Button empezar = Ui.boton(this, "Crear mi plan", true, v -> {
            Double a = leer(altura), kg = leer(peso), e = leer(edad);
            if (a == null || a < 120 || a > 230 || kg == null || kg < 35 || kg > 300) {
                Toast.makeText(this, "Introduce altura (cm) y peso (kg)", Toast.LENGTH_LONG).show();
                return;
            }
            datos.altura(a);
            datos.registrarPeso(kg);
            if (e != null && e > 10 && e < 100) datos.edad((int) Math.round(e));
            datos.inicio();
            mostrar(0);
        });
        contenido.addView(empezar, Ui.ancho(this, 20));
        contenido.addView(aviso());
    }

    // ================================================================ Hoy

    private void hoy() {
        Calendar ahora = Calendar.getInstance();
        int h = ahora.get(Calendar.HOUR_OF_DAY);
        contenido.addView(Ui.titulo(this, h < 13 ? "Buenos días" : h < 20 ? "Buenas tardes" : "Buenas noches"));
        contenido.addView(Ui.texto(this, "Semana " + datos.semana() + " del programa", 15, Ui.TEXTO2, false));

        // Semana: días planificados y hechos
        LinearLayout semana = Ui.fila(this);
        semana.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 4));
        int hechos = datos.diasHechosSemana(), plan = datos.dias(), hoy = Datos.indiceDia(ahora);
        for (int i = 0; i < 7; i++) {
            TextView d = Ui.texto(this, DIAS[i], 15, Ui.TEXTO, true);
            d.setGravity(Gravity.CENTER);
            boolean hecho = (hechos & (1 << i)) != 0, planificado = (plan & (1 << i)) != 0;
            int fondo = hecho ? Ui.NARANJA : 0x00000000;
            int borde = i == hoy ? Ui.CREMA : planificado ? Ui.NARANJA : Ui.BORDE;
            d.setTextColor(hecho ? 0xFF141210 : planificado ? Ui.TEXTO : Ui.TEXTO2);
            android.graphics.drawable.GradientDrawable g = Ui.fondo(fondo, Ui.dp(this, 22), 0);
            g.setStroke(Ui.dp(this, i == hoy ? 2.5f : 1.5f), borde);
            d.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
            lp.setMarginEnd(Ui.dp(this, 8));
            semana.addView(d, lp);
        }
        contenido.addView(semana);

        int tipo = datos.siguienteTipo();
        int sem = datos.semana();
        LinearLayout t = Ui.tarjeta(this);
        if (datos.entrenadoHoy()) {
            t.addView(Ui.etiqueta(this, "Hoy"));
            t.addView(Ui.texto(this, "¡Entreno hecho! 💪", 22, Ui.VERDE, true));
            t.addView(Ui.texto(this, "Recupera bien: come proteína, bebe agua y descansa. La próxima rutina será "
                    + Rutinas.NOMBRES[tipo] + ".", 15, Ui.TEXTO2, false));
        } else if (!datos.diaDeEntreno(ahora)) {
            t.addView(Ui.etiqueta(this, "Hoy"));
            t.addView(Ui.texto(this, "Día de descanso activo", 22, Ui.TEXTO, true));
            t.addView(Ui.texto(this, "Sal a caminar 30–45 minutos a paso ligero. Si te apetece entrenar igualmente, "
                    + "puedes hacer la rutina de abajo.", 15, Ui.TEXTO2, false));
        }
        {
            TextView et = Ui.etiqueta(this, datos.entrenadoHoy() ? "Próxima rutina" : "Rutina de hoy");
            et.setPadding(0, t.getChildCount() > 0 ? Ui.dp(this, 16) : 0, 0, 0);
            t.addView(et);
            t.addView(Ui.texto(this, Rutinas.NOMBRES[tipo], 22, Ui.TEXTO, true));
            t.addView(Ui.texto(this, "≈ " + Rutinas.minutos(datos, tipo) + " min · calentamiento, "
                    + Rutinas.FAMILIAS[tipo].length + " ejercicios y estiramientos", 14, Ui.TEXTO2, false));
            for (String fam : Rutinas.FAMILIAS[tipo]) {
                Ejercicios.Ej e = datos.ejercicio(fam);
                LinearLayout f = Ui.fila(this);
                f.setPadding(0, Ui.dp(this, 12), 0, 0);
                AnimacionView mini = new AnimacionView(this);
                if (mini.mostrar(e)) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 104), Ui.dp(this, 74));
                    lp.setMarginEnd(Ui.dp(this, 12));
                    f.addView(mini, lp);
                }
                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.addView(Ui.texto(this, e.nombre, 17, Ui.TEXTO, true));
                col.addView(Ui.texto(this, Ui.objetivoTexto(e, datos.objetivo(fam), Rutinas.series(fam, sem)),
                        14, Ui.NARANJA, false));
                f.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
                TextView info = Ui.texto(this, "ⓘ", 22, Ui.TEXTO2, false);
                info.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 4), 0);
                f.addView(info);
                f.setOnClickListener(v -> Ui.dialogoEjercicio(this, e));
                t.addView(f);
            }
        }
        contenido.addView(t);

        Button empezar = Ui.boton(this, datos.entrenadoHoy() ? "Entrenar otra vez" : "Empezar", true, v -> {
            Intent i = new Intent(this, EntrenoActivity.class);
            i.putExtra("tipo", tipo);
            startActivity(i);
        });
        contenido.addView(empezar, Ui.ancho(this, 16));

        LinearLayout c = Ui.tarjeta(this);
        c.addView(Ui.etiqueta(this, "Consejo del día"));
        TextView ct = Ui.texto(this, CONSEJOS[ahora.get(Calendar.DAY_OF_YEAR) % CONSEJOS.length], 15, Ui.TEXTO, false);
        ct.setPadding(0, Ui.dp(this, 6), 0, 0);
        c.addView(ct);
        contenido.addView(c);
    }

    // ================================================================ Progreso

    private void progreso() {
        contenido.addView(Ui.titulo(this, "Tu progreso"));

        double imc = datos.imc(), peso = datos.pesoActual(), meta = datos.pesoObjetivo();
        double m = datos.altura() / 100.0;
        LinearLayout t = Ui.tarjeta(this);
        t.addView(Ui.etiqueta(this, "Índice de masa corporal"));
        ImcView barra = new ImcView(this);
        barra.fijar(imc, meta / (m * m));
        t.addView(barra, Ui.ancho(this, 10));
        t.addView(Ui.texto(this, String.format(Locale.getDefault(), "IMC %.1f · %s", imc, Datos.categoriaImc(imc)),
                20, imc < 25 ? Ui.VERDE : imc < 30 ? Ui.AMARILLO : Ui.ROJO, true));
        double falta = peso - meta;
        String txt = String.format(Locale.getDefault(), "Peso %.1f kg · meta %.1f kg", peso, meta);
        if (falta > 0.05) {
            txt += String.format(Locale.getDefault(), "\nFaltan %.1f kg. A un ritmo saludable de 0,5 kg/semana: unas %d semanas.",
                    falta, (int) Math.ceil(falta / 0.5));
        } else {
            txt += "\n¡Meta alcanzada! Ahora toca mantener y seguir ganando fuerza.";
        }
        double cambio = peso - datos.pesoInicial();
        if (Math.abs(cambio) >= 0.1) {
            txt += String.format(Locale.getDefault(), "\nDesde el inicio: %+.1f kg", cambio);
        }
        t.addView(Ui.texto(this, txt, 14, Ui.TEXTO2, false));
        GraficoPeso g = new GraficoPeso(this);
        g.fijar(datos.pesos(), meta);
        t.addView(g, Ui.ancho(this, 12));
        t.addView(Ui.boton(this, "Registrar peso de hoy", false, v -> dialogoPeso()), Ui.ancho(this, 12));
        contenido.addView(t);

        // Estadísticas
        JSONArray s = datos.sesiones();
        long ms = 0;
        double kcal = 0;
        for (int i = 0; i < s.length(); i++) {
            ms += s.optJSONObject(i).optLong("dur");
            kcal += s.optJSONObject(i).optDouble("kcal", 0);
        }
        LinearLayout est = Ui.tarjeta(this);
        est.addView(Ui.etiqueta(this, "Resumen"));
        LinearLayout f = Ui.fila(this);
        f.addView(dato(String.valueOf(s.length()), "sesiones"), new LinearLayout.LayoutParams(0, -2, 1));
        f.addView(dato(String.valueOf(datos.racha()), "semanas seguidas"), new LinearLayout.LayoutParams(0, -2, 1));
        f.addView(dato(String.valueOf(ms / 60_000), "minutos"), new LinearLayout.LayoutParams(0, -2, 1));
        f.addView(dato(String.valueOf(Math.round(kcal)), "kcal aprox."), new LinearLayout.LayoutParams(0, -2, 1));
        est.addView(f, Ui.ancho(this, 8));
        contenido.addView(est);

        // Niveles
        LinearLayout niv = Ui.tarjeta(this);
        niv.addView(Ui.etiqueta(this, "Tus niveles"));
        for (Ejercicios.Familia fam : Ejercicios.FAMILIAS) {
            Ejercicios.Ej e = datos.ejercicio(fam.id);
            int n = datos.nivel(fam.id);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(0, Ui.dp(this, 10), 0, 0);
            col.addView(Ui.texto(this, fam.nombre, 13, Ui.TEXTO2, false));
            col.addView(Ui.texto(this, e.nombre + "  ·  " + datos.objetivo(fam.id) + (e.tiempo ? " s" : " reps"),
                    16, Ui.TEXTO, true));
            col.addView(barraNivel(n + 1, fam.niveles.length));
            col.setOnClickListener(v -> Ui.dialogoEjercicio(this, e));
            niv.addView(col);
        }
        contenido.addView(niv);

        // Historial
        LinearLayout h = Ui.tarjeta(this);
        h.addView(Ui.etiqueta(this, "Últimos entrenos"));
        if (s.length() == 0) h.addView(Ui.texto(this, "Todavía no hay entrenos. ¡El primero es el más importante!", 15, Ui.TEXTO2, false));
        SimpleDateFormat fd = new SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault());
        for (int i = s.length() - 1; i >= Math.max(0, s.length() - 15); i--) {
            JSONObject o = s.optJSONObject(i);
            String l = fd.format(new Date(o.optLong("t"))) + "\n" + o.optString("tipo") + " · "
                    + Math.round(o.optLong("dur") / 60_000.0) + " min · " + o.optInt("series") + " series";
            TextView tv = Ui.texto(this, l, 14, Ui.TEXTO, false);
            tv.setPadding(0, Ui.dp(this, 10), 0, 0);
            h.addView(tv);
        }
        contenido.addView(h);
    }

    private View dato(String valor, String etiqueta) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView v = Ui.texto(this, valor, 26, Ui.NARANJA, true);
        v.setGravity(Gravity.CENTER);
        TextView e = Ui.texto(this, etiqueta, 12, Ui.TEXTO2, false);
        e.setGravity(Gravity.CENTER);
        l.addView(v);
        l.addView(e);
        return l;
    }

    private View barraNivel(int n, int total) {
        LinearLayout f = Ui.fila(this);
        f.setPadding(0, Ui.dp(this, 6), 0, 0);
        for (int i = 0; i < total; i++) {
            View v = new View(this);
            v.setBackground(Ui.fondo(i < n ? Ui.NARANJA : Ui.BORDE, Ui.dp(this, 3), 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 6), 1);
            lp.setMarginEnd(Ui.dp(this, 4));
            f.addView(v, lp);
        }
        TextView t = Ui.texto(this, n + "/" + total, 12, Ui.TEXTO2, false);
        t.setPadding(Ui.dp(this, 6), 0, 0, 0);
        f.addView(t);
        return f;
    }

    private void dialogoPeso() {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setHint("kg");
        if (datos.pesoActual() > 0) e.setText(String.format(Locale.getDefault(), "%.1f", datos.pesoActual()));
        e.setSelectAllOnFocus(true);
        LinearLayout marco = new LinearLayout(this);
        int p = Ui.dp(this, 20);
        marco.setPadding(p, p / 2, p, 0);
        marco.addView(e, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle("Peso de hoy (kg)")
                .setMessage("Mejor por la mañana, en ayunas y tras ir al baño, siempre en las mismas condiciones.")
                .setView(marco)
                .setPositiveButton("Guardar", (d, w) -> {
                    Double kg = leer(e);
                    if (kg == null || kg < 35 || kg > 300) return;
                    datos.registrarPeso(kg);
                    mostrar(1);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    // ================================================================ Perfil

    private void perfil() {
        contenido.addView(Ui.titulo(this, "Perfil y ajustes"));

        LinearLayout t = Ui.tarjeta(this);
        t.addView(Ui.etiqueta(this, "Datos"));
        EditText altura = campo(t, "Altura (cm)", fmt(datos.altura()));
        EditText edad = campo(t, "Edad", datos.edad() > 0 ? String.valueOf(datos.edad()) : "");
        EditText meta = campo(t, "Peso objetivo (kg)", String.format(Locale.getDefault(), "%.1f", datos.pesoObjetivo()));
        TextView nota = Ui.texto(this, "Por defecto, la meta es el peso con IMC 24,9 (límite del peso normal). "
                + "Para alguien con mucho músculo puede ser razonable una meta algo más alta.", 13, Ui.TEXTO2, false);
        nota.setPadding(0, Ui.dp(this, 6), 0, 0);
        t.addView(nota);
        t.addView(Ui.boton(this, "Guardar datos", false, v -> {
            Double a = leer(altura), e = leer(edad), m = leer(meta);
            if (a != null && a >= 120 && a <= 230) datos.altura(a);
            if (e != null && e > 10 && e < 100) datos.edad((int) Math.round(e));
            if (m != null && m >= 35 && m <= 300) datos.pesoObjetivo(m);
            Toast.makeText(this, "Guardado", Toast.LENGTH_SHORT).show();
            mostrar(2);
        }), Ui.ancho(this, 12));
        contenido.addView(t);

        // Días de entreno
        LinearLayout d = Ui.tarjeta(this);
        d.addView(Ui.etiqueta(this, "Días de entreno"));
        d.addView(Ui.texto(this, "Recomendado: 3 días no consecutivos. Las rutinas A, B y C se van alternando.",
                13, Ui.TEXTO2, false));
        LinearLayout fila = Ui.fila(this);
        fila.setPadding(0, Ui.dp(this, 10), 0, 0);
        for (int i = 0; i < 7; i++) {
            final int bit = 1 << i;
            TextView b = Ui.texto(this, DIAS[i], 16, Ui.TEXTO, true);
            b.setGravity(Gravity.CENTER);
            pintarDia(b, (datos.dias() & bit) != 0);
            b.setOnClickListener(v -> {
                int nuevo = datos.dias() ^ bit;
                if (nuevo == 0) return;
                datos.dias(nuevo);
                pintarDia(b, (nuevo & bit) != 0);
                Recordatorio.programar(this);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42));
            lp.setMarginEnd(Ui.dp(this, 8));
            fila.addView(b, lp);
        }
        d.addView(fila);

        Switch rec = new Switch(this);
        rec.setText("Recordatorio los días de entreno");
        rec.setTextColor(Ui.TEXTO);
        rec.setTextSize(16);
        rec.setChecked(datos.recordatorio());
        rec.setOnCheckedChangeListener((b, v) -> {
            datos.recordatorio(v);
            if (v) pedirNotificaciones();
            Recordatorio.programar(this);
        });
        d.addView(rec, Ui.ancho(this, 14));

        LinearLayout hora = Ui.fila(this);
        TextView ht = Ui.texto(this, "Hora: " + datos.horaRecordatorio() + ":00", 16, Ui.TEXTO, false);
        hora.addView(ht, new LinearLayout.LayoutParams(0, -2, 1));
        hora.addView(Ui.boton(this, "−", false, v -> {
            datos.horaRecordatorio((datos.horaRecordatorio() + 23) % 24);
            ht.setText("Hora: " + datos.horaRecordatorio() + ":00");
            Recordatorio.programar(this);
        }));
        Button mas = Ui.boton(this, "+", false, v -> {
            datos.horaRecordatorio((datos.horaRecordatorio() + 1) % 24);
            ht.setText("Hora: " + datos.horaRecordatorio() + ":00");
            Recordatorio.programar(this);
        });
        hora.addView(mas, Ui.peso(this, 8));
        ((LinearLayout.LayoutParams) mas.getLayoutParams()).width = -2;
        ((LinearLayout.LayoutParams) mas.getLayoutParams()).weight = 0;
        d.addView(hora, Ui.ancho(this, 8));
        contenido.addView(d);

        // Ajuste manual de niveles
        LinearLayout n = Ui.tarjeta(this);
        n.addView(Ui.etiqueta(this, "Ajustar niveles"));
        n.addView(Ui.texto(this, "La app sube los niveles sola según tus valoraciones. Ajústalos aquí si un ejercicio "
                + "te resulta demasiado fácil o difícil, o si no tienes barra o mesa adecuada.", 13, Ui.TEXTO2, false));
        for (Ejercicios.Familia fam : Ejercicios.FAMILIAS) {
            LinearLayout f = Ui.fila(this);
            f.setPadding(0, Ui.dp(this, 10), 0, 0);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(Ui.texto(this, fam.nombre, 12, Ui.TEXTO2, false));
            TextView nom = Ui.texto(this, datos.ejercicio(fam.id).nombre, 15, Ui.TEXTO, true);
            col.addView(nom);
            col.setOnClickListener(v -> Ui.dialogoEjercicio(this, datos.ejercicio(fam.id)));
            f.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            f.addView(Ui.boton(this, "−", false, v -> {
                datos.nivel(fam.id, datos.nivel(fam.id) - 1);
                nom.setText(datos.ejercicio(fam.id).nombre);
            }));
            Button sube = Ui.boton(this, "+", false, v -> {
                datos.nivel(fam.id, datos.nivel(fam.id) + 1);
                nom.setText(datos.ejercicio(fam.id).nombre);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginStart(Ui.dp(this, 8));
            f.addView(sube, lp);
            n.addView(f);
        }
        contenido.addView(n);

        contenido.addView(aviso());

        Button borrar = Ui.boton(this, "Borrar todos los datos", false, v -> new AlertDialog.Builder(this)
                .setMessage("Se borrarán perfil, pesos, entrenos y niveles. ¿Seguro?")
                .setPositiveButton("Borrar", (dd, w) -> {
                    datos.borrarTodo();
                    pestana = 0;
                    mostrar(0);
                })
                .setNegativeButton("Cancelar", null).show());
        borrar.setTextColor(Ui.ROJO);
        contenido.addView(borrar, Ui.ancho(this, 16));
    }

    private void pintarDia(TextView b, boolean activo) {
        b.setTextColor(activo ? 0xFF141210 : Ui.TEXTO2);
        b.setBackground(Ui.fondo(activo ? Ui.NARANJA : 0x00000000, Ui.dp(this, 21), Ui.BORDE));
    }

    // ================================================================ Comunes

    private View aviso() {
        LinearLayout a = Ui.tarjeta(this);
        a.setBackground(Ui.fondo(0xFF3A2E1C, Ui.dp(this, 16), 0xFF8A6A35));
        a.addView(Ui.texto(this, "⚠  Antes de empezar", 15, Ui.AMARILLO, true));
        a.addView(Ui.texto(this, "Si tienes la tensión alta, problemas de corazón, dolor de espalda o rodillas, "
                + "o llevas mucho sin hacer ejercicio, consulta con tu médico. Para si notas dolor en el pecho, "
                + "mareo o dolor articular. Las calorías son estimaciones.", 13, Ui.TEXTO, false));
        return a;
    }

    private EditText campo(LinearLayout padre, String etiqueta, String valor) {
        LinearLayout f = Ui.fila(this);
        f.setPadding(0, Ui.dp(this, 6), 0, 0);
        f.addView(Ui.texto(this, etiqueta, 16, Ui.TEXTO, false), new LinearLayout.LayoutParams(0, -2, 1));
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setText(valor);
        e.setTextColor(Ui.TEXTO);
        e.setGravity(Gravity.END);
        e.setSelectAllOnFocus(true);
        f.addView(e, new LinearLayout.LayoutParams(Ui.dp(this, 110), -2));
        padre.addView(f);
        return e;
    }

    private static String fmt(double v) {
        return v <= 0 ? "" : v == Math.rint(v) ? String.valueOf((int) v) : String.format(Locale.getDefault(), "%.1f", v);
    }

    static Double leer(EditText e) {
        try {
            return Double.parseDouble(e.getText().toString().trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void pedirNotificaciones() {
        if (Build.VERSION.SDK_INT >= 33 && datos.recordatorio()
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }
}
