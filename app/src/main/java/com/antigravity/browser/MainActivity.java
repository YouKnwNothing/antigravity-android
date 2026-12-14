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
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.Base64;
import android.util.Base64InputStream;
import android.util.Log;
import android.view.LayoutInflater;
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
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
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
    private static final String BIOMETRIC_FRAGMENT_TAG = "androidx.biometric.BiometricFragment";
    private static final long RELOCK_TIMEOUT_MS = 60_000L;
    private static final long ATTACHING_PILL_DELAY_MS = 150L;
    private static final long STRANDED_FLOW_CLEANUP_DELAY_MS = 600L;
    private static final long MAX_DATA_URI_BYTES = 100L * 1024L * 1024L;
    private static final int MAX_PHOTO_PICKER_ITEMS = 50;
    private static final int MAX_CONTEXT_TITLE_CHARS = 80;
    private static final int BG_DARK_COLOR = Color.parseColor("#0A0A0D");
    private static final Pattern CD_FILENAME_STAR = Pattern.compile(
        "filename\\*\\s*=\\s*(?:UTF-8''|utf-8'')?\"?([^;\"]+)\"?",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern CD_FILENAME = Pattern.compile(
        "filename\\s*=\\s*\"?([^\";]+)\"?",
        Pattern.CASE_INSENSITIVE
    );

    private static final class ActivePromptHandle {
        @NonNull final Dialog dialog;
        @Nullable final GeckoSession.PromptDelegate.BasePrompt prompt;
        @Nullable final GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result;

        ActivePromptHandle(
            @NonNull Dialog dialog,
            @Nullable GeckoSession.PromptDelegate.BasePrompt prompt,
            @Nullable GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result
        ) {
            this.dialog = dialog;
            this.prompt = prompt;
            this.result = result;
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
    private TextView errorTitleView;
    private TextView errorMessageView;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private Runnable pendingShowPillRunnable;
    @Nullable
    private Runnable strandedFlowCleanupRunnable;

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

        // Keep screen awake + prevent Recents thumbnails and unauthorized screen capture (FLAG_SECURE)
        getWindow().addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_SECURE
        );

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
        errorTitleView = findViewById(R.id.error_title);
        errorMessageView = findViewById(R.id.error_message);
        Button retryButton = findViewById(R.id.retry_button);
        Button unlockButton = findViewById(R.id.unlock_button);
        Button closeTamperButton = findViewById(R.id.close_tamper_button);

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

        // Queue any notification tap tag WITHOUT executing n.click() until app is unlocked!
        queueNotificationClickIntent(getIntent());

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

        retryButton.setOnClickListener(v -> {
            if (!app.isUnlocked() || geckoSession == null) return;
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
        });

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
            } else {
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
        // If user abandoned the child activity via Home and returned without an ActivityResult, recover cleanly!
        if (app.isInternalFlowActive()) {
            if (!app.hasPendingInternalActivity()) {
                app.setInternalFlowActive(false);
                app.setLastBackgroundedAt(0L);
                if (app.isUnlocked() && geckoView != null) {
                    geckoView.setVisibility(View.VISIBLE);
                }
            } else {
                strandedFlowCleanupRunnable = () -> {
                    strandedFlowCleanupRunnable = null;
                    if (isFinishing() || isDestroyed() || isInMultiWindowMode() || !hasWindowFocus()) {
                        return;
                    }
                    if (app.isInternalFlowActive() && app.hasPendingInternalActivity()) {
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
                };
                mainHandler.postDelayed(strandedFlowCleanupRunnable, STRANDED_FLOW_CLEANUP_DELAY_MS);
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

    @Override
    protected void onPause() {
        // Critical for translucent Activities (Photo Picker, Share Sheet, Runtime Permissions):
        // they trigger onPause() without onStop(), so cancel the 600ms stranded-flow timer here!
        cancelStrandedFlowCleanup();
        super.onPause();
    }

    @Override
    protected void onStop() {
        cancelStrandedFlowCleanup();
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
        if (hasFocus && canFocusGeckoViewNow()) {
            restoreComposerFocus();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (integrityFailed) return;

        // If user re-launched from home screen icon (singleTask) while a child picker/dialog was abandoned, clean up
        // and preserve the original flow start timestamp so 60s auto-relock cannot be bypassed!
        if (intent != null && Intent.ACTION_MAIN.equals(intent.getAction())) {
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

        // Dispatch notification click immediately ONLY if Activity is already STARTED & unlocked;
        // otherwise onStart() will run the 60s relock check FIRST before dispatching!
        if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED) && app.isUnlocked()) {
            dispatchPendingNotificationClick();
        }
    }

    @Override
    protected void onDestroy() {
        cancelAttachingPillTimer();
        cancelStrandedFlowCleanup();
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
        app.setInternalFlowActive(true);
        app.setPendingInternalActivity(true);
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
                    launchStandardFilePicker(prompt, res);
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

                // Case 1: Camera photo/video capture with EXTRA_OUTPUT (data is typically null!)
                if (captureFile != null && captureFile.exists() && captureFile.length() > 0L) {
                    final long uploadGen = app.nextUploadGeneration();
                    final Uri capturedUri = Uri.fromFile(captureFile);
                    app.getUploadExecutor().execute(() -> {
                        boolean failed = false;
                        GeckoSession.PromptDelegate.PromptResponse response;
                        try {
                            response = prompt.confirm(appContext, capturedUri);
                        } catch (Exception ex) {
                            failed = true;
                            Log.d(TAG, "Camera capture confirm error: " + ex.getMessage());
                            response = !prompt.isComplete() ? prompt.dismiss() : null;
                        }
                        finishUploadOnMainThread(res, response, uploadGen, failed);
                    });
                    return;
                }
                if (captureFile != null && captureFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    captureFile.delete();
                }

                Intent data = result.getData();
                if (data == null) {
                    dismissPromptSafely(prompt, res);
                    restoreComposerFocus();
                    return;
                }

                // Case 2: webkitdirectory Folder upload (ACTION_OPEN_DOCUMENT_TREE returns a tree URI)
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
                        finishUploadOnMainThread(res, response, uploadGen, failed);
                    });
                    return;
                }

                // Case 3: Standard single/multiple photo or cloud/local document upload
                List<Uri> pickedUris = new ArrayList<>();
                ClipData clipData = data.getClipData();
                if (clipData != null && clipData.getItemCount() > 0) {
                    for (int i = 0; i < clipData.getItemCount(); i++) {
                        Uri u = clipData.getItemAt(i).getUri();
                        if (u != null) pickedUris.add(u);
                    }
                } else if (data.getData() != null) {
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

                // ZERO ContentResolver query / openInputStream on UI thread (prevents 5-30s ANRs on cloud URIs!)
                final List<Uri> urisToCopy = pickedUris;
                final long uploadGen = app.nextUploadGeneration();
                final String pillText = buildAttachingLabel(prompt, urisToCopy.size());
                scheduleAttachingPill(pillText);

                app.getUploadExecutor().execute(() -> {
                    List<Uri> preparedUris = new ArrayList<>(urisToCopy.size());
                    for (Uri rawUri : urisToCopy) {
                        Uri prepared = copyPickedUriOffUiThread(appContext, app, rawUri);
                        if (prepared != null) {
                            preparedUris.add(prepared);
                        }
                    }

                    boolean failed = preparedUris.isEmpty();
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
                        failed = true;
                        Log.d(TAG, "FilePrompt confirm error: " + ex.getMessage());
                        response = !prompt.isComplete() ? prompt.dismiss() : null;
                    }

                    finishUploadOnMainThread(res, response, uploadGen, failed);
                });
            }
        );
    }

    private void finishUploadOnMainThread(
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
            if (finalResponse != null) {
                completeOnce(res, finalResponse);
            }
            if (failed) {
                Toast.makeText(appContext, "Could not attach selected file", Toast.LENGTH_SHORT).show();
            }
            if (active != null) {
                active.restoreComposerFocus();
            }
        });
    }

    @NonNull
    private static String buildAttachingLabel(
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        int count
    ) {
        if (count > 1) {
            return "Attaching " + count + " files...";
        }
        if (prompt.mimeTypes != null) {
            for (String mt : prompt.mimeTypes) {
                if (mt != null) {
                    String lower = mt.toLowerCase(Locale.US);
                    if (lower.contains("image") || lower.contains(".png") || lower.contains(".jpg")
                        || lower.contains(".jpeg") || lower.contains(".webp") || lower.contains(".heic")) {
                        return "Attaching photo...";
                    }
                }
            }
        }
        return "Attaching file...";
    }

    /**
     * Resolves display name & streams a picked content:// URI completely off the main UI thread
     * into cache/ag_uploads/<uuid>/<name> (UUID guarantees collision-free dirs across the 2-thread pool),
     * falling back to the live Activity ContentResolver only on SecurityException.
     */
    @Nullable
    private static Uri copyPickedUriOffUiThread(
        @NonNull Context appContext,
        @NonNull AntigravityApp appRef,
        @NonNull Uri rawUri
    ) {
        if ("file".equalsIgnoreCase(rawUri.getScheme())) {
            return rawUri;
        }

        ContentResolver resolver = appContext.getContentResolver();
        InputStream in = null;
        try {
            in = resolver.openInputStream(rawUri);
        } catch (SecurityException sec) {
            MainActivity active = appRef.getActiveActivity();
            if (active != null) {
                resolver = active.getContentResolver();
                try {
                    in = resolver.openInputStream(rawUri);
                } catch (Exception ex) {
                    Log.d(TAG, "Activity resolver open failed: " + ex.getMessage());
                }
            }
        } catch (Exception ex) {
            Log.d(TAG, "Off-UI openInputStream failed: " + ex.getMessage());
        }

        if (in == null) {
            return null;
        }

        String fileName = resolveDisplayFileName(resolver, rawUri);
        File uploadsRoot = new File(appContext.getCacheDir(), "ag_uploads");
        File batchDir = new File(uploadsRoot, UUID.randomUUID().toString());
        if (!batchDir.exists() && !batchDir.mkdirs()) {
            closeQuietly(in);
            return null;
        }
        File destFile = new File(batchDir, fileName);

        long totalBytes = 0L;
        try (InputStream autoIn = in; FileOutputStream out = new FileOutputStream(destFile)) {
            byte[] buf = new byte[65536];
            int read;
            while ((read = autoIn.read(buf)) != -1) {
                if (read > 0) {
                    out.write(buf, 0, read);
                    totalBytes += read;
                }
            }
            out.flush();
            if (totalBytes <= 0L) {
                // Reject 0-byte failed/cloud-placeholder downloads cleanly
                //noinspection ResultOfMethodCallIgnored
                destFile.delete();
                return null;
            }
            return Uri.fromFile(destFile);
        } catch (Exception ex) {
            Log.d(TAG, "Background upload stream copy error: " + ex.getMessage());
            try {
                if (destFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    destFile.delete();
                }
            } catch (Exception ignored) {
            }
            return null;
        }
    }

    @NonNull
    private static String resolveDisplayFileName(@NonNull ContentResolver resolver, @NonNull Uri uri) {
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
        }

        String mime = null;
        try {
            mime = resolver.getType(uri);
        } catch (Exception ignored) {
        }
        String extFromMime = extensionFromMime(mime);

        if (name == null || name.isEmpty() || name.equals(".") || name.equals("..")) {
            String prefix = (mime != null && mime.toLowerCase(Locale.US).startsWith("image/"))
                ? "photo_"
                : "upload_";
            String ext = (extFromMime != null && !extFromMime.isEmpty()) ? ("." + extFromMime) : ".bin";
            return prefix + System.currentTimeMillis() + ext;
        }

        if (!name.contains(".") && extFromMime != null && !extFromMime.isEmpty()) {
            name = name + "." + extFromMime;
        }
        if (name.length() > 140) {
            int dot = name.lastIndexOf('.');
            String ext = (dot > 0 && name.length() - dot <= 12) ? name.substring(dot) : "";
            name = name.substring(0, 128) + ext;
        }
        return name;
    }

    @Nullable
    private static String extensionFromMime(@Nullable String mime) {
        if (mime == null || mime.trim().isEmpty()) return null;
        String lower = mime.trim().toLowerCase(Locale.US);
        String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(lower);
        if (ext != null && !ext.isEmpty()) return ext;
        switch (lower) {
            case "image/webp":
                return "webp";
            case "image/heic":
                return "heic";
            case "image/heif":
                return "heif";
            case "application/json":
                return "json";
            case "text/markdown":
                return "md";
            case "text/csv":
                return "csv";
            case "application/pdf":
                return "pdf";
            case "application/zip":
                return "zip";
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
            app.setInternalFlowActive(true);
            app.setPendingInternalActivity(true);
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
        launchStandardFilePicker(prompt, result);
    }

    private void launchStandardFilePicker(
        @NonNull GeckoSession.PromptDelegate.FilePrompt prompt,
        @NonNull GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result
    ) {
        List<Intent> candidates = buildFilePickerIntents(prompt);
        boolean launched = false;
        app.setInternalFlowActive(true);
        app.setPendingInternalActivity(true);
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

    private static boolean acceptsImageOrWildcard(@NonNull GeckoSession.PromptDelegate.FilePrompt prompt) {
        if (prompt.mimeTypes == null || prompt.mimeTypes.length == 0) return true;
        for (String raw : prompt.mimeTypes) {
            if (raw == null) continue;
            String lower = raw.toLowerCase(Locale.US);
            if (lower.contains("*/*") || lower.contains("image/")
                || lower.contains(".jpg") || lower.contains(".jpeg") || lower.contains(".png")) {
                return true;
            }
        }
        return false;
    }

    private static boolean acceptsVideoOnly(@NonNull GeckoSession.PromptDelegate.FilePrompt prompt) {
        if (prompt.mimeTypes == null || prompt.mimeTypes.length == 0) return false;
        if (acceptsImageOrWildcard(prompt)) return false;
        for (String raw : prompt.mimeTypes) {
            if (raw == null) continue;
            String lower = raw.toLowerCase(Locale.US);
            if (lower.contains("video/") || lower.contains(".mp4")
                || lower.contains(".webm") || lower.contains(".mov")) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    private List<Intent> buildFilePickerIntents(@NonNull GeckoSession.PromptDelegate.FilePrompt prompt) {
        Set<String> resolvedMimes = new LinkedHashSet<>();
        boolean hasWildcardAll = false;
        boolean hasUnresolvedEntry = false;

        if (prompt.mimeTypes != null && prompt.mimeTypes.length > 0) {
            MimeTypeMap mimeMap = MimeTypeMap.getSingleton();
            for (String raw : prompt.mimeTypes) {
                if (raw == null) continue;
                for (String token : raw.split(",")) {
                    String item = token.trim().toLowerCase(Locale.US);
                    if (item.isEmpty()) continue;
                    if (item.equals("*/*") || item.equals("*")) {
                        hasWildcardAll = true;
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
        } else {
            hasWildcardAll = true;
        }

        boolean isMultiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE;
        boolean allImagesOnly = false;
        boolean allVisualMediaOnly = false;

        if (!hasWildcardAll && !hasUnresolvedEntry && !resolvedMimes.isEmpty()) {
            allImagesOnly = true;
            allVisualMediaOnly = true;
            for (String m : resolvedMimes) {
                if (!m.startsWith("image/")) {
                    allImagesOnly = false;
                }
                if (!m.startsWith("image/") && !m.startsWith("video/")) {
                    allVisualMediaOnly = false;
                }
            }
        }

        List<Intent> candidates = new ArrayList<>(3);

        // 1. Android 13+ native Photo Picker for image-only / visual-media prompts (instant, zero double chooser!)
        if ((allImagesOnly || allVisualMediaOnly) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Intent photoIntent = new Intent(MediaStore.ACTION_PICK_IMAGES);
            if (allImagesOnly) {
                photoIntent.setType("image/*");
            }
            if (isMultiple) {
                int maxPick = Math.max(2, Math.min(MediaStore.getPickImagesMaxLimit(), MAX_PHOTO_PICKER_ITEMS));
                photoIntent.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, maxPick);
            }
            candidates.add(photoIntent);
        }

        // 2. General / mixed files: direct ACTION_OPEN_DOCUMENT without redundant chooser lag
        Intent docIntent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        docIntent.addCategory(Intent.CATEGORY_OPENABLE);
        docIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        applyMimeFilters(docIntent, resolvedMimes, hasWildcardAll || hasUnresolvedEntry);
        if (isMultiple) {
            docIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        candidates.add(docIntent);

        // 3. Universal fallback: ACTION_GET_CONTENT
        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
        fallback.addCategory(Intent.CATEGORY_OPENABLE);
        fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        applyMimeFilters(fallback, resolvedMimes, hasWildcardAll || hasUnresolvedEntry);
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
            case "svg":
                return "image/svg+xml";
            case "pdf":
                return "application/pdf";
            case "zip":
                return "application/zip";
            case "md":
            case "markdown":
            case "txt":
                return "text/plain";
            case "json":
                return "application/json";
            case "csv":
                return "text/csv";
            case "mp4":
                return "video/mp4";
            case "webm":
                return "video/webm";
            case "mp3":
                return "audio/mpeg";
            case "wav":
                return "audio/wav";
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

        app.setInternalFlowActive(true);
        app.setPendingInternalActivity(true);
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

                BasicSelectionActionDelegate popupSelDelegate = new BasicSelectionActionDelegate(this);
                popupSelDelegate.enableExternalActions(false);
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
        // Explicit SelectionActionDelegate bound to THIS live Activity with external Web Search disabled
        selectionActionDelegate = new BasicSelectionActionDelegate(this);
        selectionActionDelegate.enableExternalActions(false);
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

        // 6. Complete Native Dark Prompts (Alerts, Date/Time, Share, Popups, Uploads, Confirmations)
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
                app.setInternalFlowActive(true);
                app.setPendingInternalActivity(true);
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
                app.setInternalFlowActive(true);
                app.setPendingInternalActivity(true);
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
                app.setInternalFlowActive(true);
                app.setPendingInternalActivity(true);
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

                // Case 1: Folder upload (webkitdirectory) -> ACTION_OPEN_DOCUMENT_TREE
                if (prompt.type == FilePrompt.Type.FOLDER) {
                    app.setPendingFileUpload(prompt, result, null);
                    Intent treeIntent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    treeIntent.addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    );
                    app.setInternalFlowActive(true);
                    app.setPendingInternalActivity(true);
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

                // Case 2: Camera photo or video capture (<input type="file" capture="...">)
                boolean wantsPhotoCapture = prompt.capture != FilePrompt.Capture.NONE && acceptsImageOrWildcard(prompt);
                boolean wantsVideoCapture = prompt.capture != FilePrompt.Capture.NONE && acceptsVideoOnly(prompt);
                if (wantsPhotoCapture || wantsVideoCapture) {
                    File uploadsRoot = new File(getApplicationContext().getCacheDir(), "ag_uploads");
                    if (uploadsRoot.exists() || uploadsRoot.mkdirs()) {
                        String ext = wantsVideoCapture ? ".mp4" : ".jpg";
                        File captureFile = new File(uploadsRoot, "cam_" + UUID.randomUUID() + ext);
                        app.setPendingFileUpload(prompt, result, captureFile);
                        if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA)
                            == PackageManager.PERMISSION_GRANTED) {
                            launchCameraCaptureOrFallback(prompt, result, captureFile, wantsVideoCapture);
                        } else {
                            app.setInternalFlowActive(true);
                            app.setPendingInternalActivity(true);
                            try {
                                cameraCapturePermissionLauncher.launch(Manifest.permission.CAMERA);
                            } catch (Exception ex) {
                                app.setPendingInternalActivity(false);
                                app.setInternalFlowActive(false);
                                app.setPendingCaptureFile(null);
                                launchStandardFilePicker(prompt, result);
                            }
                        }
                        return result;
                    }
                }

                // Case 3: Standard single/multiple photo or document picker
                app.setPendingFileUpload(prompt, result, null);
                launchStandardFilePicker(prompt, result);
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

        if (element.linkUri != null && !element.linkUri.trim().isEmpty()) {
            final String link = element.linkUri.trim();
            actions.add("Copy link");
            handlers.add(() -> copyTextToClipboard("Link", link, "Link copied"));
        }
        if (element.srcUri != null && !element.srcUri.trim().isEmpty()) {
            final String src = element.srcUri.trim();
            String lowerSrc = src.toLowerCase(Locale.US);
            if (lowerSrc.startsWith("data:")) {
                actions.add("Save image");
                handlers.add(() -> saveDataUriToDownloads(src));
            } else if (lowerSrc.startsWith("https://")) {
                actions.add("Save image");
                handlers.add(() -> downloadUrlWithGeckoCookies(src));
                actions.add("Copy media URL");
                handlers.add(() -> copyTextToClipboard("Media URL", src, "URL copied"));
            } else {
                actions.add("Copy media URL");
                handlers.add(() -> copyTextToClipboard("Media URL", src, "URL copied"));
            }
        }
        if (actions.isEmpty()) return;

        String rawTitle = (element.title != null && !element.title.trim().isEmpty())
            ? element.title.trim()
            : ((element.linkUri != null && !element.linkUri.trim().isEmpty()) ? element.linkUri.trim() : "Antigravity");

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

    @NonNull
    private static String truncateText(@NonNull String text, int maxLen) {
        if (text.length() <= maxLen) return text;
        return text.substring(0, Math.max(1, maxLen - 1)) + "…";
    }

    private void downloadUrlWithGeckoCookies(@NonNull String url) {
        if (!url.toLowerCase(Locale.US).startsWith("https://")) {
            postToast("Could not save image");
            return;
        }
        try {
            WebRequest req = new WebRequest.Builder(url)
                .method("GET")
                .build();
            app.getWebExecutor().fetch(req).accept(
                response -> {
                    if (response != null) {
                        handleExternalDownload(response);
                    } else {
                        postToast("Could not save image");
                    }
                },
                err -> postToast("Could not save image")
            );
        } catch (Exception ex) {
            Log.d(TAG, "GeckoWebExecutor fetch error: " + ex.getMessage());
            postToast("Could not save image");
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

    private void showTrackedPromptDialog(
        @NonNull Dialog dialog,
        @Nullable GeckoSession.PromptDelegate.BasePrompt prompt,
        @Nullable GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result
    ) {
        showTrackedPromptDialog(dialog, prompt, result, null);
    }

    private void showTrackedPromptDialog(
        @NonNull Dialog dialog,
        @Nullable GeckoSession.PromptDelegate.BasePrompt prompt,
        @Nullable GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result,
        @Nullable boolean[] suppressDismissCompletionFlag
    ) {
        ActivePromptHandle handle = new ActivePromptHandle(dialog, prompt, result);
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
            if (prompt != null && result != null) {
                dismissPromptSafely(prompt, result);
            }
        }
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
            if (completeResults && h.prompt != null && h.result != null) {
                dismissPromptSafely(h.prompt, h.result);
            }
        }
    }

    /**
     * Streams authenticated GeckoView WebResponse.body (for https:, blob:, and data: URIs)
     * directly on a background thread into MediaStore.Downloads (API 29+) or app external Downloads
     * (API 26–28) so Google session cookies work and response.body is ALWAYS closed!
     */
    private void handleExternalDownload(@NonNull WebResponse response) {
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
                String fileName = resolveDownloadFileName(uri, contentDisposition, mimeType);
                String effectiveMime = resolveEffectiveMimeType(mimeType, fileName);
                postToast("Downloading " + fileName);
                saveStreamToDownloads(appContext, stream, fileName, effectiveMime);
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

    private void saveDataUriToDownloads(@NonNull String dataUri) {
        final Context appContext = app.getApplicationContext();
        app.getBackgroundExecutor().execute(() -> {
            OpenedDataUri opened = openDataUriStream(dataUri);
            if (opened == null) {
                postToast("Could not save image");
                return;
            }
            String rawMime = opened.mimeType != null ? opened.mimeType : "image/png";
            String fileName = resolveDownloadFileName(dataUri, null, rawMime);
            String effectiveMime = resolveEffectiveMimeType(rawMime, fileName);
            postToast("Downloading " + fileName);
            try (InputStream in = opened.stream) {
                saveStreamToDownloads(appContext, in, fileName, effectiveMime);
            } catch (Exception ex) {
                Log.d(TAG, "Save data URI error: " + ex.getMessage());
                postToast("Could not save image");
            }
        });
    }

    private void saveStreamToDownloads(
        @NonNull Context appContext,
        @NonNull InputStream in,
        @NonNull String fileName,
        @NonNull String mimeType
    ) throws Exception {
        Uri savedUri;
        long totalBytes = 0L;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = appContext.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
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
            savedUri = itemUri;
        } else {
            // API 26–28: save to app-private external Downloads dir (fallback: cache/ag_downloads, never ag_uploads!)
            File downloadsDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (downloadsDir == null) {
                downloadsDir = new File(appContext.getCacheDir(), "ag_downloads");
            }
            if (!downloadsDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                downloadsDir.mkdirs();
            }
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
            savedUri = FileProvider.getUriForFile(
                appContext,
                appContext.getPackageName() + ".fileprovider",
                outFile
            );
        }

        postToast("Saved " + fileName);
        postDownloadCompletedNotification(appContext, fileName, mimeType, savedUri);
    }

    private static void postDownloadCompletedNotification(
        @NonNull Context appContext,
        @NonNull String fileName,
        @NonNull String mimeType,
        @NonNull Uri contentUri
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            && ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            Intent viewIntent = new Intent(Intent.ACTION_VIEW);
            viewIntent.setDataAndType(contentUri, mimeType);
            viewIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);

            int notifId = ("dl_" + fileName + "_" + System.currentTimeMillis()).hashCode();
            PendingIntent openPending = PendingIntent.getActivity(
                appContext,
                notifId,
                viewIntent,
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
                .setContentTitle("Download complete")
                .setContentText(fileName)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setAutoCancel(true)
                .setContentIntent(openPending);

            NotificationManagerCompat.from(appContext).notify(notifId, builder.build());
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {
        }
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
                InputStream raw = new ByteArrayInputStream(payload.getBytes(StandardCharsets.US_ASCII));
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
        return name;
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
                String plain = mPlain.group(1);
                if (plain != null && !plain.trim().isEmpty()) {
                    return plain.trim();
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
        errorOverlay.setVisibility(View.VISIBLE);
        hideSoftKeyboard();
        if (error.category == WebRequestError.ERROR_CATEGORY_NETWORK) {
            errorTitleView.setText("No internet connection");
            errorMessageView.setText("Connect to Wi-Fi or mobile data, then tap Retry to reload Antigravity.");
        } else {
            errorTitleView.setText("Unable to load Antigravity");
            errorMessageView.setText("Something interrupted the connection. Tap Retry to try again.");
        }
    }

    private void showLockedToast() {
        long now = System.currentTimeMillis();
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
