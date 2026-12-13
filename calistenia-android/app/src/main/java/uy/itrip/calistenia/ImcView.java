package uy.itrip.calistenia;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.Locale;

/** Barra de IMC de 15 a 40 con marcador, al estilo de la escala de colores habitual. */
class ImcView extends View {
    private static final float MIN = 15, MAX = 40;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private double imc, objetivo;

    ImcView(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
    }

    void fijar(double imc, double objetivo) {
        this.imc = imc;
        this.objetivo = objetivo;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (96 * d));
    }

    private float x(double v) {
        float izq = 12 * d, der = getWidth() - 12 * d;
        double f = (Math.max(MIN, Math.min(MAX, v)) - MIN) / (MAX - MIN);
        return (float) (izq + f * (der - izq));
    }

    @Override
    protected void onDraw(Canvas c) {
        float y = 52 * d, alto = 8 * d;
        float izq = 12 * d, der = getWidth() - 12 * d;
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(izq, 0, der, 0,
                new int[]{0xFF5BC0EB, 0xFF7FD18B, 0xFFF2C14E, 0xFFFF8A3D, 0xFFF07167},
                new float[]{0f, 0.25f, 0.55f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(izq, y - alto / 2, der, y + alto / 2), alto, alto, p);
        p.setShader(null);

        p.setTextSize(12 * d);
        p.setTextAlign(Paint.Align.CENTER);
        float[] marcas = {15, 18.5f, 25, 30, 40};
        for (float m : marcas) {
            p.setColor(Ui.TEXTO2);
            c.drawText(m == 18.5f ? "18.5" : String.valueOf((int) m), x(m), y - 14 * d, p);
            p.setColor(0x55FFFFFF);
            c.drawRect(x(m) - 0.5f * d, y - alto, x(m) + 0.5f * d, y + alto, p);
        }
        String[] zonas = {"Bajo peso", "Normal", "Sobrepeso", "Obesidad"};
        float[] centros = {16.5f, 21.75f, 27.5f, 35};
        p.setColor(Ui.TEXTO2);
        for (int i = 0; i < zonas.length; i++) c.drawText(zonas[i], x(centros[i]), y + 26 * d, p);

        if (objetivo > 0) {
            p.setColor(Ui.VERDE);
            float xo = x(objetivo);
            c.drawCircle(xo, y, 5 * d, p);
            p.setTextSize(11 * d);
            c.drawText("meta", xo, y + 42 * d, p);
        }
        if (imc > 0) {
            float xi = x(imc);
            p.setColor(0xFFFFFFFF);
            c.drawCircle(xi, y, 9 * d, p);
            p.setColor(0xFF141210);
            c.drawCircle(xi, y, 5 * d, p);
            String t = String.format(Locale.getDefault(), "Tú · %.1f", imc);
            p.setTextSize(13 * d);
            p.setFakeBoldText(true);
            float w = p.measureText(t) + 16 * d;
            float bx = Math.max(0, Math.min(getWidth() - w, xi - w / 2));
            p.setColor(Ui.CREMA);
            c.drawRoundRect(new RectF(bx, 0, bx + w, 22 * d), 8 * d, 8 * d, p);
            p.setColor(0xFF141210);
            c.drawText(t, bx + w / 2, 16 * d, p);
            p.setFakeBoldText(false);
        }
    }
}
