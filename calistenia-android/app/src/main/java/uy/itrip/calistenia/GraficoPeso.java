package uy.itrip.calistenia;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import org.json.JSONArray;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Evolución del peso con la línea del peso objetivo. */
class GraficoPeso extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private long[] t = new long[0];
    private double[] v = new double[0];
    private double objetivo;

    GraficoPeso(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
    }

    void fijar(JSONArray pesos, double objetivo) {
        int n = pesos.length();
        t = new long[n];
        v = new double[n];
        for (int i = 0; i < n; i++) {
            t[i] = pesos.optJSONArray(i).optLong(0);
            v[i] = pesos.optJSONArray(i).optDouble(1);
        }
        this.objetivo = objetivo;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (200 * d));
    }

    @Override
    protected void onDraw(Canvas c) {
        float izq = 40 * d, der = getWidth() - 8 * d, arr = 10 * d, abj = getHeight() - 22 * d;
        p.setTextSize(11 * d);
        if (t.length < 2) {
            p.setColor(Ui.TEXTO2);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText("Registra tu peso cada semana para ver la evolución", getWidth() / 2f, getHeight() / 2f, p);
            return;
        }
        double min = objetivo > 0 ? objetivo : v[0], max = min;
        for (double x : v) { min = Math.min(min, x); max = Math.max(max, x); }
        min = Math.floor(min - 1);
        max = Math.ceil(max + 1);
        long t0 = t[0], t1 = Math.max(t[t.length - 1], t0 + 86_400_000L);

        p.setStrokeWidth(1 * d);
        p.setTextAlign(Paint.Align.RIGHT);
        double paso = max - min > 20 ? 5 : max - min > 8 ? 2 : 1;
        for (double y = Math.ceil(min / paso) * paso; y <= max; y += paso) {
            float py = (float) (abj - (y - min) / (max - min) * (abj - arr));
            p.setColor(Ui.BORDE);
            c.drawLine(izq, py, der, py, p);
            p.setColor(Ui.TEXTO2);
            c.drawText(String.valueOf((int) y), izq - 6 * d, py + 4 * d, p);
        }
        if (objetivo > 0) {
            float py = (float) (abj - (objetivo - min) / (max - min) * (abj - arr));
            p.setColor(Ui.VERDE);
            p.setStyle(Paint.Style.STROKE);
            p.setPathEffect(new DashPathEffect(new float[]{8 * d, 6 * d}, 0));
            c.drawLine(izq, py, der, py, p);
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
        }
        Path camino = new Path();
        for (int i = 0; i < t.length; i++) {
            float px = izq + (float) (t[i] - t0) / (t1 - t0) * (der - izq);
            float py = (float) (abj - (v[i] - min) / (max - min) * (abj - arr));
            if (i == 0) camino.moveTo(px, py); else camino.lineTo(px, py);
        }
        p.setColor(Ui.NARANJA);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f * d);
        c.drawPath(camino, p);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < t.length; i++) {
            float px = izq + (float) (t[i] - t0) / (t1 - t0) * (der - izq);
            float py = (float) (abj - (v[i] - min) / (max - min) * (abj - arr));
            c.drawCircle(px, py, 3.5f * d, p);
        }
        SimpleDateFormat f = new SimpleDateFormat("d MMM", Locale.getDefault());
        p.setColor(Ui.TEXTO2);
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText(f.format(new Date(t0)), izq, getHeight() - 4 * d, p);
        p.setTextAlign(Paint.Align.RIGHT);
        c.drawText(f.format(new Date(t[t.length - 1])), der, getHeight() - 4 * d, p);
    }
}
