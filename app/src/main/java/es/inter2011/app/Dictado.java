package es.inter2011.app;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;

/**
 * Dictar la crónica con el reconocimiento de voz del propio móvil: sin clave ni coste, y sin guardar el audio.
 * Android da por acabado lo que se dice en cuanto hay una pausa; aquí se vuelve a escuchar hasta que se toca Terminar.
 * Todo va en el hilo principal, como pide SpeechRecognizer.
 */
class Dictado implements RecognitionListener {
    interface Aviso { void di(String tipo, String texto); }

    // Rondas seguidas sin oír nada antes de cerrar el micrófono, y fallos seguidos antes de rendirse.
    private static final int CALLADO = 4, FALLOS = 3;
    private final Context ctx;
    private final Aviso aviso;
    private final Handler h = new Handler(Looper.getMainLooper());
    private SpeechRecognizer sr;
    private boolean activo, acabando;
    private int vacias, fallos;
    private String parcial = "";
    private final Runnable otra = this::escucha;
    private final Runnable yaEsta = this::acaba;

    Dictado(Context c, Aviso a) { ctx = c; aviso = a; }

    static boolean hay(Context c) { return SpeechRecognizer.isRecognitionAvailable(c); }

    void empieza() {
        if (activo) return;
        activo = true;
        acabando = false;
        vacias = fallos = 0;
        escucha();
    }

    /** Terminar: espera a lo último que se ha dicho. */
    void termina() {
        if (!activo || acabando) return;
        acabando = true;
        h.removeCallbacks(otra);
        if (sr != null) sr.stopListening();
        h.postDelayed(yaEsta, 2500);
    }

    /** Cierra el micrófono ya, por ejemplo al salir de la app. Lo que iba a medias no se pierde. */
    void corta() { if (activo) acaba(); }

    private void escucha() {
        if (!activo) return;
        parcial = "";
        if (sr == null) {
            sr = SpeechRecognizer.createSpeechRecognizer(ctx);
            sr.setRecognitionListener(this);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        // Puntos y comas, si el reconocedor del móvil sabe ponerlos.
        if (Build.VERSION.SDK_INT >= 33) i.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY);
        try { sr.startListening(i); } catch (RuntimeException e) { falla("voz"); }
    }

    private void suelta() {
        h.removeCallbacks(otra);
        h.removeCallbacks(yaEsta);
        if (sr != null) { sr.destroy(); sr = null; }
    }

    private void guardaParcial() {
        String t = parcial;
        parcial = "";
        if (!t.isEmpty()) aviso.di("texto", t);
    }

    private void acaba() {
        if (!activo) return;
        activo = false;
        suelta();
        guardaParcial();
        aviso.di("fin", "");
    }

    private void falla(String que) {
        if (!activo) return;
        activo = false;
        suelta();
        guardaParcial();
        aviso.di("error", que);
    }

    private void sigue(long ms) {
        if (acabando) { acaba(); return; }
        h.removeCallbacks(otra);
        h.postDelayed(otra, ms);
    }

    private static String primero(Bundle b) {
        ArrayList<String> l = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return l == null || l.isEmpty() || l.get(0) == null ? "" : l.get(0).trim();
    }

    @Override public void onResults(Bundle b) {
        if (!activo) return;
        String t = primero(b);
        if (!t.isEmpty()) parcial = t;
        vacias = parcial.isEmpty() ? vacias + 1 : 0;
        fallos = 0;
        guardaParcial();
        if (vacias >= CALLADO) acaba(); else sigue(50);
    }

    @Override public void onPartialResults(Bundle b) {
        if (!activo) return;
        String t = primero(b);
        if (t.isEmpty()) return;
        parcial = t;
        aviso.di("parcial", t);
    }

    @Override public void onError(int e) {
        if (!activo) return;
        boolean habia = !parcial.isEmpty();
        guardaParcial();
        if (acabando) { acaba(); return; }
        switch (e) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                vacias = habia ? 0 : vacias + 1;
                if (vacias >= CALLADO) acaba(); else sigue(150);
                return;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                falla("red");
                return;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                falla("permiso");
                return;
            case 12: // ERROR_LANGUAGE_NOT_SUPPORTED y ERROR_LANGUAGE_UNAVAILABLE (Android 12)
            case 13:
                falla("idioma");
                return;
            default: // ocupado, desconectado...: se empieza de cero con otro reconocedor
                if (++fallos >= FALLOS) { falla("voz"); return; }
                if (sr != null) { sr.destroy(); sr = null; }
                sigue(500);
        }
    }

    @Override public void onReadyForSpeech(Bundle b) { if (activo) aviso.di("oye", ""); }
    @Override public void onBeginningOfSpeech() { }
    @Override public void onRmsChanged(float v) { }
    @Override public void onBufferReceived(byte[] b) { }
    @Override public void onEndOfSpeech() { }
    @Override public void onEvent(int t, Bundle b) { }
}
