package uy.itrip.calistenia;

/**
 * Catálogo de ejercicios agrupados en familias con progresiones (de más fácil a más difícil).
 * Pensado para empezar en nivel básico, con poco impacto en rodillas y espalda.
 */
final class Ejercicios {
    private Ejercicios() {}

    /** Un ejercicio concreto. */
    static final class Ej {
        final String nombre, descripcion;
        final boolean tiempo;      // true: se mide en segundos; false: repeticiones
        final boolean porLado;     // repeticiones o tiempo por cada lado

        Ej(String nombre, boolean tiempo, boolean porLado, String descripcion) {
            this.nombre = nombre;
            this.tiempo = tiempo;
            this.porLado = porLado;
            this.descripcion = descripcion;
        }
    }

    /** Una familia de movimiento con su escalera de progresiones. */
    static final class Familia {
        final String id, nombre;
        final Ej[] niveles;

        Familia(String id, String nombre, Ej... niveles) {
            this.id = id;
            this.nombre = nombre;
            this.niveles = niveles;
        }
    }

    static Ej reps(String n, String d) { return new Ej(n, false, false, d); }
    static Ej repsLado(String n, String d) { return new Ej(n, false, true, d); }
    static Ej seg(String n, String d) { return new Ej(n, true, false, d); }

    static final Familia EMPUJE = new Familia("empuje", "Empuje (pecho, hombros, tríceps)",
            reps("Flexiones en pared", "De pie frente a la pared, manos a la altura del pecho y algo más abiertas que los hombros. "
                    + "Cuerpo recto como una tabla; baja el pecho hacia la pared y empuja. Codos a unos 45° del cuerpo."),
            reps("Flexiones inclinadas (mesa)", "Manos en el borde de una mesa o encimera firme. Cuerpo recto de cabeza a talones, "
                    + "glúteos apretados. Baja hasta que el pecho casi toque el borde y empuja."),
            reps("Flexiones inclinadas (silla o escalón)", "Igual que en la mesa pero con las manos más bajas (silla contra la pared, "
                    + "banco o escalón). Cuanto más bajo, más difícil."),
            reps("Flexiones de rodillas", "Apoyado en manos y rodillas, cadera alineada con hombros y rodillas (sin sacar el culo). "
                    + "Baja el pecho hasta casi el suelo y empuja."),
            reps("Flexiones completas", "Manos bajo los hombros, cuerpo recto, abdomen y glúteos firmes. Baja controlando (2 s) "
                    + "hasta casi tocar el suelo con el pecho y sube."),
            reps("Flexiones con pies elevados", "Pies sobre un escalón o silla baja, manos en el suelo. Mantén el cuerpo recto; "
                    + "trabaja más la parte alta del pecho y los hombros."),
            reps("Flexiones diamante", "Manos juntas formando un rombo bajo el pecho. Codos pegados al cuerpo al bajar. "
                    + "Mucho trabajo de tríceps."));

    static final Familia PIERNAS = new Familia("piernas", "Piernas (cuádriceps, glúteos)",
            reps("Sentadilla a silla", "De pie delante de una silla, pies al ancho de los hombros. Lleva la cadera atrás y "
                    + "siéntate suave sin dejarte caer; levántate empujando el suelo con todo el pie. Rodillas en la línea de los pies."),
            reps("Sentadilla libre", "Pies al ancho de hombros, puntas un poco hacia fuera. Baja como si te sentaras, pecho arriba, "
                    + "talones apoyados, hasta donde controles (ideal muslos paralelos al suelo)."),
            reps("Sentadilla con pausa", "Sentadilla libre quedándote 3 segundos abajo antes de subir. Sin rebotar."),
            repsLado("Zancada estática", "Un pie adelante y otro atrás (posición de zancada). Baja la rodilla de atrás hacia el suelo "
                    + "en vertical y sube. Haz todas las repeticiones de un lado y luego del otro."),
            repsLado("Sentadilla búlgara", "Empeine del pie de atrás sobre una silla o sofá. Baja con la pierna de delante, torso "
                    + "ligeramente inclinado, rodilla en la línea del pie."),
            repsLado("Sentadilla a una pierna a caja", "De pie sobre una pierna delante de una silla; baja controlando hasta sentarte "
                    + "y sube con la misma pierna. Apóyate en una pared si lo necesitas."));

    static final Familia TIRON = new Familia("tiron", "Tirón (espalda, bíceps)",
            reps("Remo con toalla en la puerta", "Pasa una toalla por el pomo de una puerta cerrada (que abra hacia ti y no se pueda "
                    + "abrir: hazlo del lado contrario a la apertura). Agarra los extremos, pies cerca de la puerta, inclínate atrás "
                    + "con brazos estirados y tira llevando el pecho hacia la puerta, juntando omóplatos."),
            reps("Remo invertido bajo mesa (rodillas dobladas)", "Túmbate bajo una mesa robusta, agarra el borde con las manos "
                    + "al ancho de hombros, rodillas dobladas y pies en el suelo. Tira del pecho hacia la mesa con el cuerpo recto. "
                    + "Comprueba antes que la mesa no vuelque."),
            reps("Remo invertido (piernas estiradas)", "Igual que el anterior pero con piernas estiradas y talones apoyados. "
                    + "Mantén cadera arriba, cuerpo como una tabla."),
            seg("Colgado activo en barra", "Cuélgate de una barra con agarre al ancho de hombros, hombros lejos de las orejas "
                    + "(escápulas activas). Si no aguantas, apoya un poco los pies."),
            reps("Dominadas negativas", "Sube a la barra con ayuda de una silla (barbilla por encima) y baja lo más lento posible "
                    + "(3–5 s) hasta brazos estirados."),
            reps("Dominadas", "Desde colgado con brazos estirados, tira hasta pasar la barbilla por encima de la barra, sin balanceo. "
                    + "Baja controlando."));

