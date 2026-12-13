package uy.itrip.calistenia;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Mini vídeo de cada ejercicio: una figura que repite el movimiento en bucle.
 * Los fotogramas (coordenadas de cada articulación) vienen de assets/animaciones.json,
 * generado por herramientas/animaciones.py.
 */
class AnimacionView extends View {
    private static final float ANCHO = 140, ALTO = 100, SUELO = 90;
    // Orden de los puntos en cada fotograma
    private static final int HEAD = 0, NECK = 1, HIP = 2, SH1 = 3, EL1 = 4, HA1 = 5, SH2 = 6, EL2 = 7, HA2 = 8,
            HP1 = 9, KN1 = 10, FT1 = 11, HP2 = 12, KN2 = 13, FT2 = 14;
    private static final int VALORES = 31;

    private static final class Anim {
        float[][] frames;
        JSONArray props;
        boolean suelo;
        int ms;
    }

    private static Map<String, Anim> cache;

    private Anim anim;
    private final float[] f = new float[VALORES];
    private final Paint pFig = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pProp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path camino = new Path();
    private long inicio = SystemClock.uptimeMillis();
    private boolean fondo = true;

    AnimacionView(Context c) {
        super(c);
        pFig.setStyle(Paint.Style.STROKE);
        pFig.setStrokeCap(Paint.Cap.ROUND);
        pFig.setStrokeJoin(Paint.Join.ROUND);
        pProp.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Elige el ejercicio a mostrar (por su nombre en el catálogo). Devuelve false si no hay animación. */
    boolean mostrar(Ejercicios.Ej e) {
        anim = e == null ? null : cargar(getContext()).get(e.nombre);
        inicio = SystemClock.uptimeMillis();
        invalidate();
        return anim != null;
    }

    void sinFondo() {
        fondo = false;
    }

    private static synchronized Map<String, Anim> cargar(Context c) {
        if (cache != null) return cache;
        cache = new HashMap<>();
        try (InputStream in = c.getAssets().open("animaciones.json")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            JSONObject raiz = new JSONObject(new String(b.toByteArray(), StandardCharsets.UTF_8));
            JSONArray nombres = raiz.names();
            for (int i = 0; nombres != null && i < nombres.length(); i++) {
                String nombre = nombres.getString(i);
                JSONObject o = raiz.getJSONObject(nombre);
                Anim a = new Anim();
                a.ms = o.optInt("ms", 60);
                a.suelo = o.optBoolean("suelo", true);
                a.props = o.optJSONArray("props");
                JSONArray fr = o.getJSONArray("frames");
                a.frames = new float[fr.length()][];
                for (int k = 0; k < fr.length(); k++) {
                    JSONArray v = fr.getJSONArray(k);
                    float[] arr = new float[VALORES];
                    for (int j = 0; j < VALORES && j < v.length(); j++) arr[j] = (float) v.getDouble(j);
                    a.frames[k] = arr;
                }
                cache.put(nombre, a);
            }
        } catch (Exception ignored) {
        }
        return cache;
    }

    @Override
    protected void onMeasure(int w, int h) {
        int ancho = MeasureSpec.getSize(w);
        int alto = MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED
                ? Math.round(ancho * ALTO / ANCHO) : MeasureSpec.getSize(h);
        if (MeasureSpec.getMode(h) == MeasureSpec.AT_MOST) alto = Math.min(alto, Math.round(ancho * ALTO / ANCHO));
        setMeasuredDimension(ancho, alto);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (fondo) {
            pProp.setStyle(Paint.Style.FILL);
            pProp.setColor(0xFF1B1916);
            float r = 14 * getResources().getDisplayMetrics().density;
            c.drawRoundRect(0, 0, getWidth(), getHeight(), r, r, pProp);
        }
        if (anim == null || anim.frames.length == 0) return;

        // Fotograma actual (interpolado entre dos fotogramas para que sea fluido)
        long t = SystemClock.uptimeMillis() - inicio;
        float pos = (float) t / anim.ms;
        int n = anim.frames.length;
        int i0 = (int) pos % n, i1 = (i0 + 1) % n;
        float k = pos - (int) pos;
        float[] a = anim.frames[i0], b = anim.frames[i1];
        for (int j = 0; j < VALORES; j++) f[j] = a[j] + (b[j] - a[j]) * k;

        float esc = Math.min(getWidth() / ANCHO, getHeight() / ALTO) * 0.96f;
        float ox = (getWidth() - ANCHO * esc) / 2f, oy = (getHeight() - ALTO * esc) / 2f;
        c.save();
        c.translate(ox, oy);
        c.scale(esc, esc);

        // Objetos (pared, mesa, silla, barra…)
        if (anim.props != null) {
            for (int p = 0; p < anim.props.length(); p++) {
                JSONArray pr = anim.props.optJSONArray(p);
                if (pr == null) continue;
                String tipo = pr.optString(0);
                switch (tipo) {
                    case "R":
                        pProp.setStyle(Paint.Style.FILL);
                        pProp.setColor(0xFF5A5046);
                        c.drawRoundRect((float) pr.optDouble(1), (float) pr.optDouble(2),
                                (float) (pr.optDouble(1) + pr.optDouble(3)), (float) (pr.optDouble(2) + pr.optDouble(4)),
                                1.2f, 1.2f, pProp);
                        break;
                    case "L":
                        pProp.setStyle(Paint.Style.STROKE);
                        pProp.setStrokeWidth(3);
                        pProp.setColor(0xFF9A9088);
                        c.drawLine((float) pr.optDouble(1), (float) pr.optDouble(2),
                                (float) pr.optDouble(3), (float) pr.optDouble(4), pProp);
                        break;
                    case "C":
                        pProp.setStyle(Paint.Style.FILL);
                        pProp.setColor(0xFFC8BE96);
                        c.drawCircle((float) pr.optDouble(1), (float) pr.optDouble(2), (float) pr.optDouble(3), pProp);
                        break;
                    case "T": // toalla desde las manos hasta un punto fijo
                        pProp.setStyle(Paint.Style.STROKE);
                        pProp.setStrokeWidth(2);
                        pProp.setColor(0xFF5BC0EB);
                        float tx = (float) pr.optDouble(1), ty = (float) pr.optDouble(2);
                        c.drawLine(x(HA1), y(HA1), tx, ty, pProp);
                        c.drawLine(x(HA2), y(HA2), tx, ty, pProp);
                        break;
                }
            }
        }
        if (anim.suelo) {
            pProp.setStyle(Paint.Style.STROKE);
            pProp.setStrokeWidth(1.2f);
            pProp.setColor(0xFF6E655A);
            c.drawLine(4, SUELO + 2, ANCHO - 4, SUELO + 2, pProp);
        }

        // Figura: primero el lado lejano (más oscuro), luego tronco y lado cercano
        pFig.setStrokeWidth(4.2f);
        pFig.setColor(0xFF8F5630);
        linea(c, SH2, EL2);
        linea(c, EL2, HA2);
        linea(c, HP2, KN2);
        linea(c, KN2, FT2);

        pFig.setColor(0xFFFFA25E);
        pFig.setStrokeWidth(5.2f);
        float hx = x(HIP), hy = y(HIP), nx = x(NECK), ny = y(NECK), cv = f[30];
        float largo = (float) Math.hypot(nx - hx, ny - hy);
        if (largo < 0.01f) largo = 1;
        float cx = (hx + nx) / 2f - (ny - hy) / largo * cv * 2, cy = (hy + ny) / 2f + (nx - hx) / largo * cv * 2;
        camino.reset();
        camino.moveTo(hx, hy);
        camino.quadTo(cx, cy, nx, ny);
        c.drawPath(camino, pFig);
        pFig.setStrokeWidth(4.2f);
        linea(c, NECK, SH1);
        linea(c, NECK, SH2);
        linea(c, HIP, HP1);
        linea(c, HIP, HP2);

        pFig.setColor(Ui.NARANJA);
        linea(c, HP1, KN1);
        linea(c, KN1, FT1);
        linea(c, SH1, EL1);
        linea(c, EL1, HA1);

        pProp.setStyle(Paint.Style.FILL);
        pProp.setColor(0xFFFFA25E);
        c.drawCircle(x(HEAD), y(HEAD), 6, pProp);
        c.restore();

        if (isShown()) postInvalidateOnAnimation();
    }

    private float x(int p) { return f[p * 2]; }
    private float y(int p) { return f[p * 2 + 1]; }

    private void linea(Canvas c, int a, int b) {
        if (x(a) == x(b) && y(a) == y(b)) return;
        c.drawLine(x(a), y(a), x(b), y(b), pFig);
    }

    @Override
    protected void onVisibilityChanged(View v, int visibilidad) {
        super.onVisibilityChanged(v, visibilidad);
        if (visibilidad == VISIBLE) invalidate();
    }
}
