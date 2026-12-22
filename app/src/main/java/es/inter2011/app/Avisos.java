package es.inter2011.app;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Calendar;
import org.json.JSONArray;
import org.json.JSONObject;

/** Avisos de gol con la app cerrada, sin servidor propio.
 *  A la hora de cada partido una alarma arranca Directo, que sigue conectado a Firebase mientras se juega.
 *  Entre partidos se mira cada rato si alguien ha empezado uno a mano o ha cambiado la hora. */
public class Avisos extends BroadcastReceiver {
    static final String NUBE = "https://inter-c03a6-default-rtdb.europe-west1.firebasedatabase.app/equipos/inter.json";
    static final String GOLES = "goles", DIRECTO = "directo";
    static final int ID_GOL = 1, ID_DIRECTO = 2;
    static volatile boolean appVisible = false;
    private static final Object CERROJO = new Object();

    @Override
    public void onReceive(Context c, Intent i) {
        final Context app = c.getApplicationContext();
        final PendingResult r = goAsync();
        new Thread(() -> {
            try { revisa(app); } finally { r.finish(); }
        }).start();
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("avisos", Context.MODE_PRIVATE); }
    static boolean activados(Context c) { return prefs(c).getBoolean("on", true); }
    static JSONObject leeObj(Context c, String k) { try { return new JSONObject(prefs(c).getString(k, "{}")); } catch (Exception e) { return new JSONObject(); } }
    static JSONArray calendario(Context c) { try { return new JSONArray(prefs(c).getString("cal", "[]")); } catch (Exception e) { return new JSONArray(); } }

    /** El partido que toca seguir según lo último que se sabe, salvo que se haya silenciado. */
    static Marcador.Partido partido(Context c) {
        Marcador.Partido p = Marcador.ahora(calendario(c), leeObj(c, "datos"), System.currentTimeMillis());
        return p == null || p.k.equals(prefs(c).getString("callado", "")) ? null : p;
    }

    /** Mira Firebase una vez, avisa de lo que haya, conecta Directo si se está jugando y deja puesta la siguiente alarma. */
    static void revisa(Context c) {
        if (!activados(c) || calendario(c).length() == 0) { apaga(c); return; }
        programa(c);
        try { llega(c, new JSONObject(baja())); } catch (Exception e) { /* sin conexión: vale lo último que se sabía */ }
        if (partido(c) != null) {
            // Si Android no deja arrancarlo, las alarmas siguen mirando cada 10 minutos y avisan con retraso.
            try { ContextCompat.startForegroundService(c, new Intent(c, Directo.class)); } catch (RuntimeException e) { }
        }
        programa(c);
    }

