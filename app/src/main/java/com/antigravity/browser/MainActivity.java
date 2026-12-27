package com.antigravity.browser;

import android.Manifest;
import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.ext.SdkExtensions;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.util.Base64;
import android.util.Base64InputStream;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricPrompt;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.lifecycle.Lifecycle;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.BasicSelectionActionDelegate;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebRequest;
import org.mozilla.geckoview.WebRequestError;
import org.mozilla.geckoview.WebResponse;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "AntigravityBrowser";
    private static final String START_URL = AntigravityApp.START_URL;
    private static final String APP_PREFS = "ag_app_prefs";
    private static final String PREF_NOTIF_PERM_REQUESTED = "notif_perm_requested";
    private static final String PREF_KEEP_SCREEN_AWAKE = "keep_screen_awake";
    private static final String ARTIFACT_SUBDIR = "Antigravity";
    private static final String ACTION_SAVE_ARTIFACT = "com.antigravity.action.SAVE_ARTIFACT";
    private static final String BIOMETRIC_FRAGMENT_TAG = "androidx.biometric.BiometricFragment";
    private static final String ACTION_PICK_IMAGES_COMPAT = "android.provider.action.PICK_IMAGES";
    private static final String EXTRA_PICK_IMAGES_MAX_COMPAT = "android.provider.extra.PICK_IMAGES_MAX";
    private static final long RELOCK_TIMEOUT_MS = 60_000L;
    private static final long ATTACHING_PILL_DELAY_MS = 150L;
    private static final long DOWNLOAD_PILL_AUTO_HIDE_MS = 4500L;
    private static final long AUTO_RECONNECT_DEBOUNCE_MS = 800L;
    private static final long DOWNLOAD_READ_TIMEOUT_MS = 120_000L;
    private static final long STRANDED_FLOW_CLEANUP_DELAY_MS = 600L;
    private static final long POST_UPLOAD_FOCUS_DELAY_MS = 80L;
    private static final long MAX_DATA_URI_BYTES = 100L * 1024L * 1024L;
    private static final int DOWNLOAD_SNIFF_PEEK_BYTES = 4096;
    private static final int MAX_FILENAME_CHARS = 140;
    private static final int BOTTOM_SHEET_MAX_WIDTH_DP = 560;
    private static final int MAX_PHOTO_PICKER_ITEMS = 50;
    private static final int MAX_CONTEXT_TITLE_CHARS = 80;
    private static final int MAX_HEIC_TRANSCODE_EDGE = 4096;
    private static final int HEIC_JPEG_QUALITY = 92;
    private static final int BG_DARK_COLOR = Color.parseColor("#0A0A0D");
    private static final Pattern CD_FILENAME_STAR = Pattern.compile(
        "(?:^|[;\\s])filename\\*\\s*=\\s*\"?(?:[^';\\s]*'[^';\\s]*')?([^;\"]+)\"?",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern CD_FILENAME = Pattern.compile(
        "(?:^|[;\\s])filename\\s*=\\s*(?:\"((?:\\\\.|[^\"\\\\])*)\"|([^;\\s]+))",
        Pattern.CASE_INSENSITIVE
    );

    private static final class ActivePromptHandle {
        @NonNull final Dialog dialog;
        @Nullable final GeckoSession.PromptDelegate.BasePrompt prompt;
        @Nullable final GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result;
        @Nullable final boolean[] suppressDismissCompletionFlag;

        ActivePromptHandle(
            @NonNull Dialog dialog,
            @Nullable GeckoSession.PromptDelegate.BasePrompt prompt,
            @Nullable GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result,
            @Nullable boolean[] suppressDismissCompletionFlag
        ) {
            this.dialog = dialog;
            this.prompt = prompt;
            this.result = result;
            this.suppressDismissCompletionFlag = suppressDismissCompletionFlag;
        }
    }

    private static final class FileAcceptSpec {
        final boolean acceptsAll;
        final boolean acceptsImages;
        final boolean acceptsVideos;
        final boolean acceptsNonVisual;
        final boolean hasUnresolvedEntry;
        @NonNull final Set<String> resolvedMimes;

        FileAcceptSpec(
            boolean acceptsAll,
            boolean acceptsImages,
            boolean acceptsVideos,
            boolean acceptsNonVisual,
            boolean hasUnresolvedEntry,
            @NonNull Set<String> resolvedMimes
        ) {
            this.acceptsAll = acceptsAll;
            this.acceptsImages = acceptsImages;
            this.acceptsVideos = acceptsVideos;
            this.acceptsNonVisual = acceptsNonVisual;
            this.hasUnresolvedEntry = hasUnresolvedEntry;
            this.resolvedMimes = resolvedMimes;
        }
    }

    private static final class ChoiceRow {
        @Nullable final GeckoSession.PromptDelegate.ChoicePrompt.Choice choice;
        @NonNull final String label;
        final boolean isHeader;
        final boolean disabled;
        final boolean indented;
        boolean checked;

        ChoiceRow(
            @Nullable GeckoSession.PromptDelegate.ChoicePrompt.Choice choice,
            @NonNull String label,
            boolean isHeader,
            boolean disabled,
            boolean indented,
            boolean checked
        ) {
            this.choice = choice;
            this.label = label;
            this.isHeader = isHeader;
            this.disabled = disabled;
            this.indented = indented;
            this.checked = checked;
        }
    }

    private static final class SavedArtifactItem {
        @NonNull final Uri uri;
        @NonNull final String name;
        @NonNull final String mimeType;
        final long sizeBytes;
        final long modifiedMs;
        @Nullable final File backingFile;

        SavedArtifactItem(
            @NonNull Uri uri,
            @NonNull String name,
            @NonNull String mimeType,
            long sizeBytes,
            long modifiedMs,
            @Nullable File backingFile
        ) {
            this.uri = uri;
            this.name = name;
            this.mimeType = mimeType;
            this.sizeBytes = sizeBytes;
            this.modifiedMs = modifiedMs;
            this.backingFile = backingFile;
        }
    }

    private static final class SniffedContent {
        @NonNull final String ext;
        @NonNull final String mimeType;
        final boolean isText;

        SniffedContent(@NonNull String ext, @NonNull String mimeType, boolean isText) {
            this.ext = ext;
            this.mimeType = mimeType;
            this.isText = isText;
        }
    }

    /**
     * Subclasses GeckoView's BasicSelectionActionDelegate (keeping external actions disabled!) to add a
     * native 1-tap "Save file" action right inside Android's text-selection floating toolbar.
     */
    private final class AntigravitySelectionActionDelegate extends BasicSelectionActionDelegate {
        AntigravitySelectionActionDelegate(@NonNull Activity activity) {
            super(activity);
            enableExternalActions(false);
        }

        @NonNull
        @Override
        protected String[] getAllActions() {
            String[] base = super.getAllActions();
            String[] combined = Arrays.copyOf(base, base.length + 1);
            combined[base.length] = ACTION_SAVE_ARTIFACT;
            return combined;
        }

        @Override
        protected boolean isActionAvailable(@NonNull String id) {
            if (ACTION_SAVE_ARTIFACT.equals(id)) {
                return mSelection != null
                    && mSelection.text != null
                    && !mSelection.text.trim().isEmpty()
                    && (mSelection.flags & GeckoSession.SelectionActionDelegate.FLAG_IS_PASSWORD) == 0;
            }
            return super.isActionAvailable(id);
        }

        @Override
        protected void prepareAction(@NonNull String id, @NonNull MenuItem item) {
            if (ACTION_SAVE_ARTIFACT.equals(id)) {
                item.setTitle("Save file");
                return;
            }
            super.prepareAction(id, item);
        }

        @Override
        protected boolean performAction(@NonNull String id, @NonNull MenuItem item) {
            if (ACTION_SAVE_ARTIFACT.equals(id)) {
                if (mSelection != null && mSelection.text != null && !mSelection.text.trim().isEmpty()) {
                    final String selectedText = mSelection.text;
                    clearSelection();
                    mainHandler.post(() -> showSaveArtifactDialog(selectedText));
                    return true;
                }
                return false;
            }
            return super.performAction(id, item);
        }
    }

    private AntigravityApp app;
    private View rootContainer;
    private GeckoView geckoView;
    private GeckoSession geckoSession;
    @Nullable
    private BasicSelectionActionDelegate selectionActionDelegate;

    // Single-GeckoView OAuth/popup session state (zero dual-GeckoView IME/SurfaceView conflicts!)
    private View popupHeaderBar;
    private TextView popupTitleView;
    @Nullable
    private GeckoSession popupSession;
    private boolean popupCanGoBack = false;
    private boolean popupHasAllowedNavigation = false;

    private View loadingOverlay;
    private View errorOverlay;
    private View lockOverlay;
    private View tamperOverlay;
    private View attachingPill;
    private TextView attachingPillText;
    private View downloadPill;
    private TextView downloadPillText;
    private TextView downloadPillOpen;
    private TextView downloadPillAll;
    @Nullable
    private Uri lastSavedUri;
    @Nullable
    private String lastSavedFileName;
    @Nullable
    private String lastSavedMime;
    private TextView errorTitleView;
    private TextView errorMessageView;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private Runnable pendingShowPillRunnable;
    @Nullable
    private Runnable pendingHideDownloadPillRunnable;
    @Nullable
    private Runnable strandedFlowCleanupRunnable;
    @Nullable
    private Runnable autoReconnectRunnable;
    @Nullable
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean networkCallbackRegistered = false;

    // Eagerly initialized in onCreate() so BiometricViewModel rebinds across Activity recreations
    @Nullable
    private BiometricPrompt biometricPrompt;

    // Security, Biometric & Toast throttle state
    private boolean integrityFailed = false;
    private boolean biometricPromptInFlight = false;
    private boolean userDismissedBiometric = false;
    private long lastBlockedToastAt = 0L;

    // Track all active native dialogs so zero windows leak & zero GeckoResults wedge on destroy/lock/nav
    private final List<ActivePromptHandle> activePrompts = new ArrayList<>();

    private ActivityResultLauncher<String> notificationPermissionLauncher;
    private ActivityResultLauncher<String[]> androidPermissionsLauncher;
    private ActivityResultLauncher<String[]> mediaPermissionsLauncher;
    private ActivityResultLauncher<String> cameraCapturePermissionLauncher;
    private ActivityResultLauncher<Intent> filePickerLauncher;
    private ActivityResultLauncher<Intent> shareLauncher;
    private ActivityResultLauncher<IntentSenderRequest> intentSenderLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        app = (AntigravityApp) getApplication();
        app.setActiveActivity(this);

        // Prevent Recents thumbnails & unauthorized screen capture (FLAG_SECURE) + apply persisted Keep Screen Awake
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        applyKeepScreenAwake(isKeepScreenAwakeEnabled(), false);

        // Dark system bars + unified edge-to-edge across Android 8–16
        configureSystemBars();

        setContentView(R.layout.activity_main);
        rootContainer = findViewById(R.id.root_container);
        applySafeInsets();

        geckoView = findViewById(R.id.geckoview);
        popupHeaderBar = findViewById(R.id.popup_header_bar);
        popupTitleView = findViewById(R.id.popup_title);
        View popupCloseButton = findViewById(R.id.popup_close_button);
        loadingOverlay = findViewById(R.id.loading_overlay);
        errorOverlay = findViewById(R.id.error_overlay);
        lockOverlay = findViewById(R.id.lock_overlay);
        tamperOverlay = findViewById(R.id.tamper_overlay);
        attachingPill = findViewById(R.id.attaching_pill);
        attachingPillText = findViewById(R.id.attaching_pill_text);
        downloadPill = findViewById(R.id.download_pill);
        downloadPillText = findViewById(R.id.download_pill_text);
        downloadPillOpen = findViewById(R.id.download_pill_open);
        downloadPillAll = findViewById(R.id.download_pill_all);
        errorTitleView = findViewById(R.id.error_title);
        errorMessageView = findViewById(R.id.error_message);
        Button retryButton = findViewById(R.id.retry_button);
        Button unlockButton = findViewById(R.id.unlock_button);
        Button closeTamperButton = findViewById(R.id.close_tamper_button);

        if (downloadPillOpen != null) {
            downloadPillOpen.setOnClickListener(v -> {
                Uri uri = lastSavedUri;
                String name = lastSavedFileName;
                String mime = lastSavedMime;
                hideDownloadPill();
                if (uri != null && name != null && mime != null) {
                    openSavedArtifact(uri, name, mime);
                }
            });
        }
        if (downloadPillAll != null) {
            downloadPillAll.setOnClickListener(v -> {
                hideDownloadPill();
                showSavedArtifactsSheet();
            });
        }

        // Register Back navigation BEFORE tamper check so Back on tamper_overlay always calls finishAndRemoveTask()
        setupBackNavigation();

        // 1. Cryptographic SHA-256 Runtime APK Signature Tamper Check BEFORE opening GeckoSession
        if (!SecurityGuard.verifyApkSignature(this)) {
            integrityFailed = true;
            geckoView.clearFocus();
            geckoView.setVisibility(View.INVISIBLE);
            loadingOverlay.setVisibility(View.GONE);
            errorOverlay.setVisibility(View.GONE);
            lockOverlay.setVisibility(View.GONE);
            popupHeaderBar.setVisibility(View.GONE);
            tamperOverlay.setVisibility(View.VISIBLE);
            tamperOverlay.requestFocus();
            hideSoftKeyboard();
            closeTamperButton.setOnClickListener(v -> finishAndRemoveTask());
            return;
        }

        // 2. Run Hardware Keystore (StrongBox / TEE AES-256-GCM) seal verification off the main UI thread
        app.runHardwareSealCheckAsync();

        geckoView.setDynamicToolbarMaxHeight(0);
        geckoView.coverUntilFirstPaint(BG_DARK_COLOR);
        popupCloseButton.setOnClickListener(v -> closePopupSession(true));

        // 3. Eagerly instantiate BiometricPrompt in onCreate() so surviving BiometricFragment callbacks
        // always rebind to the live Activity across recreations!
        initBiometricPrompt();
        registerActivityResultLaunchers();

        unlockButton.setOnClickListener(v -> {
            userDismissedBiometric = false;
            triggerBiometricUnlock();
        });

        // Queue any notification tap tag & dynamic launcher shortcut action WITHOUT executing until unlocked!
        queueNotificationClickIntent(getIntent());
        handleIncomingShortcutIntent(getIntent(), false);

        // Enforce cold-start biometric / PIN lock BEFORE attaching or revealing GeckoView
        if (!app.isUnlocked()) {
            if (SecurityGuard.canAuthenticate(this)) {
                applyLockedMask(true);
            } else {
                // Device has no lock screen / biometrics enrolled: unlock gracefully so user is never bricked
                app.setUnlocked(true);
            }
        }

        // Reuse the live process-scoped GeckoSession across activity recreations & background resumes
        geckoSession = app.getOrCreateSession();
        configureSessionDelegates(geckoSession);
        geckoView.setSession(geckoSession);

        retryButton.setOnClickListener(v -> performRetryLoad());

        if (app.hasLoadedOnce() && !app.needsRecovery() && app.isSessionInitialized()) {
            // Instant resume without splash flash when returning to an already-live session
            loadingOverlay.setVisibility(View.GONE);
        }
        if (app.isFullScreen()) {
            applyFullScreenMode(true);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (integrityFailed) return;
        app.setActiveActivity(this);

        // Retry hardware seal cleanly if a transient failure happened on an earlier run
        app.runHardwareSealCheckAsync();
        registerNetworkReconnectCallback();

        boolean hasActiveBiometricFragment =
            getSupportFragmentManager().findFragmentByTag(BIOMETRIC_FRAGMENT_TAG) != null;
        if (hasActiveBiometricFragment) {
            biometricPromptInFlight = true;
        }

        long effectiveRelockMs = app.isHardwareSealFailed() ? 0L : RELOCK_TIMEOUT_MS;

        // Check whether we should re-lock after background timeout (never re-lock on active internal pickers/perms)
        if (app.isInternalFlowActive()) {
            if (!app.hasPendingInternalActivity()) {
                app.setLastBackgroundedAt(0L);
            } else if (!isInMultiWindowMode()) {
                long startedAt = app.getInternalFlowStartedAt();
                if (startedAt > 0L
                    && (SystemClock.elapsedRealtime() - startedAt) > effectiveRelockMs
                    && SecurityGuard.canAuthenticate(this)) {
                    // Mask GeckoView immediately so returning via Recents >60s after abandoning a picker
                    // NEVER flashes unlocked chat during the 600ms ActivityResult grace window!
                    if (geckoView != null) {
                        geckoView.clearFocus();
                        geckoView.setVisibility(View.INVISIBLE);
                    }
                }
            }
        } else if (app.isUnlocked()) {
            long bgAt = app.getLastBackgroundedAt();
            if (bgAt > 0L
                && (SystemClock.elapsedRealtime() - bgAt) > effectiveRelockMs
                && SecurityGuard.canAuthenticate(this)) {
                lockAppNow(true);
            }
            app.setLastBackgroundedAt(0L);
        } else if (SecurityGuard.canAuthenticate(this)) {
            applyLockedMask(true);
            if (!biometricPromptInFlight && !userDismissedBiometric && !hasActiveBiometricFragment) {
                lockOverlay.post(this::triggerBiometricUnlock);
            }
        } else {
            app.setUnlocked(true);
            applyLockedMask(false);
        }

        if (app.isUnlocked()) {
            ensureSessionStartedIfUnlocked();
        } else if (geckoSession != null) {
            geckoSession.setActive(false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (integrityFailed) return;
        app.setActiveActivity(this);

        cancelStrandedFlowCleanup();

        // Clear internal-flow relock suppression after returning from Gallery/Camera/Share/FIDO2/permission dialog.
        // ONLY arm the 600ms stranded-flow timer when MainActivity has ACTUALLY paused once after launching the
        // child activity (prevents killing chained camera launches that cold-start >600ms after CAMERA permission!).
        if (app.isInternalFlowActive()) {
            if (!app.hasPendingInternalActivity()) {
                app.setInternalFlowActive(false);
                app.setLastBackgroundedAt(0L);
                if (app.isUnlocked() && geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                }
            } else if (app.wasInternalActivityPausedOnce()) {
                scheduleStrandedFlowCleanup();
            }
        } else if (app.isUnlocked() && geckoView != null) {
            geckoView.setVisibility(View.VISIBLE);
        }

        if (app.isUnlocked() && geckoView != null && geckoSession != null) {
            GeckoSession activeSession = getDisplayedSession();
            if (activeSession != null && activeSession.isOpen()) {
                activeSession.setActive(true);
            }
            restoreComposerFocus();
        }
    }

    private void scheduleStrandedFlowCleanup() {
        cancelStrandedFlowCleanup();
        strandedFlowCleanupRunnable = () -> {
            strandedFlowCleanupRunnable = null;
            if (isFinishing() || isDestroyed() || isInMultiWindowMode() || !hasWindowFocus()) {
                return;
            }
            runStrandedFlowCleanupIfPending();
        };
        mainHandler.postDelayed(strandedFlowCleanupRunnable, STRANDED_FLOW_CLEANUP_DELAY_MS);
    }

    private void runStrandedFlowCleanupIfPending() {
        if (app.isInternalFlowActive()
            && app.hasPendingInternalActivity()
            && app.wasInternalActivityPausedOnce()) {
            long startedAt = app.getInternalFlowStartedAt();
            dismissStrandedInternalFlows();
            long effectiveRelockMs = app.isHardwareSealFailed() ? 0L : RELOCK_TIMEOUT_MS;
            if (startedAt > 0L
                && (SystemClock.elapsedRealtime() - startedAt) > effectiveRelockMs
                && SecurityGuard.canAuthenticate(this)) {
                lockAppNow(true);
            } else if (app.isUnlocked() && geckoView != null) {
                geckoView.setVisibility(View.VISIBLE);
                restoreComposerFocus();
            }
        }
    }

    @Override
    protected void onPause() {
        // Record that the launched child activity actually took foreground focus (critical for chained
        // CAMERA permission -> Samsung Camera launches!) and cancel any pending stranded-flow timer.
        if (app != null && app.hasPendingInternalActivity()) {
            app.markInternalActivityPaused();
        }
        cancelStrandedFlowCleanup();
        super.onPause();
    }

    @Override
    protected void onStop() {
        cancelStrandedFlowCleanup();
        cancelAutoReconnect();
        unregisterNetworkReconnectCallback();
        if (!biometricPromptInFlight && !isChangingConfigurations()) {
            userDismissedBiometric = false;
        }
        if (!integrityFailed
            && app.isUnlocked()
            && !biometricPromptInFlight
            && !isChangingConfigurations()
            && !app.isInternalFlowActive()) {
            app.setLastBackgroundedAt(SystemClock.elapsedRealtime());
        }
        super.onStop();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || integrityFailed || isFinishing() || isDestroyed()) {
            return;
        }
        // Fix #137 #1: If notification shade / heads-up / pop-up stole focus at t=600ms, re-arm or run
        // stranded-flow cleanup now that focus returned so GeckoView can NEVER stay permanently INVISIBLE!
        if (app.isInternalFlowActive()
            && app.hasPendingInternalActivity()
            && app.wasInternalActivityPausedOnce()
            && strandedFlowCleanupRunnable == null
            && !isInMultiWindowMode()) {
            long startedAt = app.getInternalFlowStartedAt();
            long effectiveRelockMs = app.isHardwareSealFailed() ? 0L : RELOCK_TIMEOUT_MS;
            if (startedAt > 0L && (SystemClock.elapsedRealtime() - startedAt) > effectiveRelockMs) {
                runStrandedFlowCleanupIfPending();
            } else {
                scheduleStrandedFlowCleanup();
            }
        }
        // Android 10–16 requires window focus for ClipboardManager.getPrimaryClip() on Save Clipboard shortcut!
        dispatchPendingShortcutActionIfReady();
        if (canFocusGeckoViewNow()) {
            restoreComposerFocus();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (integrityFailed) return;

        // If user re-launched from home screen icon or launcher shortcut (singleTask) while a child picker/dialog
        // was abandoned, clean up and preserve the original flow start timestamp so 60s auto-relock cannot be bypassed!
        String action = intent != null ? intent.getAction() : null;
        boolean isLauncherOrShortcut = Intent.ACTION_MAIN.equals(action)
            || AntigravityApp.ACTION_OPEN_ARTIFACTS.equals(action)
            || AntigravityApp.ACTION_SAVE_CLIPBOARD.equals(action)
            || AntigravityApp.ACTION_RELOAD.equals(action)
            || AntigravityApp.ACTION_LOCK_NOW.equals(action);
        if (isLauncherOrShortcut) {
            if (app.isInternalFlowActive() || app.hasPendingInternalActivity() || app.getPendingFilePrompt() != null) {
                long startedAt = app.getInternalFlowStartedAt();
                dismissStrandedInternalFlows();
                long effectiveRelockMs = app.isHardwareSealFailed() ? 0L : RELOCK_TIMEOUT_MS;
                if (startedAt > 0L
                    && (SystemClock.elapsedRealtime() - startedAt) > effectiveRelockMs
                    && SecurityGuard.canAuthenticate(this)) {
                    if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                        lockAppNow(true);
                    } else {
                        app.setLastBackgroundedAt(startedAt);
                    }
                }
            }
        }

        queueNotificationClickIntent(intent);
        handleIncomingShortcutIntent(intent, true);

        // Dispatch notification click & queued shortcuts immediately ONLY if Activity is already STARTED & unlocked;
        // otherwise onStart() will run the 60s relock check FIRST before dispatching!
        if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED) && app.isUnlocked()) {
            dispatchPendingNotificationClick();
            dispatchPendingShortcutActionIfReady();
        }
    }

    @Override
    protected void onDestroy() {
        cancelAttachingPillTimer();
        cancelDownloadPillTimer();
        cancelStrandedFlowCleanup();
        cancelAutoReconnect();
        unregisterNetworkReconnectCallback();
        biometricPromptInFlight = false;
        app.clearActiveActivity(this);

        // Dismiss all open dialogs & complete their GeckoResults so zero windows leak or wedge Gecko
        dismissAllActivePrompts(true);

        // Close any transient OAuth popup session cleanly
        closePopupSession(false);

        // Detach explicit BasicSelectionActionDelegate BEFORE releasing GeckoView so dead mActivity never sticks
        if (geckoSession != null && selectionActionDelegate != null
            && geckoSession.getSelectionActionDelegate() == selectionActionDelegate) {
            geckoSession.setSelectionActionDelegate(null);
        }
        selectionActionDelegate = null;

        if (geckoView != null) {
            geckoView.releaseSession();
        }

        if (isFinishing()) {
            // Fully reset session + initialized/loaded flags so next warm launch reloads cleanly (no black screen!)
            app.closeAndResetSession();
        } else {
            // Detach all Activity delegates (zero MainActivity leak!) while keeping live session & crash watcher
            app.detachSessionToIdle();
        }

        super.onDestroy();
    }

    private void initBiometricPrompt() {
        biometricPrompt = new BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                    super.onAuthenticationSucceeded(result);
                    // Always persist unlock state first so recreation mid-prompt never discards a valid unlock!
                    app.setUnlocked(true);
                    app.setLastBackgroundedAt(0L);
                    biometricPromptInFlight = false;
                    userDismissedBiometric = false;
                    if (isFinishing() || isDestroyed()) return;
                    applyLockedMask(false);
                    ensureSessionStartedIfUnlocked();
                    restoreComposerFocus();
                }

                @Override
                public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                    super.onAuthenticationError(errorCode, errString);
                    biometricPromptInFlight = false;
                    userDismissedBiometric = true;
                    if (!isFinishing() && !isDestroyed() && !app.isUnlocked()) {
                        applyLockedMask(true);
                    }
                }

                @Override
                public void onAuthenticationFailed() {
                    super.onAuthenticationFailed();
                    // Keep prompt open for retry
                }
            }
        );
    }

    private void applyLockedMask(boolean locked) {
        if (locked) {
            hideDownloadPill();
            dismissAllActivePrompts(true);
            if (geckoView != null) {
                geckoView.clearFocus();
                geckoView.setVisibility(View.INVISIBLE);
            }
            if (geckoSession != null) {
                geckoSession.setActive(false);
            }
            hideSoftKeyboard();
            if (lockOverlay != null && !integrityFailed) {
                lockOverlay.setVisibility(View.VISIBLE);
                lockOverlay.requestFocus();
            }
        } else {
            if (lockOverlay != null) {
                lockOverlay.setVisibility(View.GONE);
            }
            if (geckoView != null && !integrityFailed) {
                geckoView.setVisibility(View.VISIBLE);
            }
        }
    }

    private void lockAppNow(boolean promptBiometrics) {
        app.setUnlocked(false);
        userDismissedBiometric = false;
        hideDownloadPill();
        dismissAllActivePrompts(true);
        closePopupSession(true);
        applyLockedMask(true);
        if (promptBiometrics
            && !biometricPromptInFlight
            && getSupportFragmentManager().findFragmentByTag(BIOMETRIC_FRAGMENT_TAG) == null) {
            lockOverlay.post(this::triggerBiometricUnlock);
        }
    }

    private void ensureSessionStartedIfUnlocked() {
        if (integrityFailed || !app.isUnlocked() || geckoSession == null || isFinishing() || isDestroyed()) {
            return;
        }
        if (geckoView != null && !app.hasPendingInternalActivity()) {
            geckoView.setVisibility(View.VISIBLE);
        }
        if (app.needsRecovery() || !geckoSession.isOpen()) {
            recoverSession();
        } else {
            GeckoSession target = getDisplayedSession();
            if (geckoView != null && target != null && geckoView.getSession() != target) {
                geckoView.setSession(target);
            }
            if (!app.isSessionInitialized()) {
                app.markSessionInitialized();
                errorOverlay.setVisibility(View.GONE);
                loadingOverlay.setVisibility(View.VISIBLE);
                geckoSession.loadUri(app.getLastAntigravityUrl());
            }
            if (target != null && target.isOpen()) {
                target.setActive(true);
            }
        }
        dispatchPendingNotificationClick();
        dispatchPendingShortcutActionIfReady();
        requestNotificationsPermissionIfNeeded();
    }

    private void triggerBiometricUnlock() {
        if (integrityFailed || biometricPromptInFlight || app.isUnlocked() || isFinishing() || isDestroyed()) {
            return;
        }
        if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
            return;
        }
        if (getSupportFragmentManager().isStateSaved()) {
            return;
        }
        if (getSupportFragmentManager().findFragmentByTag(BIOMETRIC_FRAGMENT_TAG) != null) {
            biometricPromptInFlight = true;
            return;
        }

        if (!SecurityGuard.canAuthenticate(this)) {
            app.setUnlocked(true);
            app.setLastBackgroundedAt(0L);
            applyLockedMask(false);
            ensureSessionStartedIfUnlocked();
            restoreComposerFocus();
            return;
        }

        if (biometricPrompt == null) {
            initBiometricPrompt();
        }

        hideSoftKeyboard();
        biometricPromptInFlight = true;

        BiometricPrompt.PromptInfo promptInfo = new BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Antigravity")
            .setSubtitle("Verify your identity to access your session")
            .setAllowedAuthenticators(SecurityGuard.getAllowedAuthenticators())
            .build();

        try {
            biometricPrompt.authenticate(promptInfo);
        } catch (Exception ex) {
            // NEVER fail-open! Keep lock overlay visible so user can tap Unlock safely.
            biometricPromptInFlight = false;
            userDismissedBiometric = true;
            Log.d(TAG, "BiometricPrompt start deferred: " + ex.getMessage());
            applyLockedMask(true);
        }
    }

    @Nullable
    private GeckoSession getDisplayedSession() {
        return (popupSession != null && popupHeaderBar != null && popupHeaderBar.getVisibility() == View.VISIBLE)
            ? popupSession
            : geckoSession;
    }

    private boolean isBlockingOverlayVisible() {
        return (lockOverlay != null && lockOverlay.getVisibility() == View.VISIBLE)
            || (tamperOverlay != null && tamperOverlay.getVisibility() == View.VISIBLE)
            || (errorOverlay != null && errorOverlay.getVisibility() == View.VISIBLE);
    }

    private boolean canFocusGeckoViewNow() {
        return !integrityFailed
            && !isFinishing()
            && !isDestroyed()
            && app.isUnlocked()
            && geckoView != null
            && geckoView.getVisibility() == View.VISIBLE
            && !isBlockingOverlayVisible();
    }

    private void dismissStrandedInternalFlows() {
        app.setPendingInternalActivity(false);
        app.setInternalFlowActive(false);
        app.setLastBackgroundedAt(0L);

        GeckoSession.PromptDelegate.FilePrompt fp = app.getPendingFilePrompt();
        GeckoResult<GeckoSession.PromptDelegate.PromptResponse> fr = app.getPendingFileResult();
        File cap = app.getPendingCaptureFile();
        app.clearPendingFileUpload();
        if (cap != null && cap.exists()) {
            //noinspection ResultOfMethodCallIgnored
            cap.delete();
        }
        if (fp != null && fr != null) {
            dismissPromptSafely(fp, fr);
        }

        GeckoSession.PromptDelegate.SharePrompt sp = app.getPendingSharePrompt();
        GeckoResult<GeckoSession.PromptDelegate.PromptResponse> sr = app.getPendingShareResult();
        app.clearPendingShare();
        if (sp != null && sr != null && !sp.isComplete()) {
            completeOnce(sr, sp.confirm(GeckoSession.PromptDelegate.SharePrompt.Result.ABORT));
        }

        GeckoResult<Intent> fidoResult = app.consumePendingIntentSenderResult();
        if (fidoResult != null) {
            try {
                fidoResult.completeExceptionally(new Exception("Cancelled"));
            } catch (IllegalStateException ignored) {
            }
        }

        GeckoSession.PermissionDelegate.Callback permCb = app.consumePendingAndroidPermCallback();
        if (permCb != null) {
            try {
                permCb.reject();
            } catch (Exception ignored) {
            }
        }

        AntigravityApp.PendingMediaRequest mediaReq = app.consumePendingMediaRequest();
        if (mediaReq != null) {
            try {
                mediaReq.callback.reject();
            } catch (Exception ignored) {
            }
        }
    }

    private void cancelStrandedFlowCleanup() {
        if (strandedFlowCleanupRunnable != null) {
            mainHandler.removeCallbacks(strandedFlowCleanupRunnable);
            strandedFlowCleanupRunnable = null;
        }
    }

    private void hideSoftKeyboard() {
        try {
            Window window = getWindow();
            if (window != null) {
                View decorView = window.getDecorView();
                WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, decorView);
                if (controller != null) {
                    controller.hide(WindowInsetsCompat.Type.ime());
                }
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    View focused = getCurrentFocus();
                    imm.hideSoftInputFromWindow(
                        (focused != null ? focused : decorView).getWindowToken(),
                        0
                    );
                }
            }
        } catch (Exception ignored) {
        }
    }

    void restoreComposerFocus() {
        if (!canFocusGeckoViewNow() || !hasWindowFocus()) return;
        GeckoSession displayed = getDisplayedSession();
        if (displayed != null && displayed.isOpen()) {
            displayed.setActive(true);
        }
        geckoView.requestFocus();
        if (rootContainer != null) {
            ViewCompat.requestApplyInsets(rootContainer);
        }
    }

    private void scheduleAttachingPill(@NonNull String label) {
        cancelAttachingPillTimer();
        pendingShowPillRunnable = () -> {
            if (!isFinishing() && !isDestroyed() && attachingPill != null) {
                if (attachingPillText != null) {
                    attachingPillText.setText(label);
                }
                attachingPill.setVisibility(View.VISIBLE);
            }
        };
        mainHandler.postDelayed(pendingShowPillRunnable, ATTACHING_PILL_DELAY_MS);
    }

    void hideAttachingPill() {
        cancelAttachingPillTimer();
        if (attachingPill != null) {
            attachingPill.setVisibility(View.GONE);
        }
    }

    private void cancelAttachingPillTimer() {
        if (pendingShowPillRunnable != null) {
            mainHandler.removeCallbacks(pendingShowPillRunnable);
            pendingShowPillRunnable = null;
        }
    }

    private void showDownloadSavedPill(
        @NonNull Uri savedUri,
        @NonNull String fileName,
        @NonNull String mimeType
    ) {
        if (isFinishing() || isDestroyed() || !app.isUnlocked() || isBlockingOverlayVisible()) {
            return;
        }
        cancelDownloadPillTimer();
        lastSavedUri = savedUri;
        lastSavedFileName = fileName;
        lastSavedMime = mimeType;
        if (downloadPillText != null) {
            downloadPillText.setText("Saved " + fileName);
        }
        if (downloadPill != null) {
            downloadPill.setVisibility(View.VISIBLE);
        }
        performConfirmHaptic();
        pendingHideDownloadPillRunnable = this::hideDownloadPill;
        mainHandler.postDelayed(pendingHideDownloadPillRunnable, DOWNLOAD_PILL_AUTO_HIDE_MS);
    }

    private void hideDownloadPill() {
        cancelDownloadPillTimer();
        if (downloadPill != null) {
            downloadPill.setVisibility(View.GONE);
        }
    }

    private void cancelDownloadPillTimer() {
        if (pendingHideDownloadPillRunnable != null) {
            mainHandler.removeCallbacks(pendingHideDownloadPillRunnable);
            pendingHideDownloadPillRunnable = null;
        }
    }

    private void performConfirmHaptic() {
        if (rootContainer == null || isFinishing() || isDestroyed()) return;
        try {
            int constant = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? HapticFeedbackConstants.CONFIRM
                : HapticFeedbackConstants.VIRTUAL_KEY;
            rootContainer.performHapticFeedback(constant);
        } catch (Exception ignored) {
        }
    }

    private boolean isKeepScreenAwakeEnabled() {
        return getSharedPreferences(APP_PREFS, MODE_PRIVATE).getBoolean(PREF_KEEP_SCREEN_AWAKE, true);
    }

    private void applyKeepScreenAwake(boolean enabled, boolean persist) {
        if (persist) {
            getSharedPreferences(APP_PREFS, MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_KEEP_SCREEN_AWAKE, enabled)
                .apply();
        }
        Window w = getWindow();
        if (w != null) {
            if (enabled) {
                w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } else {
                w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        }
    }

    private void performRetryLoad() {
        if (!app.isUnlocked() || geckoSession == null || isFinishing() || isDestroyed()) return;
        errorOverlay.setVisibility(View.GONE);
        loadingOverlay.setVisibility(View.VISIBLE);
        if (!geckoSession.isOpen()) {
            // Must releaseSession() BEFORE open() so GeckoView re-binds a live SurfaceInfo!
            geckoView.releaseSession();
            geckoSession.open(app.getGeckoRuntime());
            geckoView.coverUntilFirstPaint(BG_DARK_COLOR);
            geckoView.setSession(geckoSession);
            app.clearSessionInitialized();
        }
        if (app.isSessionInitialized() && app.hasLoadedOnce()) {
            geckoSession.reload();
        } else {
            app.markSessionInitialized();
            geckoSession.loadUri(app.getLastAntigravityUrl());
        }
    }

    private void performReloadCurrentPage() {
        if (!app.isUnlocked() || isFinishing() || isDestroyed()) return;
        if (errorOverlay != null && errorOverlay.getVisibility() == View.VISIBLE) {
            performRetryLoad();
            return;
        }
        GeckoSession target = getDisplayedSession();
        if (target != null && target.isOpen()) {
            target.reload();
            postToast("Reloading...");
        } else {
            performRetryLoad();
        }
    }

    private void registerNetworkReconnectCallback() {
        if (networkCallbackRegistered) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            if (networkCallback == null) {
                networkCallback = new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onCapabilitiesChanged(
                        @NonNull Network network,
                        @NonNull NetworkCapabilities caps
                    ) {
                        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                            && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                            scheduleAutoReconnectIfOffline();
                        }
                    }
                };
            }
            cm.registerDefaultNetworkCallback(networkCallback);
            networkCallbackRegistered = true;
        } catch (Exception ex) {
            Log.d(TAG, "NetworkCallback register skipped: " + ex.getMessage());
        }
    }

    private void unregisterNetworkReconnectCallback() {
        if (!networkCallbackRegistered || networkCallback == null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                cm.unregisterNetworkCallback(networkCallback);
            }
        } catch (Exception ignored) {
        } finally {
            networkCallbackRegistered = false;
        }
    }

    private void scheduleAutoReconnectIfOffline() {
        mainHandler.post(() -> {
            if (isFinishing()
                || isDestroyed()
                || integrityFailed
                || !app.isUnlocked()
                || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)
                || errorOverlay == null
                || errorOverlay.getVisibility() != View.VISIBLE) {
                return;
            }
            cancelAutoReconnect();
            autoReconnectRunnable = () -> {
                autoReconnectRunnable = null;
                if (isFinishing()
                    || isDestroyed()
                    || integrityFailed
                    || !app.isUnlocked()
                    || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)
                    || errorOverlay == null
                    || errorOverlay.getVisibility() != View.VISIBLE) {
                    return;
                }
                postToast("Back online — reconnecting...");
                performRetryLoad();
            };
            mainHandler.postDelayed(autoReconnectRunnable, AUTO_RECONNECT_DEBOUNCE_MS);
        });
    }

    private void cancelAutoReconnect() {
        if (autoReconnectRunnable != null) {
            mainHandler.removeCallbacks(autoReconnectRunnable);
            autoReconnectRunnable = null;
        }
    }

    private void recoverSession() {
        if (geckoSession == null) return;
        mainHandler.post(() -> {
            if (isFinishing()
                || isDestroyed()
                || !app.isUnlocked()
                || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                app.setNeedsRecovery(true);
                return;
            }
            app.setNeedsRecovery(false);
            closePopupSession(false);
            errorOverlay.setVisibility(View.GONE);
            loadingOverlay.setVisibility(View.VISIBLE);
            try {
                GeckoRuntime runtime = app.getGeckoRuntime();
                // Critical: releaseSession() BEFORE open() + setSession() so GeckoView re-acquires
                // a live SurfaceInfo after Samsung Freecess onKill / onCrash (eliminates permanent black screen!).
                if (geckoView != null) {
                    geckoView.releaseSession();
                }
                if (!geckoSession.isOpen()) {
                    geckoSession.open(runtime);
                }
                if (geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                    geckoView.coverUntilFirstPaint(BG_DARK_COLOR);
                    geckoView.setSession(geckoSession);
                }
                app.markSessionInitialized();
                geckoSession.setActive(true);
                geckoSession.loadUri(app.getLastAntigravityUrl());
            } catch (Exception ex) {
                Log.d(TAG, "Session recovery error: " + ex.getMessage());
            }
        });
    }

    private void configureSystemBars() {
        Window window = getWindow();
        // Unified edge-to-edge across Android 8–16 so WindowInsetsCompat.Type.ime() works consistently.
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(BG_DARK_COLOR);
        window.setNavigationBarColor(BG_DARK_COLOR);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setNavigationBarContrastEnforced(false);
            window.setStatusBarContrastEnforced(false);
        }

        View decorView = window.getDecorView();
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, decorView);
        if (controller != null) {
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }
    }

    private void applySafeInsets() {
        View root = rootContainer;
        if (root == null) return;

        // Apply systemBars + displayCutout + IME insets cleanly (skipping bar padding while fullscreen)
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            if (app != null && app.isFullScreen()) {
                v.setPadding(0, 0, 0, ime.bottom);
            } else {
                Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
                );
                int bottom = Math.max(bars.bottom, ime.bottom);
                v.setPadding(bars.left, bars.top, bars.right, bottom);
            }
            return WindowInsetsCompat.CONSUMED;
        });

        // Re-apply insets cleanly when keyboard animation finishes (never mutating root padding at 120Hz in onProgress!)
        ViewCompat.setWindowInsetsAnimationCallback(
            root,
            new WindowInsetsAnimationCompat.Callback(WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                @NonNull
                @Override
                public WindowInsetsCompat onProgress(
                    @NonNull WindowInsetsCompat insets,
                    @NonNull List<WindowInsetsAnimationCompat> runningAnimations
                ) {
                    return insets;
                }

                @Override
                public void onEnd(@NonNull WindowInsetsAnimationCompat animation) {
                    super.onEnd(animation);
                    ViewCompat.requestApplyInsets(root);
                }
            }
        );

        ViewCompat.requestApplyInsets(root);
    }

    private void applyFullScreenMode(boolean fullScreen) {
        app.setFullScreen(fullScreen);
        if (isFinishing() || isDestroyed()) return;
        Window window = getWindow();
        if (window != null) {
            WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, window.getDecorView());
            if (controller != null) {
                if (fullScreen) {
                    controller.setSystemBarsBehavior(
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    );
                    controller.hide(WindowInsetsCompat.Type.systemBars());
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars());
                }
            }
        }
        if (rootContainer != null) {
            ViewCompat.requestApplyInsets(rootContainer);
        }
    }

    @NonNull
    GeckoResult<Intent> launchPendingIntentForGecko(@NonNull PendingIntent pendingIntent) {
        if (isFinishing() || isDestroyed() || !app.isUnlocked()) {
            return GeckoResult.fromException(new IllegalStateException("Activity unavailable"));
        }
        GeckoResult<Intent> prev = app.consumePendingIntentSenderResult();
        if (prev != null) {
            try {
                prev.completeExceptionally(new Exception("Superseded"));
            } catch (IllegalStateException ignored) {
            }
        }
        GeckoResult<Intent> res = new GeckoResult<>();
        app.setPendingIntentSenderResult(res);
        app.markInternalActivityLaunched();
        try {
            IntentSenderRequest req = new IntentSenderRequest.Builder(pendingIntent.getIntentSender()).build();
            intentSenderLauncher.launch(req);
        } catch (Exception ex) {
            app.setPendingInternalActivity(false);
            app.setInternalFlowActive(false);
            GeckoResult<Intent> failed = app.consumePendingIntentSenderResult();
            if (failed != null) {
                try {
                    failed.completeExceptionally(ex);
                } catch (IllegalStateException ignored) {
                }
            }
        }
        return res;
    }

    private void registerActivityResultLaunchers() {
        notificationPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            granted -> {
                app.setPendingInternalActivity(false);
                app.setLastBackgroundedAt(0L);
                if (app.isUnlocked() && geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                }
            }
        );

        intentSenderLauncher = registerForActivityResult(
            new ActivityResultContracts.StartIntentSenderForResult(),
            result -> {
                app.setPendingInternalActivity(false);
                app.setLastBackgroundedAt(0L);
                if (app.isUnlocked() && geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                }
                GeckoResult<Intent> res = app.consumePendingIntentSenderResult();
                if (res != null) {
                    try {
                        if (result.getResultCode() == Activity.RESULT_OK) {
                            res.complete(result.getData());
                        } else {
                            res.completeExceptionally(
                                new Exception("IntentSender cancelled (code=" + result.getResultCode() + ")")
                            );
                        }
                    } catch (IllegalStateException ignored) {
                    }
                }
                restoreComposerFocus();
            }
        );

        androidPermissionsLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            results -> {
                app.setPendingInternalActivity(false);
                app.setLastBackgroundedAt(0L);
                if (app.isUnlocked() && geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                }
                GeckoSession.PermissionDelegate.Callback cb = app.consumePendingAndroidPermCallback();
                if (cb == null) return;

                boolean allGranted = !results.isEmpty();
                for (Boolean granted : results.values()) {
                    if (!Boolean.TRUE.equals(granted)) {
                        allGranted = false;
                        break;
                    }
                }
                if (allGranted) {
                    cb.grant();
                } else {
                    cb.reject();
                }
            }
        );

        mediaPermissionsLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            results -> {
                app.setPendingInternalActivity(false);
                app.setLastBackgroundedAt(0L);
                if (app.isUnlocked() && geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                }
                AntigravityApp.PendingMediaRequest req = app.consumePendingMediaRequest();
                if (req == null) return;

                boolean hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED;
                boolean hasCam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED;

                GeckoSession.PermissionDelegate.MediaSource grantedVideo =
                    (req.videoSource != null && hasCam) ? req.videoSource : null;
                GeckoSession.PermissionDelegate.MediaSource grantedAudio =
                    (req.audioSource != null && hasMic) ? req.audioSource : null;

                if (grantedVideo != null || grantedAudio != null) {
                    req.callback.grant(grantedVideo, grantedAudio);
                } else {
                    req.callback.reject();
                }
            }
        );

        cameraCapturePermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            granted -> {
                app.setPendingInternalActivity(false);
                app.setLastBackgroundedAt(0L);
                if (app.isUnlocked() && geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                }
                GeckoSession.PromptDelegate.FilePrompt prompt = app.getPendingFilePrompt();
                GeckoResult<GeckoSession.PromptDelegate.PromptResponse> res = app.getPendingFileResult();
                File captureFile = app.getPendingCaptureFile();
                if (prompt == null || res == null) {
                    return;
                }
                if (Boolean.TRUE.equals(granted) && captureFile != null) {
                    boolean isVideo = captureFile.getName().endsWith(".mp4");
                    launchCameraCaptureOrFallback(prompt, res, captureFile, isVideo);
                } else {
                    if (captureFile != null && captureFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        captureFile.delete();
                    }
                    app.setPendingCaptureFile(null);
                    FileAcceptSpec spec = parseFileAcceptSpec(prompt);
                    if (spec.acceptsImages || spec.acceptsVideos) {
                        postToast("Camera permission required — opening Photos");
                        launchIntentCandidatesOrDismiss(buildPhotoPickerIntents(prompt, spec), prompt, res);
                    } else {
                        postToast("Camera permission required — opening Files");
                        launchIntentCandidatesOrDismiss(buildDocumentPickerIntents(prompt, spec), prompt, res);
                    }
                }
            }
        );

        shareLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                app.setPendingInternalActivity(false);
                app.setLastBackgroundedAt(0L);
                if (app.isUnlocked() && geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                }
                GeckoSession.PromptDelegate.SharePrompt prompt = app.getPendingSharePrompt();
                GeckoResult<GeckoSession.PromptDelegate.PromptResponse> res = app.getPendingShareResult();
                app.clearPendingShare();
                if (prompt != null && res != null && !prompt.isComplete()) {
                    completeOnce(res, prompt.confirm(GeckoSession.PromptDelegate.SharePrompt.Result.SUCCESS));
                }
                restoreComposerFocus();
            }
        );

        filePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                app.setPendingInternalActivity(false);
                app.setLastBackgroundedAt(0L);
                if (app.isUnlocked() && geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                }

                GeckoSession.PromptDelegate.FilePrompt prompt = app.getPendingFilePrompt();
                GeckoResult<GeckoSession.PromptDelegate.PromptResponse> res = app.getPendingFileResult();
                File captureFile = app.getPendingCaptureFile();
                app.clearPendingFileUpload();
                if (prompt == null || res == null) {
                    if (captureFile != null && captureFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        captureFile.delete();
                    }
                    restoreComposerFocus();
                    return;
                }

                if (result.getResultCode() != Activity.RESULT_OK) {
                    if (captureFile != null && captureFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        captureFile.delete();
                    }
                    dismissPromptSafely(prompt, res);
                    restoreComposerFocus();
                    return;
                }

                final Context appContext = getApplicationContext();
                Intent data = result.getData();

                // Case 1A: Camera photo/video capture with EXTRA_OUTPUT (data is typically null!)
                if (captureFile != null && captureFile.exists() && captureFile.length() > 0L) {
                    final long uploadGen = app.nextUploadGeneration();
                    scheduleAttachingPill(
                        captureFile.getName().endsWith(".mp4") ? "Attaching video..." : "Attaching photo..."
                    );
                    app.getUploadExecutor().execute(() -> {
                        File finalFile = maybeTranscodeHeicFile(captureFile, null, null);
                        List<Uri> prepared = Collections.singletonList(Uri.fromFile(finalFile));
                        completeFileUploadOnMainThread(prompt, res, prepared, uploadGen, 1);
                    });
                    return;
                }

                // Case 1B: Camera app ignored EXTRA_OUTPUT and returned inline Bitmap extra ("data")
                if (captureFile != null) {
                    if (captureFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        captureFile.delete();
                    }
                    Bitmap inlineBitmap = extractInlineCameraBitmap(data);
                    if (inlineBitmap != null) {
                        final long uploadGen = app.nextUploadGeneration();
                        scheduleAttachingPill("Attaching photo...");
                        app.getUploadExecutor().execute(() -> {
                            Uri savedUri = saveInlineBitmapToUploadCache(appContext, inlineBitmap);
                            List<Uri> prepared = savedUri != null
                                ? Collections.singletonList(savedUri)
                                : Collections.emptyList();
                            completeFileUploadOnMainThread(prompt, res, prepared, uploadGen, 1);
                        });
                        return;
                    }
                }

                if (data == null) {
                    dismissPromptSafely(prompt, res);
                    restoreComposerFocus();
                    return;
                }

                // Case 2: webkitdirectory Folder upload (ACTION_OPEN_DOCUMENT_TREE returns a tree URI).
                // Keep Folder confirm() off-UI-thread because GeckoView's IntentUtils.traverseTreeUri does disk/SAF I/O!
                if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.FOLDER) {
                    Uri treeUri = data.getData();
                    if (treeUri == null) {
                        dismissPromptSafely(prompt, res);
                        restoreComposerFocus();
                        return;
                    }
                    final long uploadGen = app.nextUploadGeneration();
                    scheduleAttachingPill("Attaching folder...");
                    app.getUploadExecutor().execute(() -> {
                        GeckoSession.PromptDelegate.PromptResponse response;
                        boolean failed = false;
                        try {
                            response = prompt.confirm(appContext, treeUri);
                        } catch (Exception ex) {
                            failed = true;
                            Log.d(TAG, "Folder upload confirm error: " + ex.getMessage());
                            response = !prompt.isComplete() ? prompt.dismiss() : null;
                        }
                        finishFolderUploadOnMainThread(res, response, uploadGen, failed);
                    });
                    return;
                }

                // Case 3: Standard single/multiple photo, video, cloud, or document upload
                List<Uri> pickedUris = new ArrayList<>();
                ClipData clipData = data.getClipData();
                if (clipData != null && clipData.getItemCount() > 0) {
                    for (int i = 0; i < clipData.getItemCount(); i++) {
                        Uri u = clipData.getItemAt(i).getUri();
                        if (u != null) pickedUris.add(u);
                    }
                }
                // Guard against ClipData entries with null URI: still check data.getData() if pickedUris is empty!
                if (pickedUris.isEmpty() && data.getData() != null) {
                    pickedUris.add(data.getData());
                }

                if (pickedUris.isEmpty()) {
                    dismissPromptSafely(prompt, res);
                    restoreComposerFocus();
                    return;
                }

                // GeckoView throws IllegalArgumentException if SINGLE receives != 1 URI.
                if (prompt.type != GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE && pickedUris.size() > 1) {
                    pickedUris = new ArrayList<>(pickedUris.subList(0, 1));
                }

                // ZERO ContentResolver query / openInputStream / HEIC transcode on UI thread!
                final List<Uri> urisToCopy = pickedUris;
                final int requestedCount = urisToCopy.size();
                final long uploadGen = app.nextUploadGeneration();
                final String pillText = buildAttachingLabel(prompt, requestedCount);
                scheduleAttachingPill(pillText);

                app.getUploadExecutor().execute(() -> {
                    List<Uri> preparedUris = new ArrayList<>(requestedCount);
                    for (Uri rawUri : urisToCopy) {
                        Uri prepared = copyPickedUriOffUiThread(appContext, rawUri);
                        if (prepared != null) {
                            preparedUris.add(prepared);
                        }
                    }
                    // Call FilePrompt.confirm() strictly on MAIN UI THREAD (O(1) for file:// URIs;
                    // avoids GeckoView PromptController$PromptStorage unsynchronized HashMap races!).
                    completeFileUploadOnMainThread(prompt, res, preparedUris, uploadGen, requestedCount);
                });
            }
        );
    }

    /**
     * Completes a prepared file:// upload strictly on the main UI thread:
     * 1. Ensures displayed GeckoSession is active BEFORE completing the prompt.
     * 2. Calls FilePrompt.confirm(appContext, ...) on the UI thread (O(1) path lookup for file:// URIs).
     * 3. Completes GeckoResult and shows clear error/partial-failure toasts.
     * 4. Defers restoreComposerFocus() slightly (80ms) so the page's <input type="file"> change event runs cleanly.
     */
    private void completeFileUploadOnMainThread(
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> res,
        @NonNull List<Uri> preparedUris,
        long uploadGen,
        int requestedCount
    ) {
        final Context appContext = app.getApplicationContext();
        mainHandler.post(() -> {
            MainActivity active = app.getActiveActivity();
            if (active != null && uploadGen == app.currentUploadGeneration()) {
                active.hideAttachingPill();
            }

            if (active != null && active.app.isUnlocked()) {
                GeckoSession displayed = active.getDisplayedSession();
                if (displayed != null && displayed.isOpen()) {
                    displayed.setActive(true);
                }
            }

            boolean allFailed = preparedUris.isEmpty();
            GeckoSession.PromptDelegate.PromptResponse response;
            try {
                if (preparedUris.isEmpty()) {
                    response = !prompt.isComplete() ? prompt.dismiss() : null;
                } else if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE) {
                    response = prompt.confirm(appContext, preparedUris.toArray(new Uri[0]));
                } else {
                    response = prompt.confirm(appContext, preparedUris.get(0));
                }
            } catch (Exception ex) {
                allFailed = true;
                Log.d(TAG, "UI-thread FilePrompt confirm error: " + ex.getMessage());
                response = !prompt.isComplete() ? prompt.dismiss() : null;
            }

            if (response != null) {
                completeOnce(res, response);
            }

            if (allFailed) {
                Toast.makeText(appContext, "Could not attach selected file", Toast.LENGTH_SHORT).show();
            } else {
                if (active != null) {
                    active.performConfirmHaptic();
                }
                if (requestedCount > preparedUris.size()) {
                    int missed = requestedCount - preparedUris.size();
                    Toast.makeText(
                        appContext,
                        "Could not attach " + missed + " of " + requestedCount + " files",
                        Toast.LENGTH_SHORT
                    ).show();
                }
            }

            mainHandler.postDelayed(() -> {
                MainActivity live = app.getActiveActivity();
                if (live != null && live.activePrompts.isEmpty()) {
                    live.restoreComposerFocus();
                }
            }, POST_UPLOAD_FOCUS_DELAY_MS);
        });
    }

    private void finishFolderUploadOnMainThread(
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> res,
        @Nullable GeckoSession.PromptDelegate.PromptResponse finalResponse,
        long uploadGen,
        boolean failed
    ) {
        final Context appContext = app.getApplicationContext();
        mainHandler.post(() -> {
            MainActivity active = app.getActiveActivity();
            if (active != null && uploadGen == app.currentUploadGeneration()) {
                active.hideAttachingPill();
            }
            if (active != null && active.app.isUnlocked()) {
                GeckoSession displayed = active.getDisplayedSession();
                if (displayed != null && displayed.isOpen()) {
                    displayed.setActive(true);
                }
            }
            if (finalResponse != null) {
                completeOnce(res, finalResponse);
            }
            if (failed) {
                Toast.makeText(appContext, "Could not attach selected folder", Toast.LENGTH_SHORT).show();
            }
            mainHandler.postDelayed(() -> {
                MainActivity live = app.getActiveActivity();
                if (live != null && live.activePrompts.isEmpty()) {
                    live.restoreComposerFocus();
                }
            }, POST_UPLOAD_FOCUS_DELAY_MS);
        });
    }

    @Nullable
    private static Bitmap extractInlineCameraBitmap(@Nullable Intent data) {
        if (data == null) return null;
        Bundle extras = data.getExtras();
        if (extras == null) return null;
        Object raw = extras.get("data");
        return (raw instanceof Bitmap) ? (Bitmap) raw : null;
    }

    @Nullable
    private static Uri saveInlineBitmapToUploadCache(@NonNull Context appContext, @NonNull Bitmap bitmap) {
        File uploadsRoot = new File(appContext.getCacheDir(), "ag_uploads");
        File batchDir = new File(uploadsRoot, UUID.randomUUID().toString());
        if (!batchDir.exists() && !batchDir.mkdirs()) {
            return null;
        }
        File outFile = new File(batchDir, "camera_photo.jpg");
        try (FileOutputStream out = new FileOutputStream(outFile)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, HEIC_JPEG_QUALITY, out)) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
                return null;
            }
            out.flush();
            return outFile.length() > 0L ? Uri.fromFile(outFile) : null;
        } catch (Exception ex) {
            Log.d(TAG, "Inline camera bitmap save failed: " + ex.getMessage());
            if (outFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
            return null;
        }
    }

    @NonNull
    private static String buildAttachingLabel(
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        int count
    ) {
        if (count > 1) {
            return "Attaching " + count + " files...";
        }
        FileAcceptSpec spec = parseFileAcceptSpec(prompt);
        if (spec.acceptsImages && !spec.acceptsNonVisual && !spec.acceptsVideos) {
            return "Attaching photo...";
        }
        if (spec.acceptsVideos && !spec.acceptsImages && !spec.acceptsNonVisual) {
            return "Attaching video...";
        }
        return "Attaching file...";
    }

    /**
     * Streams a picked content:// URI (including Google Drive virtual documents via openTypedAssetFileDescriptor)
     * completely off the main UI thread into cache/ag_uploads/<uuid>/<normalized_name.ext>, sniffs magic bytes
     * so GeckoView's File.createFromFileName() always assigns the exact DOM MIME type, and auto-transcodes
     * Samsung S25+ HEIC/HEIF camera photos to JPEG on API 28+ for full GeckoView compatibility.
     */
    @Nullable
    private static Uri copyPickedUriOffUiThread(
        @NonNull Context appContext,
        @NonNull Uri rawUri
    ) {
        if ("file".equalsIgnoreCase(rawUri.getScheme())) {
            String path = rawUri.getPath();
            if (path != null) {
                File f = new File(path);
                if (f.exists() && f.length() > 0L) {
                    File transcoded = maybeTranscodeHeicFile(f, null, null);
                    return Uri.fromFile(transcoded);
                }
            }
            return rawUri;
        }

        ContentResolver resolver = appContext.getContentResolver();
        String streamMime = null;
        try {
            streamMime = resolver.getType(rawUri);
        } catch (Exception ignored) {
        }

        InputStream in = null;
        try {
            in = resolver.openInputStream(rawUri);
        } catch (Exception ex) {
            Log.d(TAG, "openInputStream failed, attempting virtual stream fallback: " + ex.getMessage());
        }

        // Virtual documents (e.g. Google Drive Docs/Sheets/Slides) require openTypedAssetFileDescriptor
        if (in == null) {
            try {
                String[] streamTypes = resolver.getStreamTypes(rawUri, "*/*");
                String exportMime = pickPreferredExportMime(streamTypes);
                if (exportMime != null) {
                    AssetFileDescriptor afd = resolver.openTypedAssetFileDescriptor(rawUri, exportMime, null);
                    if (afd != null) {
                        try {
                            in = afd.createInputStream();
                            streamMime = exportMime;
                        } catch (Exception inner) {
                            closeQuietly(afd);
                            throw inner;
                        }
                    }
                }
            } catch (Exception ex) {
                Log.d(TAG, "Virtual document stream open failed: " + ex.getMessage());
            }
        }

        if (in == null) {
            return null;
        }

        String rawName = resolveRawDisplayName(resolver, rawUri);
        File uploadsRoot = new File(appContext.getCacheDir(), "ag_uploads");
        File batchDir = new File(uploadsRoot, UUID.randomUUID().toString());
        if (!batchDir.exists() && !batchDir.mkdirs()) {
            closeQuietly(in);
            return null;
        }
        File tempFile = new File(batchDir, "upload_tmp");

        byte[] header = new byte[32];
        int headerLen = 0;
        long totalBytes = 0L;
        try (InputStream autoIn = in; FileOutputStream out = new FileOutputStream(tempFile)) {
            byte[] buf = new byte[65536];
            int read;
            while ((read = autoIn.read(buf)) != -1) {
                if (read > 0) {
                    if (headerLen < header.length) {
                        int copy = Math.min(read, header.length - headerLen);
                        System.arraycopy(buf, 0, header, headerLen, copy);
                        headerLen += copy;
                    }
                    out.write(buf, 0, read);
                    totalBytes += read;
                }
            }
            out.flush();
            if (totalBytes <= 0L) {
                // Reject 0-byte failed/cloud-placeholder downloads cleanly
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
                return null;
            }
        } catch (Exception ex) {
            Log.d(TAG, "Background upload stream copy error: " + ex.getMessage());
            try {
                if (tempFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tempFile.delete();
                }
            } catch (Exception ignored) {
            }
            return null;
        }

        String sniffedExt = sniffExtensionFromHeader(header, headerLen);
        String finalName = buildNormalizedUploadFileName(rawName, sniffedExt, streamMime);
        File finalFile = new File(batchDir, finalName);
        if (!tempFile.renameTo(finalFile)) {
            finalFile = tempFile;
        }

        // Auto-transcode Samsung S25+ HEIC/HEIF camera images to JPEG for GeckoView 153 compatibility
        File readyFile = maybeTranscodeHeicFile(finalFile, sniffedExt, streamMime);
        return Uri.fromFile(readyFile);
    }

    @Nullable
    private static String pickPreferredExportMime(@Nullable String[] streamTypes) {
        if (streamTypes == null || streamTypes.length == 0) return null;
        String[] preferred = {
            "application/pdf",
            "image/png",
            "image/jpeg",
            "text/plain",
            "text/csv"
        };
        for (String want : preferred) {
            for (String candidate : streamTypes) {
                if (candidate != null && candidate.trim().equalsIgnoreCase(want)) {
                    return want;
                }
            }
        }
        for (String candidate : streamTypes) {
            if (candidate != null) {
                String c = candidate.trim();
                if (!c.isEmpty() && !c.equals("*/*")) {
                    return c;
                }
            }
        }
        return null;
    }

    @Nullable
    private static String sniffExtensionFromHeader(@NonNull byte[] buf, int len) {
        if (len >= 8
            && (buf[0] & 0xFF) == 0x89 && buf[1] == 0x50 && buf[2] == 0x4E && buf[3] == 0x47
            && buf[4] == 0x0D && buf[5] == 0x0A && buf[6] == 0x1A && buf[7] == 0x0A) {
            return "png";
        }
        if (len >= 3
            && (buf[0] & 0xFF) == 0xFF && (buf[1] & 0xFF) == 0xD8 && (buf[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (len >= 6
            && buf[0] == 'G' && buf[1] == 'I' && buf[2] == 'F' && buf[3] == '8'
            && (buf[4] == '7' || buf[4] == '9') && buf[5] == 'a') {
            return "gif";
        }
        if (len >= 12
            && buf[0] == 'R' && buf[1] == 'I' && buf[2] == 'F' && buf[3] == 'F'
            && buf[8] == 'W' && buf[9] == 'E' && buf[10] == 'B' && buf[11] == 'P') {
            return "webp";
        }
        if (len >= 5
            && buf[0] == '%' && buf[1] == 'P' && buf[2] == 'D' && buf[3] == 'F' && buf[4] == '-') {
            return "pdf";
        }
        // ISO BMFF box ("....ftyp<brand>") -> HEIC/HEIF or MP4
        if (len >= 12
            && buf[4] == 'f' && buf[5] == 't' && buf[6] == 'y' && buf[7] == 'p') {
            String brand = new String(buf, 8, 4, StandardCharsets.US_ASCII).toLowerCase(Locale.US);
            if (brand.equals("heic") || brand.equals("heix") || brand.equals("hevc")
                || brand.equals("hevx") || brand.equals("mif1") || brand.equals("msf1")) {
                return "heic";
            }
            if (brand.equals("isom") || brand.equals("mp41") || brand.equals("mp42")
                || brand.equals("m4v ") || brand.equals("qt  ") || brand.equals("avc1")
                || brand.startsWith("3gp")) {
                return "mp4";
            }
        }
        return null;
    }

    @NonNull
    private static File maybeTranscodeHeicFile(
        @NonNull File sourceFile,
        @Nullable String sniffedExt,
        @Nullable String streamMime
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return sourceFile;
        }
        String lowerName = sourceFile.getName().toLowerCase(Locale.US);
        boolean isHeic = "heic".equals(sniffedExt)
            || lowerName.endsWith(".heic")
            || lowerName.endsWith(".heif")
            || (streamMime != null && (
                streamMime.equalsIgnoreCase("image/heic") || streamMime.equalsIgnoreCase("image/heif")
            ));
        if (!isHeic) {
            return sourceFile;
        }
        return transcodeHeicToJpegApi28(sourceFile);
    }

    @RequiresApi(api = Build.VERSION_CODES.P)
    @NonNull
    private static File transcodeHeicToJpegApi28(@NonNull File sourceFile) {
        String name = sourceFile.getName();
        int dot = name.lastIndexOf('.');
        String stem = (dot > 0) ? name.substring(0, dot) : name;
        File parent = sourceFile.getParentFile();
        if (parent == null) return sourceFile;
        File jpgFile = new File(parent, stem + ".jpg");
        if (jpgFile.equals(sourceFile)) {
            jpgFile = new File(parent, stem + "_converted.jpg");
        }

        Bitmap bmp = null;
        try {
            ImageDecoder.Source src = ImageDecoder.createSource(sourceFile);
            try {
                bmp = ImageDecoder.decodeBitmap(src, (decoder, info, s) -> {
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int w = info.getSize().getWidth();
                    int h = info.getSize().getHeight();
                    int maxDim = Math.max(w, h);
                    if (maxDim > MAX_HEIC_TRANSCODE_EDGE) {
                        float scale = (float) MAX_HEIC_TRANSCODE_EDGE / (float) maxDim;
                        decoder.setTargetSize(
                            Math.max(1, Math.round(w * scale)),
                            Math.max(1, Math.round(h * scale))
                        );
                    }
                });
            } catch (OutOfMemoryError oom) {
                bmp = ImageDecoder.decodeBitmap(src, (decoder, info, s) -> {
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setTargetSampleSize(2);
                });
            }

            if (bmp == null) {
                return sourceFile;
            }
            try (FileOutputStream out = new FileOutputStream(jpgFile)) {
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, HEIC_JPEG_QUALITY, out)) {
                    //noinspection ResultOfMethodCallIgnored
                    jpgFile.delete();
                    return sourceFile;
                }
                out.flush();
            }
            if (jpgFile.exists() && jpgFile.length() > 0L) {
                //noinspection ResultOfMethodCallIgnored
                sourceFile.delete();
                return jpgFile;
            }
        } catch (Throwable ex) {
            Log.d(TAG, "HEIC->JPEG transcode fallback to raw file: " + ex.getMessage());
            if (jpgFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                jpgFile.delete();
            }
        } finally {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
        return sourceFile;
    }

    @Nullable
    private static String resolveRawDisplayName(@NonNull ContentResolver resolver, @NonNull Uri uri) {
        String name = null;
        try (Cursor cursor = resolver.query(
            uri,
            new String[] { OpenableColumns.DISPLAY_NAME },
            null,
            null,
            null
        )) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    name = cursor.getString(idx);
                }
            }
        } catch (Exception ignored) {
        }

        if (name != null) {
            int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
            if (slash >= 0 && slash + 1 < name.length()) {
                name = name.substring(slash + 1);
            }
            name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
            if (name.isEmpty() || name.equals(".") || name.equals("..")) {
                name = null;
            }
        }
        return name;
    }

    /**
     * Ensures the on-disk filename always ends in an accurate lowercase known extension so GeckoView's
     * File.createFromFileName() sets the exact DOM file.type (handles filenames containing dots like
     * "Screenshot 2026.12.18", uppercase ".JPG"/".PNG", and missing/generic ".bin" extensions).
     */
    @NonNull
    private static String buildNormalizedUploadFileName(
        @Nullable String rawName,
        @Nullable String sniffedExt,
        @Nullable String streamMime
    ) {
        MimeTypeMap mimeMap = MimeTypeMap.getSingleton();
        String extFromMime = extensionFromMime(streamMime);
        String bestDetectedExt = (sniffedExt != null && !sniffedExt.isEmpty())
            ? sniffedExt.toLowerCase(Locale.US)
            : ((extFromMime != null && !extFromMime.isEmpty()) ? extFromMime.toLowerCase(Locale.US) : null);

        if (rawName == null) {
            boolean looksLikeImage = "png".equals(bestDetectedExt)
                || "jpg".equals(bestDetectedExt)
                || "webp".equals(bestDetectedExt)
                || "gif".equals(bestDetectedExt)
                || "heic".equals(bestDetectedExt)
                || (streamMime != null && streamMime.toLowerCase(Locale.US).startsWith("image/"));
            String prefix = looksLikeImage ? "photo_" : "upload_";
            String ext = bestDetectedExt != null ? ("." + bestDetectedExt) : ".bin";
            return prefix + System.currentTimeMillis() + ext;
        }

        String name = rawName;
        int lastDot = name.lastIndexOf('.');
        String trailingExt = (lastDot > 0 && lastDot + 1 < name.length())
            ? name.substring(lastDot + 1).toLowerCase(Locale.US)
            : null;
        boolean hasKnownExt = trailingExt != null
            && !trailingExt.equals("bin")
            && mapExtensionToMime(mimeMap, trailingExt) != null;

        if (hasKnownExt) {
            // Lowercase ONLY the trailing extension (e.g. IMG_001.JPG -> IMG_001.jpg)
            name = name.substring(0, lastDot + 1) + trailingExt;
        } else {
            // Strip dummy ".bin" if we detected a real extension
            if ("bin".equals(trailingExt) && bestDetectedExt != null) {
                name = name.substring(0, lastDot);
            }
            if (bestDetectedExt != null) {
                name = name + "." + bestDetectedExt;
            } else if (!name.contains(".")) {
                name = name + ".bin";
            }
        }

        if (name.length() > 140) {
            int dot = name.lastIndexOf('.');
            String ext = (dot > 0 && name.length() - dot <= 12) ? name.substring(dot) : "";
            name = name.substring(0, Math.max(1, 140 - ext.length())) + ext;
        }
        return name;
    }

    @Nullable
    private static String extensionFromMime(@Nullable String mime) {
        if (mime == null || mime.trim().isEmpty()) return null;
        String lower = mime.trim().toLowerCase(Locale.US);
        if (lower.equals("application/octet-stream")) return null;
        String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(lower);
        if (ext != null && !ext.isEmpty()) return ext.toLowerCase(Locale.US);
        switch (lower) {
            case "image/webp":
                return "webp";
            case "image/heic":
                return "heic";
            case "image/heif":
                return "heif";
            case "image/avif":
                return "avif";
            case "image/svg+xml":
                return "svg";
            case "application/json":
                return "json";
            case "text/markdown":
                return "md";
            case "text/csv":
                return "csv";
            case "text/plain":
                return "txt";
            case "text/html":
                return "html";
            case "text/css":
                return "css";
            case "application/xml":
            case "text/xml":
                return "xml";
            case "text/javascript":
            case "application/javascript":
                return "js";
            case "application/pdf":
                return "pdf";
            case "application/zip":
                return "zip";
            case "application/gzip":
                return "gz";
            default:
                return null;
        }
    }

    @NonNull
    private static String resolveEffectiveMimeType(@Nullable String rawMime, @NonNull String fileName) {
        String trimmed = rawMime != null ? rawMime.trim().toLowerCase(Locale.US) : "";
        if (!trimmed.isEmpty() && !trimmed.equals("application/octet-stream")) {
            return trimmed;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot > 0 && dot + 1 < fileName.length()) {
            String ext = fileName.substring(dot + 1).toLowerCase(Locale.US);
            String inferred = mapExtensionToMime(MimeTypeMap.getSingleton(), ext);
            if (inferred != null && !inferred.isEmpty()) {
                return inferred;
            }
        }
        return "application/octet-stream";
    }

    private boolean canResolveIntent(@NonNull String action) {
        try {
            Intent intent = new Intent(action);
            return intent.resolveActivity(getPackageManager()) != null;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isSystemPhotoPickerAvailable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return true;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                return SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2;
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    private static int resolvePickImagesMaxLimit() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                return Math.max(2, Math.min(MediaStore.getPickImagesMaxLimit(), MAX_PHOTO_PICKER_ITEMS));
            } catch (Throwable ignored) {
            }
        }
        return MAX_PHOTO_PICKER_ITEMS;
    }

    private void configureBottomSheetDialog(
        @NonNull Dialog dialog,
        @Nullable View scrim,
        @Nullable View sheetRoot
    ) {
        Window w = dialog.getWindow();
        if (w != null) {
            WindowCompat.setDecorFitsSystemWindows(w, false);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                w.setNavigationBarContrastEnforced(false);
                w.setStatusBarContrastEnforced(false);
            }
            WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(w, w.getDecorView());
            if (controller != null) {
                controller.setAppearanceLightStatusBars(false);
                controller.setAppearanceLightNavigationBars(false);
            }
            w.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        if (sheetRoot != null) {
            int screenWidthPx = getResources().getDisplayMetrics().widthPixels;
            int cappedWidthPx = Math.min(screenWidthPx, dpToPx(BOTTOM_SHEET_MAX_WIDTH_DP));
            ViewGroup.LayoutParams lp = sheetRoot.getLayoutParams();
            if (lp instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) lp;
                flp.width = cappedWidthPx;
                flp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                sheetRoot.setLayoutParams(flp);
            } else {
                FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    cappedWidthPx,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
                );
                sheetRoot.setLayoutParams(flp);
            }

            final int baseBottomPad = sheetRoot.getPaddingBottom();
            ViewCompat.setOnApplyWindowInsetsListener(sheetRoot, (v, insets) -> {
                Insets nav = insets.getInsets(
                    WindowInsetsCompat.Type.navigationBars() | WindowInsetsCompat.Type.displayCutout()
                );
                v.setPadding(
                    v.getPaddingLeft(),
                    v.getPaddingTop(),
                    v.getPaddingRight(),
                    baseBottomPad + nav.bottom
                );
                return insets;
            });
        }

        if (scrim != null) {
            scrim.setOnClickListener(v -> dialog.cancel());
        }
    }

    private void finalizeBottomSheetWindow(@NonNull Dialog dialog, @Nullable View sheetRoot) {
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        if (sheetRoot != null) {
            ViewCompat.requestApplyInsets(sheetRoot);
        }
    }

    private void showAttachBottomSheet(
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result,
        @NonNull FileAcceptSpec spec
    ) {
        if (!canShowPromptNow()) {
            dismissPromptSafely(prompt, result);
            return;
        }

        Dialog dialog = new Dialog(this, R.style.Theme_AntigravityBrowser_BottomSheet);
        View sheetView = LayoutInflater.from(this).inflate(R.layout.dialog_attach_sheet, null, false);
        dialog.setContentView(sheetView);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        View scrim = sheetView.findViewById(R.id.attach_sheet_scrim);
        View sheetRoot = sheetView.findViewById(R.id.attach_sheet_root);
        configureBottomSheetDialog(dialog, scrim, sheetRoot);

        // Cap scroll height on short landscape / split-screen displays so header + options stay reachable
        View scrollView = sheetView.findViewById(R.id.attach_sheet_scroll);
        if (scrollView != null) {
            int maxScrollHeight = Math.max(dpToPx(140), Math.round(getResources().getDisplayMetrics().heightPixels * 0.62f));
            scrollView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (v.getHeight() > maxScrollHeight) {
                    ViewGroup.LayoutParams slp = v.getLayoutParams();
                    if (slp.height != maxScrollHeight) {
                        slp.height = maxScrollHeight;
                        v.setLayoutParams(slp);
                    }
                }
            });
        }

        View rowPhotos = sheetView.findViewById(R.id.attach_row_photos);
        TextView photosTitle = sheetView.findViewById(R.id.attach_row_photos_title);
        TextView photosSubtitle = sheetView.findViewById(R.id.attach_row_photos_subtitle);
        View rowCamera = sheetView.findViewById(R.id.attach_row_camera);
        View rowVideo = sheetView.findViewById(R.id.attach_row_video);
        View rowFiles = sheetView.findViewById(R.id.attach_row_files);

        boolean showPhotos = spec.acceptsImages || spec.acceptsVideos;
        if (rowPhotos != null) {
            rowPhotos.setVisibility(showPhotos ? View.VISIBLE : View.GONE);
            if (photosTitle != null) {
                if (spec.acceptsImages && spec.acceptsVideos) {
                    photosTitle.setText("Photos & Videos");
                } else if (spec.acceptsImages) {
                    photosTitle.setText("Photos");
                } else {
                    photosTitle.setText("Videos");
                }
            }
            if (photosSubtitle != null) {
                photosSubtitle.setText(
                    isSystemPhotoPickerAvailable()
                        ? "Photo Picker · Screenshots & Albums"
                        : "Gallery · Screenshots & Albums"
                );
            }
        }

        boolean showCamera = spec.acceptsImages && canResolveIntent(MediaStore.ACTION_IMAGE_CAPTURE);
        if (rowCamera != null) {
            rowCamera.setVisibility(showCamera ? View.VISIBLE : View.GONE);
        }

        boolean showVideo = spec.acceptsVideos && canResolveIntent(MediaStore.ACTION_VIDEO_CAPTURE);
        if (rowVideo != null) {
            rowVideo.setVisibility(showVideo ? View.VISIBLE : View.GONE);
        }

        final boolean[] launchingExternalPicker = { false };
        final ActivePromptHandle sheetHandle = showTrackedPromptDialog(
            dialog,
            prompt,
            result,
            launchingExternalPicker
        );
        finalizeBottomSheetWindow(dialog, sheetRoot);

        if (rowPhotos != null) {
            rowPhotos.setOnClickListener(v -> {
                if (launchingExternalPicker[0]) return;
                launchingExternalPicker[0] = true;
                activePrompts.remove(sheetHandle);
                dialog.dismiss();
                app.setPendingFileUpload(prompt, result, null);
                launchIntentCandidatesOrDismiss(buildPhotoPickerIntents(prompt, spec), prompt, result);
            });
        }

        if (rowCamera != null) {
            rowCamera.setOnClickListener(v -> {
                if (launchingExternalPicker[0]) return;
                launchingExternalPicker[0] = true;
                activePrompts.remove(sheetHandle);
                dialog.dismiss();
                startCameraOrVideoCaptureFlow(prompt, result, false);
            });
        }

        if (rowVideo != null) {
            rowVideo.setOnClickListener(v -> {
                if (launchingExternalPicker[0]) return;
                launchingExternalPicker[0] = true;
                activePrompts.remove(sheetHandle);
                dialog.dismiss();
                startCameraOrVideoCaptureFlow(prompt, result, true);
            });
        }

        if (rowFiles != null) {
            rowFiles.setOnClickListener(v -> {
                if (launchingExternalPicker[0]) return;
                launchingExternalPicker[0] = true;
                activePrompts.remove(sheetHandle);
                dialog.dismiss();
                app.setPendingFileUpload(prompt, result, null);
                launchIntentCandidatesOrDismiss(buildDocumentPickerIntents(prompt, spec), prompt, result);
            });
        }
    }

    private void startCameraOrVideoCaptureFlow(
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result,
        boolean isVideo
    ) {
        File uploadsRoot = new File(getApplicationContext().getCacheDir(), "ag_uploads");
        if (!uploadsRoot.exists() && !uploadsRoot.mkdirs()) {
            app.setPendingFileUpload(prompt, result, null);
            FileAcceptSpec spec = parseFileAcceptSpec(prompt);
            launchIntentCandidatesOrDismiss(buildDocumentPickerIntents(prompt, spec), prompt, result);
            return;
        }
        String prefix = isVideo ? "vid_" : "cam_";
        String ext = isVideo ? ".mp4" : ".jpg";
        File captureFile = new File(uploadsRoot, prefix + UUID.randomUUID() + ext);
        app.setPendingFileUpload(prompt, result, captureFile);

        // Manifest declares CAMERA, so Android requires runtime CAMERA grant before launching capture intents!
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED) {
            launchCameraCaptureOrFallback(prompt, result, captureFile, isVideo);
        } else {
            app.markInternalActivityLaunched();
            try {
                cameraCapturePermissionLauncher.launch(Manifest.permission.CAMERA);
            } catch (Exception ex) {
                app.setPendingInternalActivity(false);
                app.setInternalFlowActive(false);
                app.setPendingCaptureFile(null);
                FileAcceptSpec spec = parseFileAcceptSpec(prompt);
                launchIntentCandidatesOrDismiss(buildDocumentPickerIntents(prompt, spec), prompt, result);
            }
        }
    }

    private void launchCameraCaptureOrFallback(
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result,
        @NonNull File captureFile,
        boolean isVideo
    ) {
        try {
            Uri outputUri = FileProvider.getUriForFile(
                this,
                getPackageName() + ".fileprovider",
                captureFile
            );
            Intent camIntent = new Intent(
                isVideo ? MediaStore.ACTION_VIDEO_CAPTURE : MediaStore.ACTION_IMAGE_CAPTURE
            );
            camIntent.putExtra(MediaStore.EXTRA_OUTPUT, outputUri);
            camIntent.setClipData(ClipData.newRawUri("", outputUri));
            camIntent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (prompt.capture == GeckoSession.PromptDelegate.FilePrompt.Capture.USER) {
                camIntent.putExtra("android.intent.extras.CAMERA_FACING", 1);
                camIntent.putExtra("android.intent.extras.LENS_FACING_FRONT", 1);
                camIntent.putExtra("android.intent.extra.USE_FRONT_CAMERA", true);
            } else if (prompt.capture == GeckoSession.PromptDelegate.FilePrompt.Capture.ENVIRONMENT) {
                camIntent.putExtra("android.intent.extras.CAMERA_FACING", 0);
                camIntent.putExtra("android.intent.extras.LENS_FACING_BACK", 1);
                camIntent.putExtra("android.intent.extra.USE_FRONT_CAMERA", false);
            }
            app.markInternalActivityLaunched();
            filePickerLauncher.launch(camIntent);
            return;
        } catch (Exception ex) {
            Log.d(TAG, "Camera capture launch fallback to picker: " + ex.getMessage());
            app.setPendingInternalActivity(false);
            app.setInternalFlowActive(false);
            if (captureFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                captureFile.delete();
            }
            app.setPendingCaptureFile(null);
        }
        FileAcceptSpec spec = parseFileAcceptSpec(prompt);
        launchIntentCandidatesOrDismiss(buildDocumentPickerIntents(prompt, spec), prompt, result);
    }

    private void launchIntentCandidatesOrDismiss(
        @NonNull List<Intent> candidates,
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result
    ) {
        boolean launched = false;
        app.markInternalActivityLaunched();
        for (Intent pickerIntent : candidates) {
            try {
                filePickerLauncher.launch(pickerIntent);
                launched = true;
                break;
            } catch (Exception ignored) {
                // Try next fallback intent cleanly
            }
        }
        if (!launched) {
            app.setPendingInternalActivity(false);
            app.setInternalFlowActive(false);
            app.clearPendingFileUpload();
            dismissPromptSafely(prompt, result);
        }
    }

    @NonNull
    private static FileAcceptSpec parseFileAcceptSpec(@NonNull GeckoSession.PromptDelegate.FilePrompt prompt) {
        Set<String> resolvedMimes = new LinkedHashSet<>();
        boolean acceptsAll = false;
        boolean hasUnresolvedEntry = false;
        int nonBlankTokens = 0;

        if (prompt.mimeTypes != null && prompt.mimeTypes.length > 0) {
            MimeTypeMap mimeMap = MimeTypeMap.getSingleton();
            for (String raw : prompt.mimeTypes) {
                if (raw == null) continue;
                for (String token : raw.split(",")) {
                    String item = token.trim().toLowerCase(Locale.US);
                    if (item.isEmpty()) continue;
                    nonBlankTokens++;
                    if (item.equals("*/*") || item.equals("*")) {
                        acceptsAll = true;
                        continue;
                    }
                    if (item.startsWith(".")) {
                        String ext = item.substring(1);
                        String mapped = mapExtensionToMime(mimeMap, ext);
                        if (mapped != null) {
                            resolvedMimes.add(mapped);
                        } else {
                            hasUnresolvedEntry = true;
                        }
                    } else if (item.contains("/")) {
                        resolvedMimes.add(item);
                    } else {
                        String mapped = mapExtensionToMime(mimeMap, item);
                        if (mapped != null) {
                            resolvedMimes.add(mapped);
                        } else {
                            hasUnresolvedEntry = true;
                        }
                    }
                }
            }
        }

        if (nonBlankTokens == 0) {
            acceptsAll = true;
        }

        boolean acceptsImages = acceptsAll;
        boolean acceptsVideos = acceptsAll;
        boolean acceptsNonVisual = acceptsAll || hasUnresolvedEntry;

        if (!acceptsAll) {
            for (String m : resolvedMimes) {
                if (m.startsWith("image/")) {
                    acceptsImages = true;
                } else if (m.startsWith("video/")) {
                    acceptsVideos = true;
                } else {
                    acceptsNonVisual = true;
                }
            }
        }

        return new FileAcceptSpec(
            acceptsAll,
            acceptsImages,
            acceptsVideos,
            acceptsNonVisual,
            hasUnresolvedEntry,
            resolvedMimes
        );
    }

    @NonNull
    private List<Intent> buildPhotoPickerIntents(
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        @NonNull FileAcceptSpec spec
    ) {
        boolean isMultiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE;
        boolean imagesOnly = spec.acceptsImages && !spec.acceptsVideos;
        boolean videosOnly = !spec.acceptsImages && spec.acceptsVideos;

        List<Intent> candidates = new ArrayList<>(3);

        // 1. Native Android Photo Picker (API 33+ and backported API 30-32 R-extension >= 2)
        if (isSystemPhotoPickerAvailable()) {
            Intent photoIntent = new Intent(ACTION_PICK_IMAGES_COMPAT);
            // CRITICAL: Set type ONLY when restricted to images-only or videos-only;
            // OMIT setType() for mixed images+videos so Photo Picker shows both without rejecting */*!
            if (imagesOnly) {
                photoIntent.setType("image/*");
            } else if (videosOnly) {
                photoIntent.setType("video/*");
            }
            if (isMultiple) {
                photoIntent.putExtra(EXTRA_PICK_IMAGES_MAX_COMPAT, resolvePickImagesMaxLimit());
            }
            candidates.add(photoIntent);
        }

        // 2. Fallback on Android 8-12 (or devices without Photo Picker): ACTION_GET_CONTENT visual media
        Intent getContent = new Intent(Intent.ACTION_GET_CONTENT);
        getContent.addCategory(Intent.CATEGORY_OPENABLE);
        getContent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        applyVisualMimeFilters(getContent, imagesOnly, videosOnly);
        if (isMultiple) {
            getContent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        candidates.add(getContent);

        // 3. Universal fallback: ACTION_OPEN_DOCUMENT visual media
        Intent openDoc = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        openDoc.addCategory(Intent.CATEGORY_OPENABLE);
        openDoc.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        applyVisualMimeFilters(openDoc, imagesOnly, videosOnly);
        if (isMultiple) {
            openDoc.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        candidates.add(openDoc);

        return candidates;
    }

    private static void applyVisualMimeFilters(
        @NonNull Intent intent,
        boolean imagesOnly,
        boolean videosOnly
    ) {
        if (imagesOnly) {
            intent.setType("image/*");
        } else if (videosOnly) {
            intent.setType("video/*");
        } else {
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] { "image/*", "video/*" });
        }
    }

    @NonNull
    private List<Intent> buildDocumentPickerIntents(
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        @NonNull FileAcceptSpec spec
    ) {
        boolean isMultiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE;
        boolean allowAll = spec.acceptsAll || spec.hasUnresolvedEntry;
        List<Intent> candidates = new ArrayList<>(2);

        Intent docIntent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        docIntent.addCategory(Intent.CATEGORY_OPENABLE);
        docIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        applyMimeFilters(docIntent, spec.resolvedMimes, allowAll);
        if (isMultiple) {
            docIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        candidates.add(docIntent);

        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
        fallback.addCategory(Intent.CATEGORY_OPENABLE);
        fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        applyMimeFilters(fallback, spec.resolvedMimes, allowAll);
        if (isMultiple) {
            fallback.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        candidates.add(fallback);

        return candidates;
    }

    private static void applyMimeFilters(
        @NonNull Intent intent,
        @NonNull Set<String> resolvedMimes,
        boolean allowAll
    ) {
        if (allowAll || resolvedMimes.isEmpty()) {
            intent.setType("*/*");
            return;
        }
        if (resolvedMimes.size() == 1) {
            intent.setType(resolvedMimes.iterator().next());
        } else {
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, resolvedMimes.toArray(new String[0]));
        }
    }

    @Nullable
    private static String mapExtensionToMime(@NonNull MimeTypeMap mimeMap, @NonNull String ext) {
        if (ext.isEmpty()) return null;
        // Override Android's MimeTypeMap mapping of ".ts" -> "video/mp2ts" so TypeScript artifacts open as text!
        if ("ts".equals(ext) || "tsx".equals(ext)) {
            return "text/plain";
        }
        String mapped = mimeMap.getMimeTypeFromExtension(ext);
        if (mapped != null && !mapped.isEmpty()) {
            return mapped.toLowerCase(Locale.US);
        }
        switch (ext) {
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "png":
                return "image/png";
            case "webp":
                return "image/webp";
            case "gif":
                return "image/gif";
            case "heic":
                return "image/heic";
            case "heif":
                return "image/heif";
            case "avif":
                return "image/avif";
            case "bmp":
                return "image/bmp";
            case "svg":
                return "image/svg+xml";
            case "ico":
                return "image/x-icon";
            case "pdf":
                return "application/pdf";
            case "zip":
                return "application/zip";
            case "gz":
                return "application/gzip";
            case "tar":
                return "application/x-tar";
            case "md":
            case "markdown":
                return "text/markdown";
            case "txt":
            case "log":
            case "yaml":
            case "yml":
            case "ts":
            case "tsx":
            case "jsx":
            case "py":
            case "java":
            case "kt":
            case "c":
            case "cpp":
            case "h":
            case "sh":
            case "sql":
            case "toml":
            case "ini":
            case "env":
            case "gradle":
                return "text/plain";
            case "css":
                return "text/css";
            case "json":
                return "application/json";
            case "csv":
                return "text/csv";
            case "xml":
                return "application/xml";
            case "html":
            case "htm":
                return "text/html";
            case "js":
                return "text/javascript";
            case "mp4":
            case "m4v":
                return "video/mp4";
            case "webm":
                return "video/webm";
            case "mov":
                return "video/quicktime";
            case "mkv":
                return "video/x-matroska";
            case "3gp":
                return "video/3gpp";
            case "mp3":
                return "audio/mpeg";
            case "wav":
                return "audio/wav";
            case "ogg":
                return "audio/ogg";
            case "m4a":
                return "audio/mp4";
            case "doc":
                return "application/msword";
            case "docx":
                return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xls":
                return "application/vnd.ms-excel";
            case "xlsx":
                return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "ppt":
                return "application/vnd.ms-powerpoint";
            case "pptx":
                return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            default:
                return null;
        }
    }

    private void setupBackNavigation() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (integrityFailed) {
                    finishAndRemoveTask();
                    return;
                }
                if (!app.isUnlocked() || lockOverlay.getVisibility() == View.VISIBLE || geckoSession == null) {
                    moveTaskToBack(true);
                    return;
                }
                // 0. Exit cleanly if offline error overlay is showing (never loop goBack() behind it!)
                if (errorOverlay != null && errorOverlay.getVisibility() == View.VISIBLE) {
                    moveTaskToBack(true);
                    return;
                }
                // 1. Exit fullscreen media first before navigating away
                if (app.isFullScreen()) {
                    geckoSession.exitFullScreen();
                    applyFullScreenMode(false);
                    return;
                }
                // 2. Navigate back or close an active OAuth/allowed popup session first
                if (popupSession != null && popupHeaderBar != null && popupHeaderBar.getVisibility() == View.VISIBLE) {
                    if (popupCanGoBack) {
                        popupSession.goBack();
                    } else {
                        closePopupSession(true);
                    }
                    return;
                }

                // 3. Never let swipe-back return from an authenticated Antigravity page to Google Login!
                String currentUri = app.getCurrentUri();
                boolean canGoBack = app.canGoBack();
                int historyCurrentIndex = app.getHistoryCurrentIndex();
                String previousHistoryUri = app.getPreviousHistoryUri();

                if (isAntigravityOrigin(currentUri) && !isAuthOrLoginUrl(currentUri)) {
                    boolean canStayInAntigravity = canGoBack
                        && historyCurrentIndex > 0
                        && previousHistoryUri != null
                        && isAntigravityOrigin(previousHistoryUri)
                        && !isAuthOrLoginUrl(previousHistoryUri);

                    if (canStayInAntigravity) {
                        geckoSession.goBack();
                    } else {
                        // Exit cleanly to home screen while keeping the live session running in memory.
                        moveTaskToBack(true);
                    }
                    return;
                }

                // 4. Inside pre-login Google auth flow: allow stepping back between auth screens if possible.
                if (canGoBack) {
                    geckoSession.goBack();
                } else {
                    moveTaskToBack(true);
                }
            }
        });
    }

    private void requestNotificationsPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (app.isInternalFlowActive()) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        // Prompt at most ONCE per install so denying never creates an infinite permission loop!
        SharedPreferences prefs = getSharedPreferences(APP_PREFS, MODE_PRIVATE);
        if (prefs.getBoolean(PREF_NOTIF_PERM_REQUESTED, false)) {
            return;
        }
        prefs.edit().putBoolean(PREF_NOTIF_PERM_REQUESTED, true).apply();

        app.markInternalActivityLaunched();
        try {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        } catch (Exception ex) {
            app.setPendingInternalActivity(false);
            app.setInternalFlowActive(false);
        }
    }

    private void queueNotificationClickIntent(@Nullable Intent intent) {
        if (intent == null) return;
        String tagKey = intent.getStringExtra(AntigravityApp.EXTRA_NOTIFICATION_TAG);
        if (tagKey != null && !tagKey.isEmpty()) {
            intent.removeExtra(AntigravityApp.EXTRA_NOTIFICATION_TAG);
            app.setPendingNotificationTag(tagKey);
        }
    }

    private void dispatchPendingNotificationClick() {
        if (!app.isUnlocked()) return;
        String tagKey = app.consumePendingNotificationTag();
        if (tagKey != null) {
            app.dispatchNotificationClick(tagKey);
        }
    }

    /**
     * Captures launcher dynamic shortcut actions and strips the action from the Intent immediately so
     * Activity recreation never replays it. Non-lock shortcuts are NEVER executed until app.isUnlocked()!
     */
    private void handleIncomingShortcutIntent(@Nullable Intent intent, boolean fromNewIntent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (action == null) return;
        if (fromNewIntent && Intent.ACTION_MAIN.equals(action)) {
            // Clear any stale cancelled locked shortcut so a normal launcher tap later doesn't replay it
            app.setPendingShortcutAction(null);
            return;
        }
        if (AntigravityApp.ACTION_LOCK_NOW.equals(action)) {
            intent.setAction(Intent.ACTION_MAIN);
            app.setPendingShortcutAction(null);
            if (SecurityGuard.canAuthenticate(this)) {
                if (fromNewIntent && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                    lockAppNow(true);
                } else {
                    lockAppNow(false);
                }
            } else {
                postToast("Set up a device screen lock to use Lock Now");
            }
            return;
        }
        if (AntigravityApp.ACTION_OPEN_ARTIFACTS.equals(action)
            || AntigravityApp.ACTION_SAVE_CLIPBOARD.equals(action)
            || AntigravityApp.ACTION_RELOAD.equals(action)) {
            intent.setAction(Intent.ACTION_MAIN);
            app.setPendingShortcutAction(action);
        }
    }

    private void dispatchPendingShortcutActionIfReady() {
        if (integrityFailed || isFinishing() || isDestroyed() || !app.isUnlocked()) {
            return;
        }
        String action = app.peekPendingShortcutAction();
        if (action == null) return;

        // Android 10–16 blocks ClipboardManager.getPrimaryClip() until our Activity has window focus!
        if (AntigravityApp.ACTION_SAVE_CLIPBOARD.equals(action) && !hasWindowFocus()) {
            return;
        }

        String consumed = app.consumePendingShortcutAction();
        if (consumed == null) return;

        if (AntigravityApp.ACTION_OPEN_ARTIFACTS.equals(consumed)) {
            mainHandler.post(this::showSavedArtifactsSheet);
        } else if (AntigravityApp.ACTION_SAVE_CLIPBOARD.equals(consumed)) {
            mainHandler.post(this::triggerSaveClipboardArtifact);
        } else if (AntigravityApp.ACTION_RELOAD.equals(consumed)) {
            mainHandler.post(this::performReloadCurrentPage);
        }
    }

    /**
     * Single-GeckoView popup session architecture: detaches main session cleanly and swaps the
     * single GeckoView onto an UNOPENED child GeckoSession (eliminating dual-GeckoView DecorView
     * IME inset hijacking, SurfaceView Z-order issues, and popup focus theft!).
     */
    private void openPopupSession(@NonNull String initialUri, @NonNull GeckoResult<GeckoSession> outResult) {
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed() || !app.isUnlocked()) {
                outResult.complete(null);
                return;
            }
            closePopupSession(false);
            try {
                // MUST pass an UNOPENED GeckoSession to onNewSession's GeckoResult;
                // GeckoView opens it internally with the child window's session ID.
                GeckoSession popup = new GeckoSession(AntigravityApp.createSessionSettings());
                popupSession = popup;
                popupCanGoBack = false;
                popupHasAllowedNavigation = isAllowedNetworkUrl(initialUri);

                AntigravitySelectionActionDelegate popupSelDelegate = new AntigravitySelectionActionDelegate(this);
                popup.setSelectionActionDelegate(popupSelDelegate);
                popup.setPermissionDelegate(createPermissionDelegate());
                popup.setPromptDelegate(createPromptDelegate());

                popup.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
                    @Override
                    public void onCanGoBack(@NonNull GeckoSession s, boolean canGoBackNow) {
                        popupCanGoBack = canGoBackNow;
                    }

                    @Override
                    public void onLocationChange(
                        @NonNull GeckoSession s,
                        @Nullable String url,
                        @NonNull List<GeckoSession.PermissionDelegate.ContentPermission> perms,
                        @NonNull Boolean hasUserGesture
                    ) {
                        if (url != null && isAllowedNetworkUrl(url)) {
                            popupHasAllowedNavigation = true;
                            // If OAuth completed and landed directly inside Antigravity without window.close(),
                            // close the popup cleanly and hand off to the main session instead of trapping user!
                            if (isAntigravityOrigin(url)
                                && !isAuthOrLoginUrl(url)
                                && !isAntigravityOrigin(initialUri)) {
                                final String handoffUrl = url;
                                mainHandler.post(() -> closePopupAndHandOffToMain(handoffUrl));
                                return;
                            }
                            String host = Uri.parse(url).getHost();
                            if (host != null && popupTitleView != null) {
                                popupTitleView.setText(host);
                            }
                        }
                    }

                    @Nullable
                    @Override
                    public GeckoResult<AllowOrDeny> onLoadRequest(
                        @NonNull GeckoSession s,
                        @NonNull LoadRequest request
                    ) {
                        if (isAllowedUrl(request.uri)) {
                            if (isAllowedNetworkUrl(request.uri)) {
                                popupHasAllowedNavigation = true;
                            }
                            return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                        }
                        if (request.hasUserGesture) {
                            showLockedToast();
                        }
                        if (!popupHasAllowedNavigation) {
                            mainHandler.post(() -> closePopupSession(true));
                        }
                        return GeckoResult.fromValue(AllowOrDeny.DENY);
                    }

                    @Nullable
                    @Override
                    public GeckoResult<GeckoSession> onNewSession(
                        @NonNull GeckoSession s,
                        @NonNull String uri
                    ) {
                        if (isAllowedNetworkUrl(uri)) {
                            s.loadUri(uri);
                        } else if (!isBlankOrScriptUri(uri)) {
                            showLockedToast();
                        }
                        return GeckoResult.fromValue(null);
                    }

                    @Nullable
                    @Override
                    public GeckoResult<String> onLoadError(
                        @NonNull GeckoSession s,
                        @Nullable String uri,
                        @NonNull WebRequestError error
                    ) {
                        if ((uri != null && !isAllowedUrl(uri))
                            || error.code == WebRequestError.ERROR_UNKNOWN_PROTOCOL) {
                            showLockedToast();
                            return GeckoResult.fromValue(null);
                        }
                        postToast("Popup could not reach server");
                        mainHandler.post(() -> closePopupSession(true));
                        return GeckoResult.fromValue(null);
                    }
                });

                popup.setContentDelegate(new GeckoSession.ContentDelegate() {
                    @Override
                    public void onTitleChange(@NonNull GeckoSession s, @Nullable String title) {
                        if (title != null && !title.trim().isEmpty() && popupTitleView != null) {
                            mainHandler.post(() -> popupTitleView.setText(title.trim()));
                        }
                    }

                    @Override
                    public void onFocusRequest(@NonNull GeckoSession s) {
                        mainHandler.post(() -> {
                            if (canFocusGeckoViewNow() && geckoView.getSession() == s) {
                                geckoView.requestFocus();
                            }
                        });
                    }

                    @Override
                    public void onContextMenu(
                        @NonNull GeckoSession s,
                        int screenX,
                        int screenY,
                        @NonNull ContextElement element
                    ) {
                        mainHandler.post(() -> showContextMenuDialog(element));
                    }

                    @Override
                    public void onCloseRequest(@NonNull GeckoSession s) {
                        mainHandler.post(() -> closePopupSession(true));
                    }

                    @Override
                    public void onCrash(@NonNull GeckoSession s) {
                        mainHandler.post(() -> closePopupSession(true));
                    }

                    @Override
                    public void onKill(@NonNull GeckoSession s) {
                        mainHandler.post(() -> closePopupSession(true));
                    }

                    @Override
                    public void onExternalResponse(@NonNull GeckoSession s, @NonNull WebResponse response) {
                        handleExternalDownload(response);
                    }
                });

                if (popupTitleView != null) {
                    String host = isAllowedNetworkUrl(initialUri) ? Uri.parse(initialUri).getHost() : null;
                    popupTitleView.setText(host != null ? host : "Antigravity");
                }

                if (geckoSession != null) {
                    geckoSession.setActive(false);
                }
                geckoView.releaseSession();
                popupHeaderBar.setVisibility(View.VISIBLE);
                geckoView.coverUntilFirstPaint(BG_DARK_COLOR);
                geckoView.setSession(popup);
                outResult.complete(popup);
                mainHandler.post(() -> {
                    if (popupSession == popup && popup.isOpen() && !isFinishing() && !isDestroyed() && app.isUnlocked()) {
                        popup.setActive(true);
                        restoreComposerFocus();
                    }
                });
            } catch (Exception ex) {
                Log.d(TAG, "Popup session error: " + ex.getMessage());
                closePopupSession(true);
                outResult.complete(null);
            }
        });
    }

    private void closePopupAndHandOffToMain(@NonNull String url) {
        closePopupSession(true);
        if (geckoSession != null && geckoSession.isOpen() && app.isUnlocked()) {
            String current = app.getCurrentUri();
            if (!isAntigravityOrigin(current) || isAuthOrLoginUrl(current)) {
                geckoSession.loadUri(url);
            }
        }
    }

    private void closePopupSession(boolean restoreMain) {
        GeckoSession popup = popupSession;
        popupSession = null;
        popupCanGoBack = false;
        popupHasAllowedNavigation = false;
        if (popupHeaderBar != null) {
            popupHeaderBar.setVisibility(View.GONE);
        }
        if (popup != null) {
            if (geckoView != null && geckoView.getSession() == popup) {
                try {
                    geckoView.releaseSession();
                } catch (Exception ignored) {
                }
            }
            popup.setSelectionActionDelegate(null);
            AntigravityApp.clearSessionDelegates(popup);
            try {
                if (popup.isOpen()) {
                    popup.close();
                }
            } catch (Exception ignored) {
            }
        }
        if (restoreMain && geckoSession != null && geckoView != null && !isFinishing() && !isDestroyed()) {
            if (geckoView.getSession() != geckoSession) {
                geckoView.coverUntilFirstPaint(BG_DARK_COLOR);
                geckoView.setSession(geckoSession);
            }
            if (app.isUnlocked()) {
                if (geckoSession.isOpen()) {
                    geckoSession.setActive(true);
                }
                restoreComposerFocus();
            }
        }
    }

    private void configureSessionDelegates(@NonNull GeckoSession session) {
        // Explicit SelectionActionDelegate bound to THIS live Activity with 1-tap "Save file" & external search disabled
        selectionActionDelegate = new AntigravitySelectionActionDelegate(this);
        session.setSelectionActionDelegate(selectionActionDelegate);

        // 1. History tracking stored in AntigravityApp (survives Activity recreation & blocks login swipe-back!)
        session.setHistoryDelegate(new GeckoSession.HistoryDelegate() {
            @Override
            public void onHistoryStateChange(
                @NonNull GeckoSession s,
                @NonNull HistoryList historyList
            ) {
                int idx = historyList.getCurrentIndex();
                String prevUri = (idx > 0 && idx - 1 < historyList.size())
                    ? historyList.get(idx - 1).getUri()
                    : null;
                app.updateHistoryIndices(idx, prevUri);

                if (idx >= 0 && idx < historyList.size()) {
                    String uri = historyList.get(idx).getUri();
                    if (uri != null && !uri.isEmpty()) {
                        app.setCurrentUri(uri);
                        if (isAntigravityOrigin(uri) && !isAuthOrLoginUrl(uri)) {
                            app.setLastAntigravityUrl(uri);
                        }
                    }
                }
            }
        });

        // 2. Strict Domain Lock + Safe Popup Sessions + Location/Back Tracking + Offline Recovery
        session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override
            public void onLocationChange(
                @NonNull GeckoSession s,
                @Nullable String url,
                @NonNull List<GeckoSession.PermissionDelegate.ContentPermission> perms,
                @NonNull Boolean hasUserGesture
            ) {
                if (url != null && !url.isEmpty()) {
                    app.setCurrentUri(url);
                    if (isAntigravityOrigin(url) && !isAuthOrLoginUrl(url)) {
                        app.setLastAntigravityUrl(url);
                    }
                }
            }

            @Override
            public void onCanGoBack(@NonNull GeckoSession s, boolean canGoBackNow) {
                app.setCanGoBack(canGoBackNow);
            }

            @Nullable
            @Override
            public GeckoResult<AllowOrDeny> onLoadRequest(
                @NonNull GeckoSession s,
                @NonNull LoadRequest request
            ) {
                String uri = request.uri;
                if (isAllowedUrl(uri)) {
                    if (request.target == TARGET_WINDOW_CURRENT
                        && isAntigravityOrigin(uri)
                        && !isAuthOrLoginUrl(uri)) {
                        app.setLastAntigravityUrl(uri);
                    }
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                }
                Log.d(
                    TAG,
                    "Blocked URI (gesture=" + request.hasUserGesture + ", target=" + request.target + "): " + uri
                );
                if (request.hasUserGesture) {
                    showLockedToast();
                }
                return GeckoResult.fromValue(AllowOrDeny.DENY);
            }

            @Nullable
            @Override
            public GeckoResult<GeckoSession> onNewSession(
                @NonNull GeckoSession s,
                @NonNull String uri
            ) {
                if (!app.isUnlocked()) {
                    return GeckoResult.fromValue(null);
                }
                String trimmed = uri != null ? uri.trim() : "";
                if (trimmed.toLowerCase(Locale.US).startsWith("javascript:")) {
                    return GeckoResult.fromValue(null);
                }
                // NEVER call s.loadUri("about:blank") on the primary session!
                // Swap our single GeckoView onto a real child popup GeckoSession so window.opener OAuth works
                // and your live Antigravity chat is never wiped.
                if (trimmed.isEmpty() || "about:blank".equalsIgnoreCase(trimmed) || isAllowedNetworkUrl(trimmed)) {
                    GeckoResult<GeckoSession> popupResult = new GeckoResult<>();
                    openPopupSession(trimmed, popupResult);
                    return popupResult;
                }
                Log.d(TAG, "Blocked new session URI: " + uri);
                showLockedToast();
                return GeckoResult.fromValue(null);
            }

            @Nullable
            @Override
            public GeckoResult<String> onLoadError(
                @NonNull GeckoSession s,
                @Nullable String uri,
                @NonNull WebRequestError error
            ) {
                // Never blank live chat with offline overlay on blocked custom schemes (intent://, mailto:, tel:)
                // or disallowed external URLs!
                if ((uri != null && !isAllowedUrl(uri))
                    || error.code == WebRequestError.ERROR_UNKNOWN_PROTOCOL) {
                    showLockedToast();
                    return GeckoResult.fromValue(null);
                }
                if (uri != null && isAntigravityOrigin(uri) && !isAuthOrLoginUrl(uri)) {
                    app.setLastAntigravityUrl(uri);
                }
                mainHandler.post(() -> showOfflineOverlay(error));
                return GeckoResult.fromValue(null);
            }
        });

        // 3. Smooth dark launch screen dismissal (never gets stuck on aborted/redirected loads!)
        session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override
            public void onPageStart(@NonNull GeckoSession s, @NonNull String url) {
                if (!app.isSessionInitialized()) return;
                mainHandler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        errorOverlay.setVisibility(View.GONE);
                    }
                });
            }

            @Override
            public void onPageStop(@NonNull GeckoSession s, boolean success) {
                if (!app.isSessionInitialized()) return;
                if (success) {
                    app.markLoadedOnce();
                }
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (success) {
                        errorOverlay.setVisibility(View.GONE);
                        loadingOverlay.setVisibility(View.GONE);
                    } else if (errorOverlay.getVisibility() != View.VISIBLE) {
                        // Dismiss splash even on aborted/redirected loads so loading_overlay never sticks!
                        loadingOverlay.setVisibility(View.GONE);
                    }
                });
            }
        });

        // 4. First Paint, Fullscreen, Focus, Context Menu, Deferred Crash/Kill Recovery & Authenticated Downloads
        session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override
            public void onFirstContentfulPaint(@NonNull GeckoSession s) {
                if (!app.isSessionInitialized()) return;
                app.markLoadedOnce();
                mainHandler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        errorOverlay.setVisibility(View.GONE);
                        loadingOverlay.setVisibility(View.GONE);
                    }
                });
            }

            @Override
            public void onFullScreen(@NonNull GeckoSession s, boolean fullScreen) {
                mainHandler.post(() -> applyFullScreenMode(fullScreen));
            }

            @Override
            public void onFocusRequest(@NonNull GeckoSession s) {
                mainHandler.post(() -> {
                    if (canFocusGeckoViewNow() && geckoView.getSession() == s) {
                        geckoView.requestFocus();
                    }
                });
            }

            @Override
            public void onContextMenu(
                @NonNull GeckoSession s,
                int screenX,
                int screenY,
                @NonNull ContextElement element
            ) {
                mainHandler.post(() -> showContextMenuDialog(element));
            }

            @Override
            public void onCrash(@NonNull GeckoSession s) {
                Log.d(TAG, "Gecko content process crashed");
                handleSessionProcessExit();
            }

            @Override
            public void onKill(@NonNull GeckoSession s) {
                Log.d(TAG, "Gecko content process killed in background");
                handleSessionProcessExit();
            }

            @Override
            public void onExternalResponse(@NonNull GeckoSession s, @NonNull WebResponse response) {
                handleExternalDownload(response);
            }
        });

        // 5. Voice Microphone, Camera, Notifications, Autoplay & Storage Permissions
        session.setPermissionDelegate(createPermissionDelegate());

        // 6. Complete Native Dark Prompts (Alerts, Date/Time, Share, Popups, Bottom-Sheet Attach, Confirmations)
        session.setPromptDelegate(createPromptDelegate());
    }

    private void handleSessionProcessExit() {
        app.setNeedsRecovery(true);
        if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED) && app.isUnlocked()) {
            recoverSession();
        }
    }

    @NonNull
    private GeckoSession.PermissionDelegate createPermissionDelegate() {
        return new GeckoSession.PermissionDelegate() {
            @Override
            public void onAndroidPermissionsRequest(
                @NonNull GeckoSession s,
                @Nullable String[] permissions,
                @NonNull Callback callback
            ) {
                if (permissions == null || permissions.length == 0) {
                    callback.grant();
                    return;
                }
                boolean allAlreadyGranted = true;
                for (String p : permissions) {
                    if (ContextCompat.checkSelfPermission(MainActivity.this, p)
                        != PackageManager.PERMISSION_GRANTED) {
                        allAlreadyGranted = false;
                        break;
                    }
                }
                if (allAlreadyGranted) {
                    callback.grant();
                    return;
                }
                GeckoSession.PermissionDelegate.Callback prev = app.consumePendingAndroidPermCallback();
                if (prev != null) {
                    try {
                        prev.reject();
                    } catch (Exception ignored) {
                    }
                }
                app.setPendingAndroidPermCallback(callback);
                app.markInternalActivityLaunched();
                try {
                    androidPermissionsLauncher.launch(permissions);
                } catch (Exception ex) {
                    app.setPendingInternalActivity(false);
                    app.setInternalFlowActive(false);
                    GeckoSession.PermissionDelegate.Callback failed = app.consumePendingAndroidPermCallback();
                    if (failed != null) {
                        failed.reject();
                    }
                }
            }

            @Override
            public void onMediaPermissionRequest(
                @NonNull GeckoSession s,
                @NonNull String uri,
                @Nullable MediaSource[] video,
                @Nullable MediaSource[] audio,
                @NonNull MediaCallback callback
            ) {
                if (!app.isUnlocked() || !isAntigravityOrigin(uri)) {
                    callback.reject();
                    return;
                }

                MediaSource selectedAudio = pickPreferredMediaSource(audio, MediaSource.SOURCE_MICROPHONE);
                MediaSource selectedVideo = pickPreferredMediaSource(video, MediaSource.SOURCE_CAMERA);
                if (selectedAudio == null && selectedVideo == null) {
                    callback.reject();
                    return;
                }

                List<String> missingPerms = new ArrayList<>(2);
                if (selectedAudio != null
                    && ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    missingPerms.add(Manifest.permission.RECORD_AUDIO);
                }
                if (selectedVideo != null
                    && ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA)
                        != PackageManager.PERMISSION_GRANTED) {
                    missingPerms.add(Manifest.permission.CAMERA);
                }

                if (missingPerms.isEmpty()) {
                    callback.grant(selectedVideo, selectedAudio);
                    return;
                }

                AntigravityApp.PendingMediaRequest prev = app.consumePendingMediaRequest();
                if (prev != null) {
                    try {
                        prev.callback.reject();
                    } catch (Exception ignored) {
                    }
                }

                app.setPendingMediaRequest(
                    new AntigravityApp.PendingMediaRequest(selectedVideo, selectedAudio, callback)
                );
                app.markInternalActivityLaunched();
                try {
                    mediaPermissionsLauncher.launch(missingPerms.toArray(new String[0]));
                } catch (Exception ex) {
                    app.setPendingInternalActivity(false);
                    app.setInternalFlowActive(false);
                    AntigravityApp.PendingMediaRequest failed = app.consumePendingMediaRequest();
                    if (failed != null) {
                        failed.callback.reject();
                    }
                }
            }

            @Nullable
            @Override
            public GeckoResult<Integer> onContentPermissionRequest(
                @NonNull GeckoSession s,
                @NonNull ContentPermission perm
            ) {
                if (isAntigravityOrigin(perm.uri)) {
                    if (perm.permission == PERMISSION_DESKTOP_NOTIFICATION
                        || perm.permission == PERMISSION_PERSISTENT_STORAGE
                        || perm.permission == PERMISSION_AUTOPLAY_AUDIBLE
                        || perm.permission == PERMISSION_AUTOPLAY_INAUDIBLE
                        || perm.permission == PERMISSION_MEDIA_KEY_SYSTEM_ACCESS
                        || perm.permission == PERMISSION_STORAGE_ACCESS) {
                        return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
                    }
                }
                if (isAllowedUrl(perm.uri)) {
                    if (perm.permission == PERMISSION_STORAGE_ACCESS
                        || perm.permission == PERMISSION_AUTOPLAY_AUDIBLE
                        || perm.permission == PERMISSION_AUTOPLAY_INAUDIBLE) {
                        return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
                    }
                }
                // GeckoView has no built-in prompt UI; explicitly DENY unused permissions instead of VALUE_PROMPT.
                return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
            }
        };
    }

    @Nullable
    private static GeckoSession.PermissionDelegate.MediaSource pickPreferredMediaSource(
        @Nullable GeckoSession.PermissionDelegate.MediaSource[] sources,
        int preferredKind
    ) {
        if (sources == null || sources.length == 0) return null;
        for (GeckoSession.PermissionDelegate.MediaSource src : sources) {
            if (src != null && src.source == preferredKind) {
                return src;
            }
        }
        return sources[0];
    }

    @NonNull
    private GeckoSession.PromptDelegate createPromptDelegate() {
        return new GeckoSession.PromptDelegate() {
            @Nullable
            @Override
            public GeckoResult<PromptResponse> onAlertPrompt(
                @NonNull GeckoSession s,
                @NonNull AlertPrompt prompt
            ) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                mainHandler.post(() -> {
                    if (!canShowPromptNow()) {
                        dismissPromptSafely(prompt, result);
                        return;
                    }
                    AlertDialog dialog = new AlertDialog.Builder(
                        MainActivity.this,
                        R.style.Theme_AntigravityBrowser_Dialog
                    )
                        .setTitle(nonEmptyTitle(prompt.title))
                        .setMessage(prompt.message != null ? prompt.message : "")
                        .setPositiveButton("OK", (d, w) -> dismissPromptSafely(prompt, result))
                        .setOnCancelListener(d -> dismissPromptSafely(prompt, result))
                        .create();
                    showTrackedPromptDialog(dialog, prompt, result);
                });
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onButtonPrompt(
                @NonNull GeckoSession s,
                @NonNull ButtonPrompt prompt
            ) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                mainHandler.post(() -> {
                    if (!canShowPromptNow()) {
                        dismissPromptSafely(prompt, result);
                        return;
                    }
                    AlertDialog dialog = new AlertDialog.Builder(
                        MainActivity.this,
                        R.style.Theme_AntigravityBrowser_Dialog
                    )
                        .setTitle(nonEmptyTitle(prompt.title))
                        .setMessage(prompt.message != null ? prompt.message : "")
                        .setPositiveButton("OK", (d, w) -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(ButtonPrompt.Type.POSITIVE));
                            }
                        })
                        .setNegativeButton("Cancel", (d, w) -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(ButtonPrompt.Type.NEGATIVE));
                            }
                        })
                        .setOnCancelListener(d -> dismissPromptSafely(prompt, result))
                        .create();
                    showTrackedPromptDialog(dialog, prompt, result);
                });
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onTextPrompt(
                @NonNull GeckoSession s,
                @NonNull TextPrompt prompt
            ) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                mainHandler.post(() -> {
                    if (!canShowPromptNow()) {
                        dismissPromptSafely(prompt, result);
                        return;
                    }
                    final EditText input = new EditText(MainActivity.this);
                    input.setInputType(InputType.TYPE_CLASS_TEXT);
                    input.setTextColor(Color.parseColor("#F3F3F5"));
                    input.setHintTextColor(Color.parseColor("#9B9BA6"));
                    if (prompt.defaultValue != null) {
                        input.setText(prompt.defaultValue);
                        input.setSelection(prompt.defaultValue.length());
                    }

                    FrameLayout container = new FrameLayout(MainActivity.this);
                    int padH = dpToPx(20);
                    int padV = dpToPx(8);
                    container.setPadding(padH, padV, padH, padV);
                    container.addView(input);

                    AlertDialog dialog = new AlertDialog.Builder(
                        MainActivity.this,
                        R.style.Theme_AntigravityBrowser_Dialog
                    )
                        .setTitle(nonEmptyTitle(prompt.title))
                        .setMessage(prompt.message != null ? prompt.message : "")
                        .setView(container)
                        .setPositiveButton("OK", (d, w) -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(input.getText().toString()));
                            }
                        })
                        .setNegativeButton("Cancel", (d, w) -> dismissPromptSafely(prompt, result))
                        .setOnCancelListener(d -> dismissPromptSafely(prompt, result))
                        .create();
                    showTrackedPromptDialog(dialog, prompt, result);
                });
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onChoicePrompt(
                @NonNull GeckoSession s,
                @NonNull ChoicePrompt prompt
            ) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                mainHandler.post(() -> showChoicePromptDialog(prompt, result));
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onDateTimePrompt(
                @NonNull GeckoSession s,
                @NonNull DateTimePrompt prompt
            ) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                mainHandler.post(() -> showDateTimePromptDialog(prompt, result));
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onSharePrompt(
                @NonNull GeckoSession s,
                @NonNull SharePrompt prompt
            ) {
                if (!canShowPromptNow()) {
                    return GeckoResult.fromValue(prompt.confirm(SharePrompt.Result.ABORT));
                }
                GeckoSession.PromptDelegate.SharePrompt prevPrompt = app.getPendingSharePrompt();
                GeckoResult<PromptResponse> prevResult = app.getPendingShareResult();
                if (prevPrompt != null && prevResult != null && !prevPrompt.isComplete()) {
                    completeOnce(prevResult, prevPrompt.confirm(SharePrompt.Result.ABORT));
                }

                StringBuilder body = new StringBuilder();
                if (prompt.text != null && !prompt.text.trim().isEmpty()) {
                    body.append(prompt.text.trim());
                }
                if (prompt.uri != null && !prompt.uri.trim().isEmpty()) {
                    if (body.length() > 0) body.append("\n");
                    body.append(prompt.uri.trim());
                }
                if (body.length() == 0 && prompt.title != null) {
                    body.append(prompt.title.trim());
                }

                Intent sendIntent = new Intent(Intent.ACTION_SEND);
                sendIntent.setType("text/plain");
                if (prompt.title != null && !prompt.title.trim().isEmpty()) {
                    sendIntent.putExtra(Intent.EXTRA_SUBJECT, prompt.title.trim());
                }
                sendIntent.putExtra(Intent.EXTRA_TEXT, body.toString());

                GeckoResult<PromptResponse> result = new GeckoResult<>();
                app.setPendingShare(prompt, result);
                app.markInternalActivityLaunched();
                try {
                    shareLauncher.launch(Intent.createChooser(sendIntent, "Share"));
                } catch (Exception ex) {
                    app.setPendingInternalActivity(false);
                    app.setInternalFlowActive(false);
                    app.clearPendingShare();
                    completeOnce(result, prompt.confirm(SharePrompt.Result.FAILURE));
                }
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onPopupPrompt(
                @NonNull GeckoSession s,
                @NonNull PopupPrompt prompt
            ) {
                if (!app.isUnlocked()) {
                    return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY));
                }
                String target = prompt.targetUri != null ? prompt.targetUri.trim() : "";
                if (target.isEmpty() || "about:blank".equalsIgnoreCase(target) || isAllowedUrl(target)) {
                    return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW));
                }
                showLockedToast();
                return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY));
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onFolderUploadPrompt(
                @NonNull GeckoSession s,
                @NonNull FolderUploadPrompt prompt
            ) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                mainHandler.post(() -> {
                    if (!canShowPromptNow()) {
                        if (!prompt.isComplete()) {
                            completeOnce(result, prompt.confirm(AllowOrDeny.DENY));
                        }
                        return;
                    }
                    String folderName = (prompt.directoryName != null && !prompt.directoryName.isEmpty())
                        ? prompt.directoryName
                        : "selected folder";
                    AlertDialog dialog = new AlertDialog.Builder(
                        MainActivity.this,
                        R.style.Theme_AntigravityBrowser_Dialog
                    )
                        .setTitle("Upload folder?")
                        .setMessage("Allow Antigravity to upload files from \"" + folderName + "\"?")
                        .setPositiveButton("Upload", (d, w) -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(AllowOrDeny.ALLOW));
                            }
                        })
                        .setNegativeButton("Cancel", (d, w) -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(AllowOrDeny.DENY));
                            }
                        })
                        .setOnCancelListener(d -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(AllowOrDeny.DENY));
                            }
                        })
                        .create();
                    showTrackedPromptDialog(dialog, prompt, result);
                });
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onBeforeUnloadPrompt(
                @NonNull GeckoSession s,
                @NonNull BeforeUnloadPrompt prompt
            ) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                mainHandler.post(() -> {
                    if (!canShowPromptNow()) {
                        if (!prompt.isComplete()) {
                            completeOnce(result, prompt.confirm(AllowOrDeny.DENY));
                        }
                        return;
                    }
                    AlertDialog dialog = new AlertDialog.Builder(
                        MainActivity.this,
                        R.style.Theme_AntigravityBrowser_Dialog
                    )
                        .setTitle("Leave page?")
                        .setMessage("Changes you made may not be saved.")
                        .setPositiveButton("Leave", (d, w) -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(AllowOrDeny.ALLOW));
                            }
                        })
                        .setNegativeButton("Stay", (d, w) -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(AllowOrDeny.DENY));
                            }
                        })
                        .setOnCancelListener(d -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(AllowOrDeny.DENY));
                            }
                        })
                        .create();
                    showTrackedPromptDialog(dialog, prompt, result);
                });
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onRepostConfirmPrompt(
                @NonNull GeckoSession s,
                @NonNull RepostConfirmPrompt prompt
            ) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                mainHandler.post(() -> {
                    if (!canShowPromptNow()) {
                        if (!prompt.isComplete()) {
                            completeOnce(result, prompt.confirm(AllowOrDeny.DENY));
                        }
                        return;
                    }
                    AlertDialog dialog = new AlertDialog.Builder(
                        MainActivity.this,
                        R.style.Theme_AntigravityBrowser_Dialog
                    )
                        .setTitle("Confirm resubmission")
                        .setMessage("Resend information to reload this page?")
                        .setPositiveButton("Resend", (d, w) -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(AllowOrDeny.ALLOW));
                            }
                        })
                        .setNegativeButton("Cancel", (d, w) -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(AllowOrDeny.DENY));
                            }
                        })
                        .setOnCancelListener(d -> {
                            if (!prompt.isComplete()) {
                                completeOnce(result, prompt.confirm(AllowOrDeny.DENY));
                            }
                        })
                        .create();
                    showTrackedPromptDialog(dialog, prompt, result);
                });
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onColorPrompt(
                @NonNull GeckoSession s,
                @NonNull ColorPrompt prompt
            ) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                mainHandler.post(() -> {
                    if (!canShowPromptNow()) {
                        dismissPromptSafely(prompt, result);
                        return;
                    }
                    final EditText input = new EditText(MainActivity.this);
                    input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                    input.setTextColor(Color.parseColor("#F3F3F5"));
                    input.setHint("#3B82F6");
                    input.setHintTextColor(Color.parseColor("#9B9BA6"));
                    String defColor = (prompt.defaultValue != null && !prompt.defaultValue.isEmpty())
                        ? prompt.defaultValue
                        : "#3B82F6";
                    input.setText(defColor);
                    input.setSelection(defColor.length());

                    FrameLayout container = new FrameLayout(MainActivity.this);
                    int padH = dpToPx(20);
                    int padV = dpToPx(8);
                    container.setPadding(padH, padV, padH, padV);
                    container.addView(input);

                    AlertDialog dialog = new AlertDialog.Builder(
                        MainActivity.this,
                        R.style.Theme_AntigravityBrowser_Dialog
                    )
                        .setTitle(nonEmptyTitle(prompt.title != null ? prompt.title : "Choose color"))
                        .setView(container)
                        .setPositiveButton("OK", (d, w) -> {
                            String val = input.getText().toString().trim();
                            if (!val.startsWith("#")) val = "#" + val;
                            if (!prompt.isComplete()) {
                                if (val.matches("^#[0-9a-fA-F]{6}$")) {
                                    completeOnce(result, prompt.confirm(val.toLowerCase(Locale.US)));
                                } else {
                                    completeOnce(result, prompt.confirm(defColor));
                                }
                            }
                        })
                        .setNegativeButton("Cancel", (d, w) -> dismissPromptSafely(prompt, result))
                        .setOnCancelListener(d -> dismissPromptSafely(prompt, result))
                        .create();
                    showTrackedPromptDialog(dialog, prompt, result);
                });
                return result;
            }

            @Nullable
            @Override
            public GeckoResult<PromptResponse> onFilePrompt(
                @NonNull GeckoSession s,
                @NonNull FilePrompt prompt
            ) {
                if (!canShowPromptNow()) {
                    return GeckoResult.fromValue(prompt.dismiss());
                }

                // Cleanly dismiss any stale previous prompt if one was still pending
                GeckoSession.PromptDelegate.FilePrompt prevPrompt = app.getPendingFilePrompt();
                GeckoResult<PromptResponse> prevResult = app.getPendingFileResult();
                File prevCap = app.getPendingCaptureFile();
                app.clearPendingFileUpload();
                if (prevCap != null && prevCap.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    prevCap.delete();
                }
                if (prevPrompt != null && prevResult != null) {
                    dismissPromptSafely(prevPrompt, prevResult);
                }

                GeckoResult<PromptResponse> result = new GeckoResult<>();
                FileAcceptSpec spec = parseFileAcceptSpec(prompt);

                // Route 1: Folder upload (webkitdirectory) -> ACTION_OPEN_DOCUMENT_TREE directly
                if (prompt.type == FilePrompt.Type.FOLDER) {
                    app.setPendingFileUpload(prompt, result, null);
                    Intent treeIntent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    treeIntent.addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    );
                    app.markInternalActivityLaunched();
                    try {
                        filePickerLauncher.launch(treeIntent);
                    } catch (Exception ex) {
                        app.setPendingInternalActivity(false);
                        app.setInternalFlowActive(false);
                        app.clearPendingFileUpload();
                        dismissPromptSafely(prompt, result);
                    }
                    return result;
                }

                // Route 2: Explicit HTML capture="..." -> Camera / Camcorder directly
                if (prompt.capture != FilePrompt.Capture.NONE) {
                    if (spec.acceptsImages) {
                        startCameraOrVideoCaptureFlow(prompt, result, false);
                        return result;
                    }
                    if (spec.acceptsVideos) {
                        startCameraOrVideoCaptureFlow(prompt, result, true);
                        return result;
                    }
                }

                // Route 3: Non-visual document-only prompt (e.g. accept=".pdf,.json") -> Files directly
                if (!spec.acceptsImages && !spec.acceptsVideos) {
                    app.setPendingFileUpload(prompt, result, null);
                    launchIntentCandidatesOrDismiss(buildDocumentPickerIntents(prompt, spec), prompt, result);
                    return result;
                }

                // Route 4: All visual / mixed / */* prompts (including antigravity.google.com!) ->
                // Clean native dark "Attach to Antigravity" bottom sheet (Photos, Camera, Video, Files & Drive)
                mainHandler.post(() -> showAttachBottomSheet(prompt, result, spec));
                return result;
            }
        };
    }

    private void showChoicePromptDialog(
        @NonNull GeckoSession.PromptDelegate.ChoicePrompt prompt,
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result
    ) {
        if (!canShowPromptNow() || prompt.choices == null || prompt.choices.length == 0) {
            dismissPromptSafely(prompt, result);
            return;
        }

        List<ChoiceRow> rows = new ArrayList<>();
        buildChoiceRows(prompt.choices, rows, false, false);
        if (rows.isEmpty()) {
            dismissPromptSafely(prompt, result);
            return;
        }

        final boolean isMultiple = prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE;
        final boolean isSingle = prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.SINGLE;
        final int itemLayout = isMultiple
            ? android.R.layout.simple_list_item_multiple_choice
            : (isSingle ? android.R.layout.simple_list_item_single_choice : android.R.layout.simple_list_item_1);

        final int padStartBase = dpToPx(20);
        final int padStartIndent = dpToPx(32);
        final int padEnd = dpToPx(16);
        final int padVert = dpToPx(10);

        ArrayAdapter<ChoiceRow> adapter = new ArrayAdapter<ChoiceRow>(this, itemLayout, rows) {
            @Override
            public int getViewTypeCount() {
                return 2;
            }

            @Override
            public int getItemViewType(int position) {
                ChoiceRow r = getItem(position);
                return (r != null && r.isHeader) ? 0 : 1;
            }

            @Override
            public boolean areAllItemsEnabled() {
                return false;
            }

            @Override
            public boolean isEnabled(int position) {
                ChoiceRow r = getItem(position);
                return r != null && !r.isHeader && !r.disabled;
            }

            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                ChoiceRow r = getItem(position);
                if (r != null && r.isHeader) {
                    TextView header = (convertView instanceof TextView && !(convertView instanceof CheckedTextView))
                        ? (TextView) convertView
                        : new TextView(getContext());
                    header.setText(r.label);
                    header.setTextColor(Color.parseColor("#9B9BA6"));
                    header.setTextSize(12f);
                    header.setTypeface(null, Typeface.BOLD);
                    header.setPadding(padStartBase, dpToPx(14), padEnd, dpToPx(6));
                    return header;
                }
                View v = (convertView != null)
                    ? convertView
                    : LayoutInflater.from(getContext()).inflate(itemLayout, parent, false);
                TextView tv = v.findViewById(android.R.id.text1);
                if (tv != null && r != null) {
                    tv.setText(r.label);
                    tv.setTextColor(r.disabled ? Color.parseColor("#666672") : Color.parseColor("#F3F3F5"));
                    tv.setEnabled(!r.disabled);
                    tv.setPadding(r.indented ? padStartIndent : padStartBase, padVert, padEnd, padVert);
                    if (tv instanceof CheckedTextView) {
                        ((CheckedTextView) tv).setChecked(r.checked);
                    }
                }
                return v;
            }
        };

        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.Theme_AntigravityBrowser_Dialog);
        if (prompt.title != null && !prompt.title.trim().isEmpty()) {
            builder.setTitle(prompt.title);
        }
        builder.setAdapter(adapter, null);

        if (isMultiple) {
            builder.setPositiveButton("Done", (d, w) -> {
                List<GeckoSession.PromptDelegate.ChoicePrompt.Choice> selected = new ArrayList<>();
                for (ChoiceRow r : rows) {
                    if (!r.isHeader && !r.disabled && r.checked && r.choice != null) {
                        selected.add(r.choice);
                    }
                }
                if (!prompt.isComplete()) {
                    completeOnce(
                        result,
                        prompt.confirm(selected.toArray(new GeckoSession.PromptDelegate.ChoicePrompt.Choice[0]))
                    );
                }
            });
            builder.setNegativeButton("Cancel", (d, w) -> dismissPromptSafely(prompt, result));
        } else if (isSingle) {
            builder.setNegativeButton("Cancel", (d, w) -> dismissPromptSafely(prompt, result));
        }

        builder.setOnCancelListener(d -> dismissPromptSafely(prompt, result));
        AlertDialog dialog = builder.create();
        ListView listView = dialog.getListView();
        if (listView != null) {
            listView.setChoiceMode(
                isMultiple ? ListView.CHOICE_MODE_MULTIPLE
                    : (isSingle ? ListView.CHOICE_MODE_SINGLE : ListView.CHOICE_MODE_NONE)
            );
            listView.setOnItemClickListener((parent, view, position, id) -> {
                if (position < 0 || position >= rows.size()) return;
                ChoiceRow r = rows.get(position);
                if (r.isHeader || r.disabled || r.choice == null) {
                    return;
                }
                if (isMultiple) {
                    r.checked = !r.checked;
                    listView.setItemChecked(position, r.checked);
                    adapter.notifyDataSetChanged();
                } else {
                    if (!prompt.isComplete()) {
                        completeOnce(result, prompt.confirm(r.choice));
                    }
                    dialog.dismiss();
                }
            });
        }
        showTrackedPromptDialog(dialog, prompt, result);
        if (listView != null && (isSingle || isMultiple)) {
            for (int i = 0; i < rows.size(); i++) {
                ChoiceRow r = rows.get(i);
                if (!r.isHeader && !r.disabled && r.checked) {
                    listView.setItemChecked(i, true);
                }
            }
        }
    }

    private static void buildChoiceRows(
        @NonNull GeckoSession.PromptDelegate.ChoicePrompt.Choice[] choices,
        @NonNull List<ChoiceRow> out,
        boolean parentDisabled,
        boolean indented
    ) {
        for (GeckoSession.PromptDelegate.ChoicePrompt.Choice c : choices) {
            if (c == null || c.separator) continue;
            boolean disabled = parentDisabled || c.disabled;
            if (c.items != null && c.items.length > 0) {
                if (c.label != null && !c.label.trim().isEmpty()) {
                    out.add(new ChoiceRow(null, c.label.trim(), true, true, false, false));
                }
                buildChoiceRows(c.items, out, disabled, true);
            } else {
                String label = c.label != null ? c.label : "";
                out.add(new ChoiceRow(c, label, false, disabled, indented, c.selected && !disabled));
            }
        }
    }

    private void showDateTimePromptDialog(
        @NonNull GeckoSession.PromptDelegate.DateTimePrompt prompt,
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result
    ) {
        if (!canShowPromptNow()) {
            dismissPromptSafely(prompt, result);
            return;
        }

        Calendar cal = parseInitialDateTime(prompt.defaultValue);
        int year = cal.get(Calendar.YEAR);
        int month = cal.get(Calendar.MONTH);
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);

        if (prompt.type == GeckoSession.PromptDelegate.DateTimePrompt.Type.TIME) {
            TimePickerDialog timeDialog = new TimePickerDialog(
                this,
                R.style.Theme_AntigravityBrowser_Dialog,
                (view, h, m) -> {
                    if (!prompt.isComplete()) {
                        completeOnce(result, prompt.confirm(String.format(Locale.US, "%02d:%02d", h, m)));
                    }
                },
                hour,
                minute,
                android.text.format.DateFormat.is24HourFormat(this)
            );
            timeDialog.setOnCancelListener(d -> dismissPromptSafely(prompt, result));
            showTrackedPromptDialog(timeDialog, prompt, result);
            return;
        }

        final boolean[] advancingToTimePicker = { false };
        DatePickerDialog dateDialog = new DatePickerDialog(
            this,
            R.style.Theme_AntigravityBrowser_Dialog,
            (view, y, m, d) -> {
                if (prompt.type == GeckoSession.PromptDelegate.DateTimePrompt.Type.DATETIME_LOCAL) {
                    advancingToTimePicker[0] = true;
                    if (!canShowPromptNow()) {
                        dismissPromptSafely(prompt, result);
                        return;
                    }
                    TimePickerDialog timeDialog = new TimePickerDialog(
                        this,
                        R.style.Theme_AntigravityBrowser_Dialog,
                        (tv, h, min) -> {
                            if (!prompt.isComplete()) {
                                String formatted = String.format(
                                    Locale.US,
                                    "%04d-%02d-%02dT%02d:%02d",
                                    y,
                                    m + 1,
                                    d,
                                    h,
                                    min
                                );
                                completeOnce(result, prompt.confirm(formatted));
                            }
                        },
                        hour,
                        minute,
                        android.text.format.DateFormat.is24HourFormat(this)
                    );
                    timeDialog.setOnCancelListener(dlg -> dismissPromptSafely(prompt, result));
                    showTrackedPromptDialog(timeDialog, prompt, result);
                } else if (prompt.type == GeckoSession.PromptDelegate.DateTimePrompt.Type.MONTH) {
                    if (!prompt.isComplete()) {
                        completeOnce(result, prompt.confirm(String.format(Locale.US, "%04d-%02d", y, m + 1)));
                    }
                } else if (prompt.type == GeckoSession.PromptDelegate.DateTimePrompt.Type.WEEK) {
                    Calendar picked = Calendar.getInstance();
                    picked.setMinimalDaysInFirstWeek(4);
                    picked.setFirstDayOfWeek(Calendar.MONDAY);
                    picked.set(Calendar.DAY_OF_MONTH, 1);
                    picked.set(y, m, d);
                    int week = picked.get(Calendar.WEEK_OF_YEAR);
                    int weekYear = picked.getWeekYear();
                    if (!prompt.isComplete()) {
                        completeOnce(
                            result,
                            prompt.confirm(String.format(Locale.US, "%04d-W%02d", weekYear, week))
                        );
                    }
                } else {
                    if (!prompt.isComplete()) {
                        completeOnce(
                            result,
                            prompt.confirm(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d))
                        );
                    }
                }
            },
            year,
            month,
            day
        );

        Long minMillis = parseDateToMillis(prompt.minValue);
        if (minMillis != null) {
            try {
                dateDialog.getDatePicker().setMinDate(minMillis);
            } catch (Exception ignored) {
            }
        }
        Long maxMillis = parseDateToMillis(prompt.maxValue);
        if (maxMillis != null) {
            try {
                dateDialog.getDatePicker().setMaxDate(maxMillis);
            } catch (Exception ignored) {
            }
        }
        dateDialog.setOnCancelListener(d -> dismissPromptSafely(prompt, result));
        showTrackedPromptDialog(dateDialog, prompt, result, advancingToTimePicker);
    }

    @NonNull
    private static Calendar parseInitialDateTime(@Nullable String raw) {
        Calendar cal = Calendar.getInstance();
        if (raw == null || raw.trim().isEmpty()) return cal;
        String s = raw.trim();
        try {
            if (s.contains("T")) {
                String[] parts = s.split("T", 2);
                applyDatePart(cal, parts[0]);
                applyTimePart(cal, parts[1]);
            } else if (s.contains(":")) {
                applyTimePart(cal, s);
            } else if (s.contains("-")) {
                applyDatePart(cal, s);
            }
        } catch (Exception ignored) {
        }
        return cal;
    }

    private static void applyDatePart(@NonNull Calendar cal, @NonNull String datePart) {
        String[] p = datePart.split("-");
        if (p.length >= 2) {
            int y = Integer.parseInt(p[0]);
            int m = Math.max(0, Math.min(11, Integer.parseInt(p[1]) - 1));
            int d = p.length >= 3 ? Math.max(1, Math.min(31, Integer.parseInt(p[2]))) : 1;
            // Set DAY_OF_MONTH=1 FIRST to avoid Calendar month-rollover bugs on the 29th–31st!
            cal.set(Calendar.DAY_OF_MONTH, 1);
            cal.set(Calendar.YEAR, y);
            cal.set(Calendar.MONTH, m);
            int maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH);
            cal.set(Calendar.DAY_OF_MONTH, Math.min(d, maxDay));
        }
    }

    private static void applyTimePart(@NonNull Calendar cal, @NonNull String timePart) {
        String[] p = timePart.split(":");
        if (p.length >= 2) {
            int h = Integer.parseInt(p[0]);
            int min = Integer.parseInt(p[1].replaceAll("[^0-9].*", ""));
            cal.set(Calendar.HOUR_OF_DAY, Math.max(0, Math.min(23, h)));
            cal.set(Calendar.MINUTE, Math.max(0, Math.min(59, min)));
        }
    }

    @Nullable
    private static Long parseDateToMillis(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            Calendar cal = Calendar.getInstance();
            String datePart = raw.contains("T") ? raw.split("T", 2)[0] : raw;
            applyDatePart(cal, datePart.trim());
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            return cal.getTimeInMillis();
        } catch (Exception ignored) {
            return null;
        }
    }

    private void showContextMenuDialog(@NonNull GeckoSession.ContentDelegate.ContextElement element) {
        if (!canShowPromptNow()) return;

        List<String> actions = new ArrayList<>();
        List<Runnable> handlers = new ArrayList<>();

        if (element.srcUri != null && !element.srcUri.trim().isEmpty()) {
            final String src = element.srcUri.trim();
            final String lowerSrc = src.toLowerCase(Locale.US);
            final String mediaHint = firstNonEmpty(element.altText, element.title);
            final String saveLabel;
            if (element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO) {
                saveLabel = "Save video";
            } else if (element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO) {
                saveLabel = "Save audio";
            } else {
                saveLabel = "Save image";
            }
            if (lowerSrc.startsWith("data:")) {
                actions.add(saveLabel);
                handlers.add(() -> saveDataUriToDownloads(src, mediaHint));
            } else if (lowerSrc.startsWith("blob:") || isAllowedNetworkUrl(src)) {
                actions.add(saveLabel);
                handlers.add(() -> downloadUrlWithGeckoCookies(src, element.baseUri, mediaHint));
                actions.add("Copy media URL");
                handlers.add(() -> copyTextToClipboard("Media URL", src, "URL copied"));
            } else {
                actions.add("Copy media URL");
                handlers.add(() -> copyTextToClipboard("Media URL", src, "URL copied"));
            }
        }

        if (element.linkUri != null && !element.linkUri.trim().isEmpty()) {
            final String link = element.linkUri.trim();
            final String lowerLink = link.toLowerCase(Locale.US);
            final String linkHint = firstNonEmpty(element.linkText, element.title);
            if (lowerLink.startsWith("data:")) {
                actions.add("Download file");
                handlers.add(() -> saveDataUriToDownloads(link, linkHint));
            } else if (lowerLink.startsWith("blob:") || isAllowedNetworkUrl(link)) {
                actions.add("Download file");
                handlers.add(() -> downloadUrlWithGeckoCookies(link, element.baseUri, linkHint));
            }
            actions.add("Copy link");
            handlers.add(() -> copyTextToClipboard("Link", link, "Link copied"));
            actions.add("Share link");
            handlers.add(() -> sharePlainTextLink(link, element.title));
        }

        if (actions.isEmpty()) return;

        // Zero-chrome quick entry to Saved Artifacts directly from any long-press context menu
        actions.add("Saved Artifacts");
        handlers.add(this::showSavedArtifactsSheet);

        String rawTitle = firstNonEmpty(element.title, element.altText, element.linkText, element.linkUri);
        if (rawTitle == null) rawTitle = "Antigravity";

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.Theme_AntigravityBrowser_Dialog)
            .setTitle(truncateText(rawTitle, MAX_CONTEXT_TITLE_CHARS))
            .setItems(actions.toArray(new CharSequence[0]), (d, which) -> {
                if (which >= 0 && which < handlers.size()) {
                    handlers.get(which).run();
                }
            })
            .create();
        showTrackedPromptDialog(dialog, null, null);
    }

    @Nullable
    private static String firstNonEmpty(@Nullable String... values) {
        if (values == null) return null;
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return null;
    }

    private void sharePlainTextLink(@NonNull String link, @Nullable String title) {
        if (!app.isUnlocked()) return;
        try {
            Intent sendIntent = new Intent(Intent.ACTION_SEND);
            sendIntent.setType("text/plain");
            if (title != null && !title.trim().isEmpty()) {
                sendIntent.putExtra(Intent.EXTRA_SUBJECT, title.trim());
            }
            sendIntent.putExtra(Intent.EXTRA_TEXT, link);
            app.markInternalActivityLaunched();
            startActivity(Intent.createChooser(sendIntent, "Share link"));
        } catch (Exception ex) {
            app.setPendingInternalActivity(false);
            app.setInternalFlowActive(false);
            postToast("Could not share link");
        }
    }

    @NonNull
    private static String truncateText(@NonNull String text, int maxLen) {
        if (text.length() <= maxLen) return text;
        return text.substring(0, Math.max(1, maxLen - 1)) + "…";
    }

    private void downloadUrlWithGeckoCookies(
        @NonNull String url,
        @Nullable String referrer,
        @Nullable String suggestedName
    ) {
        String trimmed = url.trim();
        String lower = trimmed.toLowerCase(Locale.US);
        final boolean isBlob = lower.startsWith("blob:");
        if (!isBlob && !isAllowedNetworkUrl(trimmed)) {
            postToast("Download blocked by domain lock");
            return;
        }
        try {
            WebRequest.Builder reqBuilder = new WebRequest.Builder(trimmed).method("GET");
            if (!isBlob && referrer != null && !referrer.trim().isEmpty()) {
                reqBuilder.referrer(referrer.trim());
            }
            app.getWebExecutor().fetch(reqBuilder.build()).accept(
                response -> {
                    boolean okStatus = response != null
                        && ((response.statusCode >= 200 && response.statusCode < 300)
                            || (isBlob && response.statusCode == 0));
                    if (okStatus) {
                        handleExternalDownload(response, suggestedName, false);
                    } else {
                        if (response != null && response.body != null) {
                            final InputStream strayBody = response.body;
                            app.getBackgroundExecutor().execute(() -> closeQuietly(strayBody));
                        }
                        postToast("Could not download file");
                    }
                },
                err -> postToast("Could not download file")
            );
        } catch (Exception ex) {
            Log.d(TAG, "GeckoWebExecutor fetch error: " + ex.getMessage());
            postToast("Could not download file");
        }
    }

    private void copyTextToClipboard(@NonNull String label, @NonNull String text, @NonNull String toastMsg) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, text));
                Toast.makeText(getApplicationContext(), toastMsg, Toast.LENGTH_SHORT).show();
            }
        } catch (Exception ignored) {
        }
    }

    private boolean canShowPromptNow() {
        return !integrityFailed
            && !isFinishing()
            && !isDestroyed()
            && app.isUnlocked()
            && (lockOverlay == null || lockOverlay.getVisibility() != View.VISIBLE);
    }

    @NonNull
    private ActivePromptHandle showTrackedPromptDialog(
        @NonNull Dialog dialog,
        @Nullable GeckoSession.PromptDelegate.BasePrompt prompt,
        @Nullable GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result
    ) {
        return showTrackedPromptDialog(dialog, prompt, result, null);
    }

    @NonNull
    private ActivePromptHandle showTrackedPromptDialog(
        @NonNull Dialog dialog,
        @Nullable GeckoSession.PromptDelegate.BasePrompt prompt,
        @Nullable GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result,
        @Nullable boolean[] suppressDismissCompletionFlag
    ) {
        ActivePromptHandle handle = new ActivePromptHandle(dialog, prompt, result, suppressDismissCompletionFlag);
        activePrompts.add(handle);

        dialog.setOnDismissListener(d -> {
            activePrompts.remove(handle);
            boolean suppress = suppressDismissCompletionFlag != null && suppressDismissCompletionFlag[0];
            if (!suppress && prompt != null && result != null && !prompt.isComplete()) {
                dismissPromptSafely(prompt, result);
            }
        });

        if (prompt != null) {
            prompt.setDelegate(new GeckoSession.PromptDelegate.PromptInstanceDelegate() {
                @Override
                public void onPromptDismiss(@NonNull GeckoSession.PromptDelegate.BasePrompt p) {
                    mainHandler.post(() -> {
                        activePrompts.remove(handle);
                        try {
                            if (handle.dialog.isShowing()) {
                                handle.dialog.dismiss();
                            }
                        } catch (Exception ignored) {
                        }
                    });
                }
            });
        }

        // Prevent screenshots/Recents leaks on Android Dialog windows (dialogs do NOT inherit Activity FLAG_SECURE!)
        Window dlgWin = dialog.getWindow();
        if (dlgWin != null) {
            dlgWin.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        try {
            dialog.show();
        } catch (Exception ex) {
            activePrompts.remove(handle);
            boolean suppress = suppressDismissCompletionFlag != null && suppressDismissCompletionFlag[0];
            if (!suppress && prompt != null && result != null) {
                dismissPromptSafely(prompt, result);
            }
        }
        return handle;
    }

    private void dismissAllActivePrompts(boolean completeResults) {
        List<ActivePromptHandle> snapshot = new ArrayList<>(activePrompts);
        activePrompts.clear();
        for (ActivePromptHandle h : snapshot) {
            try {
                if (h.dialog.isShowing()) {
                    h.dialog.dismiss();
                }
            } catch (Exception ignored) {
            }
            boolean suppressed = h.suppressDismissCompletionFlag != null && h.suppressDismissCompletionFlag[0];
            if (completeResults && !suppressed && h.prompt != null && h.result != null) {
                dismissPromptSafely(h.prompt, h.result);
            }
        }
    }

    /**
     * Streams authenticated GeckoView WebResponse.body (for https:, blob:, and data: URIs)
     * directly on a background thread into Downloads/Antigravity/ (MediaStore.Downloads on API 29+
     * or app external Downloads/Antigravity on API 26–28) with 120s stall timeout, null-body blob:
     * fallback, lossless 4KB magic-byte/UTF-8 artifact sniffing, and guaranteed stream closing!
     */
    private void handleExternalDownload(@NonNull WebResponse response) {
        handleExternalDownload(response, null, true);
    }

    private void handleExternalDownload(
        @NonNull WebResponse response,
        @Nullable String suggestedName,
        boolean allowBlobFetchFallback
    ) {
        final String uri = response.uri != null ? response.uri.trim() : "";
        final String lowerUri = uri.toLowerCase(Locale.US);
        final InputStream body = response.body;
        final Map<String, String> headers = response.headers;
        final Context appContext = app.getApplicationContext();

        boolean allowedScheme = lowerUri.startsWith("https://")
            || lowerUri.startsWith("blob:")
            || lowerUri.startsWith("data:");
        if (!allowedScheme) {
            if (body != null) {
                app.getBackgroundExecutor().execute(() -> closeQuietly(body));
            }
            return;
        }

        // Extend default 30s GeckoInputStream read-stall timeout to 120s for large/generated artifacts
        try {
            response.setReadTimeoutMillis(DOWNLOAD_READ_TIMEOUT_MS);
        } catch (Throwable ignored) {
        }

        // If GeckoView passed a null body for a blob: URI, fetch it via GeckoWebExecutor (statusCode==0 allowed!)
        if (body == null && lowerUri.startsWith("blob:") && allowBlobFetchFallback) {
            downloadUrlWithGeckoCookies(uri, null, suggestedName);
            return;
        }

        final String contentDisposition = getHeaderIgnoreCase(headers, "content-disposition");
        String rawMime = getHeaderIgnoreCase(headers, "content-type");
        if (rawMime != null && rawMime.contains(";")) {
            rawMime = rawMime.substring(0, rawMime.indexOf(';')).trim();
        }
        final String headerMime = (rawMime != null && !rawMime.isEmpty()) ? rawMime : null;

        app.getBackgroundExecutor().execute(() -> {
            InputStream stream = body;
            try {
                String mimeType = headerMime;
                if (stream == null && lowerUri.startsWith("data:")) {
                    OpenedDataUri opened = openDataUriStream(uri);
                    if (opened == null) {
                        postToast("Could not decode download");
                        return;
                    }
                    if (mimeType == null) {
                        mimeType = opened.mimeType;
                    }
                    stream = opened.stream;
                }
                if (stream == null) {
                    postToast("Could not download file");
                    return;
                }
                savePeekedStreamToDownloads(
                    appContext,
                    stream,
                    uri,
                    contentDisposition,
                    suggestedName,
                    mimeType,
                    true
                );
            } catch (Exception ex) {
                Log.d(TAG, "Download stream error: " + ex.getMessage());
                postToast("Download failed");
            } finally {
                closeQuietly(stream);
                if (stream != body) {
                    closeQuietly(body);
                }
            }
        });
    }

    private void saveDataUriToDownloads(@NonNull String dataUri, @Nullable String suggestedName) {
        final Context appContext = app.getApplicationContext();
        app.getBackgroundExecutor().execute(() -> {
            OpenedDataUri opened = openDataUriStream(dataUri);
            if (opened == null) {
                postToast("Could not save file");
                return;
            }
            String rawMime = opened.mimeType != null ? opened.mimeType : "application/octet-stream";
            try (InputStream in = opened.stream) {
                savePeekedStreamToDownloads(appContext, in, dataUri, null, suggestedName, rawMime, true);
            } catch (Exception ex) {
                Log.d(TAG, "Save data URI error: " + ex.getMessage());
                postToast("Could not save file");
            }
        });
    }

    /**
     * Peeks up to 4 KB losslessly before creating the MediaStore row so generic .bin / Google CDN
     * URLs get accurate extensions and MIME types via binary magic-byte and UTF-8 artifact sniffing.
     */
    private void savePeekedStreamToDownloads(
        @NonNull Context appContext,
        @NonNull InputStream rawStream,
        @NonNull String uri,
        @Nullable String contentDisposition,
        @Nullable String suggestedName,
        @Nullable String headerMime,
        boolean showDownloadingToast
    ) throws Exception {
        byte[] peekBuf = new byte[DOWNLOAD_SNIFF_PEEK_BYTES];
        int peekLen = 0;
        while (peekLen < peekBuf.length) {
            int n = rawStream.read(peekBuf, peekLen, peekBuf.length - peekLen);
            if (n == -1) break;
            if (n > 0) {
                peekLen += n;
            }
        }
        if (peekLen <= 0) {
            postToast("Download was empty");
            return;
        }

        SniffedContent sniffed = sniffDownloadContent(peekBuf, peekLen);
        String explicitCdName = extractContentDispositionFilename(contentDisposition);
        String initialName = resolveDownloadFileName(uri, contentDisposition, headerMime);
        String finalName = refineDownloadFileName(
            initialName,
            explicitCdName != null,
            suggestedName,
            headerMime,
            sniffed
        );
        String effectiveMime = resolveEffectiveDownloadMime(headerMime, finalName, sniffed);

        if (showDownloadingToast) {
            postToast("Downloading " + finalName);
        }

        InputStream replayStream = new SequenceInputStream(
            new ByteArrayInputStream(peekBuf, 0, peekLen),
            rawStream
        );
        saveStreamToDownloads(appContext, replayStream, finalName, effectiveMime);
    }

    private void saveStreamToDownloads(
        @NonNull Context appContext,
        @NonNull InputStream in,
        @NonNull String fileName,
        @NonNull String mimeType
    ) throws Exception {
        Uri savedUri;
        String actualFileName = fileName;
        long totalBytes = 0L;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = appContext.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            values.put(MediaStore.Downloads.MIME_TYPE, resolveMediaStoreInsertMime(fileName, mimeType));
            values.put(
                MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/" + ARTIFACT_SUBDIR
            );
            values.put(MediaStore.Downloads.IS_PENDING, 1);

            Uri itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (itemUri == null) {
                postToast("Could not create download file");
                return;
            }
            try (OutputStream out = resolver.openOutputStream(itemUri)) {
                if (out == null) {
                    resolver.delete(itemUri, null, null);
                    postToast("Could not write download file");
                    return;
                }
                byte[] buf = new byte[65536];
                int read;
                while ((read = in.read(buf)) != -1) {
                    if (read > 0) {
                        out.write(buf, 0, read);
                        totalBytes += read;
                    }
                }
                out.flush();
            } catch (Exception ex) {
                try {
                    resolver.delete(itemUri, null, null);
                } catch (Exception ignored) {
                }
                throw ex;
            }

            if (totalBytes <= 0L) {
                resolver.delete(itemUri, null, null);
                postToast("Download was empty");
                return;
            }

            ContentValues doneValues = new ContentValues();
            doneValues.put(MediaStore.Downloads.IS_PENDING, 0);
            resolver.update(itemUri, doneValues, null, null);

            // Query back actual DISPLAY_NAME in case MediaStore auto-suffixed (1) on collision
            String queriedName = queryMediaStoreDisplayName(resolver, itemUri);
            if (queriedName != null && !queriedName.isEmpty()) {
                actualFileName = queriedName;
            }
            savedUri = itemUri;
        } else {
            // API 26–28: save to Downloads/Antigravity inside app-private external Downloads dir
            File downloadsDir = getLegacyArtifactsDir(appContext, true);
            File outFile = uniqueTargetFile(downloadsDir, fileName);
            try (FileOutputStream out = new FileOutputStream(outFile)) {
                byte[] buf = new byte[65536];
                int read;
                while ((read = in.read(buf)) != -1) {
                    if (read > 0) {
                        out.write(buf, 0, read);
                        totalBytes += read;
                    }
                }
                out.flush();
            } catch (Exception ex) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
                throw ex;
            }
            if (totalBytes <= 0L) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
                postToast("Download was empty");
                return;
            }
            actualFileName = outFile.getName();
            savedUri = FileProvider.getUriForFile(
                appContext,
                appContext.getPackageName() + ".fileprovider",
                outFile
            );
        }

        final Uri finalUri = savedUri;
        final String finalDisplayName = actualFileName;
        final String finalMime = resolveEffectiveMimeType(mimeType, actualFileName);
        postDownloadCompletedNotification(app, finalDisplayName, finalMime, finalUri);
        mainHandler.post(() -> {
            MainActivity active = app.getActiveActivity();
            if (active != null && active.canShowPromptNow() && !active.isBlockingOverlayVisible()) {
                active.showDownloadSavedPill(finalUri, finalDisplayName, finalMime);
            } else {
                Toast.makeText(appContext, "Saved " + finalDisplayName, Toast.LENGTH_SHORT).show();
            }
        });
    }

    @NonNull
    private static String resolveMediaStoreInsertMime(@NonNull String fileName, @NonNull String logicalMime) {
        String ext = extractLowerExtension(fileName);
        if (ext != null) {
            // Android's MimeTypeMap maps ".ts" -> "video/mp2ts"; store TypeScript as octet-stream so MediaProvider
            // keeps the exact ".ts" extension without mangling it or tagging it as MPEG-TS video!
            if ("ts".equals(ext) && !logicalMime.toLowerCase(Locale.US).startsWith("video/")) {
                return "application/octet-stream";
            }
            String platformMime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (platformMime != null && !platformMime.isEmpty()) {
                return platformMime;
            }
            // Prevent Android MediaProvider from mangling unknown extensions (e.g. .md/.ts/.kt/.yaml) into .txt
            return "application/octet-stream";
        }
        return logicalMime;
    }

    @Nullable
    private static String queryMediaStoreDisplayName(@NonNull ContentResolver resolver, @NonNull Uri itemUri) {
        try (Cursor c = resolver.query(
            itemUri,
            new String[] { MediaStore.Downloads.DISPLAY_NAME },
            null,
            null,
            null
        )) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME);
                if (idx >= 0) {
                    return c.getString(idx);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @NonNull
    private static File getLegacyArtifactsDir(@NonNull Context appContext, boolean ensureCreated) {
        File extDownloads = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        File dir = extDownloads != null
            ? new File(extDownloads, ARTIFACT_SUBDIR)
            : new File(appContext.getCacheDir(), "ag_downloads");
        if (ensureCreated && !dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    @NonNull
    private static Intent buildShareArtifactChooserIntent(
        @NonNull Context ctx,
        @NonNull Uri uri,
        @NonNull String fileName,
        @NonNull String mimeType
    ) {
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType(mimeType);
        sendIntent.putExtra(Intent.EXTRA_STREAM, uri);
        sendIntent.putExtra(Intent.EXTRA_SUBJECT, fileName);
        sendIntent.setClipData(ClipData.newRawUri(fileName, uri));
        sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        Intent chooser = Intent.createChooser(sendIntent, "Share " + fileName);
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return chooser;
    }

    @NonNull
    private static Intent buildOpenArtifactIntent(
        @NonNull Context ctx,
        @NonNull Uri uri,
        @NonNull String fileName,
        @NonNull String mimeType
    ) {
        String effectiveMime = resolveEffectiveMimeType(mimeType, fileName);
        PackageManager pm = ctx.getPackageManager();

        Intent viewIntent = new Intent(Intent.ACTION_VIEW);
        viewIntent.setDataAndType(uri, effectiveMime);
        viewIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        if (viewIntent.resolveActivity(pm) != null) {
            return viewIntent;
        }

        if (isTextLikeArtifact(fileName, effectiveMime) && !"text/plain".equalsIgnoreCase(effectiveMime)) {
            Intent textIntent = new Intent(Intent.ACTION_VIEW);
            textIntent.setDataAndType(uri, "text/plain");
            textIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            if (textIntent.resolveActivity(pm) != null) {
                return textIntent;
            }
        }

        return buildShareArtifactChooserIntent(ctx, uri, fileName, effectiveMime);
    }

    private static boolean isTextLikeArtifact(@NonNull String fileName, @NonNull String mimeType) {
        String lowerMime = mimeType.toLowerCase(Locale.US);
        if (lowerMime.startsWith("text/")
            || lowerMime.equals("application/json")
            || lowerMime.equals("application/xml")
            || lowerMime.equals("application/javascript")
            || lowerMime.equals("application/x-javascript")
            || lowerMime.equals("application/sql")
            || lowerMime.equals("image/svg+xml")) {
            return true;
        }
        String ext = extractLowerExtension(fileName);
        if (ext == null) return false;
        switch (ext) {
            case "md":
            case "markdown":
            case "txt":
            case "log":
            case "json":
            case "yaml":
            case "yml":
            case "csv":
            case "xml":
            case "svg":
            case "html":
            case "htm":
            case "css":
            case "js":
            case "jsx":
            case "ts":
            case "tsx":
            case "py":
            case "java":
            case "kt":
            case "c":
            case "cpp":
            case "h":
            case "sh":
            case "sql":
            case "toml":
            case "ini":
            case "env":
            case "gradle":
                return true;
            default:
                return false;
        }
    }

    private static void postDownloadCompletedNotification(
        @NonNull AntigravityApp appInstance,
        @NonNull String fileName,
        @NonNull String mimeType,
        @NonNull Uri contentUri
    ) {
        Context appContext = appInstance.getApplicationContext();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            && ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            int notifId = appInstance.nextDownloadNotificationId();
            Intent openIntent = buildOpenArtifactIntent(appContext, contentUri, fileName, mimeType);
            PendingIntent openPending = PendingIntent.getActivity(
                appContext,
                notifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            Intent shareIntent = buildShareArtifactChooserIntent(appContext, contentUri, fileName, mimeType);
            PendingIntent sharePending = PendingIntent.getActivity(
                appContext,
                notifId ^ 0x3C3C3C3C,
                shareIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            Notification publicVersion = new NotificationCompat.Builder(
                appContext,
                AntigravityApp.DOWNLOAD_CHANNEL_ID
            )
                .setSmallIcon(R.drawable.ic_stat_antigravity)
                .setColor(Color.parseColor("#5B9BFF"))
                .setContentTitle("Antigravity")
                .setContentText("Download complete")
                .build();

            NotificationCompat.Builder builder = new NotificationCompat.Builder(
                appContext,
                AntigravityApp.DOWNLOAD_CHANNEL_ID
            )
                .setSmallIcon(R.drawable.ic_stat_antigravity)
                .setColor(Color.parseColor("#5B9BFF"))
                .setContentTitle("Saved to Downloads/Antigravity")
                .setContentText(fileName)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setAutoCancel(true)
                .setContentIntent(openPending)
                .addAction(0, "Share", sharePending);

            NotificationManagerCompat.from(appContext).notify(notifId, builder.build());
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {
        }
    }

    private void openSavedArtifact(
        @NonNull Uri uri,
        @NonNull String fileName,
        @NonNull String mimeType
    ) {
        if (!app.isUnlocked()) return;
        try {
            Intent openIntent = buildOpenArtifactIntent(this, uri, fileName, mimeType);
            app.markInternalActivityLaunched();
            startActivity(openIntent);
        } catch (Exception ex) {
            app.setPendingInternalActivity(false);
            app.setInternalFlowActive(false);
            postToast("No app found to open " + fileName);
        }
    }

    private void shareSavedArtifact(
        @NonNull Uri uri,
        @NonNull String fileName,
        @NonNull String mimeType
    ) {
        if (!app.isUnlocked()) return;
        try {
            Intent chooser = buildShareArtifactChooserIntent(this, uri, fileName, mimeType);
            app.markInternalActivityLaunched();
            startActivity(chooser);
        } catch (Exception ex) {
            app.setPendingInternalActivity(false);
            app.setInternalFlowActive(false);
            postToast("Could not share " + fileName);
        }
    }

    private void triggerSaveClipboardArtifact() {
        if (!canShowPromptNow()) return;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) {
                postToast("Clipboard is empty");
                return;
            }
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() <= 0) {
                postToast("Clipboard is empty");
                return;
            }
            CharSequence coerced = clip.getItemAt(0).coerceToText(this);
            String text = coerced != null ? coerced.toString() : "";
            if (text.trim().isEmpty()) {
                postToast("Clipboard is empty");
                return;
            }
            showSaveArtifactDialog(text);
        } catch (Exception ex) {
            Log.d(TAG, "Clipboard read error: " + ex.getMessage());
            postToast("Could not read clipboard");
        }
    }

    private void showSaveArtifactDialog(@NonNull String text) {
        if (!canShowPromptNow()) return;
        final String trimmedCheck = text.trim();
        if (trimmedCheck.isEmpty()) {
            postToast("Nothing to save");
            return;
        }

        final byte[] utf8Bytes = text.getBytes(StandardCharsets.UTF_8);
        final SniffedContent inferred = inferTextArtifactContent(text);
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        final String defaultFileName = "artifact_" + stamp + "." + inferred.ext;

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int padH = dpToPx(20);
        int padV = dpToPx(10);
        container.setPadding(padH, padV, padH, dpToPx(4));

        TextView metaView = new TextView(this);
        metaView.setText(
            "Downloads/Antigravity/ · " + Formatter.formatShortFileSize(this, utf8Bytes.length)
        );
        metaView.setTextColor(Color.parseColor("#9B9BA6"));
        metaView.setTextSize(12f);
        container.addView(metaView);

        String previewRaw = trimmedCheck.replace('\r', ' ').replaceAll("\\s+", " ");
        TextView previewView = new TextView(this);
        previewView.setText(truncateText(previewRaw, 180));
        previewView.setTextColor(Color.parseColor("#C5C5D2"));
        previewView.setTextSize(12f);
        previewView.setTypeface(Typeface.MONOSPACE);
        previewView.setMaxLines(3);
        previewView.setEllipsize(TextUtils.TruncateAt.END);
        previewView.setBackgroundResource(R.drawable.bg_badge_chip);
        previewView.setPadding(dpToPx(10), dpToPx(8), dpToPx(10), dpToPx(8));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        previewLp.topMargin = dpToPx(8);
        previewLp.bottomMargin = dpToPx(10);
        container.addView(previewView, previewLp);

        final EditText fileNameInput = new EditText(this);
        fileNameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        fileNameInput.setSingleLine(true);
        fileNameInput.setTextColor(Color.parseColor("#F3F3F5"));
        fileNameInput.setHintTextColor(Color.parseColor("#9B9BA6"));
        fileNameInput.setHint("artifact.md");
        fileNameInput.setText(defaultFileName);
        int dotIdx = defaultFileName.lastIndexOf('.');
        if (dotIdx > 0) {
            fileNameInput.setSelection(0, dotIdx);
        } else {
            fileNameInput.setSelection(defaultFileName.length());
        }
        container.addView(fileNameInput);

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.Theme_AntigravityBrowser_Dialog)
            .setTitle("Save Artifact")
            .setView(container)
            .setPositiveButton("Save", (d, w) -> {
                String entered = sanitizeArtifactFileName(fileNameInput.getText().toString(), inferred.ext);
                String mime = resolveEffectiveMimeType(null, entered);
                if ("application/octet-stream".equals(mime)) {
                    mime = inferred.mimeType;
                }
                final String finalMime = mime;
                final Context appContext = app.getApplicationContext();
                app.getBackgroundExecutor().execute(() -> {
                    try (InputStream in = new ByteArrayInputStream(utf8Bytes)) {
                        saveStreamToDownloads(appContext, in, entered, finalMime);
                    } catch (Exception ex) {
                        Log.d(TAG, "Save text artifact failed: " + ex.getMessage());
                        postToast("Could not save artifact");
                    }
                });
            })
            .setNegativeButton("Cancel", null)
            .create();
        showTrackedPromptDialog(dialog, null, null);
    }

    private void showSavedArtifactsSheet() {
        if (!canShowPromptNow()) return;

        Dialog dialog = new Dialog(this, R.style.Theme_AntigravityBrowser_BottomSheet);
        View sheetView = LayoutInflater.from(this).inflate(R.layout.dialog_artifacts_sheet, null, false);
        dialog.setContentView(sheetView);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        View scrim = sheetView.findViewById(R.id.artifacts_sheet_scrim);
        View sheetRoot = sheetView.findViewById(R.id.artifacts_sheet_root);
        configureBottomSheetDialog(dialog, scrim, sheetRoot);

        // Adapt list height cleanly for portrait, landscape & split-screen
        View listContainer = sheetView.findViewById(R.id.artifacts_list_container);
        if (listContainer != null) {
            int screenH = getResources().getDisplayMetrics().heightPixels;
            int targetH = Math.max(dpToPx(150), Math.min(dpToPx(340), Math.round(screenH * 0.48f)));
            ViewGroup.LayoutParams lp = listContainer.getLayoutParams();
            lp.height = targetH;
            listContainer.setLayoutParams(lp);
        }

        TextView subtitleView = sheetView.findViewById(R.id.artifacts_sheet_subtitle);
        View btnClipboard = sheetView.findViewById(R.id.artifacts_btn_clipboard);
        View loadingView = sheetView.findViewById(R.id.artifacts_loading);
        ListView listView = sheetView.findViewById(R.id.artifacts_list);
        View emptyView = sheetView.findViewById(R.id.artifacts_empty);
        TextView btnAwake = sheetView.findViewById(R.id.artifacts_btn_awake);
        View btnReload = sheetView.findViewById(R.id.artifacts_btn_reload);
        View btnLock = sheetView.findViewById(R.id.artifacts_btn_lock);

        final List<SavedArtifactItem> items = new ArrayList<>();
        final Runnable[] reloadListRef = new Runnable[1];

        ArrayAdapter<SavedArtifactItem> adapter = new ArrayAdapter<SavedArtifactItem>(
            this,
            R.layout.item_saved_artifact,
            items
        ) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                View row = convertView != null
                    ? convertView
                    : LayoutInflater.from(getContext()).inflate(R.layout.item_saved_artifact, parent, false);
                SavedArtifactItem item = getItem(position);
                if (item == null) return row;

                TextView badge = row.findViewById(R.id.artifact_badge);
                TextView nameView = row.findViewById(R.id.artifact_name);
                TextView metaView = row.findViewById(R.id.artifact_meta);
                View shareBtn = row.findViewById(R.id.artifact_btn_share);
                View deleteBtn = row.findViewById(R.id.artifact_btn_delete);

                String ext = extractLowerExtension(item.name);
                String badgeText = (ext != null && ext.length() <= 4)
                    ? ext.toUpperCase(Locale.US)
                    : (ext != null ? ext.substring(0, 4).toUpperCase(Locale.US) : "FILE");
                if (badge != null) {
                    badge.setText(badgeText);
                    badge.setTextColor(colorForArtifactBadge(ext));
                }
                if (nameView != null) {
                    nameView.setText(item.name);
                }
                if (metaView != null) {
                    String sizeStr = Formatter.formatShortFileSize(getContext(), Math.max(0L, item.sizeBytes));
                    CharSequence relTime = item.modifiedMs > 0L
                        ? DateUtils.getRelativeTimeSpanString(
                            item.modifiedMs,
                            System.currentTimeMillis(),
                            DateUtils.MINUTE_IN_MILLIS,
                            DateUtils.FORMAT_ABBREV_RELATIVE
                        )
                        : "";
                    metaView.setText(relTime.length() > 0 ? (sizeStr + " · " + relTime) : sizeStr);
                }
                if (shareBtn != null) {
                    shareBtn.setOnClickListener(v -> {
                        dialog.dismiss();
                        shareSavedArtifact(item.uri, item.name, item.mimeType);
                    });
                }
                if (deleteBtn != null) {
                    deleteBtn.setOnClickListener(v -> confirmDeleteSavedArtifact(item, () -> {
                        if (dialog.isShowing() && reloadListRef[0] != null) {
                            reloadListRef[0].run();
                        }
                    }));
                }
                return row;
            }
        };

        if (listView != null) {
            listView.setAdapter(adapter);
            listView.setOnItemClickListener((parent, view, position, id) -> {
                if (position < 0 || position >= items.size()) return;
                SavedArtifactItem item = items.get(position);
                dialog.dismiss();
                openSavedArtifact(item.uri, item.name, item.mimeType);
            });
        }

        reloadListRef[0] = () -> {
            if (loadingView != null) loadingView.setVisibility(View.VISIBLE);
            if (listView != null) listView.setVisibility(View.GONE);
            if (emptyView != null) emptyView.setVisibility(View.GONE);
            final Context appContext = app.getApplicationContext();
            app.getBackgroundExecutor().execute(() -> {
                List<SavedArtifactItem> loaded = loadSavedArtifactsOffUiThread(appContext);
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
                    if (loadingView != null) loadingView.setVisibility(View.GONE);
                    items.clear();
                    items.addAll(loaded);
                    adapter.notifyDataSetChanged();
                    if (subtitleView != null) {
                        subtitleView.setText(
                            loaded.isEmpty()
                                ? "Downloads/Antigravity/"
                                : ("Downloads/Antigravity/ · " + loaded.size()
                                    + (loaded.size() == 1 ? " file" : " files"))
                        );
                    }
                    if (loaded.isEmpty()) {
                        if (emptyView != null) emptyView.setVisibility(View.VISIBLE);
                        if (listView != null) listView.setVisibility(View.GONE);
                    } else {
                        if (emptyView != null) emptyView.setVisibility(View.GONE);
                        if (listView != null) listView.setVisibility(View.VISIBLE);
                    }
                });
            });
        };

        if (btnClipboard != null) {
            btnClipboard.setOnClickListener(v -> {
                dialog.dismiss();
                triggerSaveClipboardArtifact();
            });
        }

        if (btnAwake != null) {
            updateKeepAwakeChip(btnAwake, isKeepScreenAwakeEnabled());
            btnAwake.setOnClickListener(v -> {
                boolean next = !isKeepScreenAwakeEnabled();
                applyKeepScreenAwake(next, true);
                updateKeepAwakeChip(btnAwake, next);
                postToast(next ? "Keep Screen Awake: On" : "Keep Screen Awake: Off");
            });
        }

        if (btnReload != null) {
            btnReload.setOnClickListener(v -> {
                dialog.dismiss();
                performReloadCurrentPage();
            });
        }

        if (btnLock != null) {
            if (SecurityGuard.canAuthenticate(this)) {
                btnLock.setVisibility(View.VISIBLE);
                btnLock.setOnClickListener(v -> {
                    dialog.dismiss();
                    lockAppNow(true);
                });
            } else {
                btnLock.setVisibility(View.GONE);
            }
        }

        showTrackedPromptDialog(dialog, null, null);
        finalizeBottomSheetWindow(dialog, sheetRoot);
        reloadListRef[0].run();
    }

    private static void updateKeepAwakeChip(@NonNull TextView chip, boolean enabled) {
        chip.setText(enabled ? "Awake: On" : "Awake: Off");
        chip.setTextColor(enabled ? Color.parseColor("#5B9BFF") : Color.parseColor("#9B9BA6"));
    }

    private void confirmDeleteSavedArtifact(
        @NonNull SavedArtifactItem item,
        @NonNull Runnable onDeleted
    ) {
        if (!canShowPromptNow()) return;
        AlertDialog confirm = new AlertDialog.Builder(this, R.style.Theme_AntigravityBrowser_Dialog)
            .setTitle("Delete artifact?")
            .setMessage("Remove \"" + item.name + "\" from Downloads/Antigravity/?")
            .setPositiveButton("Delete", (d, w) -> {
                final Context appContext = app.getApplicationContext();
                app.getBackgroundExecutor().execute(() -> {
                    boolean deleted = deleteSavedArtifactOffUiThread(appContext, item);
                    mainHandler.post(() -> {
                        if (deleted) {
                            postToast("Deleted " + item.name);
                            onDeleted.run();
                        } else {
                            postToast("Could not delete " + item.name);
                        }
                    });
                });
            })
            .setNegativeButton("Cancel", null)
            .create();
        showTrackedPromptDialog(confirm, null, null);
    }

    @NonNull
    private static List<SavedArtifactItem> loadSavedArtifactsOffUiThread(@NonNull Context appContext) {
        List<SavedArtifactItem> results = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = appContext.getContentResolver();
            String relWithSlash = Environment.DIRECTORY_DOWNLOADS + "/" + ARTIFACT_SUBDIR + "/";
            String relNoSlash = Environment.DIRECTORY_DOWNLOADS + "/" + ARTIFACT_SUBDIR;
            String[] projection = {
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.MIME_TYPE,
                MediaStore.Downloads.SIZE,
                MediaStore.Downloads.DATE_MODIFIED
            };
            String selection = "(" + MediaStore.Downloads.RELATIVE_PATH + " = ? OR "
                + MediaStore.Downloads.RELATIVE_PATH + " = ?) AND "
                + MediaStore.Downloads.IS_PENDING + " = 0";
            String[] args = { relWithSlash, relNoSlash };
            try (Cursor c = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                MediaStore.Downloads.DATE_MODIFIED + " DESC"
            )) {
                if (c != null) {
                    int idCol = c.getColumnIndex(MediaStore.Downloads._ID);
                    int nameCol = c.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME);
                    int mimeCol = c.getColumnIndex(MediaStore.Downloads.MIME_TYPE);
                    int sizeCol = c.getColumnIndex(MediaStore.Downloads.SIZE);
                    int modCol = c.getColumnIndex(MediaStore.Downloads.DATE_MODIFIED);
                    while (c.moveToNext()) {
                        if (idCol < 0 || nameCol < 0) continue;
                        long id = c.getLong(idCol);
                        String name = c.getString(nameCol);
                        if (name == null || name.trim().isEmpty()) continue;
                        String rawMime = mimeCol >= 0 ? c.getString(mimeCol) : null;
                        long size = sizeCol >= 0 ? c.getLong(sizeCol) : 0L;
                        long modSec = modCol >= 0 ? c.getLong(modCol) : 0L;
                        Uri uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
                        String effectiveMime = resolveEffectiveMimeType(rawMime, name);
                        results.add(new SavedArtifactItem(uri, name, effectiveMime, size, modSec * 1000L, null));
                    }
                }
            } catch (Exception ex) {
                Log.d(TAG, "MediaStore artifact query error: " + ex.getMessage());
            }
        } else {
            File dir = getLegacyArtifactsDir(appContext, false);
            File[] files = dir.exists() && dir.isDirectory() ? dir.listFiles() : null;
            if (files != null) {
                Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                for (File f : files) {
                    if (!f.isFile()) continue;
                    try {
                        Uri uri = FileProvider.getUriForFile(
                            appContext,
                            appContext.getPackageName() + ".fileprovider",
                            f
                        );
                        String mime = resolveEffectiveMimeType(null, f.getName());
                        results.add(new SavedArtifactItem(uri, f.getName(), mime, f.length(), f.lastModified(), f));
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return results;
    }

    private static boolean deleteSavedArtifactOffUiThread(
        @NonNull Context appContext,
        @NonNull SavedArtifactItem item
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return appContext.getContentResolver().delete(item.uri, null, null) > 0;
            }
            if (item.backingFile != null) {
                return item.backingFile.delete();
            }
            return appContext.getContentResolver().delete(item.uri, null, null) > 0;
        } catch (SecurityException ex) {
            Log.d(TAG, "Delete artifact SecurityException: " + ex.getMessage());
            return false;
        } catch (Exception ex) {
            Log.d(TAG, "Delete artifact error: " + ex.getMessage());
            return false;
        }
    }

    private static int colorForArtifactBadge(@Nullable String ext) {
        if (ext == null) return Color.parseColor("#9B9BA6");
        switch (ext) {
            case "md":
            case "markdown":
            case "txt":
            case "log":
                return Color.parseColor("#5B9BFF");
            case "json":
            case "yaml":
            case "yml":
            case "csv":
            case "xml":
                return Color.parseColor("#34D399");
            case "png":
            case "jpg":
            case "jpeg":
            case "webp":
            case "gif":
            case "svg":
                return Color.parseColor("#A78BFA");
            case "pdf":
                return Color.parseColor("#F87171");
            case "py":
            case "js":
            case "ts":
            case "tsx":
            case "jsx":
            case "java":
            case "kt":
            case "html":
            case "css":
            case "sh":
            case "sql":
                return Color.parseColor("#FBBF24");
            default:
                return Color.parseColor("#9B9BA6");
        }
    }

    @Nullable
    private static String extractLowerExtension(@NonNull String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot + 1 >= fileName.length()) return null;
        String ext = fileName.substring(dot + 1).toLowerCase(Locale.US);
        return ext.matches("^[a-z0-9]{1,10}$") ? ext : null;
    }

    @NonNull
    private static String sanitizeArtifactFileName(@Nullable String raw, @NonNull String fallbackExt) {
        String name = raw != null ? raw.trim() : "";
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0 && slash + 1 < name.length()) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            name = "artifact_" + System.currentTimeMillis() + "." + fallbackExt;
        } else if (extractLowerExtension(name) == null) {
            name = name + "." + fallbackExt;
        }
        return capFileNameLength(name, MAX_FILENAME_CHARS);
    }

    @NonNull
    private static String capFileNameLength(@NonNull String name, int maxLen) {
        if (name.length() <= maxLen) return name;
        int dot = name.lastIndexOf('.');
        String ext = (dot > 0 && name.length() - dot <= 12) ? name.substring(dot) : "";
        return name.substring(0, Math.max(1, maxLen - ext.length())) + ext;
    }

    @Nullable
    private static SniffedContent sniffDownloadContent(@NonNull byte[] buf, int len) {
        // 1. Binary magic bytes
        String binaryExt = sniffExtensionFromHeader(buf, len);
        if (binaryExt != null) {
            String mime = resolveEffectiveMimeType(null, "f." + binaryExt);
            return new SniffedContent(binaryExt, mime, false);
        }
        if (len >= 4
            && buf[0] == 'P' && buf[1] == 'K'
            && ((buf[2] == 0x03 && buf[3] == 0x04) || (buf[2] == 0x05 && buf[3] == 0x06))) {
            return new SniffedContent("zip", "application/zip", false);
        }
        if (len >= 2 && (buf[0] & 0xFF) == 0x1F && (buf[1] & 0xFF) == 0x8B) {
            return new SniffedContent("gz", "application/gzip", false);
        }

        // 2. UTF-8 text / artifact detection (reject binary streams with NUL bytes or excessive control bytes)
        int controlCount = 0;
        for (int i = 0; i < len; i++) {
            int b = buf[i] & 0xFF;
            if (b == 0) return null;
            if (b < 0x09 || (b > 0x0D && b < 0x20 && b != 0x1B)) {
                controlCount++;
            }
        }
        if (controlCount * 20 > len) {
            return null;
        }
        String sample = new String(buf, 0, len, StandardCharsets.UTF_8);
        return inferTextArtifactContent(sample);
    }

    @NonNull
    private static SniffedContent inferTextArtifactContent(@NonNull String rawText) {
        String s = rawText.trim();
        if (s.startsWith("\uFEFF")) {
            s = s.substring(1).trim();
        }
        String lower = s.toLowerCase(Locale.US);

        if ((s.startsWith("{") && (s.contains("\":") || s.endsWith("}")))
            || (s.startsWith("[") && (s.contains("{") || s.contains("\"") || s.endsWith("]")))) {
            return new SniffedContent("json", "application/json", true);
        }
        if (lower.startsWith("<!doctype html") || lower.startsWith("<html")
            || (lower.contains("<head") && lower.contains("<body"))) {
            return new SniffedContent("html", "text/html", true);
        }
        if (lower.startsWith("<svg") || (lower.startsWith("<?xml") && lower.contains("<svg"))) {
            return new SniffedContent("svg", "image/svg+xml", true);
        }
        if (lower.startsWith("<?xml")) {
            return new SniffedContent("xml", "application/xml", true);
        }
        if (s.startsWith("# ") || s.startsWith("## ") || s.contains("\n# ") || s.contains("\n## ")
            || s.contains("```") || (s.contains("](") && (s.contains("- ") || s.contains("**")))) {
            return new SniffedContent("md", "text/markdown", true);
        }
        if (s.contains("def ") && (s.contains(":\n") || s.contains("import "))
            || s.startsWith("from ") && s.contains(" import ")) {
            return new SniffedContent("py", "text/plain", true);
        }
        if (s.contains("interface ") && (s.contains(": string") || s.contains(": number") || s.contains("export "))) {
            return new SniffedContent("ts", "text/plain", true);
        }
        if (s.contains("function ") || s.contains("const ") && s.contains("=>")
            || s.contains("export default ") || s.contains("module.exports")) {
            return new SniffedContent("js", "text/javascript", true);
        }
        if (s.contains("public class ") || s.contains("private static ") || s.contains("package com.")) {
            return new SniffedContent("java", "text/plain", true);
        }
        String[] lines = s.split("\\r?\\n");
        if (lines.length >= 2) {
            int c0 = countChar(lines[0], ',');
            int c1 = countChar(lines[1], ',');
            if (c0 >= 2 && c0 == c1) {
                return new SniffedContent("csv", "text/csv", true);
            }
        }
        return new SniffedContent("txt", "text/plain", true);
    }

    private static int countChar(@NonNull String s, char ch) {
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == ch) count++;
        }
        return count;
    }

    @NonNull
    private static String refineDownloadFileName(
        @NonNull String initialName,
        boolean hasExplicitContentDisposition,
        @Nullable String suggestedName,
        @Nullable String headerMime,
        @Nullable SniffedContent sniffed
    ) {
        String name = initialName;
        String currentExt = extractLowerExtension(name);
        boolean hasUsefulExt = currentExt != null
            && !currentExt.equals("bin")
            && mapExtensionToMime(MimeTypeMap.getSingleton(), currentExt) != null;

        String bestExt = extensionFromMime(headerMime);
        if (bestExt == null && sniffed != null) {
            bestExt = sniffed.ext;
        }

        boolean looksGenericOrCdnHash = !hasExplicitContentDisposition && (
            name.equalsIgnoreCase("downloadfile.bin")
                || name.startsWith("antigravity_")
                || name.contains("=s")
                || name.contains("=w")
                || (!hasUsefulExt && name.length() > 32 && !name.contains(" "))
        );

        if (looksGenericOrCdnHash) {
            String slug = buildSlugFromHint(suggestedName);
            String ext = bestExt != null ? bestExt : (hasUsefulExt ? currentExt : "bin");
            if (slug != null) {
                name = slug + "." + ext;
            } else {
                String prefix = (sniffed != null && sniffed.isText) ? "artifact_" : "antigravity_";
                name = prefix + System.currentTimeMillis() + "." + ext;
            }
        } else if (!hasUsefulExt && bestExt != null) {
            if ("bin".equals(currentExt)) {
                int dot = name.lastIndexOf('.');
                if (dot > 0) name = name.substring(0, dot);
            }
            name = name + "." + bestExt;
        } else if (hasUsefulExt) {
            int dot = name.lastIndexOf('.');
            name = name.substring(0, dot + 1) + currentExt;
        }

        return capFileNameLength(name, MAX_FILENAME_CHARS);
    }

    @Nullable
    private static String buildSlugFromHint(@Nullable String hint) {
        if (hint == null) return null;
        String clean = hint.trim();
        if (clean.isEmpty() || clean.startsWith("http://") || clean.startsWith("https://")
            || clean.startsWith("blob:") || clean.startsWith("data:")) {
            return null;
        }
        // Strip trailing known extension if hint already looks like a filename
        int dot = clean.lastIndexOf('.');
        if (dot > 0 && dot + 1 < clean.length()) {
            String ext = clean.substring(dot + 1).toLowerCase(Locale.US);
            if (mapExtensionToMime(MimeTypeMap.getSingleton(), ext) != null) {
                clean = clean.substring(0, dot);
            }
        }
        clean = clean.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ")
            .replaceAll("\\s+", "_")
            .replaceAll("_+", "_")
            .replaceAll("^_+|_+$", "");
        if (clean.length() < 2) return null;
        if (clean.length() > 60) clean = clean.substring(0, 60);
        return clean;
    }

    @NonNull
    private static String resolveEffectiveDownloadMime(
        @Nullable String headerMime,
        @NonNull String finalName,
        @Nullable SniffedContent sniffed
    ) {
        String trimmed = headerMime != null ? headerMime.trim().toLowerCase(Locale.US) : "";
        if (!trimmed.isEmpty() && !trimmed.equals("application/octet-stream")) {
            return trimmed;
        }
        String fromName = resolveEffectiveMimeType(null, finalName);
        if (!fromName.equals("application/octet-stream")) {
            return fromName;
        }
        if (sniffed != null) {
            return sniffed.mimeType;
        }
        return "application/octet-stream";
    }

    private static final class OpenedDataUri {
        @Nullable final String mimeType;
        @NonNull final InputStream stream;

        OpenedDataUri(@Nullable String mimeType, @NonNull InputStream stream) {
            this.mimeType = mimeType;
            this.stream = stream;
        }
    }

    /**
     * Streams data: URIs without heap-doubling OOM (Base64InputStream for ;base64 in any token position,
     * Uri.decode() preserving literal '+' per RFC 2397 for non-base64 data URIs).
     */
    @Nullable
    private static OpenedDataUri openDataUriStream(@NonNull String dataUri) {
        int comma = dataUri.indexOf(',');
        if (comma < 5) return null;
        String meta = dataUri.substring(5, comma);
        String payload = dataUri.substring(comma + 1);

        boolean isBase64 = false;
        String mime = "application/octet-stream";
        String[] metaParts = meta.split(";");
        for (int i = 0; i < metaParts.length; i++) {
            String part = metaParts[i].trim();
            if (i == 0 && !part.isEmpty() && part.contains("/")) {
                mime = part;
            } else if ("base64".equalsIgnoreCase(part)) {
                isBase64 = true;
            }
        }

        // Guard against absurd payloads exceeding 100 MB decoded
        long estimatedMaxBytes = isBase64 ? ((long) payload.length() * 3L) / 4L : payload.length();
        if (estimatedMaxBytes > MAX_DATA_URI_BYTES) {
            return null;
        }

        try {
            if (isBase64) {
                // Fix #138 #1: Decode percent-encoded base64 payloads (%2B, %2F, %3D, %0A) preserving literal '+'
                String b64Payload = payload.indexOf('%') >= 0 ? Uri.decode(payload) : payload;
                InputStream raw = new ByteArrayInputStream(b64Payload.getBytes(StandardCharsets.US_ASCII));
                return new OpenedDataUri(mime, new Base64InputStream(raw, Base64.DEFAULT));
            }
            // Uri.decode() preserves '+' per RFC 2397 (unlike URLDecoder.decode which turns '+' into space!)
            String decodedText = Uri.decode(payload);
            byte[] bytes = decodedText.getBytes(StandardCharsets.UTF_8);
            return new OpenedDataUri(mime, new ByteArrayInputStream(bytes));
        } catch (Exception ex) {
            return null;
        }
    }

    @NonNull
    private static String resolveDownloadFileName(
        @NonNull String uri,
        @Nullable String contentDisposition,
        @Nullable String mimeType
    ) {
        String name = extractContentDispositionFilename(contentDisposition);
        if (name == null || name.isEmpty()) {
            String lower = uri.toLowerCase(Locale.US);
            if (lower.startsWith("https://")) {
                name = URLUtil.guessFileName(uri, contentDisposition, mimeType);
            }
        }
        if (name == null || name.isEmpty() || name.equals("downloadfile.bin")) {
            String ext = extensionFromMime(mimeType);
            name = "antigravity_" + System.currentTimeMillis() + (ext != null ? ("." + ext) : ".bin");
        }
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0 && slash + 1 < name.length()) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            name = "antigravity_" + System.currentTimeMillis() + ".bin";
        }
        return capFileNameLength(name, MAX_FILENAME_CHARS);
    }

    @Nullable
    private static String extractContentDispositionFilename(@Nullable String cd) {
        if (cd == null || cd.trim().isEmpty()) return null;
        try {
            Matcher mStar = CD_FILENAME_STAR.matcher(cd);
            if (mStar.find()) {
                String encoded = mStar.group(1);
                if (encoded != null && !encoded.trim().isEmpty()) {
                    // Uri.decode() preserves '+' per RFC 5987!
                    return Uri.decode(encoded.trim());
                }
            }
            Matcher mPlain = CD_FILENAME.matcher(cd);
            if (mPlain.find()) {
                String quoted = mPlain.group(1);
                if (quoted != null && !quoted.trim().isEmpty()) {
                    return quoted.replaceAll("\\\\(.)", "$1").trim();
                }
                String unquoted = mPlain.group(2);
                if (unquoted != null && !unquoted.trim().isEmpty()) {
                    return unquoted.trim();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @NonNull
    private static File uniqueTargetFile(@NonNull File dir, @NonNull String fileName) {
        File target = new File(dir, fileName);
        if (!target.exists()) return target;
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        for (int i = 1; i <= 100; i++) {
            File candidate = new File(dir, base + "_" + i + ext);
            if (!candidate.exists()) return candidate;
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    private void postToast(@NonNull String msg) {
        final Context appContext = app.getApplicationContext();
        mainHandler.post(() -> Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show());
    }

    private static void closeQuietly(@Nullable Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Exception ignored) {
        }
    }

    @Nullable
    private static String getHeaderIgnoreCase(@Nullable Map<String, String> headers, @NonNull String key) {
        if (headers == null) return null;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static void dismissPromptSafely(
        @NonNull GeckoSession.PromptDelegate.BasePrompt prompt,
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result
    ) {
        try {
            if (!prompt.isComplete()) {
                completeOnce(result, prompt.dismiss());
            }
        } catch (Exception ignored) {
        }
    }

    private static void completeOnce(
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result,
        @NonNull GeckoSession.PromptDelegate.PromptResponse response
    ) {
        try {
            result.complete(response);
        } catch (IllegalStateException ignored) {
            // Already completed by another dialog callback
        }
    }

    @NonNull
    private static String nonEmptyTitle(@Nullable String title) {
        return (title != null && !title.trim().isEmpty()) ? title : "Antigravity";
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private void showOfflineOverlay(@NonNull WebRequestError error) {
        if (isFinishing() || isDestroyed()) return;
        loadingOverlay.setVisibility(View.GONE);
        if (geckoView != null) {
            geckoView.clearFocus();
        }
        errorOverlay.setVisibility(View.VISIBLE);
        errorOverlay.requestFocus();
        hideSoftKeyboard();
        if (error.category == WebRequestError.ERROR_CATEGORY_NETWORK) {
            errorTitleView.setText("No internet connection");
            errorMessageView.setText("Connect to Wi-Fi or mobile data — Antigravity will reconnect automatically, or tap Retry.");
        } else {
            errorTitleView.setText("Unable to load Antigravity");
            errorMessageView.setText("Something interrupted the connection. Tap Retry to try again.");
        }
    }

    private void showLockedToast() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastBlockedToastAt < 1800L) return;
        lastBlockedToastAt = now;
        postToast("Locked to Antigravity");
    }

    private static boolean isBlankOrScriptUri(@Nullable String rawUri) {
        if (rawUri == null) return true;
        String lower = rawUri.trim().toLowerCase(Locale.US);
        return lower.isEmpty() || lower.startsWith("about:") || lower.startsWith("javascript:");
    }

    private static boolean isAllowedNetworkUrl(@Nullable String rawUri) {
        if (rawUri == null) return false;
        String lower = rawUri.trim().toLowerCase(Locale.US);
        return lower.startsWith("https://") && isAllowedUrl(rawUri);
    }

    private static boolean isAntigravityOrigin(@Nullable String rawUri) {
        if (rawUri == null) return false;
        Uri u = Uri.parse(rawUri);
        String host = u.getHost();
        if (host == null) return false;
        String h = host.toLowerCase(Locale.US);
        return h.equals("antigravity.google.com")
            || h.endsWith(".antigravity.google.com")
            || h.equals("antigravity.google")
            || h.endsWith(".antigravity.google");
    }

    private static boolean isAuthOrLoginUrl(@Nullable String rawUri) {
        if (rawUri == null || rawUri.trim().isEmpty()) return false;
        Uri u = Uri.parse(rawUri.trim());
        String host = u.getHost();
        if (host == null) return false;
        String h = host.toLowerCase(Locale.US);

        if (h.equals("accounts.google.com")
            || h.endsWith(".accounts.google.com")
            || h.equals("accounts.youtube.com")
            || h.equals("gds.google.com")
            || h.equals("consent.google.com")
            || h.equals("myaccount.google.com")) {
            return true;
        }
        String path = u.getPath();
        String p = path != null ? path.toLowerCase(Locale.US) : "";

        if (isAntigravityOrigin(rawUri)) {
            return p.startsWith("/auth")
                || p.startsWith("/signin")
                || p.startsWith("/login")
                || p.startsWith("/oauth")
                || p.startsWith("/callback")
                || p.startsWith("/_/auth")
                || p.startsWith("/logout")
                || p.startsWith("/signout")
                || p.startsWith("/sso");
        }
        if (h.equals("www.google.com") || h.equals("google.com")) {
            return p.startsWith("/accounts")
                || p.startsWith("/a/")
                || p.startsWith("/signin")
                || p.startsWith("/servicelogin")
                || p.startsWith("/checkcookie")
                || p.startsWith("/o/oauth2")
                || p.startsWith("/gsi/")
                || p.startsWith("/sorry");
        }
        return false;
    }

    /**
     * Strict domain allowlist: ONLY Antigravity + required Google Account Sign-In, Workspace SSO,
     * OAuth, Anti-abuse Verification, Notification, API, Static, and Sandbox hosts.
     * Blocks Google Search/News/Maps/Shopping browsing and all non-Google external websites.
     */
    static boolean isAllowedUrl(@Nullable String rawUri) {
        if (rawUri == null || rawUri.trim().isEmpty()) return false;
        Uri uri = Uri.parse(rawUri.trim());
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        String lowerScheme = scheme.toLowerCase(Locale.US);

        // Allow internal non-network SPA/script/blob/data schemes
        if (lowerScheme.equals("about")
            || lowerScheme.equals("blob")
            || lowerScheme.equals("data")
            || lowerScheme.equals("javascript")) {
            return true;
        }
        if (!lowerScheme.equals("https")) {
            return false;
        }

        String host = uri.getHost();
        if (host == null || host.isEmpty()) return false;
        String h = host.toLowerCase(Locale.US);

        // 1. Official Antigravity domains
        if (h.equals("antigravity.google.com")
            || h.endsWith(".antigravity.google.com")
            || h.equals("antigravity.google")
            || h.endsWith(".antigravity.google")) {
            return true;
        }

        // 2. google.com / www.google.com strictly limited to auth, Workspace SSO, OAuth, GSI, recaptcha & static paths
        if (h.equals("www.google.com") || h.equals("google.com")) {
            String path = uri.getPath();
            if (path == null || path.isEmpty() || path.equals("/")) return false;
            String p = path.toLowerCase(Locale.US);
            if (p.startsWith("/search")
                || p.startsWith("/maps")
                || p.startsWith("/news")
                || p.startsWith("/shopping")
                || p.startsWith("/travel")
                || p.startsWith("/finance")
                || p.startsWith("/url")
                || p.startsWith("/video")) {
                return false;
            }
            return p.startsWith("/accounts")
                || p.startsWith("/a/")
                || p.startsWith("/signin")
                || p.startsWith("/servicelogin")
                || p.startsWith("/checkcookie")
                || p.startsWith("/o/oauth2")
                || p.startsWith("/gsi/")
                || p.startsWith("/recaptcha")
                || p.startsWith("/sorry")
                || p.startsWith("/_/")
                || p.startsWith("/js/")
                || p.startsWith("/images/")
                || p.startsWith("/u/");
        }

        // 3. Google Account Sign-In, OAuth, API, Static, Notification & Sandbox hosts
        if (h.equals("accounts.google.com")
            || h.endsWith(".accounts.google.com")
            || h.equals("accounts.youtube.com")
            || h.equals("myaccount.google.com")
            || h.equals("gds.google.com")
            || h.equals("consent.google.com")
            || h.equals("ogs.google.com")
            || h.equals("one.google.com")
            || h.equals("apis.google.com")
            || h.equals("notifications.google.com")
            || h.equals("recaptcha.net")
            || h.endsWith(".recaptcha.net")
            || h.equals("gstatic.com")
            || h.endsWith(".gstatic.com")
            || h.equals("googleapis.com")
            || h.endsWith(".googleapis.com")
            || h.equals("googleusercontent.com")
            || h.endsWith(".googleusercontent.com")
            || h.equals("ggpht.com")
            || h.endsWith(".ggpht.com")
            || h.equals("gvt1.com")
            || h.endsWith(".gvt1.com")
            || h.equals("gvt2.com")
            || h.endsWith(".gvt2.com")
            || h.equals("withgoogle.com")
            || h.endsWith(".withgoogle.com")) {
            return true;
        }

        // 4. Other internal *.google.com infrastructure (including *.clients*.google.com),
        // excluding general-browsing Google web properties.
        if (h.endsWith(".google.com")) {
            if (h.equals("search.google.com")
                || h.equals("maps.google.com")
                || h.equals("news.google.com")
                || h.equals("shopping.google.com")
                || h.equals("travel.google.com")
                || h.equals("finance.google.com")
                || h.equals("videos.google.com")
                || h.equals("video.google.com")
                || h.equals("images.google.com")
                || h.equals("flights.google.com")
                || h.equals("books.google.com")
                || h.equals("scholar.google.com")) {
                return false;
            }
            return true;
        }

        return false;
    }
}