    static final Familia CADERA = new Familia("cadera", "Cadera (glúteos, isquios, lumbar)",
            reps("Puente de glúteo", "Tumbado boca arriba, rodillas dobladas y pies apoyados. Aprieta glúteos y eleva la cadera "
                    + "hasta alinear rodillas, cadera y hombros. Baja despacio."),
            reps("Puente de glúteo con pausa", "Como el puente normal pero aguantando 3 segundos arriba apretando glúteos."),
            repsLado("Puente a una pierna", "Puente apoyando un solo pie, la otra pierna estirada o doblada en el aire. "
                    + "Cadera nivelada, que no se caiga hacia un lado."),
            repsLado("Peso muerto a una pierna", "De pie sobre una pierna con la rodilla un poco flexionada. Inclina el tronco "
                    + "hacia delante con la espalda recta mientras la otra pierna se va atrás, y vuelve. Apóyate en la pared al principio."));

    static final Familia CORE = new Familia("core", "Abdomen y core",
            repsLado("Dead bug", "Boca arriba, brazos al techo y rodillas a 90°. Estira un brazo atrás y la pierna contraria "
                    + "hacia delante sin despegar la zona lumbar del suelo. Vuelve y cambia de lado."),
            seg("Plancha de rodillas", "Antebrazos en el suelo bajo los hombros, rodillas apoyadas. Cuerpo recto de cabeza a rodillas, "
                    + "abdomen y glúteos apretados. Respira normal."),
            seg("Plancha", "Antebrazos bajo los hombros y puntas de los pies. Cuerpo recto: ni cadera hundida ni culo arriba."),
            repsLado("Plancha con toque de hombro", "En plancha alta (manos), toca el hombro contrario con una mano sin que la "
                    + "cadera se balancee. Pies algo separados para tener más estabilidad."),
            reps("Elevación de piernas tumbado", "Boca arriba, manos bajo los glúteos. Sube las piernas casi rectas hasta la vertical "
                    + "y baja despacio sin que la zona lumbar se despegue del suelo."),
            seg("Hollow hold", "Boca arriba, zona lumbar pegada al suelo; levanta hombros y piernas estiradas formando una "
                    + "'banana'. Si cuesta, dobla las rodillas."));

    static final Familia CARDIO = new Familia("cardio", "Cardio de bajo impacto",
            seg("Marcha en el sitio con brazos", "Marcha elevando rodillas a ritmo vivo y moviendo los brazos. Sin saltos."),
            seg("Subir escalón", "Sube y baja un escalón alternando la pierna que empieza. Apoya todo el pie."),
            seg("Jumping jacks sin salto", "Abre una pierna al lado mientras subes los brazos por encima de la cabeza y vuelve; "
                    + "alterna lados a buen ritmo."),
            seg("Escaladores lentos", "En plancha alta con manos en un banco o en el suelo, lleva una rodilla hacia el pecho y "
                    + "alterna, controlando la cadera."),
            seg("Burpees sin salto", "Agáchate, apoya manos, lleva los pies atrás de uno en uno a plancha, vuelve de uno en uno "
                    + "y ponte de pie."),
            seg("Jumping jacks", "Saltos abriendo y cerrando piernas con los brazos arriba. Aterriza suave sobre la punta del pie."));

    static final Familia[] FAMILIAS = {EMPUJE, PIERNAS, TIRON, CADERA, CORE, CARDIO};

    static Familia familia(String id) {
        for (Familia f : FAMILIAS) if (f.id.equals(id)) return f;
        return EMPUJE;
    }

    /** Calentamiento articular (30 s cada uno). */
    static final Ej[] CALENTAMIENTO = {
            seg("Círculos de brazos", "Brazos estirados a los lados, haz círculos: 15 s hacia delante y 15 s hacia atrás."),
            seg("Círculos de cadera", "Manos en la cintura, dibuja círculos amplios con la cadera en ambos sentidos."),
            seg("Marcha elevando rodillas", "Marcha en el sitio subiendo las rodillas a la altura de la cadera."),
            seg("Sentadillas parciales", "Medias sentadillas suaves para calentar rodillas y cadera."),
            seg("Gato-vaca", "A cuatro patas, alterna arquear y redondear la espalda despacio, respirando."),
            seg("Rotaciones de tronco", "De pie, brazos cruzados en el pecho, gira el tronco a un lado y otro sin mover la cadera."),
    };

    /** Estiramientos de vuelta a la calma (30 s cada uno). */
    static final Ej[] ESTIRAMIENTOS = {
            seg("Pecho en el marco de la puerta", "Antebrazo apoyado en el marco a la altura del hombro; gira el cuerpo hacia fuera. 15 s por lado."),
            seg("Cuádriceps de pie", "Agarra un empeine y llévalo al glúteo, rodillas juntas. Apóyate en la pared. 15 s por lado."),
            seg("Isquiotibiales", "Talón en un escalón, pierna estirada; inclina el tronco con la espalda recta. 15 s por lado."),
            seg("Flexor de cadera", "Rodilla de atrás en el suelo (posición de caballero), empuja la cadera adelante. 15 s por lado."),
            seg("Postura del niño", "De rodillas, siéntate sobre los talones y estira los brazos hacia delante en el suelo. Respira hondo."),
    };
}