    private static String baja() throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(NUBE).openConnection();
        try {
            h.setConnectTimeout(4000);
            h.setReadTimeout(4000);
            if (h.getResponseCode() != 200) throw new java.io.IOException("HTTP " + h.getResponseCode());
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            try (InputStream in = h.getInputStream()) { for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n); }
            String s = o.toString("UTF-8");
            return s.trim().equals("null") ? "{}" : s;
        } finally { h.disconnect(); }
    }

    /** Datos nuevos de Firebase: se guardan y se avisa de los goles que falten por avisar. */
    static void llega(Context c, JSONObject datos) throws Exception {
        synchronized (CERROJO) {
            SharedPreferences p = prefs(c);
            JSONObject util = new JSONObject();
            for (String k : new String[]{"horas", "partidos"}) if (datos.has(k)) util.put(k, datos.get(k));
            final boolean suena = p.getBoolean("on", true);
            final String callado = p.getString("callado", "");
            // con la app delante ya se ve el marcador: solo se avisa de lo que acaba de pasar
            long edad = appVisible ? 5 * Marcador.MIN : Marcador.DURA;
            JSONObject vistos = Marcador.procesa(leeObj(c, "vistos"), datos, p.getString("movil", ""), System.currentTimeMillis(), edad, new Marcador.Salida() {
                @Override public void gol(String k, String id, String titulo, String texto, boolean calladito) {
                    if (suena && !k.equals(callado)) avisaGol(c, id, titulo, texto, calladito);
                }
                @Override public void quita(String id) { NotificationManagerCompat.from(c).cancel(id, ID_GOL); }
            });
            p.edit().putString("datos", util.toString()).putString("vistos", vistos.toString()).commit();
        }
    }

    private static PendingIntent alarma(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Avisos.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void programa(Context c) {
        long ya = System.currentTimeMillis(), sig = Marcador.siguiente(calendario(c), leeObj(c, "datos"), ya), cuando;
        if (partido(c) != null) cuando = ya + 10 * Marcador.MIN;
        else {
            cuando = ya + (sig > 0 && sig - ya < 12 * 60 * Marcador.MIN ? 15 : 30) * Marcador.MIN;
            Calendar d = Calendar.getInstance();
            d.setTimeInMillis(cuando);
            if (d.get(Calendar.HOUR_OF_DAY) < 9) { d.set(Calendar.HOUR_OF_DAY, 9); d.set(Calendar.MINUTE, 0); cuando = d.getTimeInMillis(); }
        }
        if (sig > ya) cuando = Math.min(cuando, sig);
        AlarmManager am = c.getSystemService(AlarmManager.class);
        // La exacta, además de llegar puntual, es la que permite conectarse con la app cerrada (Android 12 y posteriores).
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando, alarma(c));
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando, alarma(c));
    }

    static void apaga(Context c) {
        c.getSystemService(AlarmManager.class).cancel(alarma(c));
        c.stopService(new Intent(c, Directo.class));
    }

    /* ---------- notificaciones ---------- */
    static void canales(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel g = new NotificationChannel(GOLES, "Goles", NotificationManager.IMPORTANCE_HIGH);
        g.setDescription("Suena cuando alguien apunta un gol");
        nm.createNotificationChannel(g);
        NotificationChannel d = new NotificationChannel(DIRECTO, "Partido en directo", NotificationManager.IMPORTANCE_LOW);
        d.setDescription("Aviso fijo con el marcador mientras se juega, sin sonido");
        d.setShowBadge(false);
        nm.createNotificationChannel(d);
    }

    static boolean permiso(Context c) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        if (!NotificationManagerCompat.from(c).areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT < 26) return true;
        NotificationChannel g = c.getSystemService(NotificationManager.class).getNotificationChannel(GOLES);
        return g == null || g.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    private static PendingIntent abrir(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
    }

    private static void avisaGol(Context c, String id, String titulo, String texto, boolean callado) {
        if (!permiso(c)) return;
        canales(c);
        NotificationManagerCompat.from(c).notify(id, ID_GOL, new NotificationCompat.Builder(c, GOLES)
                .setSmallIcon(R.drawable.ic_aviso).setColor(0xFF1f8a4c)
                .setContentTitle(titulo).setContentText(texto)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(texto))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setDefaults(NotificationCompat.DEFAULT_ALL)
                .setCategory(NotificationCompat.CATEGORY_EVENT).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setGroup("gol-" + id) // cada gol suelto: si no, Android lo junta con el aviso fijo y no se lee entero
                .setSilent(callado).setAutoCancel(true).setContentIntent(abrir(c)).build());
    }

    static Notification fija(Context c, Marcador.Partido p) {
        canales(c);
        String t = "Partido en directo", x = "Conectando…";
        if (p != null) {
            t = p.estado.equals("espera") ? "Inter - " + p.rival : "Inter " + p.gl + "-" + p.gv + " " + p.rival;
            x = p.estado.equals("espera") ? "Está a punto de empezar" : p.estado.equals("des") ? "Descanso" : p.estado.equals("fin") ? "Final" : "Partido en directo";
        }
        PendingIntent calla = PendingIntent.getService(c, 1, new Intent(c, Directo.class).setAction(Directo.CALLA), PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(c, DIRECTO)
                .setSmallIcon(R.drawable.ic_aviso).setColor(0xFF1f8a4c)
                .setContentTitle(t).setContentText(x)
                .setPriority(NotificationCompat.PRIORITY_LOW).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setGroup(DIRECTO).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(abrir(c)).addAction(0, "No avisar de este partido", calla).build();
    }
}
