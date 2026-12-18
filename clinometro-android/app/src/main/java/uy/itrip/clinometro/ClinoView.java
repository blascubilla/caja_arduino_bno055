package uy.itrip.clinometro;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.Locale;

/** Dibujo de los tres modos: nivel de burbuja, transportador de canto y escora del barco. */
class ClinoView extends View {
    static final int SUPERFICIE = 0, BORDE = 1, ESCORA = 2, CALADOS = 3;

    static final int TEXTO = 0xFFE8F0F2, TEXTO2 = 0xFF8FA3AD, VERDE = 0xFF8BE36B, AMBAR = 0xFFF2C14E,
            ROJO = 0xFFF07167, AZUL = 0xFF5BC0EB, LINEA = 0xFF2C3A42, TARJETA = 0xFF172026;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path camino = new Path();
    private final RectF r = new RectF();
    private final float d;

    int modo = SUPERFICIE;
    double x, y, total;            // superficie
    double angulo, desvio;         // borde
    double escora, maxBabor, maxEstribor, media; // escora (estribor positivo)
    boolean nivelado, fijado;
    // calados (m)
    /** Calados {proa, popa, asiento, medio, rampa, flecha} o null; marcas {proa, medio, popa, rampa} desde el espejo. */
    double[] calados;
    double[] posiciones = {90.57, 46.04, 10, 4};
    double maxPopa = 4.30, esloraTotal = 92.07;
    String etiquetaX = "", etiquetaY = "";

    ClinoView(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int w, int h) {
        int ancho = MeasureSpec.getSize(w);
        int alto = MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? ancho : MeasureSpec.getSize(h);
        if (MeasureSpec.getMode(h) == MeasureSpec.AT_MOST) alto = Math.min(alto, ancho);
        setMeasuredDimension(ancho, alto);
    }

