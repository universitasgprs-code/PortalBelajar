package id.sch.smkn1gondang.portalbelajar;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.webkit.WebViewAssetLoader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final String APP_ORIGIN = "https://appassets.androidplatform.net";
    private static final String START_URL = APP_ORIGIN + "/assets/index.html";

    private FrameLayout rootContainer;
    private WebView webView;
    @Nullable
    private WebView activePrintWebView = null;
    private WebViewAssetLoader assetLoader;

    private volatile boolean examLockActive = false;
    private volatile long examLockGraceUntilMs = 0L;
    private long lastBackPressMs = 0L;

    @Nullable
    private PermissionRequest pendingWebPermissionRequest = null;
    @Nullable
    private ValueCallback<Uri[]> pendingFilePathCallback = null;
    @Nullable
    private Uri pendingCameraPhotoUri = null;
    private boolean pendingCameraCaptureAfterGrant = false;

    private ActivityResultLauncher<String> cameraPermissionLauncher;
    private ActivityResultLauncher<Intent> fileChooserLauncher;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        rootContainer = new FrameLayout(this);
        rootContainer.setBackgroundColor(Color.WHITE);
        rootContainer.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        webView = new WebView(this);
        webView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        rootContainer.addView(webView);
        setContentView(rootContainer);

        // Pastikan status bar, navigation bar, dan keyboard tidak menutupi konten di Android 15 (API 35)
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime()
            );
            if (examLockActive) {
                Insets imeOnly = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
                view.setPadding(0, 0, 0, imeOnly.bottom);
            } else {
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            }
            return windowInsets;
        });

        registerActivityLaunchers();
        setupAssetLoader();
        configureWebView();
        registerBackNavigation();

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(START_URL);
        }
    }

    private void registerActivityLaunchers() {
        cameraPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                isGranted -> {
                    if (pendingWebPermissionRequest != null) {
                        PermissionRequest req = pendingWebPermissionRequest;
                        pendingWebPermissionRequest = null;
                        try {
                            if (isGranted) {
                                req.grant(req.getResources());
                            } else {
                                req.deny();
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    if (pendingCameraCaptureAfterGrant) {
                        pendingCameraCaptureAfterGrant = false;
                        if (isGranted) {
                            launchDirectCameraCapture();
                        } else {
                            cancelFileChooserCallback();
                            Toast.makeText(
                                    MainActivity.this,
                                    "Izin kamera diperlukan untuk mengambil foto jawaban.",
                                    Toast.LENGTH_SHORT
                            ).show();
                        }
                    }
                }
        );

        fileChooserLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (pendingFilePathCallback == null) {
                        return;
                    }
                    Uri[] results = null;
                    if (result.getResultCode() == Activity.RESULT_OK) {
                        Intent data = result.getData();
                        if (data == null || (data.getData() == null && data.getClipData() == null)) {
                            if (pendingCameraPhotoUri != null) {
                                results = new Uri[]{pendingCameraPhotoUri};
                            }
                        } else if (data.getClipData() != null) {
                            ClipData clipData = data.getClipData();
                            List<Uri> uris = new ArrayList<>();
                            for (int i = 0; i < clipData.getItemCount(); i++) {
                                Uri itemUri = clipData.getItemAt(i).getUri();
                                if (itemUri != null) {
                                    uris.add(itemUri);
                                }
                            }
                            if (!uris.isEmpty()) {
                                results = uris.toArray(new Uri[0]);
                            }
                        } else if (data.getData() != null) {
                            results = new Uri[]{data.getData()};
                        }
                    }
                    try {
                        pendingFilePathCallback.onReceiveValue(results);
                    } catch (Exception ignored) {
                    }
                    pendingFilePathCallback = null;
                    pendingCameraPhotoUri = null;
                }
        );
    }

    private void setupAssetLoader() {
        assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
    }

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    private void configureWebView() {
        boolean isDebuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        WebView.setWebContentsDebuggingEnabled(isDebuggable);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setSupportZoom(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new ExamBridge(), "AndroidExamBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Nullable
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) {
                    return false;
                }
                Uri uri = request.getUrl();
                if (uri == null) {
                    return false;
                }
                String url = uri.toString();
                if (url.startsWith(APP_ORIGIN) || url.startsWith("about:") || url.startsWith("data:") || url.startsWith("blob:")) {
                    return false;
                }
                if (examLockActive) {
                    Toast.makeText(
                            MainActivity.this,
                            "Tautan eksternal diblokir selama ujian berlangsung.",
                            Toast.LENGTH_SHORT
                    ).show();
                    return true;
                }
                openExternalUri(uri);
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url != null && url.startsWith(APP_ORIGIN)) {
                    injectNativeHelpers();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> {
                    String[] resources = request.getResources();
                    boolean needsCamera = false;
                    for (String res : resources) {
                        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) {
                            needsCamera = true;
                            break;
                        }
                    }
                    if (!needsCamera) {
                        try {
                            request.grant(resources);
                        } catch (Exception ignored) {
                        }
                        return;
                    }
                    if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA)
                            == PackageManager.PERMISSION_GRANTED) {
                        try {
                            request.grant(resources);
                        } catch (Exception ignored) {
                        }
                    } else {
                        if (pendingWebPermissionRequest != null) {
                            try {
                                pendingWebPermissionRequest.deny();
                            } catch (Exception ignored) {
                            }
                        }
                        pendingWebPermissionRequest = request;
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
                    }
                });
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingWebPermissionRequest == request) {
                    pendingWebPermissionRequest = null;
                }
            }

            @Override
            public boolean onShowFileChooser(
                    WebView webView,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams
            ) {
                cancelFileChooserCallback();
                pendingFilePathCallback = filePathCallback;

                boolean wantsCapture = fileChooserParams != null && fileChooserParams.isCaptureEnabled();
                if (wantsCapture) {
                    if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA)
                            == PackageManager.PERMISSION_GRANTED) {
                        launchDirectCameraCapture();
                    } else {
                        pendingCameraCaptureAfterGrant = true;
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
                    }
                    return true;
                }

                try {
                    Intent contentIntent = new Intent(Intent.ACTION_GET_CONTENT);
                    contentIntent.addCategory(Intent.CATEGORY_OPENABLE);
                    String[] acceptTypes = fileChooserParams != null ? fileChooserParams.getAcceptTypes() : null;
                    boolean acceptsImage = false;
                    if (acceptTypes != null && acceptTypes.length == 1 && acceptTypes[0] != null && !acceptTypes[0].trim().isEmpty()) {
                        String mime = acceptTypes[0].trim();
                        contentIntent.setType(mime.contains("/") ? mime : "*/*");
                        acceptsImage = mime.startsWith("image/");
                    } else {
                        contentIntent.setType("*/*");
                        if (acceptTypes != null) {
                            List<String> validMimes = new ArrayList<>();
                            for (String t : acceptTypes) {
                                if (t != null && t.contains("/")) {
                                    validMimes.add(t.trim());
                                    if (t.trim().startsWith("image/")) {
                                        acceptsImage = true;
                                    }
                                }
                            }
                            if (!validMimes.isEmpty()) {
                                contentIntent.putExtra(Intent.EXTRA_MIME_TYPES, validMimes.toArray(new String[0]));
                            }
                        }
                    }

                    if (fileChooserParams != null
                            && fileChooserParams.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        contentIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    }

                    Intent chooser = Intent.createChooser(contentIntent, "Pilih File");
                    if (acceptsImage
                            && ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA)
                            == PackageManager.PERMISSION_GRANTED) {
                        Intent camIntent = createCameraCaptureIntent();
                        if (camIntent != null) {
                            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{camIntent});
                        }
                    }
                    fileChooserLauncher.launch(chooser);
                    return true;
                } catch (Exception e) {
                    cancelFileChooserCallback();
                    return false;
                }
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            if (url == null || url.startsWith("blob:") || url.startsWith("data:")) {
                return;
            }
            try {
                DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
                req.setMimeType(mimeType);
                req.setTitle(fileName);
                req.setDescription("Mengunduh file dari Portal SMKN 1 Gondang...");
                req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                if (dm != null) {
                    dm.enqueue(req);
                    Toast.makeText(this, "Mengunduh: " + fileName, Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                openExternalUri(Uri.parse(url));
            }
        });
    }

    private void injectNativeHelpers() {
        String js = "(function(){"
                + "if(window.__androidHelpersInjected)return;"
                + "window.__androidHelpersInjected=true;"
                + "var origClick=HTMLAnchorElement.prototype.click;"
                + "HTMLAnchorElement.prototype.click=function(){"
                + "  try{"
                + "    var href=this.getAttribute('href')||this.href||'';"
                + "    var dl=this.getAttribute('download');"
                + "    if(href.indexOf('blob:')===0 && window.AndroidExamBridge && window.AndroidExamBridge.saveBase64File){"
                + "      var fname=dl||('Portal_SMKN1Gondang_'+Date.now()+'.bin');"
                + "      fetch(href).then(function(r){return r.blob();}).then(function(blob){"
                + "        var reader=new FileReader();"
                + "        reader.onloadend=function(){"
                + "          var res=String(reader.result||'');"
                + "          var idx=res.indexOf(',');"
                + "          var b64=idx>=0?res.slice(idx+1):res;"
                + "          window.AndroidExamBridge.saveBase64File(b64,fname,blob.type||'application/octet-stream');"
                + "        };"
                + "        reader.readAsDataURL(blob);"
                + "      }).catch(function(){});"
                + "      return;"
                + "    }"
                + "  }catch(e){}"
                + "  return origClick.apply(this,arguments);"
                + "};"
                + "var origOpen=window.open;"
                + "window.open=function(url,target,feats){"
                + "  try{"
                + "    if((!url || url==='' || url==='about:blank') && window.AndroidExamBridge && window.AndroidExamBridge.printHtml){"
                + "      var buf='';"
                + "      return {"
                + "        document:{"
                + "          open:function(){buf='';},"
                + "          write:function(s){buf+=String(s||'');},"
                + "          writeln:function(s){buf+=String(s||'')+'\\n';},"
                + "          close:function(){window.AndroidExamBridge.printHtml(buf,'Daftar_Nilai_SMKN1_Gondang');}"
                + "        },"
                + "        focus:function(){},"
                + "        print:function(){},"
                + "        close:function(){}"
                + "      };"
                + "    }"
                + "    if(url && /^https?:\\/\\//i.test(url) && window.AndroidExamBridge && window.AndroidExamBridge.openExternalUrl){"
                + "      window.AndroidExamBridge.openExternalUrl(url);"
                + "      return null;"
                + "    }"
                + "  }catch(e){}"
                + "  return origOpen ? origOpen.apply(window,arguments) : null;"
                + "};"
                + "})();";
        webView.evaluateJavascript(js, null);
    }

    private void registerBackNavigation() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (examLockActive) {
                    Toast.makeText(
                            MainActivity.this,
                            "Tombol Kembali dinonaktifkan selama ujian berlangsung.",
                            Toast.LENGTH_SHORT
                    ).show();
                    return;
                }
                if (webView.canGoBack()) {
                    webView.goBack();
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - lastBackPressMs < 2000L) {
                    finish();
                } else {
                    lastBackPressMs = now;
                    Toast.makeText(
                            MainActivity.this,
                            "Tekan Kembali sekali lagi untuk keluar.",
                            Toast.LENGTH_SHORT
                    ).show();
                }
            }
        });
    }

    @Nullable
    private Intent createCameraCaptureIntent() {
        try {
            File camDir = new File(getCacheDir(), "camera");
            if (!camDir.exists() && !camDir.mkdirs()) {
                return null;
            }
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File photoFile = File.createTempFile("IMG_" + stamp + "_", ".jpg", camDir);
            pendingCameraPhotoUri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    photoFile
            );
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, pendingCameraPhotoUri);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return intent;
        } catch (IOException e) {
            pendingCameraPhotoUri = null;
            return null;
        }
    }

    private void launchDirectCameraCapture() {
        Intent camIntent = createCameraCaptureIntent();
        if (camIntent != null) {
            try {
                fileChooserLauncher.launch(camIntent);
                return;
            } catch (Exception ignored) {
            }
        }
        cancelFileChooserCallback();
        Toast.makeText(this, "Gagal membuka kamera perangkat.", Toast.LENGTH_SHORT).show();
    }

    private void cancelFileChooserCallback() {
        if (pendingFilePathCallback != null) {
            try {
                pendingFilePathCallback.onReceiveValue(null);
            } catch (Exception ignored) {
            }
            pendingFilePathCallback = null;
        }
        pendingCameraPhotoUri = null;
    }

    private void openExternalUri(@NonNull Uri uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Tidak ada aplikasi untuk membuka tautan ini.", Toast.LENGTH_SHORT).show();
        }
    }

    private void applyExamLockUi(boolean locked) {
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (locked) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (controller != null) {
                controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsetsCompat.Type.systemBars());
            }
            try {
                startLockTask();
            } catch (Exception ignored) {
            }
        } else {
            try {
                stopLockTask();
            } catch (Exception ignored) {
            }
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (controller != null) {
                controller.show(WindowInsetsCompat.Type.systemBars());
            }
        }
        ViewCompat.requestApplyInsets(rootContainer);
    }

    private void notifyNativeViolation(@NonNull String reason) {
        if (!examLockActive) {
            return;
        }
        if (System.currentTimeMillis() < examLockGraceUntilMs) {
            return;
        }
        String safeReason = reason.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ");
        runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(
                        "try{if(typeof window.__onNativeExamViolation==='function'){window.__onNativeExamViolation('"
                                + safeReason + "');}}catch(e){}",
                        null
                );
            }
        });
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        notifyNativeViolation("Keluar dari aplikasi ujian (Tombol Home / Recent Apps)");
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode, @NonNull Configuration newConfig) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig);
        if (isInMultiWindowMode) {
            notifyNativeViolation("Mode Split-Screen / Multi-Window terdeteksi");
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, @NonNull Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (isInPictureInPictureMode) {
            notifyNativeViolation("Mode Picture-in-Picture terdeteksi");
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    protected void onDestroy() {
        cancelFileChooserCallback();
        if (activePrintWebView != null) {
            activePrintWebView.destroy();
            activePrintWebView = null;
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    private class ExamBridge {

        @JavascriptInterface
        public void enterExamLock() {
            examLockActive = true;
            examLockGraceUntilMs = System.currentTimeMillis() + 3500L;
            runOnUiThread(() -> applyExamLockUi(true));
        }

        @JavascriptInterface
        public void exitExamLock() {
            examLockActive = false;
            examLockGraceUntilMs = 0L;
            runOnUiThread(() -> applyExamLockUi(false));
        }

        @JavascriptInterface
        public void openExternalUrl(String url) {
            if (url == null || url.trim().isEmpty()) {
                return;
            }
            if (examLockActive) {
                runOnUiThread(() -> Toast.makeText(
                        MainActivity.this,
                        "Tautan eksternal diblokir selama ujian berlangsung.",
                        Toast.LENGTH_SHORT
                ).show());
                return;
            }
            runOnUiThread(() -> openExternalUri(Uri.parse(url.trim())));
        }

        @JavascriptInterface
        public void saveBase64File(String base64Data, String fileName, String mimeType) {
            if (base64Data == null || base64Data.isEmpty()) {
                return;
            }
            String safeName = (fileName == null || fileName.trim().isEmpty())
                    ? ("Portal_SMKN1Gondang_" + System.currentTimeMillis() + ".bin")
                    : fileName.replaceAll("[\\\\/:*?\"<>|]", "_");
            String safeMime = (mimeType == null || mimeType.trim().isEmpty())
                    ? "application/octet-stream"
                    : mimeType.trim();
            try {
                byte[] bytes = Base64.decode(base64Data, Base64.DEFAULT);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, safeName);
                    values.put(MediaStore.Downloads.MIME_TYPE, safeMime);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    ContentResolver resolver = getContentResolver();
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri != null) {
                        try (OutputStream os = resolver.openOutputStream(uri)) {
                            if (os != null) {
                                os.write(bytes);
                                os.flush();
                            }
                        }
                    }
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    if (!dir.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        dir.mkdirs();
                    }
                    File outFile = new File(dir, safeName);
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        fos.write(bytes);
                        fos.flush();
                    }
                }
                runOnUiThread(() -> Toast.makeText(
                        MainActivity.this,
                        "Tersimpan di folder Download: " + safeName,
                        Toast.LENGTH_LONG
                ).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(
                        MainActivity.this,
                        "Gagal menyimpan file: " + safeName,
                        Toast.LENGTH_SHORT
                ).show());
            }
        }

        @JavascriptInterface
        public void printHtml(String htmlContent, String jobName) {
            if (htmlContent == null || htmlContent.trim().isEmpty()) {
                return;
            }
            String safeJob = (jobName == null || jobName.trim().isEmpty())
                    ? "Portal_SMKN1_Gondang"
                    : jobName.trim();
            runOnUiThread(() -> {
                WebView printWebView = new WebView(MainActivity.this);
                activePrintWebView = printWebView;
                printWebView.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String url) {
                        PrintManager printManager = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                        if (printManager != null) {
                            PrintDocumentAdapter adapter = view.createPrintDocumentAdapter(safeJob);
                            printManager.print(safeJob, adapter, new PrintAttributes.Builder().build());
                        }
                    }
                });
                printWebView.loadDataWithBaseURL(APP_ORIGIN + "/assets/", htmlContent, "text/html", "UTF-8", null);
            });
        }
    }
}
