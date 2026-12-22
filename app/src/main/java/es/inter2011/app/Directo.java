package es.inter2011.app;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.ServiceCompat;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Mientras se juega: conexión abierta con Firebase, que manda cada gol al momento, y un aviso fijo con el marcador. */
public class Directo extends Service {
    static final String CALLA = "calla";
    private final Handler principal = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock despierto;
    private volatile Thread hilo;
    private volatile HttpURLConnection con;
    private int ultimo;
    private String pintado = "";

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        ultimo = id;
        Marcador.Partido p = Avisos.partido(this);
        try {
            ServiceCompat.startForeground(this, Avisos.ID_DIRECTO, Avisos.fija(this, p),
                    Build.VERSION.SDK_INT >= 34 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE : 0);
        } catch (RuntimeException e) { stopSelf(); return START_NOT_STICKY; }
        if (i != null && CALLA.equals(i.getAction())) {
            if (p != null) Avisos.prefs(this).edit().putString("callado", p.k).commit();
            p = null;
            corta();
        }
        if (p == null || !Avisos.activados(this)) { termina(); return START_NOT_STICKY; }
        if (hilo == null) {
            if (despierto == null) {
                despierto = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "inter:directo");
                despierto.setReferenceCounted(false);
            }
            despierto.acquire(3 * 60 * Marcador.MIN);
            hilo = new Thread(this::sigue, "directo");
            hilo.start();
        }
        return START_STICKY;
    }

    private void sigue() {
        final Thread yo = Thread.currentThread();
        int fallos = 0;
        while (hilo == yo) {
            try {
                HttpURLConnection h = con = (HttpURLConnection) new URL(Avisos.NUBE).openConnection();
                h.setRequestProperty("Accept", "text/event-stream");
                h.setRequestProperty("Accept-Encoding", "identity");
                h.setConnectTimeout(10000);
                h.setReadTimeout(75000);        // Firebase da señales cada 30 s: si calla, la conexión está muerta
                if (h.getResponseCode() != 200) throw new java.io.IOException("HTTP " + h.getResponseCode());
                BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"));
                JSONObject datos = new JSONObject();
                String ev = "", l;
                while (hilo == yo && (l = r.readLine()) != null) {
                    if (l.startsWith("event:")) ev = l.substring(6).trim();
                    else if (l.startsWith("data:")) {
                        if (ev.equals("put") || ev.equals("patch")) { datos = aplica(datos, ev, l.substring(5).trim()); Avisos.llega(this, datos); }
                        else if (ev.equals("cancel") || ev.equals("auth_revoked")) break;
                        fallos = 0;
                        if (!pinta()) return;
                    }
                }
            } catch (Exception e) { /* sin cobertura: se vuelve a intentar */ }
            finally { if (con != null) con.disconnect(); }
            if (hilo != yo || !pinta()) return;
            try { Thread.sleep(Math.min(30000, 2000L << Math.min(4, fallos++))); } catch (InterruptedException e) { return; }
        }
    }

    static JSONObject aplica(JSONObject datos, String ev, String texto) throws Exception {
        JSONObject d = (JSONObject) new JSONTokener(texto).nextValue();
        String ruta = d.optString("path", "/");
        Object v = d.opt("data");
        if (ev.equals("put")) return Marcador.pon(datos, ruta, v);
        if (v instanceof JSONObject)
            for (java.util.Iterator<String> it = ((JSONObject) v).keys(); it.hasNext(); ) { String k = it.next(); datos = Marcador.pon(datos, ruta + "/" + k, ((JSONObject) v).get(k)); }
        return datos;
    }

    /** Pone al día el aviso fijo. Devuelve false, y lo quita todo, si ya no hay partido que seguir. */
    private boolean pinta() {
        Marcador.Partido p = Avisos.partido(this);
        if (p == null) { hilo = null; principal.post(this::termina); return false; }
        String s = p.k + p.estado + p.gl + "-" + p.gv;
        if (!s.equals(pintado) && Avisos.permiso(this)) { pintado = s; NotificationManagerCompat.from(this).notify(Avisos.ID_DIRECTO, Avisos.fija(this, p)); }
        return true;
    }

    private void termina() {
        // entre medias ha podido empezar otro partido
        if (hilo != null) return;
        if (Avisos.activados(this)) Avisos.programa(this);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelfResult(ultimo);
    }

    private void corta() {
        Thread t = hilo;
        hilo = null;
        if (t != null) t.interrupt();
        final HttpURLConnection h = con;
        if (h != null) new Thread(h::disconnect).start();
    }

    @Override
    public void onDestroy() {
        corta();
        if (despierto != null && despierto.isHeld()) despierto.release();
        super.onDestroy();
    }
}
