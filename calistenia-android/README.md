# Calistenia (Android)

Plan de calistenia en casa para la tablet Blackview Active 10 Pro (Android 8.0+), pensado para
**nivel básico** e **IMC cercano a 30**: poco impacto en rodillas y espalda y progresión automática.
Sin anuncios, sin cuenta y sin internet.

## Instalar

Copia `Calistenia.apk` a la tablet, ábrelo y permite «Instalar apps desconocidas» cuando lo pida.

## Cómo funciona

- **Tres rutinas de cuerpo completo** que se alternan (A: empuje y piernas, B: tirón y cadera,
  C: cuerpo completo), 3 días por semana por defecto (lunes, miércoles y viernes).
- Cada entreno: **calentamiento** (3 min), ejercicios con **series, descansos cronometrados y pitidos**,
  y **estiramientos**. Unos 25–35 minutos.
- Semanas 1–2 con 2 series, desde la 3.ª con 3.
- Tras cada ejercicio valoras **Difícil / Bien / Fácil** y la app ajusta repeticiones o segundos.
  Al llegar a 15 repeticiones (o 60 s) pasa a la **siguiente variante**:
  - Empuje: pared → mesa → silla → rodillas → completas → pies elevados → diamante.
  - Piernas: sentadilla a silla → libre → con pausa → zancada → búlgara → a una pierna.
  - Tirón (sin barra al principio): remo con toalla → remo bajo mesa → … → dominadas.
  - Cadera, core y cardio de bajo impacto con sus propias escaleras.
- **Progreso:** IMC con barra de colores, registro de peso con gráfico y meta (IMC 24,9 por defecto),
  racha de semanas, minutos, calorías estimadas, niveles e historial.
- **Recordatorio** opcional los días de entreno.
- **Animaciones** de los 46 ejercicios (también calentamiento y estiramientos): una figura repite el
  movimiento en bucle durante el entreno, en la lista de la rutina y al tocar un ejercicio.
  Se generan con `herramientas/animaciones.py` (poses clave + cinemática inversa) en
  `app/src/main/assets/animaciones.json`. Vista previa: `herramientas/muestra.gif`.

> Consulta con tu médico antes de empezar si tienes tensión alta, problemas cardíacos o dolor articular.

## Compilar

```bash
cd calistenia-android
./gradlew assembleRelease   # → app/build/outputs/apk/release/app-release.apk
```
