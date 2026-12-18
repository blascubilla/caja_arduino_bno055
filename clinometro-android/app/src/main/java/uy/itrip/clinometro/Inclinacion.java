package uy.itrip.clinometro;

/**
 * Cálculos de inclinación a partir del vector de gravedad (sin dependencias de Android,
 * para poder probarlos en el ordenador).
 *
 * Convención: el sensor mide la reacción a la gravedad, así que el eje que apunta hacia
 * arriba da un valor positivo. Las coordenadas "de pantalla" (sx hacia la derecha, sy hacia
 * arriba de la pantalla tal como se ve, sz saliendo de la pantalla) ya tienen en cuenta el giro.
 */
final class Inclinacion {
    private Inclinacion() {}

    /** Pasa (ax, ay) del sistema del dispositivo al de la pantalla según el giro (0, 1, 2, 3 = 0°, 90°, 180°, 270°). */
    static double[] aPantalla(double ax, double ay, int rotacion) {
        switch (rotacion) {
            case 1: return new double[]{-ay, ax};
            case 2: return new double[]{-ax, -ay};
            case 3: return new double[]{ay, -ax};
            default: return new double[]{ax, ay};
        }
    }

    static double grados(double rad) {
        return Math.toDegrees(rad);
    }

    /** Tablet tumbada: inclinación del borde horizontal de la pantalla (positivo = lado derecho más alto). */
    static double superficieX(double sx, double sy, double sz) {
        return grados(Math.atan2(sx, Math.hypot(sy, sz)));
    }

    /** Tablet tumbada: inclinación del borde vertical de la pantalla (positivo = lado de arriba más alto). */
    static double superficieY(double sx, double sy, double sz) {
        return grados(Math.atan2(sy, Math.hypot(sx, sz)));
    }

    /** Inclinación total de la superficie respecto a la horizontal (0–180°). */
    static double superficieTotal(double sx, double sy, double sz) {
        double n = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (n == 0) return 0;
        return grados(Math.acos(Math.max(-1, Math.min(1, sz / n))));
    }

    /**
     * Tablet de canto: giro de la pantalla en su plano, de -180 a 180.
     * 0 = borde inferior horizontal; positivo = el borde inferior sube hacia la derecha.
     */
    static double borde(double sx, double sy) {
        return grados(Math.atan2(sx, sy));
    }

    /** Diferencia con el eje (0, 90, 180, 270) más cercano, de -45 a 45. */
    static double desvioEje(double angulo) {
        double a = normalizar(angulo);
        return a - 90 * Math.round(a / 90.0);
    }

    static double normalizar(double a) {
        a = a % 360;
        if (a > 180) a -= 360;
        if (a <= -180) a += 360;
        return a;
    }

    /**
     * Escora: tablet vertical en un mamparo con la pantalla mirando a popa (la miras mirando a proa).
     * Positivo = escora a estribor.
     */
    static double escora(double sx, double sy) {
        return grados(Math.atan2(-sx, sy));
    }

    /**
     * Cabeceo con la tablet vertical y la pantalla mirando a popa (en la línea de crujía).
     * Si la proa sube (el barco se apopa), la parte de arriba de la tablet se va hacia popa, hacia
     * quien la mira, y la pantalla queda algo más mirando al cielo: sz positivo.
     * Positivo = proa arriba / apopado.
     */
    static double cabeceo(double sx, double sy, double sz) {
        return grados(Math.atan2(sz, Math.hypot(sx, sy)));
    }

    // ------------------------------------------------------------------ Calados en las cuatro marcas

    /** Índices de las marcas de calado (posiciones medidas desde el espejo de popa). */
    static final int PROA = 0, MEDIO = 1, POPA = 2, RAMPA = 3;
    /** Índices del resultado de {@link #calados}. */
    static final int R_PROA = 0, R_POPA = 1, R_ASIENTO = 2, R_MEDIO = 3, R_RAMPA = 4, R_FLECHA = 5;

    /** Interpolación (o extrapolación) lineal entre dos puntos (x1, y1) y (x2, y2). */
    static double lineal(double x1, double y1, double x2, double y2, double x) {
        return Math.abs(x2 - x1) < 1e-9 ? y1 : y1 + (y2 - y1) * (x - x1) / (x2 - x1);
    }

    /**
     * Completa las lecturas que faltan: el medio, con la recta entre proa y popa; la rampa, prolongando
     * hacia popa el tramo popa–medio (el más cercano), o la recta proa–popa si tampoco hay medio.
     */
    static double[] completar(double[] d, double[] x) {
        double[] r = d.clone();
        if (Double.isNaN(r[MEDIO])) r[MEDIO] = lineal(x[POPA], d[POPA], x[PROA], d[PROA], x[MEDIO]);
        if (Double.isNaN(r[RAMPA])) {
            r[RAMPA] = Double.isNaN(d[MEDIO]) ? lineal(x[POPA], d[POPA], x[PROA], d[PROA], x[RAMPA])
                    : lineal(x[POPA], d[POPA], x[MEDIO], d[MEDIO], x[RAMPA]);
        }
        return r;
    }

    /** Calado en cualquier punto x (desde el espejo), por tramos rectos popa–medio–proa. */
    static double caladoEn(double[] d, double[] x, double xq) {
        double[] c = completar(d, x);
        return xq <= x[MEDIO] ? lineal(x[POPA], c[POPA], x[MEDIO], c[MEDIO], xq)
                : lineal(x[MEDIO], c[MEDIO], x[PROA], c[PROA], xq);
    }

