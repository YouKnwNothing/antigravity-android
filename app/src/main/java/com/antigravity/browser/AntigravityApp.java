package com.antigravity.browser;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoWebExecutor;
import org.mozilla.geckoview.WebNotification;
import org.mozilla.geckoview.WebNotificationDelegate;

public class AntigravityApp extends Application {
    private static final String TAG = "AntigravityBrowser";
    static final String START_URL = "https://antigravity.google.com";
    static final String NOTIFICATION_CHANNEL_ID = "antigravity_alerts";
    static final String NOTIFICATION_CHANNEL_NAME = "Antigravity Notifications";
    static final String DOWNLOAD_CHANNEL_ID = "antigravity_downloads";
    static final String DOWNLOAD_CHANNEL_NAME = "Antigravity Downloads";
    static final String EXTRA_NOTIFICATION_TAG = BuildConfig.APPLICATION_ID + ".NOTIF_TAG";
    private static final long UPLOAD_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L;

    static final class PendingMediaRequest {
        @Nullable final GeckoSession.PermissionDelegate.MediaSource videoSource;
        @Nullable final GeckoSession.PermissionDelegate.MediaSource audioSource;
        @NonNull final GeckoSession.PermissionDelegate.MediaCallback callback;

        PendingMediaRequest(
            @Nullable GeckoSession.PermissionDelegate.MediaSource videoSource,
            @Nullable GeckoSession.PermissionDelegate.MediaSource audioSource,
            @NonNull GeckoSession.PermissionDelegate.MediaCallback callback
        ) {
            this.videoSource = videoSource;
            this.audioSource = audioSource;
            this.callback = callback;
        }
    }

    private static GeckoRuntime sRuntime;
    private static GeckoWebExecutor sWebExecutor;
    private static GeckoSession sSession;
    private static boolean sSessionInitialized = false;
    private static boolean sHasLoadedOnce = false;
    private static boolean sNeedsRecovery = false;
    private static boolean sFullScreen = false;
    private static String sLastAntigravityUrl = START_URL;

    // Process-scoped navigation & history state (survives Activity recreation!)
    private static boolean sCanGoBack = false;
    private static String sCurrentUri = START_URL;
    private static int sHistoryCurrentIndex = -1;
    @Nullable
    private static String sPreviousHistoryUri = null;

    // Process-level lock, hardware seal (retryable on transient failure) & internal activity flow state
    private static boolean sUnlocked = false;
    private static long sLastBackgroundedAt = 0L;
    private static boolean sHardwareSealVerified = false;
    private static boolean sHardwareSealInFlight = false;
    private static volatile boolean sHardwareSealFailed = false;
    private static boolean sInternalFlowActive = false;
    private static boolean sPendingInternalActivity = false;
    private static boolean sInternalActivityPausedOnce = false;
    private static long sInternalFlowStartedAt = 0L;

    // Deferred notification click tag (executed ONLY after unlock!)
    @Nullable
    private static String sPendingNotificationTag = null;

    // Process-scoped WebNotifications registry (zero MainActivity leaks!)
    private static final Map<String, WebNotification> sActiveNotifications = new ConcurrentHashMap<>();

    // Process-scoped pending permission, media, file upload, camera capture, share & FIDO2 IntentSender state
    @Nullable
    private static GeckoSession.PermissionDelegate.Callback sPendingAndroidPermCallback;
    @Nullable
    private static PendingMediaRequest sPendingMediaRequest;
    @Nullable
    private static GeckoSession.PromptDelegate.FilePrompt sPendingFilePrompt;
    @Nullable
    private static GeckoResult<GeckoSession.PromptDelegate.PromptResponse> sPendingFileResult;
    @Nullable
    private static File sPendingCaptureFile;
    @Nullable
    private static GeckoSession.PromptDelegate.SharePrompt sPendingSharePrompt;
    @Nullable
    private static GeckoResult<GeckoSession.PromptDelegate.PromptResponse> sPendingShareResult;
    @Nullable
    private static GeckoResult<Intent> sPendingIntentSenderResult;

