package uy.itrip.calistenia;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Pequeños ayudantes para construir la interfaz por código con un estilo común. */
final class Ui {
    private Ui() {}

    static final int FONDO = 0xFF141210, TARJETA = 0xFF221F1B, BORDE = 0xFF3A342C;
    static final int TEXTO = 0xFFF5EFE6, TEXTO2 = 0xFFA89F92, CREMA = 0xFFEDE3D3, NARANJA = 0xFFFF8A3D,
            VERDE = 0xFF7FD18B, ROJO = 0xFFF07167, AMARILLO = 0xFFF2C14E;

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static TextView texto(Context c, CharSequence s, float sp, int color, boolean negrita) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (negrita) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    static TextView titulo(Context c, CharSequence s) {
        TextView t = texto(c, s, 24, TEXTO, true);
        t.setPadding(0, dp(c, 8), 0, dp(c, 8));
        return t;
    }

    static TextView etiqueta(Context c, CharSequence s) {
        TextView t = texto(c, s.toString().toUpperCase(), 12, TEXTO2, true);
        t.setLetterSpacing(0.08f);
        return t;
    }

    static GradientDrawable fondo(int color, float radio, int borde) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radio);
        if (borde != 0) g.setStroke(2, borde);
        return g;
    }

    static LinearLayout tarjeta(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(fondo(TARJETA, dp(c, 16), BORDE));
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(c, 12);
        l.setLayoutParams(lp);
        return l;
    }

    static LinearLayout fila(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** Botón grande principal (crema con texto oscuro, como en la captura). */
    static Button boton(Context c, CharSequence s, boolean principal, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(principal);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, principal ? 17 : 15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(principal ? 0xFF141210 : TEXTO);
        b.setBackground(fondo(principal ? CREMA : 0xFF2E2A24, dp(c, 28), principal ? 0 : BORDE));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, principal ? 56 : 46));
        b.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        b.setOnClickListener(l);
        return b;
    }

    static LinearLayout.LayoutParams ancho(Context c, float margenSuperior) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(c, margenSuperior);
        return lp;
    }

    static LinearLayout.LayoutParams peso(Context c, float margenIzq) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMarginStart(dp(c, margenIzq));
        return lp;
    }

    /** Ventana con la animación del ejercicio y la explicación de la técnica. */
    static void dialogoEjercicio(android.app.Activity a, Ejercicios.Ej e) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(a, 20);
        l.setPadding(p, p / 2, p, 0);
        AnimacionView anim = new AnimacionView(a);
        if (anim.mostrar(e)) l.addView(anim, new LinearLayout.LayoutParams(-1, dp(a, 200)));
        TextView t = texto(a, e.descripcion, 15, TEXTO, false);
        t.setPadding(0, dp(a, 12), 0, 0);
        l.addView(t);
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.addView(l);
        new android.app.AlertDialog.Builder(a).setTitle(e.nombre).setView(sv)
                .setPositiveButton("Entendido", null).show();
    }

    static String objetivoTexto(Ejercicios.Ej e, int obj, int series) {
        String u = e.tiempo ? obj + " s" : obj + " reps";
        return series + " × " + u + (e.porLado ? " por lado" : "");
    }
}
