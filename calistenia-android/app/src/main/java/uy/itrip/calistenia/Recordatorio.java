package uy.itrip.calistenia;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import java.util.Calendar;

/** Aviso a la hora elegida los días de entreno (si aún no se ha entrenado ese día). */
public class Recordatorio extends BroadcastReceiver {
    private static final String CANAL = "recordatorio";

    static void programar(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, Recordatorio.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Datos d = new Datos(c);
        am.cancel(pi);
        if (!d.recordatorio()) return;
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, d.horaRecordatorio());
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_MONTH, 1);
        // Alarma inexacta (unos minutos de margen) para no necesitar permiso de alarmas exactas.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        Datos d = new Datos(c);
        Calendar hoy = Calendar.getInstance();
        if (d.configurado() && d.diaDeEntreno(hoy) && !d.entrenadoHoy()
                && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(new NotificationChannel(CANAL, "Recordatorio de entreno",
                        NotificationManager.IMPORTANCE_DEFAULT));
                PendingIntent abrir = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE);
                int tipo = d.siguienteTipo();
                nm.notify(1, new Notification.Builder(c, CANAL)
                        .setSmallIcon(R.drawable.ic_notif)
                        .setContentTitle("Hoy toca entrenar 💪")
                        .setContentText(Rutinas.NOMBRES[tipo] + " · ≈ " + Rutinas.minutos(d, tipo) + " min")
                        .setContentIntent(abrir)
                        .setAutoCancel(true)
                        .build());
            }
        }
        programar(c);
    }

    /** Reprograma el aviso tras reiniciar la tablet o actualizar la app. */
    public static class Arranque extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) programar(c);
        }
    }
}