    // Upload generation counter & weak active-Activity reference for safe cross-recreation UI updates
    private static final AtomicLong sUploadGeneration = new AtomicLong(0L);
    private static volatile WeakReference<MainActivity> sActiveActivityRef = new WeakReference<>(null);

    // 2-thread background pool for zero-jank parallel photo/file stream copying
    private static final AtomicInteger sUploadThreadId = new AtomicInteger(1);
    private static final ExecutorService sUploadExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "ag-file-upload-" + sUploadThreadId.getAndIncrement());
        t.setDaemon(true);
        return t;
    });

    // 2-thread background pool for authenticated downloads, cache cleanup & hardware keystore seal check
    private static final AtomicInteger sBgThreadId = new AtomicInteger(1);
    private static final ExecutorService sBackgroundExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "ag-bg-io-" + sBgThreadId.getAndIncrement());
        t.setDaemon(true);
        return t;
    });

    // Stateless background ContentDelegate installed when MainActivity is destroyed (zero Activity leak!)
    private static final GeckoSession.ContentDelegate sIdleContentDelegate = new GeckoSession.ContentDelegate() {
        @Override
        public void onCrash(@NonNull GeckoSession session) {
            markNeedsRecoveryStatic();
        }

        @Override
        public void onKill(@NonNull GeckoSession session) {
            markNeedsRecoveryStatic();
        }
    };

    private static synchronized void markNeedsRecoveryStatic() {
        sNeedsRecovery = true;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureNotificationChannels();
        // Clean stale upload cache (>24h) once on cold start, never mid-session during uploads!
        cleanupStaleUploadCacheAsync();
    }

    void ensureNotificationChannels() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;

        NotificationChannel alertsChannel = new NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            NOTIFICATION_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        );
        alertsChannel.setDescription("Real-time alerts and task completion notifications from Antigravity");
        alertsChannel.enableVibration(true);
        manager.createNotificationChannel(alertsChannel);

        NotificationChannel downloadsChannel = new NotificationChannel(
            DOWNLOAD_CHANNEL_ID,
            DOWNLOAD_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        );
        downloadsChannel.setDescription("Downloaded files saved from Antigravity");
        manager.createNotificationChannel(downloadsChannel);
    }

    @NonNull
    static GeckoSessionSettings createSessionSettings() {
        return new GeckoSessionSettings.Builder()
            .displayMode(GeckoSessionSettings.DISPLAY_MODE_STANDALONE)
            .build();
    }

    public synchronized GeckoRuntime getGeckoRuntime() {
        if (sRuntime == null) {
            GeckoRuntimeSettings settings = new GeckoRuntimeSettings.Builder()
                .consoleOutput(false)
                .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
                .inputAutoZoomEnabled(false)
                .doubleTapZoomingEnabled(false)
                .build();
            sRuntime = GeckoRuntime.create(this, settings);
            registerWebNotificationDelegate(sRuntime);
            registerActivityDelegate(sRuntime);
        }
        return sRuntime;
    }

    @NonNull
    public synchronized GeckoWebExecutor getWebExecutor() {
        if (sWebExecutor == null) {
            sWebExecutor = new GeckoWebExecutor(getGeckoRuntime());
        }
        return sWebExecutor;
    }

    /**
     * Enables Google Passkeys & FIDO2 security keys (WebAuthnTokenManager / GMS Fido2PrivilegedApiClient)
     * without leaking MainActivity via GeckoRuntime.
     */
    private void registerActivityDelegate(@NonNull GeckoRuntime runtime) {
        runtime.setActivityDelegate(pendingIntent -> {
            MainActivity active = getActiveActivity();
            if (active == null) {
                return GeckoResult.fromException(new IllegalStateException("No active activity"));
            }
            return active.launchPendingIntentForGecko(pendingIntent);
        });
    }

    private void registerWebNotificationDelegate(@NonNull GeckoRuntime runtime) {
        final Application appContext = this;
        runtime.setWebNotificationDelegate(new WebNotificationDelegate() {
            @Override
            public void onShowNotification(@NonNull WebNotification notification) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    try {
                        notification.dismiss();
                    } catch (Exception ignored) {
                    }
                    return;
                }

                String tagKey = (notification.tag != null && !notification.tag.isEmpty())
                    ? notification.tag
                    : ("ag_" + System.currentTimeMillis() + "_" + System.nanoTime());
                int notifId = tagKey.hashCode();
                sActiveNotifications.put(tagKey, notification);

                Intent openIntent = new Intent(appContext, MainActivity.class);
                openIntent.setFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                );
                openIntent.putExtra(EXTRA_NOTIFICATION_TAG, tagKey);

                PendingIntent contentIntent = PendingIntent.getActivity(
                    appContext,
                    notifId,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                );

                Intent dismissIntent = new Intent(appContext, NotificationDismissReceiver.class);
                dismissIntent.setAction(NotificationDismissReceiver.ACTION_NOTIFICATION_DISMISSED);
                dismissIntent.putExtra(EXTRA_NOTIFICATION_TAG, tagKey);

                PendingIntent deleteIntent = PendingIntent.getBroadcast(
                    appContext,
                    notifId ^ 0x5A5A5A5A,
                    dismissIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                );

                String title = (notification.title != null && !notification.title.isEmpty())
                    ? notification.title
                    : "Antigravity";
                String body = notification.text != null ? notification.text : "";

                Notification publicVersion = new NotificationCompat.Builder(appContext, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_antigravity)
                    .setColor(Color.parseColor("#5B9BFF"))
                    .setContentTitle("Antigravity")
                    .setContentText("New notification")
                    .build();

                NotificationCompat.Builder builder = new NotificationCompat.Builder(
                    appContext,
                    NOTIFICATION_CHANNEL_ID
                )
                    .setSmallIcon(R.drawable.ic_stat_antigravity)
                    .setColor(Color.parseColor("#5B9BFF"))
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(publicVersion)
                    .setAutoCancel(true)
                    .setContentIntent(contentIntent)
                    .setDeleteIntent(deleteIntent);

                try {
                    NotificationManagerCompat.from(appContext).notify(notifId, builder.build());
                    notification.show();
                } catch (SecurityException ex) {
                    sActiveNotifications.remove(tagKey);
                    try {
                        notification.dismiss();
                    } catch (Exception ignored) {
                    }
                    Log.d(TAG, "Notification permission denied on post: " + ex.getMessage());
                } catch (Exception ex) {
                    sActiveNotifications.remove(tagKey);
                    Log.d(TAG, "Notification post error: " + ex.getMessage());
                }
            }

            @Override
            public void onCloseNotification(@NonNull WebNotification notification) {
                if (notification.tag != null && !notification.tag.isEmpty()) {
                    sActiveNotifications.remove(notification.tag);
                    try {
                        NotificationManagerCompat.from(appContext).cancel(notification.tag.hashCode());
                    } catch (Exception ignored) {
                    }
                    return;
                }
                // Handle untagged web notifications by matching entry value
                for (Map.Entry<String, WebNotification> entry : sActiveNotifications.entrySet()) {
                    if (entry.getValue() == notification) {
                        String key = entry.getKey();
                        sActiveNotifications.remove(key, notification);
                        try {
                            NotificationManagerCompat.from(appContext).cancel(key.hashCode());
                        } catch (Exception ignored) {
                        }
                        break;
                    }
                }
            }
        });
    }

    static void handleNotificationDismissed(@NonNull String tagKey) {
        WebNotification n = sActiveNotifications.remove(tagKey);
        if (n != null) {
            try {
                n.dismiss();
            } catch (Exception ignored) {
            }
        }
    }

    public boolean dispatchNotificationClick(@NonNull String tagKey) {
        WebNotification n = sActiveNotifications.remove(tagKey);
        if (n != null) {
            try {
                n.click();
                return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    public synchronized void setPendingNotificationTag(@Nullable String tagKey) {
        sPendingNotificationTag = tagKey;
    }

    @Nullable
    public synchronized String consumePendingNotificationTag() {
        String tag = sPendingNotificationTag;
        sPendingNotificationTag = null;
        return tag;
    }

    public synchronized GeckoSession getOrCreateSession() {
        if (sSession == null) {
            sSession = new GeckoSession(createSessionSettings());
            sSessionInitialized = false;
            sHasLoadedOnce = false;
            sNeedsRecovery = false;
            sFullScreen = false;
            resetHistoryStateLocked();
        }
        if (!sSession.isOpen()) {
            sSession.open(getGeckoRuntime());
            // Any newly opened or reopened session starts blank and MUST reload!
            sSessionInitialized = false;
            sHasLoadedOnce = false;
            sNeedsRecovery = false;
            sFullScreen = false;
            resetHistoryStateLocked();
        }
        return sSession;
    }

    public synchronized void closeAndResetSession() {
        if (sSession != null) {
            try {
                clearSessionDelegates(sSession);
                if (sSession.isOpen()) {
                    sSession.close();
                }
            } catch (Exception ignored) {
            }
            sSession = null;
        }
        sSessionInitialized = false;
        sHasLoadedOnce = false;
        sNeedsRecovery = false;
        sFullScreen = false;
        resetHistoryStateLocked();
        cleanupStaleUploadCacheAsync();
    }

    public synchronized void detachSessionToIdle() {
        if (sSession != null) {
            clearSessionDelegates(sSession);
            sSession.setContentDelegate(sIdleContentDelegate);
        }
    }

    static void clearSessionDelegates(@NonNull GeckoSession session) {
        session.setHistoryDelegate(null);
        session.setNavigationDelegate(null);
        session.setProgressDelegate(null);
        session.setContentDelegate(null);
        session.setPermissionDelegate(null);
        session.setPromptDelegate(null);
    }

    private static void resetHistoryStateLocked() {
        sCanGoBack = false;
        sCurrentUri = START_URL;
        sHistoryCurrentIndex = -1;
        sPreviousHistoryUri = null;
    }

    public void cleanupStaleUploadCacheAsync() {
        final Application appContext = this;
        sBackgroundExecutor.execute(() -> {
            try {
                File uploadsRoot = new File(appContext.getCacheDir(), "ag_uploads");
                if (!uploadsRoot.exists() || !uploadsRoot.isDirectory()) return;
                File[] children = uploadsRoot.listFiles();
                if (children == null) return;
                long cutoff = System.currentTimeMillis() - UPLOAD_CACHE_MAX_AGE_MS;
                for (File child : children) {
                    if (child.lastModified() < cutoff) {
                        deleteRecursively(child);
                    }
                }
            } catch (Exception ignored) {
            }
        });
    }

    private static void deleteRecursively(@NonNull File target) {
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File c : children) {
                    deleteRecursively(c);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        target.delete();
    }

    public synchronized boolean isSessionInitialized() {
        return sSessionInitialized;
    }

    public synchronized void markSessionInitialized() {
        sSessionInitialized = true;
    }

    public synchronized void clearSessionInitialized() {
        sSessionInitialized = false;
    }

    public synchronized boolean hasLoadedOnce() {
        return sHasLoadedOnce;
    }

    public synchronized void markLoadedOnce() {
        sHasLoadedOnce = true;
    }

    public synchronized boolean needsRecovery() {
        return sNeedsRecovery;
    }

    public synchronized void setNeedsRecovery(boolean needsRecovery) {
        sNeedsRecovery = needsRecovery;
    }

    public synchronized boolean isFullScreen() {
        return sFullScreen;
    }

    public synchronized void setFullScreen(boolean fullScreen) {
        sFullScreen = fullScreen;
    }

    @NonNull
    public synchronized String getLastAntigravityUrl() {
        return sLastAntigravityUrl != null ? sLastAntigravityUrl : START_URL;
    }

    public synchronized void setLastAntigravityUrl(@NonNull String url) {
        sLastAntigravityUrl = url;
    }

    // History state getters/setters (survive Activity recreation)
    public synchronized boolean canGoBack() {
        return sCanGoBack;
    }

    public synchronized void setCanGoBack(boolean canGoBack) {
        sCanGoBack = canGoBack;
    }

    @NonNull
    public synchronized String getCurrentUri() {
        return sCurrentUri != null ? sCurrentUri : START_URL;
    }

    public synchronized void setCurrentUri(@NonNull String uri) {
        sCurrentUri = uri;
    }

    public synchronized int getHistoryCurrentIndex() {
        return sHistoryCurrentIndex;
    }

    @Nullable
    public synchronized String getPreviousHistoryUri() {
        return sPreviousHistoryUri;
    }

    public synchronized void updateHistoryIndices(int currentIndex, @Nullable String previousUri) {
        sHistoryCurrentIndex = currentIndex;
        sPreviousHistoryUri = previousUri;
    }

    // Lock & Hardware Seal state
    public synchronized boolean isUnlocked() {
        return sUnlocked;
    }

    public synchronized void setUnlocked(boolean unlocked) {
        sUnlocked = unlocked;
    }

    public synchronized long getLastBackgroundedAt() {
        return sLastBackgroundedAt;
    }

    public synchronized void setLastBackgroundedAt(long elapsedRealtimeMs) {
        sLastBackgroundedAt = elapsedRealtimeMs;
    }

    public boolean isHardwareSealFailed() {
        return sHardwareSealFailed;
    }

    /**
     * Runs Android Hardware Keystore (StrongBox/TEE) seal check off UI thread.
     * Latches permanently ONLY upon seal.verified == true; transient errors retry cleanly on next onStart().
     */
    public void runHardwareSealCheckAsync() {
        synchronized (this) {
            if (sHardwareSealVerified || sHardwareSealInFlight) return;
            sHardwareSealInFlight = true;
        }
        final Application appContext = this;
        sBackgroundExecutor.execute(() -> {
            SecurityGuard.SealResult seal = SecurityGuard.verifyHardwareSeal(appContext);
            synchronized (AntigravityApp.this) {
                sHardwareSealVerified = seal.verified;
                sHardwareSealFailed = !seal.verified;
                sHardwareSealInFlight = false;
            }
            Log.d(TAG, "Hardware Keystore seal ok=" + seal.verified + ", strongBox=" + seal.strongBoxBacked);
        });
    }

    // Internal flow suppression state (with timestamp so stranded flows can never disable auto-relock)
    public synchronized boolean isInternalFlowActive() {
        return sInternalFlowActive;
    }

    public synchronized void setInternalFlowActive(boolean active) {
        sInternalFlowActive = active;
        if (active) {
            sInternalFlowStartedAt = SystemClock.elapsedRealtime();
        } else {
            sInternalFlowStartedAt = 0L;
        }
    }

    public synchronized long getInternalFlowStartedAt() {
        return sInternalFlowStartedAt;
    }

    public synchronized boolean hasPendingInternalActivity() {
        return sPendingInternalActivity;
    }

    public synchronized void setPendingInternalActivity(boolean pending) {
        sPendingInternalActivity = pending;
        sInternalActivityPausedOnce = false;
    }

    public synchronized void markInternalActivityLaunched() {
        sInternalFlowActive = true;
        sPendingInternalActivity = true;
        sInternalActivityPausedOnce = false;
        sInternalFlowStartedAt = SystemClock.elapsedRealtime();
    }

    public synchronized void markInternalActivityPaused() {
        if (sPendingInternalActivity) {
            sInternalActivityPausedOnce = true;
        }
    }

    public synchronized boolean wasInternalActivityPausedOnce() {
        return sInternalActivityPausedOnce;
    }

    // Pending Android runtime permissions callback
    public synchronized void setPendingAndroidPermCallback(
        @Nullable GeckoSession.PermissionDelegate.Callback callback
    ) {
        sPendingAndroidPermCallback = callback;
    }

    @Nullable
    public synchronized GeckoSession.PermissionDelegate.Callback consumePendingAndroidPermCallback() {
        GeckoSession.PermissionDelegate.Callback cb = sPendingAndroidPermCallback;
        sPendingAndroidPermCallback = null;
        return cb;
    }

    // Pending Media (mic/camera) permission request
    public synchronized void setPendingMediaRequest(@Nullable PendingMediaRequest request) {
        sPendingMediaRequest = request;
    }

    @Nullable
    public synchronized PendingMediaRequest consumePendingMediaRequest() {
        PendingMediaRequest req = sPendingMediaRequest;
        sPendingMediaRequest = null;
        return req;
    }

    // Pending FilePrompt & optional Camera/Video capture temp file
    public synchronized void setPendingFileUpload(
        @Nullable GeckoSession.PromptDelegate.FilePrompt prompt,
        @Nullable GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result,
        @Nullable File captureFile
    ) {
        sPendingFilePrompt = prompt;
        sPendingFileResult = result;
        sPendingCaptureFile = captureFile;
    }

    public synchronized void setPendingCaptureFile(@Nullable File captureFile) {
        sPendingCaptureFile = captureFile;
    }

    @Nullable
    public synchronized GeckoSession.PromptDelegate.FilePrompt getPendingFilePrompt() {
        return sPendingFilePrompt;
    }

    @Nullable
    public synchronized GeckoResult<GeckoSession.PromptDelegate.PromptResponse> getPendingFileResult() {
        return sPendingFileResult;
    }

    @Nullable
    public synchronized File getPendingCaptureFile() {
        return sPendingCaptureFile;
    }

    public synchronized void clearPendingFileUpload() {
        sPendingFilePrompt = null;
        sPendingFileResult = null;
        sPendingCaptureFile = null;
    }

    // Pending SharePrompt
    public synchronized void setPendingShare(
        @Nullable GeckoSession.PromptDelegate.SharePrompt prompt,
        @Nullable GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result
    ) {
        sPendingSharePrompt = prompt;
        sPendingShareResult = result;
    }

    @Nullable
    public synchronized GeckoSession.PromptDelegate.SharePrompt getPendingSharePrompt() {
        return sPendingSharePrompt;
    }

    @Nullable
    public synchronized GeckoResult<GeckoSession.PromptDelegate.PromptResponse> getPendingShareResult() {
        return sPendingShareResult;
    }

    public synchronized void clearPendingShare() {
        sPendingSharePrompt = null;
        sPendingShareResult = null;
    }

    // Pending FIDO2 / Passkey IntentSender result (GeckoRuntime.ActivityDelegate)
    public synchronized void setPendingIntentSenderResult(@Nullable GeckoResult<Intent> result) {
        sPendingIntentSenderResult = result;
    }

    @Nullable
    public synchronized GeckoResult<Intent> consumePendingIntentSenderResult() {
        GeckoResult<Intent> r = sPendingIntentSenderResult;
        sPendingIntentSenderResult = null;
        return r;
    }

    // Upload generation counter & active Activity weak reference
    public long nextUploadGeneration() {
        return sUploadGeneration.incrementAndGet();
    }

    public long currentUploadGeneration() {
        return sUploadGeneration.get();
    }

    public void setActiveActivity(@Nullable MainActivity activity) {
        sActiveActivityRef = new WeakReference<>(activity);
    }

    public void clearActiveActivity(@NonNull MainActivity activity) {
        MainActivity current = sActiveActivityRef.get();
        if (current == activity) {
            sActiveActivityRef = new WeakReference<>(null);
        }
    }

    @Nullable
    public MainActivity getActiveActivity() {
        MainActivity a = sActiveActivityRef.get();
        if (a == null || a.isFinishing() || a.isDestroyed()) {
            return null;
        }
        return a;
    }

    @NonNull
    public ExecutorService getUploadExecutor() {
        return sUploadExecutor;
    }

    @NonNull
    public ExecutorService getBackgroundExecutor() {
        return sBackgroundExecutor;
    }
}