    /**
     * Calados estimados en las cuatro marcas a partir de los leídos en la referencia y del cambio de
     * cabeceo. El barco gira alrededor del centro de flotación F: cada marca baja (xF − x)·tan(Δθ)
     * (las de popa de F bajan al apoparse, las de proa suben) y todas bajan el hundimiento paralelo.
     * La flecha del casco (diferencia del medio con la recta proa–popa) se mantiene.
     *
     * @param d0       calados leídos {proa, medio, popa, rampa}; medio y rampa pueden ser NaN
     * @param x        posiciones de esas marcas desde el espejo de popa (m)
     * @param xF       centro de flotación desde el espejo (m)
     * @param dCabeceo cambio de cabeceo desde la referencia (grados, + = se apopa)
     * @param hundim   hundimiento paralelo (m)
     * @return {proa, popa, asiento (+ por popa), medio, rampa, flecha (+ arrufo / − quebranto)}
     */
    static double[] calados(double[] d0, double[] x, double xF, double dCabeceo, double hundim) {
        return girar(completar(d0, x), x, xF, Math.tan(Math.toRadians(dCabeceo)), hundim,
                flecha(d0, x));
    }

    /** Flecha del casco: medio leído menos la recta proa–popa en ese punto (+ arrufo, − quebranto). */
    static double flecha(double[] d0, double[] x) {
        if (Double.isNaN(d0[MEDIO])) return 0;
        return d0[MEDIO] - lineal(x[POPA], d0[POPA], x[PROA], d0[PROA], x[MEDIO]);
    }

    private static double[] girar(double[] c, double[] x, double xF, double t, double s, double flecha) {
        double proa = c[PROA] + s + (xF - x[PROA]) * t;
        double popa = c[POPA] + s + (xF - x[POPA]) * t;
        double medio = c[MEDIO] + s + (xF - x[MEDIO]) * t;
        double rampa = c[RAMPA] + s + (xF - x[RAMPA]) * t;
        return new double[]{proa, popa, popa - proa, medio, rampa, flecha};
    }

    /** Cambio de cabeceo (grados) con el que la marca en x llegaría a un calado objetivo. */
    static double cabeceoPara(double objetivo, double base, double x, double xF, double hundim) {
        double brazo = xF - x;
        if (Math.abs(brazo) < 0.5) return Double.NaN;
        return grados(Math.atan((objetivo - base - hundim) / brazo));
    }

    /**
     * Eslora "efectiva" deducida de una lectura real: si el asiento cambió dAsiento metros y el
     * cabeceo cambió dCabeceo grados, la distancia entre marcas que cuadra es dAsiento / tan(dCabeceo).
     * Corrige a la vez errores de eslora y de alineación de la tablet.
     */
    static double esloraEfectiva(double dAsiento, double dCabeceo) {
        double t = Math.tan(Math.toRadians(dCabeceo));
        return Math.abs(t) < 1e-6 ? Double.NaN : dAsiento / t;
    }

    /**
     * Proyección de los calados al terminar, partiendo de los estimados ahora y sumando el efecto
     * de la carga que falta:
     *  - hundimiento paralelo = peso / (TPC · 100)
     *  - cambio de asiento entre marcas (m, + por popa) = momento respecto a F / (MCTC · 100)
     * El momento de cada peso es w · (xF − x), con x desde el espejo (+ si está a popa de F: apopa).
     *
     * @param ahora resultado de {@link #calados} (proa, popa, asiento, medio, rampa, flecha)
     * @return el mismo formato al terminar
     */
    static double[] proyectar(double[] ahora, double[] x, double xF, double eslora,
                              double pesoResto, double momentoResto, double tpc, double mctc) {
        double s = tpc > 0 ? pesoResto / (tpc * 100) : 0;
        double dt = mctc > 0 ? momentoResto / (mctc * 100) : 0;
        double[] c = {ahora[R_PROA], ahora[R_MEDIO], ahora[R_POPA], ahora[R_RAMPA]};
        return girar(c, x, xF, eslora > 0 ? dt / eslora : 0, s, ahora[R_FLECHA]);
    }

    /** MCTC aproximado (t·m/cm) a partir del TPC y la manga: MCTC ≈ 7,8 · TPC² / B. */
    static double mctcAproximado(double tpc, double manga) {
        return manga > 0 ? 7.8 * tpc * tpc / manga : 0;
    }

    static final String[] UNIDADES = {"°", "%", "mm/m"};

    /** Convierte un ángulo a la unidad elegida (0 grados, 1 porcentaje de pendiente, 2 mm por metro). */
    static double enUnidad(double grados, int unidad) {
        if (unidad == 0) return grados;
        double t = Math.tan(Math.toRadians(Math.max(-89.9, Math.min(89.9, grados))));
        return unidad == 1 ? t * 100 : t * 1000;
    }

    static String texto(double grados, int unidad) {
        double v = enUnidad(grados, unidad);
        if (unidad == 0) return String.format(java.util.Locale.getDefault(), "%.1f°", v);
        if (unidad == 1) return String.format(java.util.Locale.getDefault(), "%.1f %%", v);
        return String.format(java.util.Locale.getDefault(), "%.0f mm/m", v);
    }
}
