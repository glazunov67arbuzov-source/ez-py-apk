package com.game.ezpy;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {
    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        Window window = getWindow();
        window.getDecorView().setBackgroundColor(Color.parseColor("#1E1D1A"));
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        enableEdgeToEdgeFullscreen();

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#1E1D1A"));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setVerticalScrollBarEnabled(false);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                injectDownloadInterceptor(view);
            }
        });
        webView.addJavascriptInterface(new DownloadBridge(), "AndroidDownloader");
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimeType, long contentLength) {
                if (url != null && url.startsWith("data:")) {
                    String suggested = URLUtil.guessFileName(url, contentDisposition, mimeType);
                    saveDataUrl(url, suggested, mimeType);
                } else {
                    Toast.makeText(MainActivity.this, "Используйте скачивание через blob/data или <a download>", Toast.LENGTH_SHORT).show();
                }
            }
        });

        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
    }
    private static final int REQ_WRITE_STORAGE = 1001;
    private String pendingBase64;
    private String pendingFileName;
    private String pendingMimeType;

    private void injectDownloadInterceptor(WebView view) {
        String js = "(function(){"
            + "if(window.__apkDlHooked) return; window.__apkDlHooked = true;"
            + "function sendDataUrl(dataUrl, name, mime){"
            + "  try {"
            + "    var comma = dataUrl.indexOf(',');"
            + "    if(comma === -1) return;"
            + "    var meta = dataUrl.substring(5, comma);"
            + "    var base64 = dataUrl.substring(comma + 1);"
            + "    var guessedMime = mime || meta.split(';')[0] || 'application/octet-stream';"
            + "    if(meta.indexOf('base64') === -1){ base64 = btoa(unescape(encodeURIComponent(decodeURIComponent(base64)))); }"
            + "    window.AndroidDownloader.saveFile(base64, name || 'download.bin', guessedMime);"
            + "  } catch(e) {}"
            + "}"
            + "function handleAnchor(a){"
            + "  if(!a || !a.getAttribute) return false;"
            + "  var href = a.href || a.getAttribute('href') || '';"
            + "  var hasDownload = a.hasAttribute('download');"
            + "  if(!hasDownload && !href.startsWith('blob:') && !href.startsWith('data:')) return false;"
            + "  var name = a.getAttribute('download') || 'download';"
            + "  if(href.startsWith('data:')){"
            + "    sendDataUrl(href, name, a.type || ''); return true;"
            + "  }"
            + "  if(href.startsWith('blob:')){"
            + "    fetch(href).then(function(r){ return r.blob(); }).then(function(blob){"
            + "      var reader = new FileReader();"
            + "      reader.onloadend = function(){ sendDataUrl(reader.result, name, blob.type); };"
            + "      reader.readAsDataURL(blob);"
            + "    }).catch(function(){});"
            + "    return true;"
            + "  }"
            + "  return false;"
            + "}"
            + "document.addEventListener('click', function(e){"
            + "  var a = e.target && e.target.closest ? e.target.closest('a') : null;"
            + "  if(a && handleAnchor(a)){ e.preventDefault(); e.stopPropagation(); }"
            + "}, true);"
            + "var origClick = HTMLAnchorElement.prototype.click;"
            + "HTMLAnchorElement.prototype.click = function(){"
            + "  if(handleAnchor(this)) return;"
            + "  return origClick.apply(this, arguments);"
            + "};"
            + "})();";
        view.evaluateJavascript(js, null);
    }

    private void saveDataUrl(String dataUrl, String fileName, String mimeType) {
        try {
            int comma = dataUrl.indexOf(',');
            if (comma == -1) return;
            String meta = dataUrl.substring(5, comma);
            String payload = dataUrl.substring(comma + 1);
            String resolvedMime = (mimeType != null && !mimeType.isEmpty()) ? mimeType : meta.split(";")[0];
            if (resolvedMime == null || resolvedMime.isEmpty()) resolvedMime = "application/octet-stream";
            String base64 = meta.contains("base64")
                ? payload
                : Base64.encodeToString(java.net.URLDecoder.decode(payload, "UTF-8").getBytes("UTF-8"), Base64.NO_WRAP);
            saveBase64ToDownloads(base64, fileName, resolvedMime);
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка сохранения: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private String sanitizeFileName(String raw) {
        String name = (raw == null || raw.trim().isEmpty()) ? "download.bin" : raw.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        return name.isEmpty() ? "download.bin" : name;
    }

    private void saveBase64ToDownloads(String base64, String rawFileName, String mimeType) {
        final String fileName = sanitizeFileName(rawFileName);
        final String safeMime = (mimeType == null || mimeType.trim().isEmpty()) ? "application/octet-stream" : mimeType.trim();

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                pendingBase64 = base64;
                pendingFileName = fileName;
                pendingMimeType = safeMime;
                requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE_STORAGE);
                return;
            }
        }

        try {
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver resolver = getContentResolver();
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                values.put(MediaStore.Downloads.MIME_TYPE, safeMime);
                values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                values.put(MediaStore.Downloads.IS_PENDING, 1);

                Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new Exception("Не удалось создать файл");
                try (OutputStream out = resolver.openOutputStream(uri)) {
                    if (out == null) throw new Exception("Не удалось открыть поток");
                    out.write(bytes);
                    out.flush();
                }
                values.clear();
                values.put(MediaStore.Downloads.IS_PENDING, 0);
                resolver.update(uri, values, null, null);
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (!dir.exists()) dir.mkdirs();
                File outFile = new File(dir, fileName);
                int idx = 1;
                String baseName = fileName;
                String ext = "";
                int dot = fileName.lastIndexOf('.');
                if (dot > 0) {
                    baseName = fileName.substring(0, dot);
                    ext = fileName.substring(dot);
                }
                while (outFile.exists()) {
                    outFile = new File(dir, baseName + " (" + idx + ")" + ext);
                    idx++;
                }
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    fos.write(bytes);
                    fos.flush();
                }
            }
            Toast.makeText(this, "Сохранено в Загрузки: " + fileName, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка сохранения: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_WRITE_STORAGE && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (pendingBase64 != null) {
                String b = pendingBase64;
                String f = pendingFileName;
                String m = pendingMimeType;
                pendingBase64 = null;
                pendingFileName = null;
                pendingMimeType = null;
                saveBase64ToDownloads(b, f, m);
            }
        }
    }

    private class DownloadBridge {
        @JavascriptInterface
        public void saveFile(final String base64, final String fileName, final String mimeType) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    saveBase64ToDownloads(base64, fileName, mimeType);
                }
            });
        }
    }

    private void enableEdgeToEdgeFullscreen() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(lp);
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            hideSystemUiLegacy();
        }
    }

    @SuppressWarnings("deprecation")
    private void hideSystemUiLegacy() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
        );
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enableEdgeToEdgeFullscreen();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) {
            webView.onPause();
            webView.pauseTimers();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
