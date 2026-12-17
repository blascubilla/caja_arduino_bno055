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

    /**
     * Calados estimados a partir del cambio de cabeceo desde la referencia.
     * El barco gira alrededor del centro de flotación (F): lo que está a popa de F se hunde
     * y lo que está a proa sube, y a todo se le suma el hundimiento paralelo (carga embarcada / TPC).
     *
     * @param proa0     calado de proa leído en la referencia (m)
     * @param popa0     calado de popa leído en la referencia (m)
     * @param eslora    distancia entre las marcas de calado de proa y popa (m)
     * @param fPopa     distancia del centro de flotación a las marcas de popa (m)
     * @param dCabeceo  cambio de cabeceo desde la referencia (grados, positivo = se apopa)
     * @param hundim    hundimiento paralelo estimado (m)
     * @return {calado proa, calado popa, asiento (positivo = por popa), calado medio}
     */
    static double[] calados(double proa0, double popa0, double eslora, double fPopa, double dCabeceo, double hundim) {
        double t = Math.tan(Math.toRadians(dCabeceo));
        double popa = popa0 + hundim + fPopa * t;
        double proa = proa0 + hundim - (eslora - fPopa) * t;
        return new double[]{proa, popa, popa - proa, (proa + popa) / 2};
    }

    /** Cambio de cabeceo (grados) con el que la popa llegaría a un calado dado, con el hundimiento actual. */
    static double cabeceoParaPopa(double popaObjetivo, double popa0, double fPopa, double hundim) {
        if (fPopa <= 0) return Double.NaN;
        return grados(Math.atan((popaObjetivo - popa0 - hundim) / fPopa));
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
     * Proyección de los calados al terminar la carga, partiendo de los calados estimados ahora
     * y sumando el efecto de la carga que falta:
     *  - hundimiento paralelo = peso / (TPC · 100)
     *  - cambio de asiento (m, + por popa) = momento respecto a F / (MCTC · 100)
     * El momento de cada peso es w · (F_popa − x), con x = distancia del peso a las marcas de popa
     * (positivo si el peso está a popa de F, lo que apopa el barco).
     *
     * @return {calado proa, calado popa, asiento (+ por popa), calado medio}
     */
    static double[] proyectar(double proaAhora, double popaAhora, double eslora, double fPopa,
                              double pesoResto, double momentoResto, double tpc, double mctc) {
        double s = tpc > 0 ? pesoResto / (tpc * 100) : 0;
        double dt = mctc > 0 ? momentoResto / (mctc * 100) : 0;
        double popa = popaAhora + s + dt * fPopa / eslora;
        double proa = proaAhora + s - dt * (eslora - fPopa) / eslora;
        return new double[]{proa, popa, popa - proa, (proa + popa) / 2};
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
