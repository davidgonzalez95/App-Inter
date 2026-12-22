package es.inter2011.app;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Qué partido se juega y de qué goles hay que avisar. Sin nada de Android, para poder probarlo aparte.
 *  Sigue las mismas reglas que vivo(), horaK() y tocado() en index.html. */
final class Marcador {
    static final long MIN = 60000L, DURA = 120 * MIN;
    static final long ANTES = 5 * MIN;      // se conecta un poco antes de la hora
    static final long DESPUES = 5 * MIN;    // y sigue un poco tras el final, por si alguien lo deshace
    static final long CORRIGE = 90000L;     // deshacer un gol y volver a apuntarlo en este rato es corregirlo

    interface Salida {
        void gol(String k, String id, String titulo, String texto, boolean callado);
        void quita(String id);
    }

    static final class Partido {
        String k, rival;
        int gl, gv;
        String estado;                      // espera | juego | des | fin
    }

    private Marcador() { }

    static JSONObject obj(JSONObject o, String k) {
        JSONObject x = o == null ? null : o.optJSONObject(k);
        return x == null ? new JSONObject() : x;
    }

    /** Firebase devuelve las listas como array o como objeto, según los huecos que tengan. */
    static List<JSONObject> lista(Object v) {
        List<JSONObject> l = new ArrayList<>();
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) l.add(a.optJSONObject(i));
        } else if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            for (Iterator<String> it = o.keys(); it.hasNext(); ) { JSONObject x = o.optJSONObject(it.next()); if (x != null) l.add(x); }
        }
        return l;
    }

    /** Un cambio que manda Firebase: v en la ruta; null borra. Devuelve la raíz. */
    static JSONObject pon(JSONObject raiz, String ruta, Object v) throws JSONException {
        List<String> ks = new ArrayList<>();
        for (String s : ruta.split("/")) if (!s.isEmpty()) ks.add(s);
        if (ks.isEmpty()) return v instanceof JSONObject ? (JSONObject) v : new JSONObject();
        JSONObject x = raiz;
        for (int i = 0; i < ks.size() - 1; i++) {
            Object h = x.opt(ks.get(i));
            if (h instanceof JSONArray) {
                JSONObject o = new JSONObject();
                JSONArray a = (JSONArray) h;
                for (int j = 0; j < a.length(); j++) if (!a.isNull(j)) o.put(String.valueOf(j), a.get(j));
                h = o;
            } else if (!(h instanceof JSONObject)) h = new JSONObject();
            x.put(ks.get(i), h);
            x = (JSONObject) h;
        }
        String u = ks.get(ks.size() - 1);
        if (v == null || v == JSONObject.NULL) x.remove(u); else x.put(u, v);
        return raiz;
    }

    private static boolean tocado(JSONObject l) {
        if (l == null) return false;
        String e = l.optString("estado", "previa");
        return !e.equals("previa") && (lista(l.opt("ev")).size() > 1 || !e.equals("1T"));
    }

    static long hora(JSONObject m, JSONObject datos, long ahora) {
        String k = m.optString("k");
        JSONObject h = obj(obj(datos, "horas"), k);
        long t = h.optLong("t", 0);
        if (t == 0) return m.optLong("t");
        boolean olvidado = h.optInt("man") != 0 && obj(datos, "partidos").optJSONObject(k) == null && ahora >= t + DURA;
        return olvidado ? m.optLong("t") : t;
    }

    /** El partido que hay que seguir ahora, o null. */
    static Partido ahora(JSONArray cal, JSONObject datos, long ahora) {
        for (JSONObject m : lista(cal)) {
            String k = m.optString("k");
            if (obj(obj(datos, "horas"), k).optInt("ap") != 0) continue;
            long t = hora(m, datos, ahora);
            JSONObject l = obj(datos, "partidos").optJSONObject(k);
            Partido p = new Partido();
            p.k = k;
            p.rival = m.optString("r");
            if (tocado(l)) {
                p.gl = l.optInt("gl");
                p.gv = l.optInt("gv");
                String e = l.optString("estado");
                if (e.equals("fin")) {
                    long fin = 0;
                    for (JSONObject x : lista(l.opt("ev"))) if (x.optString("id").equals("fin")) fin = x.optLong("at");
                    if (ahora >= fin + DESPUES) continue;
                    p.estado = "fin";
                } else {
                    if (ahora >= l.optLong("hasta", t + DURA)) continue;
                    p.estado = e.equals("des") ? "des" : "juego";
                }
                return p;
            }
            if (ahora < t - ANTES || ahora >= t + DURA) continue;
            p.estado = ahora < t ? "espera" : "juego";
            return p;
        }
        return null;
    }

    /** Cuándo hay que conectarse al siguiente partido; 0 si no quedan. */
    static long siguiente(JSONArray cal, JSONObject datos, long ahora) {
        long s = 0;
        for (JSONObject m : lista(cal)) {
            if (obj(obj(datos, "horas"), m.optString("k")).optInt("ap") != 0) continue;
            long t = hora(m, datos, ahora) - ANTES + MIN;
            if (t > ahora && (s == 0 || t < s)) s = t;
        }
        return s;
    }

    private static boolean esGol(JSONObject e) {
        String t = e.optString("t");
        return (t.equals("gol") || t.equals("golr")) && !e.optString("id").isEmpty();
    }

    /** Compara lo que hay en Firebase con los goles ya vistos y avisa de los nuevos que ha apuntado otro móvil.
     *  edad: de goles más viejos que esto no se avisa. Devuelve los vistos, para guardarlos. */
    static JSONObject procesa(JSONObject vistos, JSONObject datos, String movil, long ahora, long edad, Salida s) throws JSONException {
        JSONObject ps = obj(datos, "partidos"), nuevo = new JSONObject();
        Set<String> claves = new HashSet<>();
        for (Iterator<String> it = ps.keys(); it.hasNext(); ) claves.add(it.next());
        for (Iterator<String> it = vistos.keys(); it.hasNext(); ) claves.add(it.next());
        for (String k : claves) {
            JSONObject l = obj(ps, k), antes = obj(vistos, k), v = new JSONObject();
            JSONObject idsAntes = obj(antes, "g"), ids = new JSONObject();
            List<JSONObject> goles = new ArrayList<>(), nuevos = new ArrayList<>();
            for (JSONObject e : lista(l.opt("ev"))) if (esGol(e)) goles.add(e);
            for (JSONObject e : goles) {
                ids.put(e.optString("id"), e.optString("t"));
                if (!idsAntes.has(e.optString("id"))) nuevos.add(e);
            }
            // goles que ya no están: se retira su aviso y se recuerda un rato, por si es una corrección
            JSONArray quit = new JSONArray();
            for (JSONObject q : lista(antes.opt("q"))) if (ahora - q.optLong("at") < CORRIGE) quit.put(q);
            for (Iterator<String> it = idsAntes.keys(); it.hasNext(); ) {
                String id = it.next();
                if (ids.has(id)) continue;
                s.quita(id);
                quit.put(new JSONObject().put("t", idsAntes.optString(id)).put("at", ahora));
            }
            JSONObject ultimo = null;
            for (JSONObject e : nuevos) {
                boolean corregido = false;
                for (int i = 0; i < quit.length() && !corregido; i++)
                    if (quit.getJSONObject(i).optString("t").equals(e.optString("t"))) { quit = sin(quit, i); corregido = true; }
                String dev = e.optString("dev");
                if (e.isNull("m") || dev.isEmpty() || dev.equals(movil) || ahora - e.optLong("at") > edad) continue;
                if (corregido) avisa(s, k, e, l, datos, true); else ultimo = e;
            }
            // si se han juntado varios (sin cobertura, por ejemplo) suena solo el último, que ya lleva el marcador
            if (ultimo != null) avisa(s, k, ultimo, l, datos, false);
            if (ids.length() > 0) v.put("g", ids);
            if (quit.length() > 0) v.put("q", quit);
            if (v.length() > 0) nuevo.put(k, v);
        }
        return nuevo;
    }

    private static JSONArray sin(JSONArray a, int i) throws JSONException {
        JSONArray b = new JSONArray();
        for (int j = 0; j < a.length(); j++) if (j != i) b.put(a.get(j));
        return b;
    }

    private static void avisa(Salida s, String k, JSONObject e, JSONObject l, JSONObject datos, boolean callado) {
        boolean nuestro = e.optString("t").equals("gol");
        String rival = l.optString("rival", "Rival"), quien = nuestro ? nombre(e.optInt("n"), l, datos) : "", asis = nuestro ? nombre(e.optInt("as"), l, datos) : "";
        String tanteo = e.isNull("s") ? l.optInt("gl") + "-" + l.optInt("gv") : e.optString("s");
        s.gol(k, e.optString("id"), nuestro ? "¡GOL DEL INTER!" : "Gol de " + rival,
                (quien.isEmpty() ? "" : quien + " ") + e.optInt("m") + "' · Inter " + tanteo + " " + rival + (asis.isEmpty() ? "" : " · Asist. " + asis), callado);
    }

    private static String nombre(int n, JSONObject l, JSONObject datos) {
        if (n == 0) return "";
        Object nom = l.opt("nom");
        if (nom instanceof JSONObject && !((JSONObject) nom).optString("" + n).isEmpty()) return ((JSONObject) nom).optString("" + n);
        if (nom instanceof JSONArray && !((JSONArray) nom).isNull(n)) return ((JSONArray) nom).optString(n);
        JSONArray p = datos.optJSONArray("plantilla");
        for (int i = 0; p != null && i < p.length(); i++) {
            JSONArray j = p.optJSONArray(i);
            if (j != null && j.optInt(0) == n) return j.optString(1);
        }
        return "";
    }
}