    @Override
    protected void onDraw(Canvas c) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(TARJETA);
        c.drawRoundRect(0, 0, getWidth(), getHeight(), 18 * d, 18 * d, p);
        if (modo == SUPERFICIE) superficie(c);
        else if (modo == BORDE) borde(c);
        else if (modo == ESCORA) escora(c);
        else calados(c);
        if (fijado) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(AMBAR);
            p.setTextSize(14 * d);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextAlign(Paint.Align.LEFT);
            c.drawText("● FIJADO", 14 * d, 26 * d, p);
            p.setTypeface(Typeface.DEFAULT);
        }
    }

    // ------------------------------------------------------------------ Superficie

    private void superficie(Canvas c) {
        float tubo = 34 * d, margen = 14 * d;
        float cx = (getWidth() - tubo - margen) / 2f, cy = (getHeight() - tubo - margen) / 2f;
        float rad = Math.min(cx, cy) - margen;
        if (rad <= 0) return;
        float maxGrados = 10f;

        // Esfera
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, rad, 0xFF22323A, 0xFF141C21, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f * d);
        p.setColor(LINEA);
        c.drawLine(cx - rad, cy, cx + rad, cy, p);
        c.drawLine(cx, cy - rad, cx, cy + rad, p);
        p.setTextSize(10 * d);
        float[] anillos = {1, 2, 5, 10};
        for (float g : anillos) {
            float rr = radio(g, maxGrados, rad);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(g == 1 ? 0xFF3F5560 : LINEA);
            c.drawCircle(cx, cy, rr, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(TEXTO2);
            c.drawText((int) g + "°", cx + rr * 0.72f + 3 * d, cy - rr * 0.72f - 3 * d, p);
        }

        // Burbuja: va hacia el lado más alto
        double ang = Math.atan2(y, x);
        float rb = radio((float) total, maxGrados, rad);
        float bx = cx + (float) Math.cos(ang) * rb, by = cy - (float) Math.sin(ang) * rb;
        if (total < 1e-6) { bx = cx; by = cy; }
        burbuja(c, bx, by, rad * 0.13f);

        // Tubos de nivel
        float tx0 = margen, tx1 = cx * 2 - margen, ty = getHeight() - margen - tubo;
        tuboH(c, tx0, ty, tx1, ty + tubo, x, maxGrados);
        float vx = getWidth() - margen - tubo;
        tuboV(c, vx, margen, vx + tubo, cy * 2 - margen, y, maxGrados);
    }

    /** Escala no lineal para ver bien los ángulos pequeños sin perder los grandes. */
    private float radio(float grados, float max, float rad) {
        float g = Math.min(grados, max * 1.5f);
        return (float) (Math.sqrt(g / max) * rad * 0.92f);
    }

    private void burbuja(Canvas c, float x, float y, float rr) {
        int col = nivelado ? VERDE : AMBAR;
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(x - rr * 0.3f, y - rr * 0.3f, rr * 1.3f, 0xFFFFFFFF, col, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, rr, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * d);
        p.setColor(col);
        c.drawCircle(x, y, rr, p);
    }

    private void tuboH(Canvas c, float x0, float y0, float x1, float y1, double grados, float max) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF1E2A30);
        float rr = (y1 - y0) / 2;
        c.drawRoundRect(x0, y0, x1, y1, rr, rr, p);
        float mx = (x0 + x1) / 2, mitad = (x1 - x0) / 2 - rr;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * d);
        p.setColor(TEXTO2);
        float m = mitad * (float) (Math.sqrt(1 / max)) * 0.95f;
        c.drawLine(mx - m - rr * 0.7f, y0 + 4 * d, mx - m - rr * 0.7f, y1 - 4 * d, p);
        c.drawLine(mx + m + rr * 0.7f, y0 + 4 * d, mx + m + rr * 0.7f, y1 - 4 * d, p);
        float pos = (float) (Math.signum(grados) * Math.sqrt(Math.min(Math.abs(grados), max) / max)) * mitad * 0.95f;
        burbuja(c, mx + pos, (y0 + y1) / 2, rr * 0.7f);
    }

    private void tuboV(Canvas c, float x0, float y0, float x1, float y1, double grados, float max) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF1E2A30);
        float rr = (x1 - x0) / 2;
        c.drawRoundRect(x0, y0, x1, y1, rr, rr, p);
        float my = (y0 + y1) / 2, mitad = (y1 - y0) / 2 - rr;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * d);
        p.setColor(TEXTO2);
        float m = mitad * (float) (Math.sqrt(1 / max)) * 0.95f;
        c.drawLine(x0 + 4 * d, my - m - rr * 0.7f, x1 - 4 * d, my - m - rr * 0.7f, p);
        c.drawLine(x0 + 4 * d, my + m + rr * 0.7f, x1 - 4 * d, my + m + rr * 0.7f, p);
        float pos = (float) (Math.signum(grados) * Math.sqrt(Math.min(Math.abs(grados), max) / max)) * mitad * 0.95f;
        burbuja(c, (x0 + x1) / 2, my - pos, rr * 0.7f);
    }

    // ------------------------------------------------------------------ Borde (transportador)

    private void borde(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float rad = Math.min(cx, cy) - 18 * d;
        if (rad <= 0) return;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF141C21);
        c.drawCircle(cx, cy, rad, p);

        // Escala fija a la pantalla, cada 5°
        p.setStyle(Paint.Style.STROKE);
        p.setTextAlign(Paint.Align.CENTER);
        for (int g = 0; g < 360; g += 5) {
            boolean mayor = g % 30 == 0, eje = g % 90 == 0;
            double a = Math.toRadians(g);
            float r1 = rad, r2 = rad * (eje ? 0.84f : mayor ? 0.88f : 0.93f);
            p.setColor(eje ? TEXTO : mayor ? TEXTO2 : LINEA);
            p.setStrokeWidth((eje ? 2.5f : 1.3f) * d);
            c.drawLine(cx + (float) Math.cos(a) * r1, cy - (float) Math.sin(a) * r1,
                    cx + (float) Math.cos(a) * r2, cy - (float) Math.sin(a) * r2, p);
            if (mayor) {
                p.setStyle(Paint.Style.FILL);
                p.setTextSize(11 * d);
                p.setColor(TEXTO2);
                int etq = g <= 90 ? g : g <= 180 ? 180 - g : g <= 270 ? g - 180 : 360 - g;
                float rt = rad * 0.76f;
                c.drawText(etq + "°", cx + (float) Math.cos(a) * rt, cy - (float) Math.sin(a) * rt + 4 * d, p);
                p.setStyle(Paint.Style.STROKE);
            }
        }

        // Línea de horizonte real (gira al inclinar la tablet)
        double a = Math.toRadians(angulo);
        float ux = (float) Math.cos(a), uy = (float) Math.sin(a);
        int col = nivelado ? VERDE : AMBAR;
        p.setColor(col);
        p.setStrokeWidth(4 * d);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(cx - ux * rad * 0.82f, cy - uy * rad * 0.82f, cx + ux * rad * 0.82f, cy + uy * rad * 0.82f, p);
        // Plomada (vertical real)
        p.setStrokeWidth(2 * d);
        p.setColor(AZUL);
        c.drawLine(cx, cy, cx - uy * rad * 0.6f, cy + ux * rad * 0.6f, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(cx - uy * rad * 0.6f, cy + ux * rad * 0.6f, 6 * d, p);
        p.setColor(TEXTO);
        c.drawCircle(cx, cy, 5 * d, p);

        // Arco del ángulo desde el borde inferior horizontal
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3 * d);
        p.setColor(col);
        r.set(cx - rad * 0.3f, cy - rad * 0.3f, cx + rad * 0.3f, cy + rad * 0.3f);
        c.drawArc(r, 0, (float) angulo, false, p);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    // ------------------------------------------------------------------ Escora (barco visto desde popa)

    private void escora(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() * 0.58f;
        float rad = Math.min(getWidth() / 2f, getHeight() * 0.5f) - 16 * d;
        if (rad <= 0) return;

        // Escala ±45° arriba
        p.setShader(null);
        p.setTextAlign(Paint.Align.CENTER);
        float ra = rad;
        r.set(cx - ra, cy - ra, cx + ra, cy + ra);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(10 * d);
        p.setColor(0xFF20323A);
        c.drawArc(r, -135, 90, false, p);
        // Zonas: verde hasta 15°, ámbar hasta 25°, rojo más allá
        float[][] zonas = {{-15, 15, 0xFF3C6E44}, {15, 25, 0xFF7A6526}, {-25, -15, 0xFF7A6526}, {25, 45, 0xFF7A3434}, {-45, -25, 0xFF7A3434}};
        for (float[] z : zonas) {
            p.setColor((int) (long) z[2]);
            c.drawArc(r, -90 + z[0], z[1] - z[0], false, p);
        }
        p.setStrokeWidth(1.5f * d);
        for (int g = -45; g <= 45; g += 5) {
            double a = Math.toRadians(-90 + g);
            float r1 = ra - 5 * d, r2 = ra - (g % 15 == 0 ? 20 : 12) * d;
            p.setColor(g % 15 == 0 ? TEXTO : TEXTO2);
            c.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                    cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, p);
            if (g % 15 == 0) {
                p.setStyle(Paint.Style.FILL);
                p.setTextSize(11 * d);
                float rt = ra - 32 * d;
                c.drawText(Math.abs(g) + "°", cx + (float) Math.cos(a) * rt, cy + (float) Math.sin(a) * rt + 4 * d, p);
                p.setStyle(Paint.Style.STROKE);
            }
        }
        p.setStyle(Paint.Style.FILL);
        p.setTextSize(13 * d);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(ROJO);
        c.drawText("BABOR", cx - ra * 0.72f, cy - ra * 0.82f, p);
        p.setColor(VERDE);
        c.drawText("ESTRIBOR", cx + ra * 0.72f, cy - ra * 0.82f, p);
        p.setTypeface(Typeface.DEFAULT);

        // Marcas de máximo
        marca(c, cx, cy, ra, -maxBabor, ROJO);
        marca(c, cx, cy, ra, maxEstribor, VERDE);

        // Barco visto desde popa, girado con la escora
        c.save();
        c.rotate((float) Math.max(-60, Math.min(60, escora)), cx, cy);
        float s = rad / 100f;
        camino.reset();
        camino.moveTo(cx - 34 * s, cy - 4 * s);
        camino.quadTo(cx - 30 * s, cy + 22 * s, cx, cy + 26 * s);
        camino.quadTo(cx + 30 * s, cy + 22 * s, cx + 34 * s, cy - 4 * s);
        camino.close();
        p.setColor(0xFFDCE6EA);
        c.drawPath(camino, p);
        p.setColor(0xFF2B3A42);
        c.drawRect(cx - 2.5f * s, cy + 24 * s, cx + 2.5f * s, cy + 44 * s, p); // quilla
        c.drawRoundRect(cx - 9 * s, cy + 40 * s, cx + 9 * s, cy + 47 * s, 3 * s, 3 * s, p);
        p.setColor(TEXTO);
        c.drawRect(cx - 1.6f * s, cy - 78 * s, cx + 1.6f * s, cy - 4 * s, p); // mástil
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1 * d);
        p.setColor(TEXTO2);
        c.drawLine(cx, cy - 76 * s, cx - 32 * s, cy - 4 * s, p);
        c.drawLine(cx, cy - 76 * s, cx + 32 * s, cy - 4 * s, p);
        c.restore();

        // Agua (horizonte real)
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x553B8FB5);
        c.drawRect(8 * d, cy + 4 * s(rad), getWidth() - 8 * d, getHeight() - 8 * d, p);

        // Aguja de escora media
        if (!Double.isNaN(media)) {
            double a = Math.toRadians(-90 + Math.max(-50, Math.min(50, media)));
            p.setColor(AZUL);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx + (float) Math.cos(a) * (ra + 0 * d), cy + (float) Math.sin(a) * ra, 6 * d, p);
        }
        double a = Math.toRadians(-90 + Math.max(-50, Math.min(50, escora)));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4 * d);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(AMBAR);
        c.drawLine(cx + (float) Math.cos(a) * (ra - 26 * d), cy + (float) Math.sin(a) * (ra - 26 * d),
                cx + (float) Math.cos(a) * (ra + 8 * d), cy + (float) Math.sin(a) * (ra + 8 * d), p);
        p.setStrokeCap(Paint.Cap.BUTT);

        p.setStyle(Paint.Style.FILL);
        p.setTextSize(12 * d);
        p.setColor(TEXTO2);
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText(String.format(Locale.getDefault(), "máx. babor %.0f°  ·  máx. estribor %.0f°", maxBabor, maxEstribor),
                14 * d, getHeight() - 14 * d, p);
    }

    // ------------------------------------------------------------------ Calados (barco de perfil)

    private void calados(Canvas c) {
        float w = getWidth(), h = getHeight();
        float barra = 46 * d, m = 16 * d;
        float x0 = m + 10 * d, x1 = w - barra - m * 2;          // espejo de popa y proa
        float wl = h * 0.46f;                                     // flotación
        boolean hay = calados != null;
        double pr = hay ? calados[0] : maxPopa * 0.8, po = hay ? calados[1] : maxPopa * 0.8;
        double maxEscala = Math.max(maxPopa + 0.8, hay ? Math.max(Math.max(po, pr), calados[4]) + 0.3 : 0);
        float k = (float) ((h - wl - 28 * d) / maxEscala);         // px por metro (escala vertical exagerada)
        double xPopa = posiciones[2], xProa = posiciones[0];

        // Posición horizontal de un punto a x metros del espejo, y su calado (quilla recta entre popa y proa)
        float escX = (x1 - x0) / (float) esloraTotal;
        java.util.function.DoubleUnaryOperator calado = xx -> po + (pr - po) * (xx - xPopa) / (xProa - xPopa);
        float quillaPopa = wl + (float) calado.applyAsDouble(0) * k, quillaProa = wl + (float) calado.applyAsDouble(esloraTotal) * k;
        float puntal = (float) (maxPopa + 1.6) * k;

        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF1A3A4A);
        c.drawRect(m * 0.5f, wl, x1 + 26 * d, h - m * 0.5f, p);

        // Casco
        float pendiente = (quillaProa - quillaPopa) / (x1 - x0);
        camino.reset();
        camino.moveTo(x0, quillaPopa - puntal);
        camino.lineTo(x1 - 6 * d, quillaProa - puntal - 10 * d);
        camino.lineTo(x1 + 18 * d, quillaProa - puntal - 14 * d);
        camino.lineTo(x1, quillaProa);
        camino.lineTo(x0 + 14 * d, quillaPopa + pendiente * 14 * d);
        camino.lineTo(x0, quillaPopa - 6 * d);
        camino.close();
        p.setColor(0xFFDCE6EA);
        c.drawPath(camino, p);
        p.setColor(0xFFB8C6CC);
        float sx0 = x0 + (x1 - x0) * 0.04f, sx1 = x0 + (x1 - x0) * 0.24f;
        float ySup = quillaPopa + pendiente * (sx0 - x0) - puntal;
        c.drawRect(sx0, ySup - puntal * 0.55f, sx1, ySup + 1, p);

        // Cota de entrada de agua por la rampa (calado máximo de popa medido en la marca de popa)
        float xMarcaPopa = x0 + (float) xPopa * escX;
        float yLimite = wl + (float) (calado.applyAsDouble(xPopa) - maxPopa) * k;
        p.setColor(ROJO);
        p.setStrokeWidth(4 * d);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x0 - 2 * d, yLimite - pendiente * (xMarcaPopa - x0), xMarcaPopa + 14 * d, yLimite + pendiente * 14 * d, p);
        p.setStrokeCap(Paint.Cap.BUTT);

        // Agua por delante
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x884FA3C7);
        c.drawRect(m * 0.5f, wl, x1 + 26 * d, h - m * 0.5f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * d);
        p.setColor(AZUL);
        c.drawLine(m * 0.5f, wl, x1 + 26 * d, wl, p);

        // Marcas de calado: rayas en el casco y valores
        String[] nombre = {"Proa", "Medio", "Popa", "Rampa"};
        int[] ind = {0, 3, 1, 4};
        p.setTextSize(12 * d);
        for (int i = 0; i < 4; i++) {
            float xm = x0 + (float) posiciones[i] * escX;
            float yq = wl + (float) calado.applyAsDouble(posiciones[i]) * k;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * d);
            p.setColor(i == 3 ? AMBAR : 0xFF2B3A42);
            c.drawLine(xm, yq, xm, wl - 8 * d, p);
            if (!hay) continue;
            double v = calados[ind[i]];
            p.setStyle(Paint.Style.FILL);
            p.setColor(TEXTO);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextAlign(i == 0 ? Paint.Align.RIGHT : i == 3 ? Paint.Align.LEFT : Paint.Align.CENTER);
            float tx = i == 0 ? x1 + 18 * d : i == 3 ? m * 0.6f : xm;
            float ty = i == 3 ? 30 * d : i == 2 ? 50 * d : 40 * d;
            String txt = nombre[i] + " " + (i == 3 && v < 4.0 ? "< 4,00" : String.format(Locale.getDefault(), "%.2f", v));
            c.drawText(txt, tx, ty, p);
        }
        p.setTypeface(Typeface.DEFAULT);
        p.setTextAlign(Paint.Align.LEFT);
        p.setTextSize(11 * d);
        p.setColor(ROJO);
        c.drawText(String.format(Locale.getDefault(), "límite popa %.2f m", maxPopa), xMarcaPopa + 18 * d,
                yLimite + pendiente * 18 * d + 4 * d, p);
        p.setColor(TEXTO2);
        c.drawText("Escala vertical exagerada", m, h - m * 0.9f, p);

        // Barra de calado de popa frente al máximo
        float bx0 = w - barra - m * 0.5f, bx1 = w - m * 0.5f, by0 = m * 1.6f, by1 = h - m * 1.6f;
        p.setColor(0xFF1E2A30);
        c.drawRoundRect(bx0, by0, bx1, by1, 10 * d, 10 * d, p);
        double tope = maxPopa + 0.5;
        if (hay) {
            double margen = maxPopa - po;
            p.setColor(margen > 0.30 ? VERDE : margen > 0.10 ? AMBAR : ROJO);
            float y = by1 - (float) (Math.max(0, Math.min(tope, po)) / tope) * (by1 - by0);
            c.drawRoundRect(bx0 + 6 * d, y, bx1 - 6 * d, by1 - 6 * d, 6 * d, 6 * d, p);
        }
        float ym = by1 - (float) (maxPopa / tope) * (by1 - by0);
        p.setColor(ROJO);
        c.drawRect(bx0 - 4 * d, ym - 1.5f * d, bx1 + 4 * d, ym + 1.5f * d, p);
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(TEXTO2);
        p.setTextSize(10 * d);
        c.drawText("POPA", (bx0 + bx1) / 2, by0 - 4 * d, p);
        c.drawText(String.format(Locale.getDefault(), "%.2f", maxPopa), (bx0 + bx1) / 2, ym - 5 * d, p);
    }

    private float s(float rad) {
        return rad / 100f;
    }

    private void marca(Canvas c, float cx, float cy, float ra, double g, int col) {
        if (Math.abs(g) < 0.5) return;
        double a = Math.toRadians(-90 + Math.max(-50, Math.min(50, g)));
        p.setStyle(Paint.Style.FILL);
        p.setColor(col);
        float x = cx + (float) Math.cos(a) * (ra + 10 * d), y = cy + (float) Math.sin(a) * (ra + 10 * d);
        camino.reset();
        camino.addCircle(x, y, 4 * d, Path.Direction.CW);
        c.drawPath(camino, p);
    }
}
