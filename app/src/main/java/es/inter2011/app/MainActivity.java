package es.inter2011.app;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.graphics.drawable.ColorDrawable;
import android.content.SharedPreferences;
import android.os.Build;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.appcompat.app.AppCompatActivity;
import androidx.webkit.WebViewAssetLoader;
import java.io.IOException;
import java.io.OutputStream;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {
    // Huella del móvil (o el PIN/patrón si la huella falla), igual que en la app de Finanzas.
    private static final int TIPOS = BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private WebView web;
    // Franja detrás de la barra de estado: cambia de color con la apariencia elegida en la web.
    private View arriba;
    // Elegir una foto del móvil para un partido: la web espera la respuesta aunque no se elija ninguna.
    private ValueCallback<Uri[]> fotoPendiente;
    private final ActivityResultLauncher<String> eligeFoto = registerForActivityResult(new ActivityResultContracts.GetContent(), u -> respondeFoto(u));
    private void respondeFoto(Uri u) {
        ValueCallback<Uri[]> cb = fotoPendiente;
        fotoPendiente = null;
        if (cb != null) cb.onReceiveValue(u == null ? null : new Uri[]{u});
    }
    // Descargar una foto antes de Android 10: sin permisos, hay que preguntar dónde guardarla.
    private volatile byte[] fotoQueGuardar;
    private final ActivityResultLauncher<String> dondeGuardar = registerForActivityResult(new ActivityResultContracts.CreateDocument("image/jpeg"), u -> {
        byte[] b = fotoQueGuardar;
        fotoQueGuardar = null;
        boolean ok = false;
        if (u != null && b != null) try { escribe(u, b); ok = true; } catch (IOException | RuntimeException e) { }
        web.evaluateJavascript("window.fotoGuardada&&window.fotoGuardada(" + ok + ")", null);
    });
    // El Excel de Estadísticas: igual que las fotos, pero en Descargas. excelUri es el último guardado, para abrirlo o compartirlo.
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private volatile byte[] excelQueGuardar;
    private volatile Uri excelUri;
    private final ActivityResultLauncher<String> dondeExcel = registerForActivityResult(new ActivityResultContracts.CreateDocument(XLSX), u -> {
        byte[] b = excelQueGuardar;
        excelQueGuardar = null;
        boolean ok = false;
        if (u != null && b != null) try { escribe(u, b); excelUri = u; ok = true; } catch (IOException | RuntimeException e) { }
        web.evaluateJavascript("window.excelGuardado&&window.excelGuardado(" + ok + ")", null);
    });
    private void escribe(Uri u, byte[] b) throws IOException {
        try (OutputStream o = getContentResolver().openOutputStream(u)) {
            if (o == null) throw new IOException("sin salida");
            o.write(b);
        }
    }
    // Dictar la crónica. El permiso del micrófono se pide la primera vez que se toca el botón.
    private Dictado dictado;
    private final ActivityResultLauncher<String> pideMicro = registerForActivityResult(new ActivityResultContracts.RequestPermission(), si -> {
        if (si) dictado().empieza(); else diDictado("error", "permiso");
    });
    private Dictado dictado() {
        if (dictado == null) dictado = new Dictado(this, this::diDictado);
        return dictado;
    }
    private void diDictado(String tipo, String texto) {
        web.evaluateJavascript("window.dictado&&window.dictado(" + JSONObject.quote(tipo) + "," + JSONObject.quote(texto) + ")", null);
    }
    // Se está escribiendo en un panel: entonces la web se encoge para que el teclado no lo tape.
    private volatile boolean escribiendo;
    // Color liso de la entrada de cada tema: se usa desde el primer instante para que no salga otro color antes de la animación.
    static int fondoTema(String k) {
        if ("cielo".equals(k)) return 0xFF19487f;
        if ("amarillo".equals(k)) return 0xFFfcce00;
        if ("verde".equals(k)) return 0xFF175b32;
        if ("blanco".equals(k)) return 0xFFFFFFFF;
        return 0xFF4c0a17;
    }
    static int splashTema(String k) {
        if ("cielo".equals(k)) return R.style.Splash_Cielo;
        if ("amarillo".equals(k)) return R.style.Splash_Amarillo;
        if ("verde".equals(k)) return R.style.Splash_Verde;
        if ("blanco".equals(k)) return R.style.Splash_Blanco;
        return R.style.AppTheme;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final String tema = getSharedPreferences("inter", MODE_PRIVATE).getString("tema", "");
        final int fondo = fondoTema(tema);
        final boolean claro = "amarillo".equals(tema) || "blanco".equals(tema);
        getWindow().setBackgroundDrawable(new ColorDrawable(fondo));
        prepararAvisos();
        prepararClic();
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
        web = new WebView(this);
        web.setBackgroundColor(fondo);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setTextZoom(100);
        if (android.os.Build.VERSION.SDK_INT >= 33) s.setAlgorithmicDarkeningAllowed(false);
        if (android.os.Build.VERSION.SDK_INT >= 29) web.setForceDarkAllowed(false);
        web.clearCache(true);
        web.addJavascriptInterface(new Huella(), "HuellaNativa");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) return false;
                startActivity(new Intent(Intent.ACTION_VIEW, u));
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                respondeFoto(null);
                fotoPendiente = cb;
                try { eligeFoto.launch("image/*"); } catch (RuntimeException e) { respondeFoto(null); }
                return true;
            }
        });
        // La app no se mete debajo de la barra de estado ni de la de navegación.
        final FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(fondo);
        arriba = new View(this);
        arriba.setBackgroundColor(fondo);
        raiz.addView(arriba, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        raiz.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        getWindow().getDecorView(); // en Android 11 y 12, sin esto la línea siguiente cierra la app al abrirla
        new WindowInsetsControllerCompat(getWindow(), raiz).setAppearanceLightStatusBars(claro);
        new WindowInsetsControllerCompat(getWindow(), raiz).setAppearanceLightNavigationBars(claro);
        getWindow().setNavigationBarColor(fondo);
        ViewCompat.setOnApplyWindowInsetsListener(raiz, (v, ins) -> {
            Insets b = ins.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) web.getLayoutParams();
            int teclado = escribiendo ? ins.getInsets(WindowInsetsCompat.Type.ime()).bottom : 0;
            lp.setMargins(b.left, b.top, b.right, Math.max(b.bottom, teclado));
            web.setLayoutParams(lp);
            arriba.getLayoutParams().height = b.top;
            arriba.requestLayout();
            return WindowInsetsCompat.CONSUMED;
        });
        setContentView(raiz);
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    private void resultado(boolean ok, String error) {
        String js = "window.huellaResultado&&window.huellaResultado(" + ok + "," + JSONObject.quote(error == null ? "" : error) + ")";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    // Clic de la entrada (el mismo sonido que la app de Finanzas), precargado para que suene a tiempo.
    private SoundPool sonidos;
    private int clicId, campanaId;
    private volatile boolean clicListo, campanaListo;
    private void prepararClic() {
        sonidos = new SoundPool.Builder().setMaxStreams(6).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        sonidos.setOnLoadCompleteListener((sp, id, estado) -> {
            if (estado != 0) return;
            if (id == clicId) clicListo = true; else if (id == campanaId) campanaListo = true;
        });
        clicId = sonidos.load(this, R.raw.clic, 1);
        // Sonido de la entrada: el de abrir la app Memo (clic de campana).
        campanaId = sonidos.load(this, R.raw.campana, 1);
    }

    // Android apaga la salida de audio cuando no suena nada y el primer sonido se pierde (igual que en Finanzas):
    // mientras dura la entrada se reproduce silencio para tenerla encendida.
    private AudioTrack silencio;
    private synchronized void despertarAudio() {
        if (silencio != null) return;
        try {
            int hz = 44100, muestras = hz * 4;
            AudioTrack tr = new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(hz).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(muestras * 2).build();
            tr.write(new short[muestras], 0, muestras);
            tr.play();
            silencio = tr;
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                synchronized (MainActivity.this) { tr.release(); if (silencio == tr) silencio = null; }
            }, 4200);
        } catch (Exception e) { }
    }

    private class Huella {
                @JavascriptInterface
        public void preparar() { despertarAudio(); }
        // Tic de la ruleta: el mismo clic, más flojo y algo más agudo, cada vez que la lengüeta pasa un clavo.
        @JavascriptInterface
        public void tic() {
            if (sonidos != null && clicListo) sonidos.play(clicId, 0.55f, 0.55f, 1, 0, 1.35f);
        }
        // Entrada: el clic de campana de la app Memo, con el volumen multimedia.
        @JavascriptInterface
        public void clic() {
            despertarAudio();
            if (sonidos != null && campanaListo) sonidos.play(campanaId, 1f, 1f, 1, 0, 1f);
            else if (sonidos != null && clicListo) sonidos.play(clicId, 1f, 1f, 1, 0, 1f);
        }
        private boolean reintentado = false;
        @JavascriptInterface
        public boolean disponible() {
            return BiometricManager.from(MainActivity.this).canAuthenticate(TIPOS) == BiometricManager.BIOMETRIC_SUCCESS;
        }

        @JavascriptInterface
        public void verificar() {
            runOnUiThread(() -> {
                BiometricPrompt p = new BiometricPrompt(MainActivity.this, ContextCompat.getMainExecutor(MainActivity.this),
                        new BiometricPrompt.AuthenticationCallback() {
                            @Override
                            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                                resultado(true, null);
                            }
                            @Override
                            public void onAuthenticationError(int code, @NonNull CharSequence msg) {
                                // Android a veces cancela el primer aviso al arrancar: se repite solo una vez
                                if (code == BiometricPrompt.ERROR_CANCELED && !reintentado) {
                                    reintentado = true;
                                    web.postDelayed(() -> verificar(), 600);
                                    return;
                                }
                                resultado(false, msg.toString());
                            }
                        });
                BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                        .setTitle("Inter")
                        .setSubtitle("Usa tu huella para entrar")
                        .setAllowedAuthenticators(TIPOS)
                        .build();
                p.authenticate(info);
            });
        }

        // Avisos de gol (Avisos y Directo). La web pasa el calendario y qué móvil es este, para no avisarle de sus propios goles.
        @JavascriptInterface
        public void partidos(String cal, String movil) {
            Avisos.prefs(MainActivity.this).edit().putString("cal", cal).putString("movil", movil).commit();
            revisa();
        }
        // Ha cambiado algo en un partido: por si hay que conectarse ya o cambiar la alarma.
        @JavascriptInterface
        public void revisa() {
            final Context c = getApplicationContext();
            new Thread(() -> Avisos.revisa(c)).start();
        }
        @JavascriptInterface
        public String avisosEstado() {
            boolean bateria = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
            return "{\"on\":" + Avisos.activados(MainActivity.this) + ",\"permiso\":" + Avisos.permiso(MainActivity.this) + ",\"bateria\":" + bateria + "}";
        }
        @JavascriptInterface
        public void avisosPon(boolean on) {
            Avisos.prefs(MainActivity.this).edit().putBoolean("on", on).remove("callado").commit();
            revisa();
        }
        @JavascriptInterface
        public void avisosPermiso() {
            abreAjuste(Build.VERSION.SDK_INT >= 26
                    ? new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                    : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
        @JavascriptInterface
        public void avisosBateria() {
            abreAjuste(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        }
        private void abreAjuste(Intent i) {
            runOnUiThread(() -> { try { startActivity(i); } catch (RuntimeException e) { } });
        }

        // La web avisa del tema elegido: se guarda para pintar con su color la próxima apertura (también la pantalla de arranque de Android 13+).
        @JavascriptInterface
        public void tema(String k) {
            final String key = k == null ? "" : k;
            getSharedPreferences("inter", MODE_PRIVATE).edit().putString("tema", key).apply();
            runOnUiThread(() -> {
                int c = fondoTema(key);
                getWindow().setBackgroundDrawable(new ColorDrawable(c));
                getWindow().setNavigationBarColor(c);
                if (Build.VERSION.SDK_INT >= 33) {
                    try { getSplashScreen().setSplashScreenTheme(splashTema(key)); } catch (Exception e) { }
                }
            });
        }

        // Guarda una foto de un partido en la galería, carpeta Inter. Devuelve ok, error o pide (se contesta después, en fotoGuardada).
        @JavascriptInterface
        public String guardaFoto(String b64, String nombre) {
            Uri u = null;
            try {
                byte[] b = Base64.decode(b64, Base64.DEFAULT);
                if (Build.VERSION.SDK_INT < 29) {
                    fotoQueGuardar = b;
                    runOnUiThread(() -> {
                        try { dondeGuardar.launch(nombre); } catch (RuntimeException e) { web.evaluateJavascript("window.fotoGuardada&&window.fotoGuardada(false)", null); }
                    });
                    return "pide";
                }
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, nombre);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Inter");
                v.put(MediaStore.Images.Media.IS_PENDING, 1);
                u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (u == null) return "error";
                escribe(u, b);
                v.clear();
                v.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(u, v, null, null);
                return "ok";
            } catch (IOException | RuntimeException e) {
                if (u != null) try { getContentResolver().delete(u, null, null); } catch (RuntimeException x) { }
                return "error";
            }
        }

        // Guarda el Excel en Descargas. Devuelve ok, error o pide (se contesta después, en excelGuardado).
        @JavascriptInterface
        public String guardaExcel(String b64, String nombre) {
            Uri u = null;
            try {
                byte[] b = Base64.decode(b64, Base64.DEFAULT);
                if (Build.VERSION.SDK_INT < 29) {
                    excelQueGuardar = b;
                    runOnUiThread(() -> {
                        try { dondeExcel.launch(nombre); } catch (RuntimeException e) { web.evaluateJavascript("window.excelGuardado&&window.excelGuardado(false)", null); }
                    });
                    return "pide";
                }
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, nombre);
                v.put(MediaStore.Downloads.MIME_TYPE, XLSX);
                v.put(MediaStore.Downloads.IS_PENDING, 1);
                u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) return "error";
                escribe(u, b);
                v.clear();
                v.put(MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(u, v, null, null);
                excelUri = u;
                return "ok";
            } catch (IOException | RuntimeException e) {
                if (u != null) try { getContentResolver().delete(u, null, null); } catch (RuntimeException x) { }
                return "error";
            }
        }
        // Abre el último Excel guardado o lo comparte. false si no hay con qué.
        @JavascriptInterface
        public boolean abreExcel(boolean comparte) {
            Uri u = excelUri;
            if (u == null) return false;
            Intent i = comparte ? new Intent(Intent.ACTION_SEND).setType(XLSX).putExtra(Intent.EXTRA_STREAM, u)
                    : new Intent(Intent.ACTION_VIEW).setDataAndType(u, XLSX);
            i.setClipData(android.content.ClipData.newRawUri("", u));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try { startActivity(comparte ? Intent.createChooser(i, null) : i); return true; } catch (RuntimeException e) { return false; }
        }

        // La web avisa de si el cursor está en un panel; con el teclado ya abierto no llegarían medidas nuevas, así que se piden.
        @JavascriptInterface
        public void teclado(boolean si) {
            runOnUiThread(() -> { escribiendo = si; ViewCompat.requestApplyInsets(getWindow().getDecorView()); });
        }

        // Dictado: la web recibe lo que se va entendiendo en window.dictado(tipo, texto).
        @JavascriptInterface
        public boolean dictaHay() { return Dictado.hay(MainActivity.this); }
        @JavascriptInterface
        public void dicta() {
            runOnUiThread(() -> {
                if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) dictado().empieza();
                else pideMicro.launch(Manifest.permission.RECORD_AUDIO);
            });
        }
        @JavascriptInterface
        public void dictaFin() { runOnUiThread(() -> dictado().termina()); }
        @JavascriptInterface
        public void dictaCorta() { runOnUiThread(() -> dictado().corta()); }

        // La web avisa del color de su cabecera para pintar igual la barra de estado.
        @JavascriptInterface
        public void color(String hex, boolean claro) {
            runOnUiThread(() -> {
                int c;
                try {
                    c = Color.parseColor(hex);
                } catch (IllegalArgumentException | NullPointerException e) {
                    return;
                }
                if (arriba != null) arriba.setBackgroundColor(c);
                // Fondo claro: iconos oscuros; fondo oscuro: iconos claros.
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightStatusBars(claro);
            });
        }
    }

    @Override protected void onResume() { super.onResume(); Avisos.appVisible = true; }
    @Override protected void onPause() { Avisos.appVisible = false; if (dictado != null) dictado.corta(); super.onPause(); }

    private void prepararAvisos() {
        Avisos.canales(this);
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
    }

    @Override
    public void onBackPressed() {
        // La web decide si queda algo que deshacer (panel, ficha, temporada, pestaña); si no, se sale.
        web.evaluateJavascript("!!(window.atras&&window.atras())", r -> {
            if (!"true".equals(r)) super.onBackPressed();
        });
    }
}
