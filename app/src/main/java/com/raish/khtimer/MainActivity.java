package com.raish.khtimer;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.Patterns;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    private static final String TAG = "KHTimer";
    private static final String PREFS = "kh_timer_prefs";
    private static final String KEY_ADDR = "control_address";
    private int retryAttempt = 0;

    private WebView webView;
    private View setupCard;
    private View errorCard;
    private TextView errorDetail;
    private EditText addrInput;
    private TextView changeAddressLink;
    private SharedPreferences prefs;
    private String lastAddr;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideChangeLink = () -> changeAddressLink.setVisibility(View.GONE);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        webView = findViewById(R.id.webview);
        setupCard = findViewById(R.id.setupCard);
        errorCard = findViewById(R.id.errorCard);
        errorDetail = findViewById(R.id.errorDetail);
        addrInput = findViewById(R.id.addrInput);
        changeAddressLink = findViewById(R.id.changeAddressLink);
        Button saveButton = findViewById(R.id.saveButton);
        Button retryButton = findViewById(R.id.retryButton);
        TextView changeFromError = findViewById(R.id.changeFromError);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);

        // Some tablets' GPU/driver combos fail to paint hardware-accelerated
        // WebView content (page loads fine, nothing ever renders - the same
        // symptom as the blank-window bug on the Windows side of this app).
        // Forcing software rendering for just this view works around it.
        webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null);

        // Nothing here is ever shown to whoever's watching the tablet during
        // a meeting - any problem (page error, server rejecting the
        // connection, the browser engine itself crashing) is handled quietly
        // in the background with silent retries, and only written to the
        // device's own system log (Log.w) in case it's ever worth digging
        // into later with a cable and adb. No toast, no error screen, no
        // interruption.
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage cm) {
                if (cm.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    Log.w(TAG, "Page console error: " + cm.message() + " (line " + cm.lineNumber() + ")");
                }
                return true;
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    Log.w(TAG, "Load error " + error.getErrorCode() + ": " + error.getDescription()
                        + " for " + request.getUrl());
                    // Clear whatever the WebView's own built-in error
                    // placeholder would otherwise show, then quietly try
                    // again shortly after - the screen just stays blank in
                    // between rather than flashing an error message.
                    view.loadUrl("about:blank");
                    scheduleSilentRetry();
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (!"about:blank".equals(url)) {
                    retryAttempt = 0;
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // The WebView's own render process crashed outright rather
                // than the page failing to load - this can happen on
                // weaker/older tablet hardware. The crashed WebView instance
                // can't safely be reused, so recreate the whole screen; it
                // reloads the saved address itself on the way back up, with
                // nothing visible to the person watching beyond a brief
                // flicker.
                Log.w(TAG, "WebView render process gone - recreating");
                handler.postDelayed(MainActivity.this::recreate, 1500);
                return true;
            }
        });

        retryButton.setOnClickListener(v -> {
            if (lastAddr != null) goTo(lastAddr);
        });

        changeFromError.setOnClickListener(v -> showSetup(null));

        saveButton.setOnClickListener(v -> {
            String raw = addrInput.getText().toString();
            String normalized = normalize(raw);
            if (normalized == null) {
                Toast.makeText(this, "That doesn't look like a valid address", Toast.LENGTH_SHORT).show();
                return;
            }
            prefs.edit().putString(KEY_ADDR, normalized).apply();
            goTo(normalized);
        });

        changeAddressLink.setOnClickListener(v -> showSetup(null));

        // Long-press anywhere on the timer page to briefly bring back the
        // "Change saved address" link (it auto-hides after a few seconds so
        // it doesn't sit on top of the page while using the timer).
        webView.setOnLongClickListener(v -> {
            flashChangeLink();
            return true;
        });

        String saved = prefs.getString(KEY_ADDR, null);
        if (saved != null) {
            goTo(saved);
        } else {
            showSetup(null);
        }
    }

    private String normalize(String addr) {
        if (addr == null) return null;
        addr = addr.trim();
        if (addr.isEmpty()) return null;
        if (!addr.matches("(?i)^https?://.*")) {
            addr = "http://" + addr;
        }
        if (!addr.matches("(?i).*/control\\.html/?$")) {
            addr = addr.replaceAll("/$", "") + "/control.html";
        }
        if (!Patterns.WEB_URL.matcher(addr.replaceFirst("(?i)^https?://", "")).find()) {
            // Loose check only - local IPs like 192.168.x.x with a port don't
            // always match Android's built-in web-url pattern, so this is a
            // light sanity check rather than a hard validator.
        }
        return addr;
    }

    private void goTo(String addr) {
        lastAddr = addr;
        errorCard.setVisibility(View.GONE);
        setupCard.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        webView.loadUrl(addr);
        flashChangeLink();
    }

    private void scheduleSilentRetry() {
        retryAttempt++;
        // Backs off a bit on repeated failures (3s, 6s, 9s... capped at 15s)
        // rather than hammering the server every single frame.
        long delay = Math.min(3000L * retryAttempt, 15000L);
        handler.postDelayed(() -> {
            if (lastAddr != null) webView.loadUrl(lastAddr);
        }, delay);
    }

    private void flashChangeLink() {
        changeAddressLink.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideChangeLink);
        handler.postDelayed(hideChangeLink, 4000);
    }

    private void showError(String detail) {
        webView.setVisibility(View.GONE);
        setupCard.setVisibility(View.GONE);
        changeAddressLink.setVisibility(View.GONE);
        errorDetail.setText(detail);
        errorCard.setVisibility(View.VISIBLE);
    }

    private void showSetup(String prefill) {
        webView.setVisibility(View.GONE);
        errorCard.setVisibility(View.GONE);
        changeAddressLink.setVisibility(View.GONE);
        setupCard.setVisibility(View.VISIBLE);
        String saved = prefs.getString(KEY_ADDR, null);
        if (saved != null) addrInput.setText(saved);
    }

    @Override
    public void onBackPressed() {
        if (webView.getVisibility() == View.VISIBLE && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
