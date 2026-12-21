package es.inter2011.app;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.appcompat.app.AppCompatActivity;
import androidx.webkit.WebViewAssetLoader;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {
    // Huella del móvil (o el PIN/patrón si la huella falla), igual que en la app de Finanzas.
    private static final int TIPOS = BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
        web = new WebView(this);
        web.setBackgroundColor(0xFF14050A);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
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
        setContentView(web);
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    private void resultado(boolean ok, String error) {
        String js = "window.huellaResultado&&window.huellaResultado(" + ok + "," + JSONObject.quote(error == null ? "" : error) + ")";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    private class Huella {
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
                                resultado(false, msg.toString());
                            }
                        });
                BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                        .setTitle("Inter 2011")
                        .setSubtitle("Usa tu huella para entrar")
                        .setAllowedAuthenticators(TIPOS)
                        .build();
                p.authenticate(info);
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
