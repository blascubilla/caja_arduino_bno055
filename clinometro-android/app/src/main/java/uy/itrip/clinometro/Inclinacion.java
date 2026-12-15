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

    /** Cabeceo con la tablet vertical: positivo = la parte de arriba de la pantalla se inclina hacia atrás (alejándose). */
    static double cabeceo(double sx, double sy, double sz) {
        return grados(Math.atan2(-sz, Math.hypot(sx, sy)));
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
