package uy.itrip.calistenia;

/** Las tres rutinas de cuerpo completo que se van alternando (A → B → C). */
final class Rutinas {
    private Rutinas() {}

    static final String[] NOMBRES = {"A · Empuje y piernas", "B · Tirón y cadera", "C · Cuerpo completo"};
    static final String[][] FAMILIAS = {
            {"empuje", "piernas", "core", "cardio"},
            {"tiron", "cadera", "empuje", "cardio"},
            {"piernas", "tiron", "cadera", "core", "cardio"},
    };

    /** Series por ejercicio según la semana del programa (empieza suave y sube). */
    static int series(String fam, int semana) {
        if (fam.equals("cardio")) return semana >= 5 ? 3 : 2;
        return semana <= 2 ? 2 : 3;
    }

    /** Descanso entre series, en segundos. */
    static int descanso(String fam) {
        return fam.equals("cardio") ? 45 : 60;
    }

    /** Duración aproximada en minutos (calentamiento y estiramientos incluidos). */
    static int minutos(Datos d, int tipo) {
        int seg = (Ejercicios.CALENTAMIENTO.length + Ejercicios.ESTIRAMIENTOS.length) * 30;
        int semana = d.semana();
        for (String f : FAMILIAS[tipo]) {
            Ejercicios.Ej e = d.ejercicio(f);
            int s = series(f, semana);
            int trabajo = e.tiempo ? d.objetivo(f) : d.objetivo(f) * 4; // ~4 s por repetición
            if (e.porLado) trabajo *= 2;
            seg += s * trabajo + (s - 1) * descanso(f) + 60;
        }
        return Math.round(seg / 60f);
    }
}
