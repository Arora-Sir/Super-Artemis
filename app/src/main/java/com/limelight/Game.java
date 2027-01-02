package com.limelight;


import static com.limelight.StartExternalDisplayControlReceiver.requestFocusToExternalDisplayControl;
import static com.limelight.binding.input.KeyboardTranslator.getModifier;
import static com.limelight.utils.ExternalDisplayControlActivity.SECONDARY_SCREEN_NOTIFICATION_ID;
import static com.limelight.utils.ExternalDisplayControlActivity.closeExternalDisplayControl;
import static com.limelight.utils.ServerHelper.getActiveDisplay;
import static com.limelight.utils.ServerHelper.getSecondaryDisplay;

import com.limelight.actions.StreamAction;
import com.limelight.actions.StreamActionHost;
import com.limelight.binding.PlatformBinding;
import com.limelight.gestures.GestureDispatcher;
import com.limelight.menu.QuickActionBar;
import com.limelight.session.BackgroundPolicy;
import com.limelight.session.CallModeWatcher;
import com.limelight.session.PipGuard;
import com.limelight.session.ResumeStore;
import com.limelight.binding.audio.AndroidAudioRenderer;
import com.limelight.binding.audio.MicrophoneCaptureManager;
import com.limelight.binding.audio.MicrophoneStateStore;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.input.GameInputDevice;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.binding.input.capture.InputCaptureManager;
import com.limelight.binding.input.capture.InputCaptureProvider;
import com.limelight.binding.input.touch.AbsoluteTouchContext;
import com.limelight.binding.input.touch.RelativeTouchContext;
import com.limelight.binding.input.driver.UsbDriverService;
import com.limelight.binding.input.evdev.EvdevListener;
import com.limelight.binding.input.evdev.ShizukuInputCapture;
import com.limelight.binding.input.evdev.ShizukuStreamInput;
import com.limelight.binding.input.touch.TouchContext;
import com.limelight.binding.input.touch.TrackpadContext;
import com.limelight.binding.input.virtual_controller.VirtualController;
import com.limelight.binding.input.virtual_controller.keyboard.KeyBoardController;
import com.limelight.binding.input.virtual_controller.keyboard.KeyBoardLayoutController;
import com.limelight.binding.video.CrashListener;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.binding.video.PerfOverlayListener;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.NvConnectionListener;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.profiles.ProfilesManager;
import com.limelight.ui.ExternalControllerView;
import com.limelight.ui.GameGestures;
import com.limelight.ui.StreamContainer;
import com.limelight.utils.Dialog;
import com.limelight.utils.ExternalDisplayControlActivity;
import com.limelight.utils.MouseModeOption;
import com.limelight.utils.PanZoomHandler;
import com.limelight.session.NetworkResumer;
import com.limelight.session.ResumePlan;
import com.limelight.session.StartAttempts;
import com.limelight.session.StartMessages;
import com.limelight.ui.NetworkStatusCard;
import com.limelight.utils.PerformanceDataTracker;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.SpinnerDialog;
import com.limelight.utils.UiHelper;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Outline;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Rational;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.View.OnGenericMotionListener;
import android.view.View.OnSystemUiVisibilityChangeListener;
import android.view.View.OnTouchListener;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ImageButton;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationManagerCompat;
import androidx.preference.PreferenceManager;

import android.os.Looper;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.ArrayDeque;

import java.io.ByteArrayInputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import android.view.SurfaceView;
import android.view.ViewGroup;


public class Game extends AppCompatActivity implements SurfaceHolder.Callback,
        OnGenericMotionListener, OnTouchListener, NvConnectionListener, EvdevListener,
        OnSystemUiVisibilityChangeListener, GameGestures, StreamContainer.InputCallbacks,
        ExternalControllerView.InputCallbacks,
        PerfOverlayListener, UsbDriverService.UsbDriverStateListener, View.OnKeyListener {
    public static Game instance;

    private int lastButtonState = 0;

    // Only 2 touches are supported
    private final TouchContext[] touchContextMap = new TouchContext[2];
    private final TouchContext[] trackpadContextMap = new TouchContext[2];
    private PanZoomHandler panZoomHandler;
    private com.limelight.gestures.StreamPinchGesture streamPinch;

    private static final int REFERENCE_HORIZ_RES = 1280;
    private static final int REFERENCE_VERT_RES = 720;

    private static final int STYLUS_DOWN_DEAD_ZONE_DELAY = 100;
    private static final int STYLUS_DOWN_DEAD_ZONE_RADIUS = 20;

    private static final int STYLUS_UP_DEAD_ZONE_DELAY = 150;
    private static final int STYLUS_UP_DEAD_ZONE_RADIUS = 50;


    private Handler timerHandler;

    private ControllerHandler controllerHandler;
    private KeyboardTranslator keyboardTranslator;
    private VirtualController virtualController;

    private KeyBoardController keyBoardController;

    private KeyBoardLayoutController keyBoardLayoutController;

    private PreferenceConfiguration prefConfig;
    private SharedPreferences tombstonePrefs;

    private int displayWidth;
    private int displayHeight;
    private int currentOrientation;

    public NvConnection conn;
    private SpinnerDialog spinner;
    private boolean displayedFailureDialog = false;
    private boolean connecting = false;
    public boolean connected = false;
    private boolean autoEnterPip = false;
    private CallModeWatcher callModeWatcher;
    // When the assistant (Gemini) last asked this screen for its context, which is how its overlay announces itself
    private long assistantInvokedAtMs;
    // The assistant or a dialog it opened took the top of the screen, and the stream has not been top again
    private boolean assistantOverlayUp;
    private boolean surfaceCreated = false;
    private boolean attemptedConnection = false;
    private int suppressPipRefCount = 0;
    private String pcName;
    private String appName;
    private NvApp app;
    private float desiredRefreshRate;

    private InputCaptureProvider inputCaptureProvider;
    private ShizukuInputCapture shizukuInputCapture;
    private View shizukuReleaseButton;
    private boolean shizukuResumed;
    private int modifierFlags = 0;
    private boolean grabbedInput = true;
    private boolean cursorVisible = false;
    private boolean isPanZoomMode = false;
    private boolean synthClickPending = false;
    private boolean pointerSwiping = false;
    private boolean waitingForAllModifiersUp = false;
    private int specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private StreamContainer streamContainer;
    private long synthTouchDownTime = 0;

    private boolean pendingDrag = false;
    private boolean isDragging = false;
    private float lastTouchDownX, lastTouchDownY;

    private long lastAbsTouchUpTime = 0;
    private long lastAbsTouchDownTime = 0;
    private float lastAbsTouchUpX, lastAbsTouchUpY;
    private float lastAbsTouchDownX, lastAbsTouchDownY;

    private boolean quitOnStop = false;
    private boolean isHidingOverlays;
    private boolean floatingButtonShown;
    private boolean overlayToggleZoomButtonShown;
    private TextView notificationOverlayView;
    private int requestedNotificationOverlayVisibility = View.GONE;

    // NOTE: While the host is silent on the control stream, the status card says the connection is lost and counts the seconds over the last frame, which the surface keeps by itself.
    // NOTE: The watchdog polls the core instead of counting frames, because a still desktop sends no frames and a frame counter would report a drop that is not there.
    // NOTE: When the drop outlasts the grace period the stream ends, and the same card then waits for the network and starts the stream again (NetworkResumer).
    // NOTE: The drop detection is based on KAST (MikalaiKryvusha/KAST).
    private static final String NETWORK_DROP_TAG = "NetworkDrop";
    private static final int NETWORK_DROP_POLL_MS = 500;
    private static final int NETWORK_DROP_SHOW_MS = 1500;
    private static final int STATUS_LABEL_FADE_MS = 500;
    private long networkDropStartMs; // elapsedRealtime() when the current silence began, 0 while the host answers
    private boolean networkDropSeen; // a silence long enough to show the card happened during this stream
    private boolean networkWentDownInDrop; // the device network was lost while the host was silent
    private long networkBackSinceMs; // elapsedRealtime() when the device network returned during the silence, 0 while it is down or never dropped
    private NetworkStatusCard networkCard;
    private NetworkResumer networkResumer;
    private boolean launchResumeWhenVisible; // the PC answered while the screen was in the background, where starting an activity is not allowed
    private int endedErrorCode;
    private int endedPortFlags;
    private int endedPortTestResult;
    // NOTE: Whether the stream started on a metered network, which decides its bitrate, and when the network became unmetered afterwards.
    private boolean streamStartedMetered;
    private long streamStartedAtMs;
    private long unmeteredSinceMs;
    // The PC has answered over the current unmetered network, found by a probe on a background thread
    private boolean qualityHostReachable;
    private boolean qualityProbeRunning;
    private long qualityProbeNotBeforeMs;
    private boolean statusLabelShown; // where the label is going, so the 500 ms ticks do not restart a running fade
    // NOTE: The default network the stream started on, and the callback that sees it change (BUG-078). Zero means unknown.
    private int streamNetworkId;
    private int pendingSwitchNetworkId;
    private ConnectivityManager.NetworkCallback defaultNetworkCallback;
    private final Runnable networkSwitchCheck = new Runnable() {
        @Override
        public void run() {
            checkNetworkSwitch();
        }
    };
    private final Runnable networkDropWatchdog = new Runnable() {
        @Override
        public void run() {
            checkNetworkDrop();
            // NOTE: A tick can end the connection itself (the early restart), and the native silence counter is gone after that, so the watchdog must not arm again.
            if (connected) {
                timerHandler.postDelayed(this, NETWORK_DROP_POLL_MS);
            }
        }
    };

    private View performanceOverlayView;

    private TextView performanceOverlayLite;

    private TextView performanceOverlayBig;

    private MediaCodecDecoderRenderer decoderRenderer;
    private boolean reportedCrash;
    private MicrophoneCaptureManager microphoneCaptureManager;
    private MicrophoneStateStore microphoneStateStore;
    private static final int RECORD_AUDIO_PERMISSION_REQUEST = 4201;
    private static final int PHONE_STATE_PERMISSION_REQUEST = 4202;
    private static final String PREF_PHONE_STATE_ASKED = "phone_state_permission_asked";

    private WifiManager.WifiLock highPerfWifiLock;
    private WifiManager.WifiLock lowLatencyWifiLock;

    private boolean connectedToUsbDriverService = false;
    private ServiceConnection usbDriverServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder iBinder) {
            UsbDriverService.UsbDriverBinder binder = (UsbDriverService.UsbDriverBinder) iBinder;
            binder.setListener(controllerHandler);
            binder.setStateListener(Game.this);
            binder.start();
            connectedToUsbDriverService = true;
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            connectedToUsbDriverService = false;
        }
    };

    public static final String EXTRA_HOST = "Host";
    public static final String EXTRA_PORT = "Port";
    public static final String EXTRA_HTTPS_PORT = "HttpsPort";
    public static final String EXTRA_APP_NAME = "AppName";
    public static final String EXTRA_APP_UUID = "AppUUID";
    public static final String EXTRA_APP_ID = "AppId";
    public static final String EXTRA_UNIQUEID = "UniqueId";
    public static final String EXTRA_PC_UUID = "UUID";
    public static final String EXTRA_PC_NAME = "PcName";
    public static final String EXTRA_APP_HDR = "HDR";
    public static final String EXTRA_SERVER_CERT = "ServerCert";
    public static final String EXTRA_VDISPLAY = "VirtualDisplay";
    public static final String EXTRA_SERVER_COMMANDS = "ServerCommands";
    public static final String EXTRA_DISPLAY_ID = "DisplayID";

    public static final String CLIPBOARD_IDENTIFIER = "ArtemisStreaming";

    private String appUUID;
    private String host;
    private int port;
    private int httpsPort;
    private int appId;
    private String uniqueId;
    private X509Certificate serverCert;
    private boolean vDisplay;
    private ArrayList<String> serverCommands;

    private ViewParent rootView;
    private ClipboardManager clipboardManager;
    private boolean clipboardSyncRunning = false;

    private NvHTTP httpConn;

    public interface GameMenuCallbacks {
        void showMenu(GameInputDevice devic);
        void hideMenu();
        boolean isMenuOpen();
    }

    public GameMenuCallbacks gameMenuCallbacks;

    public boolean isInputOnly = true;
    public boolean allowChangeMouseMode = true;
    private boolean onExternelDisplay = false;
    private ImageButton floatingMenuButton;
    private com.limelight.menu.FloatingMenuPlacement floatingMenuPlacement;
    private QuickActionBar quickActionBar;
    private GestureDispatcher gestureDispatcher;
    // Runs special keys made of several steps, created on first use
    private com.limelight.customkeys.FlowRunner flowRunner;
    private com.limelight.customkeys.HotkeyDispatcher hotkeys;
    private String hotkeysSource;
    // The view the current gesture started on, and a guard so the cancel sent for a gesture is not read as a new touch
    private View gestureTouchView;
    private boolean cancellingGestureTouch;
    // Set when the user leaves with Home, Recents or a quick switch, as opposed to Disconnect, Quit or Back
    private boolean leftByUser;
    // Set while this app opens one of its own screens over the stream, cleared when the stream is back in front
    private boolean openingOwnScreen;
    private ImageButton overlayToggleButton;
    private static final float CLICK_ACTION_THRESHOLD = 5;

    // Zoom button drag state
    private float zoomButtonDX, zoomButtonDY;
    private boolean isZoomButtonMoving = false;
    private float zoomButtonStartX, zoomButtonStartY;

    // Queue for batching commitText payloads
    private static final int UTF8_CHUNK_SIZE = 512;
    private final Queue<String> commitTextQueue = new ArrayDeque<>();
    private final Handler commitTextHandler = new Handler(Looper.getMainLooper());

    private final Runnable flushCommitTextQueue = new Runnable() {
        @Override
        public void run() {
            if (commitTextQueue.isEmpty()) {
                return;
            }
            String chunk = commitTextQueue.poll();
            if (conn != null) {
                conn.sendUtf8Text(chunk);
            }
            if (!commitTextQueue.isEmpty()) {
                commitTextHandler.postDelayed(this, 15);
            }
        }
    };

    private final Runnable backgroundPing = () -> {
        if (connected) {
            timerHandler.postDelayed(Game.this.backgroundPing, 20);
            MoonBridge.sendEmptyPayload();
        }
    };

    @SuppressLint({"MissingInflatedId", "ClickableViewAccessibility"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        instance = this;
        timerHandler = new Handler(Looper.getMainLooper());

        UiHelper.setLocale(this);

        // We don't want a title bar
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        // Read the stream preferences
        prefConfig = PreferenceConfiguration.readPreferences(this);
        tombstonePrefs = Game.this.getSharedPreferences("DecoderTombstone", 0);

        if (prefConfig.fullScreen) {
            // Full-screen
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

            // If we're going to use immersive mode, we want to have
            // the entire screen
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);

        // Listen for UI visibility events
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(this);

        // Change volume button behavior
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        // Inflate the content
        setContentView(R.layout.activity_game);

        clipboardManager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);

        // Start the spinner
        spinner = SpinnerDialog.displayDialog(this, getResources().getString(R.string.conn_establishing_title),
                getResources().getString(R.string.conn_establishing_msg), true);


        Display currentDisplay = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            int displayId = getIntent().getIntExtra(EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY);
            currentDisplay = getSystemService(DisplayManager.class).getDisplay(displayId);
        }

        if (currentDisplay == null) {
            currentDisplay = getWindowManager().getDefaultDisplay();
        }

        onExternelDisplay = currentDisplay.getDisplayId() != Display.DEFAULT_DISPLAY;

        boolean shouldInvertDecoderResolution = false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && onExternelDisplay
                && prefConfig.renderMode == 0 // For 3D we want to maintain configured resolution
        ) {
            Display.Mode currentMode = currentDisplay.getMode();
            displayWidth = currentMode.getPhysicalWidth();
            displayHeight = currentMode.getPhysicalHeight();
            prefConfig.width = displayWidth;
            prefConfig.height = displayHeight;
            prefConfig.fps = currentMode.getRefreshRate();
            prefConfig.videoScaleMode = PreferenceConfiguration.ScaleMode.STRETCH;
            prefConfig.enableFloatingButton = false;
            prefConfig.showOverlayZoomToggleButton = false;
            prefConfig.enablePip = false;
            currentOrientation = Configuration.ORIENTATION_LANDSCAPE;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
        } else {
            if (prefConfig.renderMode != 0) {
                prefConfig.videoScaleMode = PreferenceConfiguration.ScaleMode.STRETCH;
            }

            if (prefConfig.autoOrientation) {
                currentOrientation = getResources().getConfiguration().orientation;
            } else {
                currentOrientation = Configuration.ORIENTATION_LANDSCAPE;
            }

            boolean portraitMode = currentOrientation == Configuration.ORIENTATION_PORTRAIT;
            shouldInvertDecoderResolution = portraitMode && prefConfig.autoInvertVideoResolution;

            displayWidth = shouldInvertDecoderResolution ? prefConfig.height : prefConfig.width;
            displayHeight = shouldInvertDecoderResolution ? prefConfig.width : prefConfig.height;

            // Enter landscape unless we're on a square screen
            setPreferredOrientationForActivity();
        }


        if (
                prefConfig.videoScaleMode == PreferenceConfiguration.ScaleMode.STRETCH ||
                        shouldIgnoreInsetsForResolution(displayWidth, displayHeight)
        ) {
            // Allow the activity to layout under notches if the fill-screen option
            // was turned on by the user or it's a full-screen native resolution
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
        }

        //光标是否显示
        cursorVisible = prefConfig.enableMouseLocalCursor;

        // Listen for non-touch events on the game surface
        streamContainer = findViewById(R.id.streamContainer);
        streamContainer.init(this, prefConfig);
        streamContainer.setOnGenericMotionListener(this);
        streamContainer.setOnKeyListener(this);
        streamContainer.setInputCallbacks(this);
        streamContainer.setCommitTextEnabled(prefConfig.enableCommitText);

        rootView = streamContainer.getParent();

        //串流画面 顶部居中显示
        if(prefConfig.alignDisplayTopCenter){
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) streamContainer.getLayoutParams();
            params.gravity = Gravity.CENTER_HORIZONTAL|Gravity.TOP;
        }
        // Listen for touch events on the background touch view to enable trackpad mode
        // to work on areas outside of the StreamView itself. We use a separate View
        // for this rather than just handling it at the Activity level, because that
        // allows proper touch splitting, which the OSC relies upon.
        View backgroundTouchView = findViewById(R.id.backgroundTouchView);
        backgroundTouchView.setOnTouchListener(this);


        panZoomHandler = new PanZoomHandler(
                getApplicationContext(),
                this,
                streamContainer.getSurfaceView(),
                streamContainer,
                prefConfig
        );

        streamPinch = new com.limelight.gestures.StreamPinchGesture(
                android.view.ViewConfiguration.get(this).getScaledTouchSlop() * 2f,
                new com.limelight.gestures.StreamPinchGesture.Target() {
                    @Override
                    public void claim(MotionEvent event) {
                        if (gestureDispatcher != null) {
                            MotionEvent cancel = MotionEvent.obtain(event);
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            gestureDispatcher.onTouchEvent(cancel);
                            cancel.recycle();
                        }
                        for (TouchContext touch : touchContextMap) {
                            if (touch != null) {
                                touch.cancelTouch();
                                touch.setPointerCount(0);
                            }
                        }
                        if (prefConfig.enableMultiTouchScreen && !prefConfig.touchscreenTrackpad) {
                            cancelHostTouch();
                        }
                    }

                    @Override
                    public void viewport(float previousX, float previousY, float x, float y, float scale) {
                        float offsetX = streamContainer.getX();
                        float offsetY = streamContainer.getY();
                        panZoomHandler.transformViewport(previousX - offsetX, previousY - offsetY,
                                x - offsetX, y - offsetY, scale);
                    }

                    @Override
                    public boolean hostTouch(byte action, int id, float x, float y, float pressure) {
                        NvConnection connection = conn;
                        return connection != null && connection.sendTouchEvent(action, id,
                                panZoomHandler.normalizedViewportCoordinate(x - streamContainer.getX(), true),
                                panZoomHandler.normalizedViewportCoordinate(y - streamContainer.getY(), false),
                                pressure, 0, 0, MoonBridge.LI_ROT_UNKNOWN) == 0;
                    }

                    @Override
                    public void cancelHostTouch() {
                        if (conn != null) {
                            conn.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0,
                                    0, 0, 0, 0, 0, MoonBridge.LI_ROT_UNKNOWN);
                        }
                    }

                    @Override
                    public void hostWheelZoom(short delta, boolean controlAlreadyDown, float x, float y) {
                        short width = (short) streamContainer.getWidth();
                        short height = (short) streamContainer.getHeight();
                        short hostX = (short) Math.round(panZoomHandler.normalizedViewportCoordinate(
                                x - streamContainer.getX(), true) * width);
                        short hostY = (short) Math.round(panZoomHandler.normalizedViewportCoordinate(
                                y - streamContainer.getY(), false) * height);
                        com.limelight.gestures.HostWheelZoom.send(conn, modifierFlags, controlAlreadyDown, delta,
                                hostX, hostY, width, height);
                    }
                });

        // Restore previous zoom & pan if enabled and saved
        if (prefConfig.rememberZoomPan) {
            streamContainer.post(() -> panZoomHandler.setInitialZoomAndPan(
                    prefConfig.zoomScale,
                    prefConfig.panOffsetX,
                    prefConfig.panOffsetY
            ));
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Request unbuffered input event dispatching for all input classes we handle here.
            // Without this, input events are buffered to be delivered in lock-step with VBlank,
            // artificially increasing input latency while streaming.
            streamContainer.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                            InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                            InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                            InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                            InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
            backgroundTouchView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                            InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                            InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                            InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                            InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
        }

        notificationOverlayView = findViewById(R.id.notificationOverlay);
        networkCard = new NetworkStatusCard(findViewById(R.id.networkStatusCard), this::cancelAutoResume, this::reconnectNowFromCard);

        performanceOverlayView = findViewById(R.id.performanceOverlay);

        performanceOverlayLite = findViewById(R.id.performanceOverlayLite);

        performanceOverlayBig = findViewById(R.id.performanceOverlayBig);

        inputCaptureProvider = InputCaptureManager.getInputCaptureProvider(this, this);
        if (ShizukuInputCapture.isSupported()
                && (prefConfig.enableShizukuKeyGrab || prefConfig.enableShizukuMouseGrab)) {
            shizukuReleaseButton = findViewById(R.id.shizukuReleaseButton);
            shizukuReleaseButton.setOnClickListener(view -> {
                shizukuInputCapture.releaseForStream();
                shizukuReleaseButton.setVisibility(View.GONE);
            });
            shizukuInputCapture = new ShizukuInputCapture(this, new ShizukuStreamInput(
                    () -> conn, () -> keyboardTranslator, this::applyKeySpecificModifiers,
                    captured -> shizukuReleaseButton.setVisibility(captured ? View.VISIBLE : View.GONE),
                    () -> setInputGrabState(false), this::toggleStreamCursor, this::finish,
                    () -> Toast.makeText(this, R.string.shizuku_capture_lost, Toast.LENGTH_SHORT).show()),
                    prefConfig.rightAltAsMeta);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            streamContainer.setOnCapturedPointerListener(new View.OnCapturedPointerListener() {
                @Override
                public boolean onCapturedPointer(View view, MotionEvent motionEvent) {
//                    LimeLog.info("onCapturedPointer="+motionEvent.toString());
//                    LimeLog.info("onCapturedPointer-Device="+motionEvent.getDevice().toString());
                    return handleMotionEvent(view, motionEvent);
                }
            });
        }

        // Warn the user if they're on a metered connection
        ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        boolean isMetered = connMgr.isActiveNetworkMetered();
        streamStartedMetered = isMetered;
        if (isMetered) {
            displayTransientMessage(getResources().getString(R.string.conn_metered));
        }

        // Make sure Wi-Fi is fully powered up
        WifiManager wifiMgr = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        try {
            highPerfWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Moonlight High Perf Lock");
            highPerfWifiLock.setReferenceCounted(false);
            highPerfWifiLock.acquire();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                lowLatencyWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "Moonlight Low Latency Lock");
                lowLatencyWifiLock.setReferenceCounted(false);
                lowLatencyWifiLock.acquire();
            }
        } catch (SecurityException e) {
            // Some Samsung Galaxy S10+/S10e devices throw a SecurityException from
            // WifiLock.acquire() even though we have android.permission.WAKE_LOCK in our manifest.
            e.printStackTrace();
        }

        appName = Game.this.getIntent().getStringExtra(EXTRA_APP_NAME);
        pcName = Game.this.getIntent().getStringExtra(EXTRA_PC_NAME);

        host = Game.this.getIntent().getStringExtra(EXTRA_HOST);
        port = Game.this.getIntent().getIntExtra(EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT);
        httpsPort = Game.this.getIntent().getIntExtra(EXTRA_HTTPS_PORT, 0); // 0 is treated as unknown
        appUUID = Game.this.getIntent().getStringExtra(EXTRA_APP_UUID);
        appId = Game.this.getIntent().getIntExtra(EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID);
        uniqueId = Game.this.getIntent().getStringExtra(EXTRA_UNIQUEID);
        vDisplay = Game.this.getIntent().getBooleanExtra(EXTRA_VDISPLAY, false);
        serverCommands = Game.this.getIntent().getStringArrayListExtra(EXTRA_SERVER_COMMANDS);
        boolean appSupportsHdr = Game.this.getIntent().getBooleanExtra(EXTRA_APP_HDR, false);
        byte[] derCertData = Game.this.getIntent().getByteArrayExtra(EXTRA_SERVER_CERT);

        app = new NvApp(appName != null ? appName : "app", appUUID, appId, appSupportsHdr);

        try {
            if (derCertData != null) {
                serverCert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(derCertData));

                httpConn = new NvHTTP(new ComputerDetails.AddressTuple(host, port), httpsPort, uniqueId, serverCert, PlatformBinding.getCryptoProvider(this));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        if (appId == StreamConfiguration.INVALID_APP_ID) {
            finish();
            return;
        }

        // Initialize the MediaCodec helper before creating the decoder
        GlPreferences glPrefs = GlPreferences.readPreferences(this);
        MediaCodecHelper.initialize(this, glPrefs.glRenderer);

        // Check if the user has enabled HDR
        boolean willStreamHdr = false;
        if (prefConfig.enableHdr) {
            if (onExternelDisplay) {
                // Enforce HDR on unsupported hardware can still enable 10bit streaming for better quality
                willStreamHdr = true;
            } else {
                // Start our HDR checklist
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    Display.HdrCapabilities hdrCaps = currentDisplay.getHdrCapabilities();

                    // We must now ensure our display is compatible with HDR10
                    if (hdrCaps != null) {
                        // getHdrCapabilities() returns null on Lenovo Lenovo Mirage Solo (vega), Android 8.0
                        for (int hdrType : hdrCaps.getSupportedHdrTypes()) {
                            if (hdrType == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                                willStreamHdr = true;
                                break;
                            }
                        }
                    }

                    if (!willStreamHdr) {
                        // Nope, no HDR for us :(
                        Toast.makeText(this, "Display does not support HDR10", Toast.LENGTH_LONG).show();
                    }
                }
                else {
                    Toast.makeText(this, "HDR requires Android 7.0 or later", Toast.LENGTH_LONG).show();
                }
            }
        }

        // Check if the user has enabled performance stats overlay
        if (prefConfig.enablePerfOverlay) {
            performanceOverlayView.setVisibility(View.VISIBLE);
            if (prefConfig.enablePerfOverlayLite) {
                performanceOverlayLite.setVisibility(View.VISIBLE);
                if(prefConfig.enablePerfOverlayLiteDialog){
                    performanceOverlayLite.setOnClickListener(v -> showGameMenu(null));
                }
            } else {
                performanceOverlayBig.setVisibility(View.VISIBLE);
            }
            if (prefConfig.enablePerfOverlayBottom) {
                //performanceOverlayView.getLayoutParams().layout_gravity = Gravity.BOTTOM;
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) performanceOverlayView.getLayoutParams();
                params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                performanceOverlayView.setLayoutParams(params);
            }
        }

        decoderRenderer = new MediaCodecDecoderRenderer(
                this,
                prefConfig,
                new CrashListener() {
                    @Override
                    public void notifyCrash(Exception e) {
                        // The MediaCodec instance is going down due to a crash
                        // let's tell the user something when they open the app again

                        // We must use commit because the app will crash when we return from this function
                        tombstonePrefs.edit().putInt("CrashCount", tombstonePrefs.getInt("CrashCount", 0) + 1).commit();
                        reportedCrash = true;
                    }

                    // NOTE: The system gave the hardware decoder to another app (BUG-077), which is no crash, so the stream ends and the app lists offer a reconnect.
                    @Override
                    public void onDecoderReclaimed() {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (displayedFailureDialog || isFinishing()) {
                                    return;
                                }
                                displayedFailureDialog = true;
                                if (conn != null) {
                                    ResumeStore.markClosedFromPip(Game.this, System.currentTimeMillis());
                                }
                                Toast.makeText(Game.this, R.string.decoder_reclaimed, Toast.LENGTH_LONG).show();
                                stopConnection();
                                finish();
                            }
                        });
                    }
                },
                tombstonePrefs.getInt("CrashCount", 0),
                connMgr.isActiveNetworkMetered(),
                willStreamHdr,
                shouldInvertDecoderResolution,
                glPrefs.glRenderer,
                this);

// --- Force tight thresholds (prefConfig.forceTightThresholds) ---
        try {
            boolean forceTight = false;
            if (prefConfig != null) {
                try {
                    java.lang.reflect.Field f = prefConfig.getClass().getDeclaredField("forceTightThresholds");
                    f.setAccessible(true);
                    Object v = f.get(prefConfig);
                    if (v instanceof Boolean) forceTight = (Boolean) v;
                } catch (Throwable ignored) {}
            }
            try { decoderRenderer.setForceTightThresholds(forceTight); } catch (Throwable ignored) {}
            if (forceTight) {
                LimeLog.info("ForceTightThresholds enabled: using vsync-based thresholds on all devices");
            }
        } catch (Throwable ignored) {}

// --- latency profile selection ---
        // NB: this must not touch prefConfig.framePacing. Forcing BALANCED sent every
        // stream through the Choreographer path, which delivers vsync callbacks at 60 Hz
        // on some devices and rendered 120 FPS streams at exactly 60. v20.2.6 only ever
        // overrides framePacing in the CAP_FPS fallback below, and the user's choice is
        // otherwise honoured.
        try {
            if (prefConfig != null && prefConfig.preferLowerDelays) {
                // Intermediate: more responsive than Balanced but not 0 µs
                decoderRenderer.setPreferLowerDelays(true);
                decoderRenderer.setPreferLowerDelaysTimeoutUs(500);  // 0.5 ms
                LimeLog.info("PreferLowerDelays: preferLowerDelays=true, timeout=500us");
            } else {
                decoderRenderer.setPreferLowerDelays(false);
                decoderRenderer.setPreferLowerDelaysTimeoutUs(2000); // 2 ms
                LimeLog.info("PreferLowerDelays: preferLowerDelays=false, timeout=2000us");
            }
            LimeLog.info("Frame pacing: " + prefConfig.framePacing);
        } catch (Throwable ignored) {}

// Don't stream HDR if the decoder can't support it
        if (willStreamHdr && !decoderRenderer.isHevcMain10Hdr10Supported() && !decoderRenderer.isAv1Main10Supported()) {
            willStreamHdr = false;
            Toast.makeText(this, "Decoder does not support HDR10 profile", Toast.LENGTH_LONG).show();
        }
        // Display a message to the user if HEVC was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC && !decoderRenderer.isHevcSupported()) {
            Toast.makeText(this, "No HEVC decoder found", Toast.LENGTH_LONG).show();
        }

        // Display a message to the user if AV1 was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 && !decoderRenderer.isAv1Supported()) {
            Toast.makeText(this, "No AV1 decoder found", Toast.LENGTH_LONG).show();
        }

        // H.264 is always supported
        int supportedVideoFormats = MoonBridge.VIDEO_FORMAT_H264;
        if (decoderRenderer.isHevcSupported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265;
            if (willStreamHdr && decoderRenderer.isHevcMain10Hdr10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265_MAIN10;
            }
        }
        if (decoderRenderer.isAv1Supported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN8;
            if (willStreamHdr && decoderRenderer.isAv1Main10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN10;
            }
        }

        int gamepadMask = ControllerHandler.getAttachedControllerMask(this);
        if (!prefConfig.multiController) {
            // Always set gamepad 1 present for when multi-controller is
            // disabled for games that don't properly support detection
            // of gamepads removed and replugged at runtime.
            gamepadMask = 1;
        }
        if (prefConfig.onscreenController) {
            // If we're using OSC, always set at least gamepad 1.
            gamepadMask |= 1;
        }

        // Set to the optimal mode for streaming
        float displayRefreshRate = prepareDisplayForRendering(currentDisplay);
        LimeLog.info("Display refresh rate: "+displayRefreshRate);

        // If the user requested frame pacing using a capped FPS, we will need to change our
        // desired FPS setting here in accordance with the active display refresh rate.
        int roundedRefreshRate = Math.round(displayRefreshRate);
        float chosenFrameRate = prefConfig.fps;
        if (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            if (prefConfig.fps >= roundedRefreshRate) {
                if (prefConfig.fps > roundedRefreshRate + 3) {
                    // Use frame drops when rendering above the screen frame rate
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Using drop mode for FPS > Hz");
                } else if (roundedRefreshRate <= 49) {
                    // Let's avoid clearly bogus refresh rates and fall back to legacy rendering
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Bogus refresh rate: " + roundedRefreshRate);
                }
                else {
                    chosenFrameRate = roundedRefreshRate - 1;
                    LimeLog.info("Adjusting FPS target for screen to " + chosenFrameRate);
                }
            }
        }

        StreamConfiguration config = new StreamConfiguration.Builder()
                .setResolution(
                        displayWidth,
                        displayHeight
                )
                .setLaunchRefreshRate(prefConfig.fps)
                .setRefreshRate(chosenFrameRate)
                .setVirtualDisplay(vDisplay)
                .setResolutionScaleFactor(prefConfig.resolutionScaleFactor)
                .setApp(app)
                .setEnableUltraLowLatency(prefConfig.enableUltraLowLatency)
                .setBitrate(isMetered ? prefConfig.meteredBitrate: prefConfig.bitrate)
                .setEnableSops(prefConfig.enableSops)
                .enableLocalAudioPlayback(prefConfig.playHostAudio)
                .setMaxPacketSize(1392)
                .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_AUTO) // NvConnection will perform LAN and VPN detection
                .setSupportedVideoFormats(supportedVideoFormats)
                .setAttachedGamepadMask(gamepadMask)
                .setClientRefreshRateX100((int)(displayRefreshRate * 100))
                .setAudioConfiguration(prefConfig.audioConfiguration)
                .setEnableMicrophone(prefConfig.enableMicrophone)
                // Network drop grace period, ported from @MikalaiKryvusha (MikalaiKryvusha/moonlight-common-c@25ffe75)
                .setControlPeerTimeoutMs(prefConfig.networkGraceSeconds * 1000)
                .setColorSpace(decoderRenderer.getPreferredColorSpace())
                .setColorRange(decoderRenderer.getPreferredColorRange())
                .setPersistGamepadsAfterDisconnect(!prefConfig.multiController)
                .build();

        // Initialize the connection
        conn = new NvConnection(getApplicationContext(),
                new ComputerDetails.AddressTuple(host, port),
                httpsPort, uniqueId, config,
                PlatformBinding.getCryptoProvider(this), serverCert);
        controllerHandler = new ControllerHandler(this, conn, this, prefConfig);
        keyboardTranslator = new KeyboardTranslator(prefConfig);

        InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
        inputManager.registerInputDeviceListener(keyboardTranslator, null);

        // Initialize trackpad contexts
        for (int i = 0; i < trackpadContextMap.length; i++) {
            trackpadContextMap[i] = new TrackpadContext(conn, i, prefConfig.trackpadSwapAxis, prefConfig.trackpadSensitivityX, prefConfig.trackpadSensitivityY);
        }

        if (Objects.equals(appUUID, NvApp.REMOTE_INPUT_UUID)) {
            // Force trackpad mode since we won't see anything on the screen
            isInputOnly = true;
            allowChangeMouseMode = false;
            applyMouseMode(2);
        } else {
            if (prefConfig.enableFullExDisplay && onExternelDisplay) {
                requestFocusToExternalDisplayControl(this);
                listenForExternalDisplayRemoval();
            }

            // Initialize touch contexts based on preferences
            // The mouse mode preference is also read in PreferenceConfiguration to set the boolean flags
            initMouseMode();
        }

        if (prefConfig.onscreenController) {
            // create virtual onscreen controller
            if (prefConfig.hideOSCWhenHasGamepad) {
                if (!controllerHandler.hasController()) {
                    initVirtualController();
                }
            } else {
                initVirtualController();
            }
        }

        //特殊按键屏幕布局
        if(prefConfig.enableKeyboard){
            initKeyboardController();
        }

        if (!decoderRenderer.isAvcSupported()) {
            if (spinner != null) {
                spinner.dismiss();
                spinner = null;
            }

            // If we can't find an AVC decoder, we can't proceed
            Dialog.displayDialog(this, getResources().getString(R.string.conn_error_title),
                    "This device or ROM doesn't support hardware accelerated H.264 playback.", true);
            return;
        }

        // The connection will be started when the surface gets created
        //streamContainer.getHolder().addCallback(this);

        streamContainer.setOnSurfaceAvailable(() -> {
            if (!attemptedConnection) {
                LimeLog.info("Surface is available, starting connection...");
                attemptedConnection = true;

                // Der Decoder erhält die jeweils aktive Oberfläche vom Container
                decoderRenderer.setRenderTarget(streamContainer.getSurface());

                // Starten Sie die NvConnection
                // The renderer flag turns on client-side audio effects, while playHostAudio asks the host to keep its own speakers on
                conn.start(new AndroidAudioRenderer(Game.this, prefConfig.enableAudioFx),
                        decoderRenderer, Game.this);
            }
        });

        gameMenuCallbacks = new GameMenu(this);

        floatingMenuButton = findViewById(R.id.floatingMenuButton);
        // The floating button opens the Quick Menu on its own, so it no longer needs Back Menu to be on
        updateFloatingButtonVisibility(prefConfig.enableFloatingButton);
        initFloatingButton();
        initQuickActionBar();

        overlayToggleButton = findViewById(R.id.overlayToggleZoomButton);
        setupOverlayToggleButton();

    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupOverlayToggleButton() {
        if (overlayToggleButton != null) {
            if (prefConfig.showOverlayZoomToggleButton) {
                overlayToggleButton.setVisibility(View.VISIBLE);

                // Set initial appearance based on current state
                updateZoomButtonAppearance();

                // Touch listener for drag and click
                overlayToggleButton.setOnTouchListener((view, event) -> {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            zoomButtonStartX = event.getRawX();
                            zoomButtonStartY = event.getRawY();
                            zoomButtonDX = view.getX() - event.getRawX();
                            zoomButtonDY = view.getY() - event.getRawY();
                            isZoomButtonMoving = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            float newX = event.getRawX() + zoomButtonDX;
                            float newY = event.getRawY() + zoomButtonDY;

                            // Check if it's a move or just a tap
                            if (Math.abs(event.getRawX() - zoomButtonStartX) > CLICK_ACTION_THRESHOLD ||
                                    Math.abs(event.getRawY() - zoomButtonStartY) > CLICK_ACTION_THRESHOLD) {
                                isZoomButtonMoving = true;
                            }

                            // Ensure the button stays within screen bounds
                            if (newX < 0) newX = 0;
                            if (newY < 0) newY = 0;

                            int maxOffsetX = getWindow().getDecorView().getWidth() - view.getWidth();
                            if (newX > maxOffsetX) {
                                newX = maxOffsetX;
                            }

                            int maxOffsetY = getWindow().getDecorView().getHeight() - view.getHeight();
                            if (newY > maxOffsetY) {
                                newY = maxOffsetY;
                            }

                            view.setX(newX);
                            view.setY(newY);
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (!isZoomButtonMoving) {
                                // It's a click event, toggle zoom mode
                                toggleZoomMode();
                                updateZoomButtonAppearance();
                            }
                            isZoomButtonMoving = false;
                            return true;
                        default:
                            return false;
                    }
                });
            } else {
                overlayToggleButton.setVisibility(View.GONE);
            }
        }
    }

    private void updateZoomButtonAppearance() {
        if (overlayToggleButton != null) {
            // Change background based on pan/zoom mode state
            overlayToggleButton.setBackgroundResource(isPanZoomMode ?
                    R.drawable.floating_menu_button_active : R.drawable.floating_menu_button);
            // No need for alpha changes since the color indicates the state
            overlayToggleButton.setAlpha(1.0f);
        }
    }

    private void listenForExternalDisplayRemoval() {
        DisplayManager displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        displayManager.registerDisplayListener(new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {
            }

            @Override
            public void onDisplayRemoved(int displayId) {
                if (getSecondaryDisplay(getBaseContext()) == null) {
                    handleDisplayRemoved();
                    finish();
                }
            }

            @Override
            public void onDisplayChanged(int displayId) {
            }
        }, null);
    }

    private void handleDisplayRemoved() {
        NotificationManagerCompat.from(getBaseContext()).cancel(SECONDARY_SCREEN_NOTIFICATION_ID);
        closeExternalDisplayControl();
    }

    private void initFloatingButton() {
        if (floatingMenuButton != null) {
            floatingMenuPlacement = new com.limelight.menu.FloatingMenuPlacement(floatingMenuButton,
                    PreferenceManager.getDefaultSharedPreferences(this), () -> showGameMenu(null),
                    bounds -> {
                        if (quickActionBar != null) {
                            quickActionBar.collectVisibleBounds(bounds);
                        }
                    });
        }
    }

    private void initKeyboardController(){
        keyBoardController = new KeyBoardController(conn,(FrameLayout)rootView, this);
        keyBoardController.refreshLayout();
        keyBoardController.show();
    }

    public Boolean isKeyboardLayoutVisible() {
        return keyBoardLayoutController != null && keyBoardLayoutController.shown;
    }

    private void initVirtualController(){
        virtualController = new VirtualController(controllerHandler, (FrameLayout)rootView, this);
        virtualController.refreshLayout();
        virtualController.show();
    }

    private void initkeyBoardLayoutController(){
        keyBoardLayoutController = new KeyBoardLayoutController((FrameLayout)rootView, this, prefConfig);
        keyBoardLayoutController.refreshLayout();
        keyBoardLayoutController.show();
    }

    //显示隐藏虚拟特殊按键
    public void toggleKeyboardController(){
        if (keyBoardController==null) {
            initKeyboardController();
            return;
        }
        keyBoardController.toggleVisibility();
    }

    public void toggleFullKeyboard() {
        if (isOnExternalDisplay()) {
            ExternalDisplayControlActivity.toggleFullKeyboard();
            return;
        }
        if (keyBoardLayoutController == null) {
            initkeyBoardLayoutController();
            return;
        }
        keyBoardLayoutController.toggleVisibility();
    }

    //显示隐藏虚拟手柄控制器
    public void toggleVirtualController(){
        if (virtualController==null) {
            initVirtualController();
            prefConfig.onscreenController=true;
            return;
        }
        prefConfig.onscreenController= virtualController.switchShowHide() != 0;
    }

    private void setPreferredOrientationForActivity() {
        Display display = getActiveDisplay(Game.this, prefConfig);

        // For semi-square displays, we use more complex logic to determine which orientation to use (if any)
        if (PreferenceConfiguration.isSquarishScreen(display)) {
            int desiredOrientation = Configuration.ORIENTATION_UNDEFINED;

            // OSC doesn't properly support portrait displays, so don't use it in portrait mode by default
            if (prefConfig.onscreenController) {
                desiredOrientation = Configuration.ORIENTATION_LANDSCAPE;
            }

            // For native resolution, we will lock the orientation to the one that matches the specified resolution
            if (PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height)) {
                if (displayWidth > displayHeight) {
                    desiredOrientation = Configuration.ORIENTATION_LANDSCAPE;
                }
                else {
                    desiredOrientation = Configuration.ORIENTATION_PORTRAIT;
                }
            }

            if (desiredOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                setRequestedOrientation(landscapeOrientation());
            }
            else if (desiredOrientation == Configuration.ORIENTATION_PORTRAIT) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
            }
            else {
                // If we don't have a reason to lock to portrait or landscape, allow any orientation
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
            }
        }
        else {
            // Lock to current orientation
            if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                setRequestedOrientation(landscapeOrientation());
            } else {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
            }
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // Set requested orientation for possible new screen size
        setPreferredOrientationForActivity();

        if (virtualController != null) {
            // Refresh layout of OSC for possible new screen size
            virtualController.refreshLayout();
        }

        if(keyBoardController != null){
            keyBoardController.refreshLayout();
        }

        if(keyBoardLayoutController != null){
            keyBoardLayoutController.refreshLayout();
        }

        // Hide on-screen overlays in PiP mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (isInPictureInPictureMode()) {
                isHidingOverlays = true;

                floatingButtonShown = floatingMenuButton.isShown();

                if (floatingButtonShown) {
                    floatingMenuButton.setVisibility(View.GONE);
                }

                overlayToggleZoomButtonShown = overlayToggleButton != null && overlayToggleButton.isShown();

                if (quickActionBar != null) {
                    quickActionBar.setHidden(true);
                }

                if (overlayToggleZoomButtonShown) {
                    overlayToggleButton.setVisibility(View.GONE);
                }

                if (virtualController != null) {
                    virtualController.hide();
                }

                if (keyBoardController != null && keyBoardController.shown) {
                    keyBoardController.hide(true);
                }

                if (keyBoardLayoutController!=null && keyBoardLayoutController.shown) {
                    keyBoardLayoutController.hide(true);
                }

                hideGameMenu();

                performanceOverlayView.setVisibility(View.GONE);
                notificationOverlayView.setVisibility(View.GONE);
                if (networkCard != null) {
                    networkCard.hideNow();
                }

                // Disable sensors while in PiP mode
                if (controllerHandler != null) {
                    controllerHandler.disableSensors();
                }

                // Update GameManager state to indicate we're in PiP (still gaming, but interruptible)
                UiHelper.notifyStreamEnteringPiP(this);
            }
            // NOTE: Only leaving picture-in-picture restores the overlays. A rotation, dark mode or font change also lands here and has nothing to restore.
            // NOTE: Running this on the rotation to landscape at stream start reached the controller before onCreate created it, and crashed (seen on the S24, Android 17).
            else if (isHidingOverlays) {
                isHidingOverlays = false;

                if (floatingButtonShown) {
                    floatingMenuButton.setVisibility(View.VISIBLE);
                }

                if (overlayToggleZoomButtonShown) {
                    overlayToggleButton.setVisibility(View.VISIBLE);
                }

                if (quickActionBar != null) {
                    quickActionBar.setHidden(false);
                }

                // Restore overlays to previous state when leaving PiP

                if (virtualController != null) {
                    virtualController.show();
                }

                if (keyBoardController != null && keyBoardController.shown) {
                    keyBoardController.show();
                }

                if(keyBoardLayoutController!=null && keyBoardLayoutController.shown){
                    keyBoardLayoutController.show();
                }

                if (prefConfig.enablePerfOverlay) {
                    performanceOverlayView.setVisibility(View.VISIBLE);
                }

                notificationOverlayView.animate().cancel();
                notificationOverlayView.setAlpha(1f);
                notificationOverlayView.setVisibility(requestedNotificationOverlayVisibility);
                statusLabelShown = requestedNotificationOverlayVisibility == View.VISIBLE;

                // Enable sensors again after exiting PiP
                if (controllerHandler != null) {
                    controllerHandler.enableSensors();
                }

                // Update GameManager state to indicate we're out of PiP (gaming, non-interruptible)
                UiHelper.notifyStreamExitingPiP(this);
            }
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private PictureInPictureParams getPictureInPictureParams(boolean autoEnter) {
        View view;
        Rect hint;
        if (prefConfig.videoScaleMode == PreferenceConfiguration.ScaleMode.FIT && streamContainer.getScaleX() == 1) {
            view = streamContainer;
        } else {
            view = (View)rootView;
        }

        int[] viewLocation = new int[2];

        view.getLocationOnScreen(viewLocation);

        int left = viewLocation[0];
        int top = viewLocation[1];
        int width = view.getWidth();
        int height = view.getHeight();
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder();
        // NOTE: Before the first layout the view is 0 by 0, and Android rejects an aspect ratio outside 0.42 to 2.39 with an exception that ends the app.
        // NOTE: Params set that early carry no ratio and no hint, and the next call after the layout sets both.
        int[] ratio = PipGuard.aspectRatioFor(width, height);
        if (ratio != null) {
            hint = new Rect(left, top, left + width, top + height);
            builder.setAspectRatio(new Rational(ratio[0], ratio[1])).setSourceRectHint(hint);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter);
            builder.setSeamlessResizeEnabled(true);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (appName != null) {
                builder.setTitle(appName);
                if (pcName != null) {
                    builder.setSubtitle(pcName);
                }
            }
            else if (pcName != null) {
                builder.setTitle(pcName);
            }
        }

        return builder.build();
    }

    public void updatePipAutoEnter() {
        if (!prefConfig.enablePip || isOnExternalDisplay()) {
            return;
        }

        // A ringing phone or a call is not the user leaving the stream, so auto-enter stays off while one runs (PipGuard)
        boolean autoEnter = PipGuard.autoEnterArmed(connected, suppressPipRefCount > 0, currentAudioMode(), assistantRecently());

        // NOTE: Android 12 auto-enter gives the smooth swipe from full screen into the small window on a Home or Recents gesture, so it stays on while streaming.
        // NOTE: Switches that auto-enter does not cover (One Hand Operation+ "previous app" through startActivityFromRecents) hide the stream window before pausing it.
        // NOTE: Those enter picture-in-picture in onTopResumedActivityChanged, which runs while the window is still visible, and onPause stays as the last fallback.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                setPictureInPictureParams(getPictureInPictureParams(autoEnter));
            }
            catch (IllegalArgumentException | IllegalStateException e) {
                // A bad ratio must never end the stream, the next update after a layout sets valid params
                LimeLog.warning("PiP params rejected: " + e.getMessage());
            }
        }
        else {
            autoEnterPip = autoEnter;
        }
    }

    public void setMetaKeyCaptureState(boolean enabled) {
        // This uses custom APIs present on some Samsung devices to allow capture of
        // meta key events while streaming.
        try {
            Class<?> semWindowManager = Class.forName("com.samsung.android.view.SemWindowManager");
            Method getInstanceMethod = semWindowManager.getMethod("getInstance");
            Object manager = getInstanceMethod.invoke(null);

            if (manager != null) {
                Class<?>[] parameterTypes = new Class<?>[2];
                parameterTypes[0] = ComponentName.class;
                parameterTypes[1] = boolean.class;
                Method requestMetaKeyEventMethod = semWindowManager.getDeclaredMethod("requestMetaKeyEvent", parameterTypes);
                requestMetaKeyEventMethod.invoke(manager, this.getComponentName(), enabled);

                // The same class can also hand us system keys that Android would otherwise consume.
                // Request the screenshot key found on Samsung keyboard covers (KEYCODE_SYSRQ), so it
                // reaches the host as Print Screen instead of taking a screenshot of the tablet.
                // From @Lian-CrescentMoon (ClassicOldSong/moonlight-android#606).
                try {
                    Method requestSystemKeyEventMethod = semWindowManager.getDeclaredMethod("requestSystemKeyEvent",
                            int.class, ComponentName.class, boolean.class);
                    requestSystemKeyEventMethod.invoke(manager, KeyEvent.KEYCODE_SYSRQ, this.getComponentName(), enabled);
                } catch (NoSuchMethodException | InvocationTargetException | IllegalAccessException |
                         RuntimeException e) {
                    // Not available or not permitted on this device. The key keeps its local function.
                    e.printStackTrace();
                }
            }
            else {
                LimeLog.warning("SemWindowManager.getInstance() returned null");
            }
        } catch (ClassNotFoundException | NoSuchMethodException | InvocationTargetException |
                 IllegalAccessException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        leftByUser = true;

        pipDebug("onUserLeaveHint");

        // NOTE: The Recents gesture gives this hint but no auto-enter, and Android refuses picture-in-picture while the Recents transition runs.
        // NOTE: One frame later the request is accepted, so the stream shrinks instead of stopping when its window is hidden. A Home swipe is already in picture-in-picture by then and is left alone.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && prefConfig.enablePip && connected && !isOnExternalDisplay()) {
            getWindow().getDecorView().post(() -> {
                if (shouldEnterPipOnPause()) {
                    try {
                        boolean entered = enterPictureInPictureMode(getPictureInPictureParams(true));
                        pipDebug("leave hint fallback entered=" + entered);
                    }
                    catch (IllegalStateException | IllegalArgumentException e) {
                        LimeLog.warning("PiP from the leave hint failed: " + e.getMessage());
                    }
                }
            });
        }

        // PiP is only supported on Oreo and later, and we don't need to manually enter PiP on
        // Android S and later. On Android R, we will use onPictureInPictureRequested() instead.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (autoEnterPip && !isOnExternalDisplay()) {
                try {
                    // This has thrown all sorts of weird exceptions on Samsung devices
                    // running Oreo. Just eat them and close gracefully on leave, rather
                    // than crashing.
                    enterPictureInPictureMode(getPictureInPictureParams(false));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }

    // NOTE: Another app came to the front. On a Home or Recents gesture, auto-enter has already started the smooth transition, so nothing happens here.
    // NOTE: An app switch without a gesture (One Hand Operation+, a notification, an app shortcut) gets no auto-enter, and the stream window is hidden right after this call.
    // NOTE: Entering here, while the window is still visible and the activity still resumed, keeps the surface and the connection alive.
    @Override
    public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
        super.onTopResumedActivityChanged(isTopResumedActivity);
        pipDebug("onTopResumedActivityChanged " + isTopResumedActivity);
        if (isTopResumedActivity) {
            assistantOverlayUp = false;
            updatePipAutoEnter();
        }
        else if (assistantRecently()) {
            // The assistant covers the stream, so its share dialogs and account pickers must not shrink it either
            assistantOverlayUp = true;
        }
        // NOTE: Losing the top position alone is not a reason to shrink the stream, because floating dialogs and overlays of other apps cause it too.
    }

    // Lifecycle order around picture-in-picture, written to the log in debug builds only
    private void pipDebug(String event) {
        if (BuildConfig.DEBUG) {
            LimeLog.info("PIPDBG " + event + " connected=" + connected + " inPip=" + (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode())
                    + " resumed=" + getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                    + " focus=" + hasWindowFocus() + " audioMode=" + currentAudioMode() + " interactive=" + isScreenInteractive());
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.R)
    public boolean onPictureInPictureRequested() {
        // Enter PiP when requested unless we're on Android 12 which supports auto-enter.
        if (autoEnterPip && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            enterPictureInPictureMode(getPictureInPictureParams(false));
        }
        return true;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        pipDebug("onWindowFocusChanged " + hasFocus);
        if (!hasFocus && streamPinch != null) {
            streamPinch.cancel();
        }

        // We can't guarantee the state of modifiers keys which may have
        // lifted while focus was not on us. Clear the modifier state.
        this.modifierFlags = 0;

        // With Android native pointer capture, capture is lost when focus is lost,
        // so it must be requested again when focus is regained.
        inputCaptureProvider.onWindowFocusChanged(hasFocus);
        updateShizukuCapture();
    }

    private boolean isRefreshRateEqualMatch(float refreshRate) {
        return refreshRate >= prefConfig.fps &&
                refreshRate <= prefConfig.fps + 3;
    }

    private boolean isRefreshRateGoodMatch(float refreshRate) {
        return refreshRate >= prefConfig.fps &&
                Math.round(refreshRate) % prefConfig.fps <= 3;
    }

    private boolean shouldIgnoreInsetsForResolution(int width, int height) {
        // Never ignore insets for non-native resolutions
        if (!PreferenceConfiguration.isNativeResolution(width, height)) {
            return false;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display display = getActiveDisplay(Game.this, prefConfig);
            for (Display.Mode candidate : display.getSupportedModes()) {
                // Ignore insets if this is an exact match for the display resolution
                if ((width == candidate.getPhysicalWidth() && height == candidate.getPhysicalHeight()) ||
                        (height == candidate.getPhysicalWidth() && width == candidate.getPhysicalHeight())) {
                    return true;
                }
            }
        }

        return false;
    }

    private boolean mayReduceRefreshRate() {
        return prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS ||
                prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED && prefConfig.reduceRefreshRate);
    }

    public boolean isOnExternalDisplay() {
        return onExternelDisplay;
    }

    private float prepareDisplayForRendering(Display currentDisplay) {
        WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
        float displayRefreshRate;

        // On M, we can explicitly set the optimal display mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display.Mode bestMode = currentDisplay.getMode();
            boolean isNativeResolutionStream = PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height);
            boolean refreshRateIsGood = isRefreshRateGoodMatch(bestMode.getRefreshRate());
            boolean refreshRateIsEqual = isRefreshRateEqualMatch(bestMode.getRefreshRate());

            LimeLog.info("Current display mode: "+bestMode.getPhysicalWidth()+"x"+
                    bestMode.getPhysicalHeight()+"x"+bestMode.getRefreshRate());

            for (Display.Mode candidate : currentDisplay.getSupportedModes()) {
                boolean refreshRateReduced = candidate.getRefreshRate() < bestMode.getRefreshRate();
                boolean resolutionReduced = candidate.getPhysicalWidth() < bestMode.getPhysicalWidth() ||
                        candidate.getPhysicalHeight() < bestMode.getPhysicalHeight();
                boolean resolutionFitsStream = candidate.getPhysicalWidth() >= prefConfig.width &&
                        candidate.getPhysicalHeight() >= prefConfig.height;

                LimeLog.info("Examining display mode: "+candidate.getPhysicalWidth()+"x"+
                        candidate.getPhysicalHeight()+"x"+candidate.getRefreshRate());

                if (candidate.getPhysicalWidth() > 4096 && prefConfig.width <= 4096) {
                    // Avoid resolutions options above 4K to be safe
                    continue;
                }

                // On non-4K streams, we force the resolution to never change unless it's above
                // 60 FPS, which may require a resolution reduction due to HDMI bandwidth limitations,
                // or it's a native resolution stream.
                // Also preserve the current resolution if it already exactly matches the stream.
                // Fix from @Mad-Melon (ClassicOldSong/moonlight-android#601).
                if (prefConfig.fps <= 60 &&
                        ((prefConfig.width < 3840 && !isNativeResolutionStream) ||
                        (currentDisplay.getMode().getPhysicalWidth() == prefConfig.width &&
                                currentDisplay.getMode().getPhysicalHeight() == prefConfig.height))) {
                    if (currentDisplay.getMode().getPhysicalWidth() != candidate.getPhysicalWidth() ||
                            currentDisplay.getMode().getPhysicalHeight() != candidate.getPhysicalHeight()) {
                        continue;
                    }
                }

                // Make sure the resolution doesn't regress unless if it's over 60 FPS
                // where we may need to reduce resolution to achieve the desired refresh rate.
                if (resolutionReduced && !(prefConfig.fps > 60 && resolutionFitsStream)) {
                    continue;
                }

                if (mayReduceRefreshRate() && refreshRateIsEqual && !isRefreshRateEqualMatch(candidate.getRefreshRate())) {
                    // If we had an equal refresh rate and this one is not, skip it. In min latency
                    // mode, we want to always prefer the highest frame rate even though it may cause
                    // microstuttering.
                    continue;
                }
                else if (refreshRateIsGood) {
                    // We've already got a good match, so if this one isn't also good, it's not
                    // worth considering at all.
                    if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                        continue;
                    }

                    if (mayReduceRefreshRate()) {
                        // User asked for the lowest possible refresh rate, so don't raise it if we
                        // have a good match already
                        if (candidate.getRefreshRate() > bestMode.getRefreshRate()) {
                            continue;
                        }
                    }
                    else {
                        // User asked for the highest possible refresh rate, so don't reduce it if we
                        // have a good match already
                        if (refreshRateReduced) {
                            continue;
                        }
                    }
                }
                else if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                    // We didn't have a good match and this match isn't good either, so just don't
                    // reduce the refresh rate.
                    if (refreshRateReduced) {
                        continue;
                    }
                } else {
                    // We didn't have a good match and this match is good. Prefer this refresh rate
                    // even if it reduces the refresh rate. Lowering the refresh rate can be beneficial
                    // when streaming a 60 FPS stream on a 90 Hz device. We want to select 60 Hz to
                    // match the frame rate even if the active display mode is 90 Hz.
                }

                bestMode = candidate;
                refreshRateIsGood = isRefreshRateGoodMatch(candidate.getRefreshRate());
                refreshRateIsEqual = isRefreshRateEqualMatch(candidate.getRefreshRate());
            }

            LimeLog.info("Best display mode: "+bestMode.getPhysicalWidth()+"x"+
                    bestMode.getPhysicalHeight()+"x"+bestMode.getRefreshRate());

            // Only apply new window layout parameters if we've actually changed the display mode
            if (currentDisplay.getMode().getModeId() != bestMode.getModeId()) {
                // If we only changed refresh rate and we're on an OS that supports Surface.setFrameRate()
                // use that instead of using preferredDisplayModeId to avoid the possibility of triggering
                // bugs that can cause the system to switch from 4K60 to 4K24 on Chromecast 4K.
                if (prefConfig.enforceDisplayMode ||
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        currentDisplay.getMode().getPhysicalWidth() != bestMode.getPhysicalWidth() ||
                        currentDisplay.getMode().getPhysicalHeight() != bestMode.getPhysicalHeight()) {
                    // Apply the display mode change
                    windowLayoutParams.preferredDisplayModeId = bestMode.getModeId();
                    getWindow().setAttributes(windowLayoutParams);
                }
                else {
                    LimeLog.info("Using setFrameRate() instead of preferredDisplayModeId due to matching resolution");
                }
            }
            else {
                LimeLog.info("Current display mode is already the best display mode");
            }

            displayRefreshRate = bestMode.getRefreshRate();
        }
        // On L, we can at least tell the OS that we want a refresh rate
        else {
            float bestRefreshRate = currentDisplay.getRefreshRate();
            for (float candidate : currentDisplay.getSupportedRefreshRates()) {
                LimeLog.info("Examining refresh rate: "+candidate);

                if (candidate > bestRefreshRate) {
                    // Ensure the frame rate stays around 60 Hz for <= 60 FPS streams
                    if (prefConfig.fps <= 60) {
                        if (candidate >= 63) {
                            continue;
                        }
                    }

                    bestRefreshRate = candidate;
                }
            }

            LimeLog.info("Selected refresh rate: "+bestRefreshRate);
            windowLayoutParams.preferredRefreshRate = bestRefreshRate;
            displayRefreshRate = bestRefreshRate;

            // Apply the refresh rate change
            getWindow().setAttributes(windowLayoutParams);
        }

        // Until Marshmallow, we can't ask for a 4K display mode, so we'll
        // need to hint the OS to provide one.
        boolean aspectRatioMatch = false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            // We'll calculate whether we need to scale by aspect ratio. If not, we'll use
            // setFixedSize so we can handle 4K properly. The only known devices that have
            // >= 4K screens have exactly 4K screens, so we'll be able to hit this good path
            // on these devices. On Marshmallow, we can start changing to 4K manually but no
            // 4K devices run 6.0 at the moment.
            Point screenSize = new Point(0, 0);
            currentDisplay.getSize(screenSize);

            double screenAspectRatio = ((double)screenSize.y) / screenSize.x;
            double streamAspectRatio = ((double)displayHeight) / displayWidth;
            if (Math.abs(screenAspectRatio - streamAspectRatio) < 0.001|| isOnExternalDisplay()) {
                LimeLog.info("Stream has compatible aspect ratio with output display");
                aspectRatioMatch = true;
            }
        }

        // Don't do setFixedSize since it might not update the view dimensions correctly when entering PiP mode
        if (!(prefConfig.videoScaleMode == PreferenceConfiguration.ScaleMode.STRETCH || aspectRatioMatch)) {
            // Set the surface to scale based on the aspect ratio of the stream
            streamContainer.setDesiredAspectRatio((double)displayWidth / (double)displayHeight);
            streamContainer.setFillDisplay(prefConfig.videoScaleMode == PreferenceConfiguration.ScaleMode.FILL);
            LimeLog.info("surfaceChanged-->"+(double)displayWidth / (double)displayHeight);
            LimeLog.info("scaleMode-->"+prefConfig.videoScaleMode);
        }

        // Set the desired refresh rate that will get passed into setFrameRate() later
        desiredRefreshRate = displayRefreshRate;

        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
                getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                || isOnExternalDisplay()) {// TVs may take a few moments to switch refresh rates, and we can probably assume
            // it will be eventually activated.
            // external displays cant be compared with displaymanager currents display refreshrate
            // TODO: Improve this
            return displayRefreshRate;
        }
        else {
            // Use the lower of the current refresh rate and the selected refresh rate.
            // The preferred refresh rate may not actually be applied (ex: Battery Saver mode).
            return Math.min(currentDisplay.getRefreshRate(), displayRefreshRate);
        }
    }

    @SuppressLint("InlinedApi")
    private final Runnable hideSystemUi = new Runnable() {
        @Override
        public void run() {
            // TODO: Do we want to use WindowInsetsController here on R+ instead of
            // SYSTEM_UI_FLAG_IMMERSIVE_STICKY? They seem to do the same thing as of S...

            // In multi-window mode on N+, we need to drop our layout flags or we'll
            // be drawing underneath the system UI.
            if (!prefConfig.fullScreen || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode())) {
                Game.this.getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            }
            else {
                // Use immersive mode
                Game.this.getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                                View.SYSTEM_UI_FLAG_FULLSCREEN |
                                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            }
        }
    };

    private void hideSystemUi(int delay) {
        Handler h = getWindow().getDecorView().getHandler();
        if (h != null) {
            h.removeCallbacks(hideSystemUi);
            h.postDelayed(hideSystemUi, delay);
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.N)
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);

        // In multi-window, we don't want to use the full-screen layout
        // flag. It will cause us to collide with the system UI.
        // This function will also be called for PiP so we can cover
        // that case here too.
        if (isInMultiWindowMode) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if (decoderRenderer != null) {
                decoderRenderer.notifyVideoBackground();
            }
        }
        else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if (decoderRenderer != null) {
                decoderRenderer.notifyVideoForeground();
            }
        }

        // Correct the system UI visibility flags
        hideSystemUi(50);
    }

    @Override
    protected void onDestroy() {
        if (floatingMenuPlacement != null) {
            floatingMenuPlacement.close();
        }
        // An open menu would leak the window and keep this activity alive after the stream ends
        hideGameMenu();
        stopMicrophoneCapture();
        if (callModeWatcher != null) {
            callModeWatcher.stop();
        }
        if (flowRunner != null) {
            flowRunner.shutdown();
        }
        super.onDestroy();

        // A retried start creates the new screen before this one is destroyed
        if (instance == this) {
            instance = null;
        }
        timerHandler.removeCallbacksAndMessages(null);

        if (prefConfig.enableFullExDisplay) handleDisplayRemoved();

        if (controllerHandler != null) {
            controllerHandler.destroy();
        }
        if (keyboardTranslator != null) {
            InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
            inputManager.unregisterInputDeviceListener(keyboardTranslator);
        }

        if (lowLatencyWifiLock != null) {
            lowLatencyWifiLock.release();
        }
        if (highPerfWifiLock != null) {
            highPerfWifiLock.release();
        }

        if (networkResumer != null) {
            networkResumer.stop();
            networkResumer = null;
        }

        // Save zoom/pan before other cleanup
        if (prefConfig != null && prefConfig.rememberZoomPan && panZoomHandler != null) {
            SharedPreferences basePrefs = PreferenceManager.getDefaultSharedPreferences(this);
            basePrefs.edit()
                    .putFloat("number_zoom_scale", panZoomHandler.getScaleFactor())
                    .putFloat("number_pan_offset_x", panZoomHandler.getChildX())
                    .putFloat("number_pan_offset_y", panZoomHandler.getChildY())
                    .apply();
        }

        if (connectedToUsbDriverService) {
            // Unbind from the discovery service
            unbindService(usbDriverServiceConnection);
        }

        // Destroy the capture provider
        if (shizukuInputCapture != null) {
            shizukuInputCapture.destroy();
            shizukuInputCapture = null;
        }
        inputCaptureProvider.destroy();
        streamContainer.onDestroy();
    }

    // A stream that starts again after the screen was off (picture-in-picture stops then too) was not closed, so its close mark is dropped
    @Override
    protected void onStart() {
        super.onStart();
        ResumeStore.clearClosedFromPip(this);
    }

    // How long after picture-in-picture ends a stop still counts as closing the window
    private static final long PIP_CLOSE_WINDOW_MS = 1000;
    private long pipEndedAtMs;
    private boolean stoppedWhileConnected;

    // NOTE: Expanding the window ends picture-in-picture while the stream is still started, closing it with X ends it once the stream is stopped.
    // NOTE: Android versions differ in which of the two callbacks comes first, so both this callback and onStop check for a close.
    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        pipDebug("onPictureInPictureModeChanged " + isInPictureInPictureMode);
        // NOTE: Fullscreen zoom and pan must not apply inside the small window (BUG-061 and the partial black picture), so they are parked while in picture-in-picture.
        if (panZoomHandler != null) {
            if (isInPictureInPictureMode) {
                if (streamPinch != null) {
                    streamPinch.cancel();
                }
                panZoomHandler.enterPictureInPicture();
            }
            else {
                panZoomHandler.exitPictureInPicture();
            }
        }
        if (isInPictureInPictureMode) {
            pipEndedAtMs = 0;
            updateShizukuCapture();
            // NOTE: A menu or editor still open would be drawn oversized and cut off inside the small window, so they all close first.
            if (gameMenuCallbacks != null) {
                gameMenuCallbacks.hideMenu();
            }
            com.limelight.ui.Dialogs.dismissAll(this);
            if (networkCard != null) {
                networkCard.hideNow();
            }
            return;
        }
        pipEndedAtMs = android.os.SystemClock.uptimeMillis();
        if (!getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) && stoppedWhileConnected) {
            ResumeStore.markClosedFromPip(this, System.currentTimeMillis());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        shizukuResumed = true;
        updateShizukuCapture();
        // Coming back to the stream cancels a Home or Recents gesture that did not end up leaving it
        leftByUser = false;
        openingOwnScreen = false;
        // Back from the assistant, so a Home swipe shrinks the stream again
        assistantInvokedAtMs = 0;
        assistantOverlayUp = false;
        if (callModeWatcher == null) {
            callModeWatcher = new CallModeWatcher(this, this::updatePipAutoEnter);
        }
        callModeWatcher.start(this);
        askPhoneStateOnce();
        updatePipAutoEnter();
        launchResumeIfVisible();
    }

    // NOTE: A ringing phone is only visible through the phone state permission, and it is asked once so calls never shrink the stream.
    private void askPhoneStateOnce() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !prefConfig.enablePip
                || CallModeWatcher.hasPhoneStatePermission(this) || prefs.getBoolean(PREF_PHONE_STATE_ASKED, false)) {
            return;
        }
        prefs.edit().putBoolean(PREF_PHONE_STATE_ASKED, true).apply();
        openingOwnScreen = true;
        requestPermissions(new String[] {android.Manifest.permission.READ_PHONE_STATE}, PHONE_STATE_PERMISSION_REQUEST);
    }

    // A screen this app opens on top of the stream (help, a crash report, a link) pauses the stream too, and must not shrink it into picture-in-picture
    @Override
    public void startActivityForResult(Intent intent, int requestCode, Bundle options) {
        openingOwnScreen = true;
        super.startActivityForResult(intent, requestCode, options);
    }

    // NOTE: Home and Recents gestures enter picture-in-picture through auto-enter (Android 12+) or onUserLeaveHint.
    // NOTE: Switching apps another way, such as One Hand Operation+ opening the previous app, gives no leave hint, so the stream only paused and then disconnected in onStop.
    // NOTE: Entering from onPause is allowed while the activity is still pausing, so any app switch now keeps the stream in picture-in-picture.
    // NOTE: Screen off, the lock screen, split screen, this app's own screens and a USB permission prompt also pause the stream, and none of them should shrink it.
    boolean shouldEnterPipOnPause() {
        boolean supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O;
        PipGuard.State state = new PipGuard.State();
        state.pipSupported = supported;
        state.pipEnabled = prefConfig.enablePip;
        state.connected = connected;
        if (supported) {
            state.finishing = isFinishing();
            state.changingConfigurations = isChangingConfigurations();
            state.inPip = isInPictureInPictureMode();
            state.multiWindow = isInMultiWindowMode();
            state.externalDisplay = isOnExternalDisplay();
        }
        state.pipSuppressed = suppressPipRefCount > 0;
        state.openingOwnScreen = openingOwnScreen;
        state.interactive = isScreenInteractive();
        android.app.KeyguardManager keyguard = (android.app.KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        state.keyguardLocked = keyguard != null && keyguard.isKeyguardLocked();
        state.audioMode = currentAudioMode();
        state.assistantRecently = assistantRecently();
        return PipGuard.mayEnterPip(state);
    }

    private boolean assistantRecently() {
        long now = android.os.SystemClock.uptimeMillis();
        return PipGuard.assistantRecently(now, assistantInvokedAtMs)
                || (assistantOverlayUp && PipGuard.assistantRecently(now, assistantInvokedAtMs, PipGuard.ASSISTANT_HOLD_MS));
    }

    // NOTE: The assistant overlay (Gemini from the power button) opens as an activity over the stream, and Android 12 auto-enter then shrinks the stream into picture-in-picture.
    // NOTE: Before it shows, the system asks the screen for its context, so that request marks the invocation. Auto-enter stays off for a few seconds and comes back by itself.
    private void markAssistantInvoked() {
        assistantInvokedAtMs = android.os.SystemClock.uptimeMillis();
        pipDebug("assistant invoked");
        updatePipAutoEnter();
        getWindow().getDecorView().postDelayed(this::updatePipAutoEnter, PipGuard.ASSISTANT_WINDOW_MS + 100);
    }

    @Override
    public void onProvideAssistData(Bundle data) {
        super.onProvideAssistData(data);
        markAssistantInvoked();
    }

    @Override
    public void onProvideAssistContent(android.app.assist.AssistContent outContent) {
        super.onProvideAssistContent(outContent);
        markAssistantInvoked();
    }

    private boolean isScreenInteractive() {
        android.os.PowerManager power = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
        return power == null || power.isInteractive();
    }

    private int currentAudioMode() {
        return callModeWatcher != null ? callModeWatcher.mode() : android.media.AudioManager.MODE_NORMAL;
    }

    // NOTE: A screen that turned off ends the stream, but it is not the user leaving it, so unlocking brings the stream back.
    // NOTE: The stream is marked while it is still connected (surfaceDestroyed runs before onStop), and not for "End the stream" or a stream the user ended.
    private void markResumeIfScreenWentOff() {
        // NOTE: The power button locks the device before the display state flips, so a surface lost behind the lock screen counts as a screen off even while the display still reports interactive (Tab log, 2026-10-26).
        android.app.KeyguardManager keyguard = (android.app.KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        boolean screenOn = isScreenInteractive() && !(keyguard != null && keyguard.isKeyguardLocked());
        if (PipGuard.shouldResumeAfterScreenOff(connected, screenOn, isFinishing(),
                BackgroundPolicy.resumesWhenReopened(PreferenceManager.getDefaultSharedPreferences(this)))) {
            ResumeStore.markLeft(this, System.currentTimeMillis());
            pipDebug("screen off, marked for resume");
        }
    }

    @Override
    protected void onPause() {
        shizukuResumed = false;
        pipDebug("onPause");
        // NOTE: Android 12 and later enter picture-in-picture through auto-enter and the leave hint only, which are the system's own signs that the user navigated away.
        // NOTE: A pause alone also happens for dialogs and overlays of other apps, and must never shrink the stream.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && Build.VERSION.SDK_INT < Build.VERSION_CODES.S && shouldEnterPipOnPause()) {
            try {
                enterPictureInPictureMode(getPictureInPictureParams(false));
            }
            catch (IllegalStateException | IllegalArgumentException e) {
                // Auto-enter or the leave hint may have started the same transition a moment earlier
                LimeLog.warning("PiP from onPause failed: " + e.getMessage());
            }
        }
        if (isFinishing()) {
            // Stop any further input device notifications before we lose focus (and pointer capture)
            if (controllerHandler != null) {
                controllerHandler.stop();
            }

            // Ungrab input to prevent further input device notifications
            setInputGrabState(false);
        }
        if (shizukuInputCapture != null) {
            shizukuInputCapture.setCapture(false, 0);
        }

        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();

        SpinnerDialog.closeDialogs(this);
        Dialog.closeDialogs();

        if (virtualController != null) {
            virtualController.hide();
        }
        if (keyBoardController != null) {
            keyBoardController.hide();
        }

        if(keyBoardLayoutController!=null){
            keyBoardLayoutController.hide();
        }

        // NOTE: Stopping while in picture-in-picture, or right after it ended without coming back to the front, means the window was closed with its X.
        // NOTE: The app lists offer to reconnect next time, because one tap on X ends the stream without asking.
        // The connected flag is already cleared when picture-in-picture is dismissed, so a stream that exists and showed no error counts
        stoppedWhileConnected = conn != null && !displayedFailureDialog;
        boolean justLeftPip = pipEndedAtMs > 0 && android.os.SystemClock.uptimeMillis() - pipEndedAtMs < PIP_CLOSE_WINDOW_MS;
        if (stoppedWhileConnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && (isInPictureInPictureMode() || justLeftPip)) {
            ResumeStore.markClosedFromPip(this, System.currentTimeMillis());
        }

        if (conn != null) {
            // Under "Resume when reopened", leaving with Home, Recents or a quick switch lets the app list reconnect later
            if (connected && leftByUser && BackgroundPolicy.isResume(PreferenceManager.getDefaultSharedPreferences(this))) {
                ResumeStore.markLeft(this, System.currentTimeMillis());
            }
            markResumeIfScreenWentOff();
            if (PipGuard.shouldResumeAfterWaitStopped(networkResumer != null || launchResumeWhenVisible, isFinishing(),
                    BackgroundPolicy.resumesWhenReopened(PreferenceManager.getDefaultSharedPreferences(this)))) {
                ResumeStore.markLeft(this, System.currentTimeMillis());
            }

            // A start still waiting for the PC must not try again once the screen is gone
            conn.cancelStart();

            int videoFormat = decoderRenderer.getActiveVideoFormat();

            displayedFailureDialog = true;
            stopConnection();
            String message = null;
            String selectedVideoFormat = "";

            int averageEndToEndLat = decoderRenderer.getAverageEndToEndLatency();
            int averageDecoderLat = decoderRenderer.getAverageDecoderLatency();

            if (averageEndToEndLat > 0) {
                message = getResources().getString(R.string.conn_client_latency) + " " + averageEndToEndLat + " ms";
                if (averageDecoderLat > 0) {
                    message += " (" + getResources().getString(R.string.conn_client_latency_hw) + " " + averageDecoderLat + " ms)";
                }
            } else if (averageDecoderLat > 0) {
                message = getResources().getString(R.string.conn_hardware_latency) + " " + averageDecoderLat + " ms";
            }

            // Add the video codec to the post-stream toast
            selectedVideoFormat += " [";

            if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
                selectedVideoFormat += "H.264";
            } else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
                selectedVideoFormat += "HEVC";
            } else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
                selectedVideoFormat += "AV1";
            }
            else {
                selectedVideoFormat += "UNKNOWN";
            }

            if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0) {
                selectedVideoFormat += " HDR";
            }

            selectedVideoFormat += "]";

            if (message != null) {
                message += selectedVideoFormat;
            }

            if (message != null) {
                if (prefConfig.enableLatencyToast) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                }
            }

            // Clear the tombstone count if we terminated normally
            if (!reportedCrash && tombstonePrefs.getInt("CrashCount", 0) != 0) {
                tombstonePrefs.edit()
                        .putInt("CrashCount", 0)
                        .putInt("LastNotifiedCrashCount", 0)
                        .apply();
            }
            if(prefConfig.enablePerfLogging && decoderRenderer.performanceWasTracked()) {
                new PerformanceDataTracker().savePerformanceStatistics(
                        getBaseContext(),
                        Build.MODEL,
                        Build.VERSION.SDK_INT + "",
                        BuildConfig.VERSION_NAME,
                        selectedVideoFormat,
                        decoderRenderer.getMinDecoderLatency(),
                        decoderRenderer.getMinDecoderLatencyFullLog(),
                        String.valueOf((prefConfig.bitrate / 1000)),
                        displayWidth + "x" + displayHeight,
                        prefConfig.fps + " hz",
                        decoderRenderer.getAverageDecoderLatency() + " ms",
                        PreferenceConfiguration.getSelectedFramePacingName(getBaseContext()),
                        formatCurrentTime(System.currentTimeMillis())
                );
            }

        }

        finish();
    }

    public static String formatCurrentTime(long currentTimeMillis) {
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        Date date = new Date(currentTimeMillis);
        return dateFormat.format(date);
    }

    private int getShizukuGrabMask() {
        if (prefConfig == null) {
            return 0;
        }
        return (prefConfig.enableShizukuKeyGrab ? ShizukuInputCapture.MASK_KEYBOARD : 0)
                | (prefConfig.enableShizukuMouseGrab ? ShizukuInputCapture.MASK_MOUSE : 0);
    }

    private void updateShizukuCapture() {
        if (shizukuInputCapture == null) {
            return;
        }
        int mask = getShizukuGrabMask();
        boolean inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        boolean shouldCapture = shizukuResumed && connected && grabbedInput && hasWindowFocus()
                && !inPip && !isFinishing() && !isDestroyed() && mask != 0;
        shizukuInputCapture.setCapture(shouldCapture, mask);
    }

    private void setInputGrabState(boolean grab) {
        // Grab/ungrab the mouse cursor
        if (grab && !isFinishing() && !isDestroyed()) {
            inputCaptureProvider.enableCapture();

            // Enabling capture may hide the cursor again.
            if (cursorVisible) {
                inputCaptureProvider.showCursor();
            }
        }
        else {
            inputCaptureProvider.disableCapture();
        }

        // Grab/ungrab system keyboard shortcuts
        setMetaKeyCaptureState(grab);

        grabbedInput = grab;
        updateShizukuCapture();
    }

    private final Runnable toggleGrab = new Runnable() {
        @Override
        public void run() {
            setInputGrabState(!grabbedInput);
        }
    };

    // Returns true if the key stroke was consumed
    private void toggleStreamCursor() {
        if (!grabbedInput) {
            setInputGrabState(true);
        }
        cursorVisible = !cursorVisible;
        if (cursorVisible) {
            inputCaptureProvider.showCursor();
        } else {
            inputCaptureProvider.hideCursor();
        }
    }

    boolean canResumeShizukuCapture() {
        return shizukuInputCapture != null && shizukuInputCapture.isSuspended()
                && ShizukuInputCapture.hasPermission();
    }

    void resumeShizukuCapture() {
        if (canResumeShizukuCapture()) {
            shizukuInputCapture.allowForStream();
            setInputGrabState(true);
        }
    }

    private boolean handleSpecialKeys(int androidKeyCode, boolean down) {
        int modifierMask = 0;
        int nonModifierKeyCode = KeyEvent.KEYCODE_UNKNOWN;

        if (androidKeyCode == KeyEvent.KEYCODE_CTRL_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_CTRL_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_CTRL;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_SHIFT;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_ALT_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
            if (prefConfig.rightAltAsMeta && androidKeyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
                // Remap Right Alt → Command (VK_LWIN) for Mac streaming
                if (down) {
                    modifierFlags |= KeyboardPacket.MODIFIER_META;
                } else {
                    modifierFlags &= ~KeyboardPacket.MODIFIER_META;
                }
                conn.sendKeyboardInput((short) KeyboardTranslator.VK_LWIN,
                        down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP,
                        (byte) modifierFlags, (byte) 0);
                return true;
            }
            modifierMask = KeyboardPacket.MODIFIER_ALT;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_META_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_META_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_META;
        }
        else {
            nonModifierKeyCode = androidKeyCode;
        }

        if (down) {
            this.modifierFlags |= modifierMask;
        }
        else {
            this.modifierFlags &= ~modifierMask;
        }

        // Handle the special combos on the key up
        if (waitingForAllModifiersUp || specialKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
            if (specialKeyCode == androidKeyCode) {
                // If this is a key up for the special key itself, eat that because the host never saw the original key down
                return true;
            }
            else if (modifierFlags != 0) {
                // While we're waiting for modifiers to come up, eat all key downs and allow all key ups to pass
                return down;
            }
            else {
                // When all modifiers are up, perform the special action
                switch (specialKeyCode) {
                    // Toggle input grab
                    case KeyEvent.KEYCODE_Z:
                        Handler h = getWindow().getDecorView().getHandler();
                        if (h != null) {
                            h.postDelayed(toggleGrab, 250);
                        }
                        break;

                    // Quit
                    case KeyEvent.KEYCODE_Q:
                        finish();
                        break;

                    case KeyEvent.KEYCODE_C:
                        toggleStreamCursor();
                        break;

                    default:
                        break;
                }

                // Reset special key state
                specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
                waitingForAllModifiersUp = false;
            }
        }
        // Check if Ctrl+Alt+Shift is down when a non-modifier key is pressed
        else if ((modifierFlags & (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT)) ==
                (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT) &&
                (down && nonModifierKeyCode != KeyEvent.KEYCODE_UNKNOWN)) {
            switch (androidKeyCode) {
                case KeyEvent.KEYCODE_Z:
                case KeyEvent.KEYCODE_Q:
                case KeyEvent.KEYCODE_C:
                    // Remember that a special key combo was activated, so we can consume all key
                    // events until the modifiers come up
                    specialKeyCode = androidKeyCode;
                    waitingForAllModifiersUp = true;
                    return true;

                default:
                    // This isn't a special combo that we consume on the client side
                    return false;
            }
        }

        // Not a special combo
        return false;
    }

    // We cannot simply use modifierFlags for all key event processing, because
    // some IMEs will not generate real key events for pressing Shift. Instead
    // they will simply send key events with isShiftPressed() returning true,
    // and we will need to send the modifier flag ourselves.
    private byte getModifierState(KeyEvent event) {
        // Start with the global modifier state to ensure we cover the case
        // detailed in https://github.com/moonlight-stream/moonlight-android/issues/840
        byte modifier = getModifierState();
        if (event.isShiftPressed()) {
            modifier |= KeyboardPacket.MODIFIER_SHIFT;
        }
        if (event.isCtrlPressed()) {
            modifier |= KeyboardPacket.MODIFIER_CTRL;
        }
        if (event.isAltPressed()) {
            // When Right Alt is remapped to Meta, only treat Alt as held if Left Alt is specifically pressed
            if (!prefConfig.rightAltAsMeta || (event.getMetaState() & KeyEvent.META_ALT_LEFT_ON) != 0) {
                modifier |= KeyboardPacket.MODIFIER_ALT;
            }
        }
        if (event.isMetaPressed()) {
            modifier |= KeyboardPacket.MODIFIER_META;
        }
        return applyKeySpecificModifiers(event.getKeyCode(), modifier);
    }

    private byte getModifierState(int keyCode) {
        return applyKeySpecificModifiers(keyCode, getModifierState());
    }

    private byte applyKeySpecificModifiers(int keyCode, byte modifier) {
        if (keyCode == KeyEvent.KEYCODE_PLUS) {
            // The host protocol has a single US =/+ virtual key, so Android's semantic plus key needs Shift.
            modifier |= KeyboardPacket.MODIFIER_SHIFT;
        }
        return modifier;
    }

    private byte getModifierState() {
        return (byte) modifierFlags;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return handleKeyDown(event) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean handleKeyDown(KeyEvent event) {
        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        int deviceId = event.getDeviceId();
        if (prefConfig.ignoreSynthEvents && deviceId <= 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click. This event WILL repeat if
        // the right mouse button is held down, so we ignore those.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons) {
                conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        boolean handled = false;

        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            handled = controllerHandler.handleButtonDown(event);
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            if (hotkeyDown(event)) {
                return true;
            }

            // Let this method take duplicate key down events
            if (handleSpecialKeys(event.getKeyCode(), true)) {
                return true;
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            // We'll send it as a raw key event if we have a key mapping, otherwise we'll send it
            // as UTF-8 text (if it's a printable character).
            short translated = keyboardTranslator.translate(event.getKeyCode(), event.getScanCode(), deviceId);
            if (translated == 0) {
                if (prefConfig.backAsMeta && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    translated = 0x5b; // Meta key
                } else {
                    // Make sure it has a valid Unicode representation and it's not a dead character
                    // (which we don't support). If those are true, we can send it as UTF-8 text.
                    //
                    // NB: We need to be sure this happens before the getRepeatCount() check because
                    // UTF-8 events don't auto-repeat on the host side.
                    int unicodeChar = event.getUnicodeChar();
                    if ((unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0 && (unicodeChar & KeyCharacterMap.COMBINING_ACCENT_MASK) != 0) {
                        conn.sendUtf8Text(""+(char)unicodeChar);
                        return true;
                    }

                    return false;
                }
            }

            // Eat repeat down events
            if (event.getRepeatCount() > 0) {
                return true;
            }

            conn.sendKeyboardInput(translated, KeyboardPacket.KEY_DOWN, getModifierState(event),
                    keyboardTranslator.hasNormalizedMapping(event.getKeyCode(), deviceId) ? 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }

        return true;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return handleKeyUp(event) || super.onKeyUp(keyCode, event);
    }

    @Override
    public boolean handleKeyUp(KeyEvent event) {
        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        int deviceId = event.getDeviceId();
        if (prefConfig.ignoreSynthEvents && deviceId <= 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons) {
                conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        boolean handled = false;
        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            handled = controllerHandler.handleButtonUp(event);
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            if (hotkeys != null && hotkeys.onKeyUp(event.getKeyCode())) {
                return true;
            }

            if (handleSpecialKeys(event.getKeyCode(), false)) {
                return true;
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            short translated = keyboardTranslator.translate(event.getKeyCode(), event.getScanCode(), deviceId);
            if (translated == 0) {
                if (prefConfig.backAsMeta && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    translated = 0x5b; // Meta key
                } else {
                    // If we sent this event as UTF-8 on key down, also report that it was handled
                    // when we get the key up event for it.
                    int unicodeChar = event.getUnicodeChar();
                    return (unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0 && (unicodeChar & KeyCharacterMap.COMBINING_ACCENT_MASK) != 0;
                }
            }

            conn.sendKeyboardInput(translated, KeyboardPacket.KEY_UP, getModifierState(event),
                    keyboardTranslator.hasNormalizedMapping(event.getKeyCode(), deviceId) ? 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }

        return true;
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
        return handleKeyMultiple(event) || super.onKeyMultiple(keyCode, repeatCount, event);
    }

    public boolean handleKeyMultiple(KeyEvent event) {
        // We can receive keys from a software keyboard that don't correspond to any existing
        // KEYCODE value. Android will give those to us as an ACTION_MULTIPLE KeyEvent.
        //
        // Despite the fact that the Android docs say this is unused since API level 29, these
        // events are still sent as of Android 13 for the above case.
        //
        // For other cases of ACTION_MULTIPLE, we will not report those as handled so hopefully
        // they will be passed to us again as regular singular key events.
        if (event.getKeyCode() != KeyEvent.KEYCODE_UNKNOWN || event.getCharacters() == null) {
            return false;
        }

        conn.sendUtf8Text(event.getCharacters());
        return true;
    }

    // NOTE: Phone-side hotkeys from a keyboard connected to the phone. The key list is read again only when the saved keys change, so a key edited during the stream works at once.
    private boolean hotkeyDown(KeyEvent event) {
        if (conn == null || keyboardTranslator == null) {
            return false;
        }
        String source = getSharedPreferences(GameMenu.PREF_NAME, MODE_PRIVATE).getString(GameMenu.KEY_NAME, "");
        if (hotkeys == null) {
            hotkeys = new com.limelight.customkeys.HotkeyDispatcher(new com.limelight.customkeys.HotkeyDispatcher.Sink() {
                @Override
                public void releaseModifier(int vk) {
                    NvConnection connection = conn;
                    if (connection != null) {
                        connection.sendKeyboardInput((short) vk, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
                    }
                }

                @Override
                public void run(com.limelight.customkeys.CustomKey key) {
                    runKey(key);
                }
            });
        }
        if (!source.equals(hotkeysSource)) {
            hotkeysSource = source;
            hotkeys.setKeys(com.limelight.customkeys.CustomKeyStore.loadOrEmpty(this));
        }
        if (!hotkeys.hasHotkeys()) {
            return false;
        }
        int vk = keyboardTranslator.translate(event.getKeyCode(), event.getScanCode(), event.getDeviceId()) & 0xFF;
        return hotkeys.onKeyDown(event.getKeyCode(), vk, event.getMetaState(), event.getRepeatCount());
    }

    // NOTE: Every special key from the menu, a quick-action bar or a gesture runs here. A single shortcut keeps the original
    // NOTE: sendKeys timing, and a key with several steps runs them one after another on the flow runner.
    public void runKey(com.limelight.customkeys.CustomKey key) {
        if (key == null) {
            return;
        }
        if (conn == null) {
            return;
        }
        if (key.isSingleCombo()) {
            sendKeys(key.keyCodes());
            return;
        }
        if (flowRunner == null) {
            flowRunner = new com.limelight.customkeys.FlowRunner(new com.limelight.customkeys.FlowRunner.Sink() {
                @Override
                public void keyDown(short vk, byte modifiers) {
                    NvConnection connection = conn;
                    if (connection != null) {
                        connection.sendKeyboardInput(vk, KeyboardPacket.KEY_DOWN, modifiers, (byte) 0);
                    }
                }

                @Override
                public void keyUp(short vk, byte modifiers) {
                    NvConnection connection = conn;
                    if (connection != null) {
                        connection.sendKeyboardInput(vk, KeyboardPacket.KEY_UP, modifiers, (byte) 0);
                    }
                }

                @Override
                public void text(String text) {
                    NvConnection connection = conn;
                    if (connection == null) {
                        return;
                    }
                    // Same chunk size as the soft keyboard, split on code points so no character is cut in half
                    StringBuilder chunk = new StringBuilder();
                    int bytes = 0;
                    for (int i = 0; i < text.length(); ) {
                        int cp = text.codePointAt(i);
                        String ch = new String(Character.toChars(cp));
                        int size = ch.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                        if (bytes + size > UTF8_CHUNK_SIZE) {
                            connection.sendUtf8Text(chunk.toString());
                            chunk.setLength(0);
                            bytes = 0;
                        }
                        chunk.append(ch);
                        bytes += size;
                        i += Character.charCount(cp);
                    }
                    if (chunk.length() > 0) {
                        connection.sendUtf8Text(chunk.toString());
                    }
                }

                @Override
                public void action(String actionId) {
                    runOnUiThread(() -> {
                        // The stream may have ended while earlier steps ran
                        if (isFinishing() || !connected) {
                            return;
                        }
                        StreamAction action = com.limelight.actions.StreamActionRegistry.find(actionId);
                        if (action != null && !action.destructive && gameMenuCallbacks instanceof GameMenu) {
                            ((GameMenu) gameMenuCallbacks).runAction(action);
                        }
                    });
                }
            });
        }
        if (!flowRunner.run(key)) {
            Toast.makeText(this, R.string.flow_busy, Toast.LENGTH_SHORT).show();
        }
    }

    // NOTE: A single Windows virtual key down or up for keys Android has no key code for, such as F13 to F24 on the on-screen keyboard.
    public void sendVirtualKey(short vk, boolean down) {
        NvConnection connection = conn;
        if (connection != null) {
            connection.sendKeyboardInput(vk, down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
        }
    }

    // NOTE: One click or scroll notch for the quick bar, the Advanced Menu, gestures and special key steps.
    public void mouseClick(byte button) {
        if (conn != null) {
            conn.sendMouseButtonDown(button);
            conn.sendMouseButtonUp(button);
        }
    }

    public void mouseScroll(boolean up) {
        if (conn != null) {
            conn.sendMouseHighResScroll((short) (up ? 120 : -120));
        }
    }

    public void sendKeys(short[] keys) {
        // The Lock key runs an Apollo server command named Lock when the host has one, because Windows ignores an injected Win+L
        if (com.limelight.hosthelp.LockKeyAction.handle(this, keys)) {
            return;
        }
        final byte[] modifier = {(byte) 0};

        for (short key : keys) {
            conn.sendKeyboardInput(key, KeyboardPacket.KEY_DOWN, com.limelight.customkeys.KeyTiming.downModifier(key, modifier[0]), (byte) 0);

            // Apply the modifier of the pressed key, e.g. CTRL first issues a CTRL event (without
            // modifier) and then sends the following keys with the CTRL modifier applied
            modifier[0] |= getModifier(key);
        }

        new Handler().postDelayed((() -> {
            for (int pos = keys.length - 1; pos >= 0; pos--) {
                short key = keys[pos];

                // Remove the keys modifier before releasing the key
                modifier[0] &= (byte) ~getModifier(key);

                conn.sendKeyboardInput(key, KeyboardPacket.KEY_UP, modifier[0], (byte) 0);
            }
        }), com.limelight.customkeys.KeyTiming.holdMs(keys));
    }

    public boolean handleFocusChange(boolean hasFocus) {
        if (connected && prefConfig.smartClipboardSync) {
            if (hasFocus) {
                return sendClipboard(false);
            } else {
                return getClipboard(0);
            }
        }

        return false;
    }

    // Method to get clipboard content
    private String getClipboardContent(boolean force) {
        // Check if there is any clipboard data
        if (clipboardManager.hasPrimaryClip()) {
            ClipDescription clipDescription = clipboardManager.getPrimaryClipDescription();
            if (!force && clipDescription != null) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    PersistableBundle extras = clipDescription.getExtras();
                    if (extras != null && extras.getBoolean(CLIPBOARD_IDENTIFIER)) {
                        // We're getting the clipboard data we just set/read a while ago
                        return null;
                    }
                } else {
                    CharSequence clipLabel = clipDescription.getLabel();
                    if (clipLabel != null && clipLabel.equals(CLIPBOARD_IDENTIFIER)) {
                        // We're getting the clipboard data we set a while ago
                        return null;
                    }
                }
            }

            ClipData clipData = clipboardManager.getPrimaryClip();

            if (clipData != null && clipData.getItemCount() > 0) {
                // Get the first item from the clipboard data
                ClipData.Item item = clipData.getItemAt(0);

                // Mark the clip as visited
                if (clipDescription != null) {
                    ClipData clonedClip = cloneClipData(clipDescription, item);
                    clipboardManager.setPrimaryClip(clonedClip);
                }

                // Get the text data from the clipboard item
                CharSequence clipText = item.getText();
                if (clipText == null) {
                    return  null;
                }
                return clipText.toString();
            }
        }

        return null;
    }

    private static @NonNull ClipData cloneClipData(ClipDescription clipDescription, ClipData.Item item) {
        ClipDescription clonedDescription = new ClipDescription(clipDescription);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PersistableBundle extras = clipDescription.getExtras();
            if (extras == null) {
                extras = new PersistableBundle();
            }
            extras.putBoolean(CLIPBOARD_IDENTIFIER, true);
            clonedDescription.setExtras(extras);
        }

        return new ClipData(clonedDescription, item);
    }

    public boolean sendClipboard(boolean force) {
        if (httpConn == null) {
            LimeLog.warning("httpConn not ready, cannot send clipboard!");
            return false;
        }

        String clipboardText = getClipboardContent(force);
        if (clipboardText != null) {
            new Thread() {
                public void run() {
                    try {
                        if (!httpConn.sendClipboard(clipboardText)) {
                            if (prefConfig.smartClipboardSyncToast) {
                                Game.this.runOnUiThread(() -> Toast.makeText(Game.this, getString(R.string.clipboard_sync_unsupported), Toast.LENGTH_SHORT).show());
                            }
                        } else {
                            if (prefConfig.smartClipboardSyncToast) {
                                Game.this.runOnUiThread(() -> Toast.makeText(Game.this, getString(R.string.send_clipboard_success), Toast.LENGTH_SHORT).show());
                            }
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                        if (prefConfig.smartClipboardSyncToast) {
                            Game.this.runOnUiThread(() -> Toast.makeText(Game.this, getString(R.string.send_clipboard_failed) + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }
                }
            }.start();

            return true;
        }

        return false;
    }

    public boolean getClipboard(int delay) {
        if (httpConn == null) {
            LimeLog.warning("httpConn not ready, cannot get clipboard!");
            return false;
        }

        if (delay == 0 && gameMenuCallbacks != null && gameMenuCallbacks.isMenuOpen()) {
            return false;
        }

        new Thread() {
            public void run() {
                if (clipboardSyncRunning) {
                    return;
                }

                clipboardSyncRunning = true;
                try {
                    if (delay > 0) {
                        sleep(delay);
                    }
                    String clipboardContent = httpConn.getClipboard();
                    ClipData clipData = ClipData.newPlainText(CLIPBOARD_IDENTIFIER, clipboardContent);

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        ClipDescription clipDescription = clipData.getDescription();
                        PersistableBundle newExtras = new PersistableBundle();
                        newExtras.putBoolean(CLIPBOARD_IDENTIFIER, true);
                        if (prefConfig.hideClipboardContent) {
                            // We don't know if the message is sensitive or not, to be safe mark them all as sensitive.
                            newExtras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                        }
                        clipDescription.setExtras(newExtras);
                    }

                    clipboardManager.setPrimaryClip(clipData);
                    if (prefConfig.smartClipboardSyncToast) {
                        Game.this.runOnUiThread(() -> Toast.makeText(Game.this, getString(R.string.get_clipboard_success), Toast.LENGTH_SHORT).show());
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                    if (prefConfig.smartClipboardSyncToast) {
                        Game.this.runOnUiThread(() -> Toast.makeText(Game.this, getString(R.string.get_clipboard_failed) + e.getMessage(), Toast.LENGTH_SHORT).show());
                    }
                }
                clipboardSyncRunning = false;
            }
        }.start();

        return true;
    }

    private TouchContext getTouchContext(int actionIndex, TouchContext[] inputContextMap)
    {
        if (actionIndex < inputContextMap.length) {
            return inputContextMap[actionIndex];
        }
        else {
            return null;
        }
    }

    @Override
    public void toggleKeyboard() {
        if (isOnExternalDisplay()) {
            ExternalDisplayControlActivity.toggleKeyboard();
        } else {
            LimeLog.info("Toggling keyboard overlay");
            InputMethodManager inputManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            inputManager.toggleSoftInput(0, 0);
        }
    }

    private byte getLiTouchTypeFromEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                return MoonBridge.LI_TOUCH_EVENT_DOWN;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    return MoonBridge.LI_TOUCH_EVENT_CANCEL;
                }
                else {
                    return MoonBridge.LI_TOUCH_EVENT_UP;
                }

            case MotionEvent.ACTION_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_MOVE;

            case MotionEvent.ACTION_CANCEL:
                // ACTION_CANCEL applies to *all* pointers in the gesture, so it maps to CANCEL_ALL
                // rather than CANCEL. For a single pointer cancellation, that's indicated via
                // FLAG_CANCELED on a ACTION_POINTER_UP.
                // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
                return MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL;

            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_HOVER;

            case MotionEvent.ACTION_HOVER_EXIT:
                return MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE;

            case MotionEvent.ACTION_BUTTON_PRESS:
            case MotionEvent.ACTION_BUTTON_RELEASE:
                return MoonBridge.LI_TOUCH_EVENT_BUTTON_ONLY;

            default:
                return -1;
        }
    }

    //灵敏度保存到集合 适配多个手指
    private Map<String,SensitivityBean> sensitivityMap=new HashMap<>();

    //修改移动的触控灵敏度（通过修改移动的距离实现） 默认使用右半边屏幕的时候开启
    private float[] getStreamViewRelativeSensitivityXY(MotionEvent event,float normalizedX,float normalizedY,int pointerIndex){
        float[] normalized=new float[2];
        normalized[0]=normalizedX;
        normalized[1]=normalizedY;

        //如果不是全局模式 并且 坐标 不在右边 则返回
        if(!prefConfig.touchSensitivityGlobal&&normalizedX<getResources().getDisplayMetrics().widthPixels/2){
            return normalized;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            SensitivityBean bean=sensitivityMap.get(String.valueOf(event.getPointerId(pointerIndex)));
            if(bean==null){
                bean=new SensitivityBean();
            }
            if(bean.getLastAbsoluteX() !=-1){
                float dx=normalizedX- bean.getLastAbsoluteX();
                float dy=normalizedY- bean.getLastAbsoluteY();
                dx*=0.01f*prefConfig.touchSensitivityX;//灵敏度
                dy*=0.01f*prefConfig.touchSensitivityY;
                normalizedX= bean.getLastRelativelyX() +dx;
                normalizedY= bean.getLastRelativelyY() +dy;
            }
            if(prefConfig.touchSensitivityRotationAuto){
                if(normalizedX>= streamContainer.getWidth()){
                    normalizedX= streamContainer.getWidth()/2.0f;
                }
                if(normalizedY>= streamContainer.getHeight()){
                    normalizedY= streamContainer.getHeight()/2.0f;
                }
            }
            bean.setLastAbsoluteX(event.getX(pointerIndex));
            bean.setLastAbsoluteY(event.getY(pointerIndex));
            bean.setLastRelativelyX(normalizedX);
            bean.setLastRelativelyY(normalizedY);
            sensitivityMap.put(String.valueOf(event.getPointerId(pointerIndex)),bean);
        }
        //抬起的时候，恢复初始化状态
        if (event.getActionMasked() == MotionEvent.ACTION_UP||event.getActionMasked() == MotionEvent.ACTION_POINTER_UP) {
            sensitivityMap.remove(String.valueOf(event.getPointerId(pointerIndex)));
        }
        normalized[0]=normalizedX;
        normalized[1]=normalizedY;
        return normalized;
    }


    private float[] getStreamViewRelativeNormalizedXY(View view, MotionEvent event, int pointerIndex) {
        float normalizedX = event.getX(pointerIndex);
        float normalizedY = event.getY(pointerIndex);
        //开启自定义修改触控灵敏度 并且 数值不为100
        if(prefConfig.enableTouchSensitivity&&(prefConfig.touchSensitivityX !=100||prefConfig.touchSensitivityY!=100)){
            float[] normalized=getStreamViewRelativeSensitivityXY(event,normalizedX,normalizedY,pointerIndex);
            normalizedX=normalized[0];
            normalizedY=normalized[1];
        }
        // For the containing background view, we must subtract the origin
        // of the StreamView to get video-relative coordinates.
        if (view != streamContainer) {
            float[] normalized = getNormalizedCoordinates(streamContainer, normalizedX, normalizedY);
            normalizedX = normalized[0];
            normalizedY = normalized[1];
        }

        normalizedX = Math.max(normalizedX, 0.0f);
        normalizedY = Math.max(normalizedY, 0.0f);

        normalizedX = Math.min(normalizedX, streamContainer.getWidth());
        normalizedY = Math.min(normalizedY, streamContainer.getHeight());

        normalizedX /= streamContainer.getWidth();
        normalizedY /= streamContainer.getHeight();

        return new float[] { normalizedX, normalizedY };
    }

    private float[] getNormalizedCoordinates(View streamView, float rawX, float rawY) {
        float scaleX = streamView.getScaleX();
        float scaleY = streamView.getScaleY();

        float normalizedX = (rawX - streamView.getX()) / scaleX;
        float normalizedY = (rawY - streamView.getY()) / scaleY;

        return new float[] { normalizedX, normalizedY };
    }

    private static float normalizeValueInRange(float value, InputDevice.MotionRange range) {
        return (value - range.getMin()) / range.getRange();
    }

    private static float getPressureOrDistance(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                // Hover events report distance
                if (dev != null) {
                    InputDevice.MotionRange distanceRange = dev.getMotionRange(MotionEvent.AXIS_DISTANCE, event.getSource());
                    if (distanceRange != null) {
                        return normalizeValueInRange(event.getAxisValue(MotionEvent.AXIS_DISTANCE, pointerIndex), distanceRange);
                    }
                }
                return 0.0f;

            default:
                // Other events report pressure
                return event.getPressure(pointerIndex);
        }
    }

    private static short getRotationDegrees(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) != null) {
                short rotationDegrees = (short) Math.toDegrees(event.getOrientation(pointerIndex));
                if (rotationDegrees < 0) {
                    rotationDegrees += 360;
                }
                return rotationDegrees;
            }
        }
        return MoonBridge.LI_ROT_UNKNOWN;
    }

    private static float[] polarToCartesian(float r, float theta) {
        return new float[] { (float)(r * Math.cos(theta)), (float)(r * Math.sin(theta)) };
    }

    private static float cartesianToR(float[] point) {
        return (float)Math.sqrt(Math.pow(point[0], 2) + Math.pow(point[1], 2));
    }

    private float[] getStreamViewNormalizedContactArea(MotionEvent event, int pointerIndex) {
        float orientation;

        // If the orientation is unknown, we'll just assume it's at a 45 degree angle and scale it by
        // X and Y scaling factors evenly.
        if (event.getDevice() == null || event.getDevice().getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) == null) {
            orientation = (float)(Math.PI / 4);
        }
        else {
            orientation = event.getOrientation(pointerIndex);
        }

        float contactAreaMajor, contactAreaMinor;
        switch (event.getActionMasked()) {
            // Hover events report the tool size
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                contactAreaMajor = event.getToolMajor(pointerIndex);
                contactAreaMinor = event.getToolMinor(pointerIndex);
                break;

            // Other events report contact area
            default:
                contactAreaMajor = event.getTouchMajor(pointerIndex);
                contactAreaMinor = event.getTouchMinor(pointerIndex);
                break;
        }

        // The contact area major axis is parallel to the orientation, so we simply convert
        // polar to cartesian coordinates using the orientation as theta.
        float[] contactAreaMajorCartesian = polarToCartesian(contactAreaMajor, orientation);

        // The contact area minor axis is perpendicular to the contact area major axis (and thus
        // the orientation), so rotate the orientation angle by 90 degrees.
        float[] contactAreaMinorCartesian = polarToCartesian(contactAreaMinor, (float)(orientation + (Math.PI / 2)));

        // Normalize the contact area to the stream view size
        contactAreaMajorCartesian[0] = Math.min(Math.abs(contactAreaMajorCartesian[0]), streamContainer.getWidth()) / streamContainer.getWidth();
        contactAreaMinorCartesian[0] = Math.min(Math.abs(contactAreaMinorCartesian[0]), streamContainer.getWidth()) / streamContainer.getWidth();
        contactAreaMajorCartesian[1] = Math.min(Math.abs(contactAreaMajorCartesian[1]), streamContainer.getHeight()) / streamContainer.getHeight();
        contactAreaMinorCartesian[1] = Math.min(Math.abs(contactAreaMinorCartesian[1]), streamContainer.getHeight()) / streamContainer.getHeight();

        // Convert the normalized values back into polar coordinates
        return new float[] { cartesianToR(contactAreaMajorCartesian), cartesianToR(contactAreaMinorCartesian) };
    }

    private boolean sendPenEventForPointer(View view, MotionEvent event, byte eventType, byte toolType, int pointerIndex) {
        byte penButtons = 0;
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_PRIMARY;
        }
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_SECONDARY;
        }

        byte tiltDegrees = MoonBridge.LI_TILT_UNKNOWN;
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_TILT, event.getSource()) != null) {
                tiltDegrees = (byte)Math.toDegrees(event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex));
            }
        }

        float[] normalizedCoords = getStreamViewRelativeNormalizedXY(view, event, pointerIndex);
        float[] normalizedContactArea = getStreamViewNormalizedContactArea(event, pointerIndex);
        return conn.sendPenEvent(eventType, toolType, penButtons,
                normalizedCoords[0], normalizedCoords[1],
                getPressureOrDistance(event, pointerIndex),
                normalizedContactArea[0], normalizedContactArea[1],
                getRotationDegrees(event, pointerIndex), tiltDegrees) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private static byte convertToolTypeToStylusToolType(MotionEvent event, int pointerIndex) {
        switch (event.getToolType(pointerIndex)) {
            case MotionEvent.TOOL_TYPE_ERASER:
                return MoonBridge.LI_TOOL_TYPE_ERASER;
            case MotionEvent.TOOL_TYPE_STYLUS:
                return MoonBridge.LI_TOOL_TYPE_PEN;
            default:
                return MoonBridge.LI_TOOL_TYPE_UNKNOWN;
        }
    }

    private boolean trySendPenEvent(View view, MotionEvent event) {
        byte eventType = getLiTouchTypeFromEvent(event);
        if (eventType < 0) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            boolean handledStylusEvent = false;
            for (int i = 0; i < event.getPointerCount(); i++) {
                byte toolType = convertToolTypeToStylusToolType(event, i);
                if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                    // Not a stylus pointer, so skip it
                    continue;
                }
                else {
                    // This pointer is a stylus, so we'll report that we handled this event
                    handledStylusEvent = true;
                }

                if (!sendPenEventForPointer(view, event, eventType, toolType, i)) {
                    // Pen events aren't supported by the host
                    return false;
                }
            }
            return handledStylusEvent;
        }
        else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            return conn.sendPenEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, MoonBridge.LI_TOOL_TYPE_UNKNOWN, (byte)0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN, MoonBridge.LI_TILT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        else {
            // Up, Down, and Hover events are specific to the action index
            byte toolType = convertToolTypeToStylusToolType(event, event.getActionIndex());
            if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                // Not a stylus event
                return false;
            }
            return sendPenEventForPointer(view, event, eventType, toolType, event.getActionIndex());
        }
    }

    private boolean sendTouchEventForPointer(View view, MotionEvent event, byte eventType, int pointerIndex) {
        float[] normalizedCoords = getStreamViewRelativeNormalizedXY(view, event, pointerIndex);
        float[] normalizedContactArea = getStreamViewNormalizedContactArea(event, pointerIndex);
        return conn.sendTouchEvent(eventType, event.getPointerId(pointerIndex),
                normalizedCoords[0], normalizedCoords[1],
                getPressureOrDistance(event, pointerIndex),
                normalizedContactArea[0], normalizedContactArea[1],
                getRotationDegrees(event, pointerIndex)) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private boolean trySendTouchEvent(View view, MotionEvent event) {
        byte eventType = getLiTouchTypeFromEvent(event);
        if (eventType < 0) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            for (int i = 0; i < event.getPointerCount(); i++) {
                if (!sendTouchEventForPointer(view, event, eventType, i)) {
                    return false;
                }
            }
            return true;
        }
        else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            return conn.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        else {
            // Up, Down, and Hover events are specific to the action index
            return sendTouchEventForPointer(view, event, eventType, event.getActionIndex());
        }
    }

    // Returns true if the event was consumed
    // NB: View is only present if called from a view callback
    public boolean handleMotionEvent(View view, MotionEvent event) {
        // Pass through mouse/touch/joystick input if we're not grabbing
        if (!grabbedInput) {
            return false;
        }

        int deviceId = event.getDeviceId();
        if (prefConfig.ignoreSynthEvents && deviceId <= 0) {
            return false;
        }

        int eventSource = event.getSource();
        int deviceSources = event.getDevice() != null ? event.getDevice().getSources() : 0;
        if ((eventSource & InputDevice.SOURCE_CLASS_JOYSTICK) != 0) {
            if (controllerHandler.handleMotionEvent(event)) {
                return true;
            }
        }
        else if ((deviceSources & InputDevice.SOURCE_CLASS_JOYSTICK) != 0 && controllerHandler.tryHandleTouchpadEvent(event)) {
            return true;
        }
        else if ((eventSource & InputDevice.SOURCE_CLASS_POINTER) != 0 ||
                (eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE)
        {
            boolean hasActionButton = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || (event.getActionButton() != 0);
            // This case is for mice and non-finger touch devices
            if (
                    eventSource == InputDevice.SOURCE_MOUSE ||
                            ((eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 && hasActionButton) || // SOURCE_TOUCHPAD
                            (eventSource == InputDevice.SOURCE_MOUSE_RELATIVE ||
                                    (event.getPointerCount() >= 1 &&
                                            (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE ||
                                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
                                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER)) ||
                                    eventSource == 12290) // 12290 = Samsung DeX mode desktop mouse
            ) {
                int buttonState = event.getButtonState();
                int changedButtons = buttonState ^ lastButtonState;

                // Two finger click
                if ((eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 &&
                        event.getPointerCount() == 2 &&
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && event.getActionButton() == MotionEvent.BUTTON_PRIMARY)) {
                    if (event.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS) {
                        buttonState |= MotionEvent.BUTTON_SECONDARY;
                    }
                    else if (event.getActionMasked() == MotionEvent.ACTION_BUTTON_RELEASE) {
                        buttonState &= ~MotionEvent.BUTTON_SECONDARY;
                    }
                    // We may not pressing the primary button down from a previous event,
                    // so be sure to clear that bit out the button state.
                    buttonState &= ~MotionEvent.BUTTON_PRIMARY;
                    buttonState |= (lastButtonState & MotionEvent.BUTTON_PRIMARY);

                    changedButtons = buttonState ^ lastButtonState;
                }

                // A finger on a mouse-class device is a touchpad that is not captured. The touchpad
                // of Samsung keyboard covers is never captured on its own because it looks like a
                // touchscreen until it is captured (source 12290 = SOURCE_TOUCHSCREEN | SOURCE_MOUSE).
                // This leaves it without scrolling and lets the tablet's own gestures win. Request the
                // capture now so subsequent events arrive as SOURCE_TOUCHPAD.
                int pointerToolType = event.getToolType(0);
                if ((eventSource == InputDevice.SOURCE_MOUSE && pointerToolType == MotionEvent.TOOL_TYPE_FINGER) ||
                        (eventSource == 12290 && pointerToolType != MotionEvent.TOOL_TYPE_STYLUS &&
                                pointerToolType != MotionEvent.TOOL_TYPE_ERASER)) {
                    inputCaptureProvider.onUncapturedTouchpadInput(event);
                }

                // Ignore mouse input if we're not capturing from our input source
                if (!inputCaptureProvider.isCapturingActive()) {
                    // We return true here because otherwise the events may end up causing
                    // Android to synthesize d-pad events.
                    return true;
                }

                // Always update the position before sending any button events. If we're
                // dealing with a stylus without hover support, our position might be
                // significantly different than before.
                if (inputCaptureProvider.eventHasRelativeMouseAxes(event)) {
                    // Send the deltas straight from the motion event
                    short deltaX = (short)inputCaptureProvider.getRelativeAxisX(event);
                    short deltaY = (short)inputCaptureProvider.getRelativeAxisY(event);

                    if (deltaX != 0 || deltaY != 0) {
                        if (prefConfig.absoluteMouseMode) {
                            // NB: view may be null, but we can unconditionally use streamView because we don't need to adjust
                            // relative axis deltas for the position of the streamView within the parent's coordinate system.
                            conn.sendMouseMoveAsMousePosition(deltaX, deltaY, (short) streamContainer.getWidth(), (short) streamContainer.getHeight());
                        }
                        else {
                            conn.sendMouseMove(deltaX, deltaY);
                        }
                    }
                }
                else if ((eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0) {
                    // If this input device is not associated with the view itself (like a trackpad),
                    // we'll convert the device-specific coordinates to use to send the cursor position.
                    // This really isn't ideal but it's probably better than nothing.
                    //
                    // Trackpad on newer versions of Android (Oreo and later) should be caught by the
                    // relative axes case above. If we get here, we're on an older version that doesn't
                    // support pointer capture.
                    InputDevice device = event.getDevice();
                    if (device != null) {
                        InputDevice.MotionRange xRange = device.getMotionRange(MotionEvent.AXIS_X, eventSource);
                        InputDevice.MotionRange yRange = device.getMotionRange(MotionEvent.AXIS_Y, eventSource);

                        // All touchpads coordinate planes should start at (0, 0)
                        if (xRange != null && yRange != null && xRange.getMin() == 0 && yRange.getMin() == 0) {
                            int xMax = (int)xRange.getMax();
                            int yMax = (int)yRange.getMax();

                            // Touchpads must be smaller than (65535, 65535)
                            if (xMax <= Short.MAX_VALUE && yMax <= Short.MAX_VALUE) {
                                conn.sendMousePosition((short)event.getX(), (short)event.getY(),
                                        (short)xMax, (short)yMax);
                            }
                        }
                    }
                }
                else if (view != null && trySendPenEvent(view, event)) {
                    // If our host supports pen events, send it directly
                    return true;
                }
                else if (view != null) {
                    if (event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER) {
                        // Handle trackpad two finger swipes when pointer is not captured by synthesizing a trackpad movement
                        // Android emulates trackpad  two finger swipes as one finger swipe on the screen
                        int eventAction = event.getActionMasked();
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && event.getClassification() == MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE) {
                            if (!pointerSwiping) {
                                pointerSwiping = true;
                                handleTouchInput(event, trackpadContextMap, false, prefConfig.trackpadSwapAxis, MotionEvent.ACTION_POINTER_DOWN, 1, 2);
                            }
                            return handleTouchInput(event, trackpadContextMap, false, prefConfig.trackpadSwapAxis, MotionEvent.ACTION_MOVE, 1, 2);
                        } else if (pointerSwiping && eventAction == MotionEvent.ACTION_UP) {
                            pointerSwiping = false;
                            synthClickPending = false;
                            handleTouchInput(event, trackpadContextMap, false, prefConfig.trackpadSwapAxis, MotionEvent.ACTION_POINTER_UP, 1, 2);
                            return true;
                        }

                        // Press & Hold / Double-Tap & Hold for Selection or Drag & Drop
                        double positionDelta = Math.sqrt(
                                Math.pow(event.getX() - lastTouchDownX, 2) +
                                        Math.pow(event.getY() - lastTouchDownY, 2)
                        );

                        if (synthClickPending &&
                                event.getEventTime() - synthTouchDownTime >= prefConfig.trackpadDragDropThreshold) {
                            if (positionDelta > 50) {
                                pendingDrag = false;
                            } else if (pendingDrag) {
                                pendingDrag = false;
                                isDragging = true;
                                if (prefConfig.trackpadDragDropVibration) {
                                    Vibrator vibrator = ((Vibrator) getSystemService(Context.VIBRATOR_SERVICE));
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        vibrator.vibrate(VibrationEffect.createOneShot(20, 127));
                                    } else {
                                        vibrator.vibrate(20);
                                    }
                                }
                                conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                                return true;
                            }
                        }

                        switch (eventAction) {
                            case MotionEvent.ACTION_HOVER_MOVE:
                            case MotionEvent.ACTION_MOVE:
                                updateMousePosition(view, event);
                                return true;
                            case MotionEvent.ACTION_HOVER_EXIT:
                            case MotionEvent.ACTION_DOWN:
                                pendingDrag = true;
                                synthClickPending = true;
                                lastTouchDownX = event.getX();
                                lastTouchDownY = event.getY();
                                synthTouchDownTime = event.getEventTime();
                                return true;
                            case MotionEvent.ACTION_HOVER_ENTER:
                            case MotionEvent.ACTION_UP:
                                if (synthClickPending) {
                                    long timeDiff = event.getEventTime() - synthTouchDownTime;

                                    if (eventSource == 12290) {
                                        // Special handle for DeX
                                        // DeX reports button secondary when tapping with two fingers
                                        // So there's no need to distinguish left/right click by time difference
                                        if (timeDiff < 120) {
                                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                                        }
                                    } else {
                                        if (timeDiff < 20) {
                                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                                        } else if (timeDiff < 120) {
                                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                                        }
                                    }
                                    if (isDragging) {
                                        isDragging = false;
                                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                                    }
                                    pendingDrag = false;
                                    synthClickPending = false;
                                }
                                return true;
                            case MotionEvent.ACTION_BUTTON_PRESS:
                            case MotionEvent.ACTION_BUTTON_RELEASE:
                                synthClickPending = false;
                            default:
                                break;
                        }
                    } else {
                        updateMousePosition(view, event);
                    }
                }

                if (event.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                    // Send the vertical scroll packet
                    conn.sendMouseHighResScroll((short)(event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120));
                    conn.sendMouseHighResHScroll((short)(event.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120));
                }

                if ((changedButtons & MotionEvent.BUTTON_PRIMARY) != 0) {
                    if ((buttonState & MotionEvent.BUTTON_PRIMARY) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                    }
                    else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                    }
                }

                // Mouse secondary or stylus primary is right click (stylus down is left click)
                if ((changedButtons & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                    }
                    else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                    }
                }

                // Mouse tertiary or stylus secondary is middle click
                if ((changedButtons & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_MIDDLE);
                    }
                    else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_MIDDLE);
                    }
                }

                if (prefConfig.mouseNavButtons) {
                    if ((changedButtons & MotionEvent.BUTTON_BACK) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_BACK) != 0) {
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_X1);
                        }
                        else {
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X1);
                        }
                    }

                    if ((changedButtons & MotionEvent.BUTTON_FORWARD) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_FORWARD) != 0) {
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_X2);
                        }
                        else {
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X2);
                        }
                    }
                }

                // Handle stylus presses
                if (event.getPointerCount() == 1 && event.getActionIndex() == 0) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = event.getX(0);
                            lastAbsTouchDownY = event.getY(0);

                            // Stylus is left click
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = event.getX(0);
                            lastAbsTouchDownY = event.getY(0);

                            // Eraser is right click
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                        }
                    }
                    else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = event.getX(0);
                            lastAbsTouchUpY = event.getY(0);

                            // Stylus is left click
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = event.getX(0);
                            lastAbsTouchUpY = event.getY(0);

                            // Eraser is right click
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                        }
                    }
                }

                lastButtonState = buttonState;
            }
            // This case is for fingers
            else {
                if (eventSource == InputDevice.SOURCE_TOUCHPAD) {
                    if (quickActionBar != null) {
                        quickActionBar.onStreamTouchAction(event.getActionMasked());
                    }
                    return handleTouchInput(event, trackpadContextMap, false);
                } else {
                    if (quickActionBar != null) {
                        quickActionBar.onStreamTouchAction(event.getActionMasked());
                    }
                    boolean localPinch = prefConfig.enableMultiTouchGestures
                            && (gestureDispatcher == null || (!gestureDispatcher.ownsSwipes(3)
                            && !gestureDispatcher.handlesHold(3)));
                    if (!cancellingGestureTouch && streamPinch != null && streamPinch.ownsTouch()
                            && streamPinch.onTouch(event, localPinch, false)) {
                        return true;
                    }
                    // Multi-finger gestures come first, so they work in every touch mode, including pan and zoom and on-screen control editing
                    // One switch on the Settings row turns them all off, which hands every touch to the touch mode
                    if (!cancellingGestureTouch && gestureDispatcher != null && prefConfig.enableMultiTouchGestures) {
                        gestureTouchView = view;
                        if (gestureDispatcher.onTouchEvent(event)) {
                            return true;
                        }
                    }

                    if (virtualController != null &&
                            (virtualController.getControllerMode() == VirtualController.ControllerMode.MoveButtons ||
                                    virtualController.getControllerMode() == VirtualController.ControllerMode.ResizeButtons)) {
                        // Ignore presses when the virtual controller is being configured
                        return true;
                    }

                    if (isPanZoomMode) {
                        MotionEvent viewportEvent = MotionEvent.obtain(event);
                        viewportEvent.offsetLocation(-streamContainer.getX(), -streamContainer.getY());
                        panZoomHandler.handleTouchEvent(viewportEvent);
                        viewportEvent.recycle();
                        return true;
                    }

                    if (!cancellingGestureTouch && streamPinch != null && connected
                            && streamPinch.onTouch(event, localPinch,
                            prefConfig.touchscreenTrackpad && touchContextMap[0] != null)) {
                        return true;
                    }

                    // If touch is disabled or not initialized, we'll try panning the streamView
                    if (touchContextMap[0] == null) {
                        return true;
                    }

                    if (prefConfig.enableMultiTouchScreen && !prefConfig.touchscreenTrackpad && trySendTouchEvent(view, event)) {
                        // If this host supports touch events and absolute touch is enabled,
                        // send it directly as a touch event.
                        return true;
                    }

                    return handleTouchInput(event, touchContextMap, true);
                }
            }

            // Handled a known source
            return true;
        }

        // Unknown class
        return false;
    }

    private boolean handleTouchInput(MotionEvent event, TouchContext[] inputContextMap, boolean isTouchScreen) {
        // Actual invert logic is handled within the touch context
        return handleTouchInput(event, inputContextMap, isTouchScreen, false, event.getActionMasked(), event.getActionIndex(), event.getPointerCount());
    }

    private boolean handleTouchInput(MotionEvent event, TouchContext[] inputContextMap, boolean isTouchScreen, boolean invertAxis, int eventAction, int actionIndex, int pointerCount) {
        TouchContext context = getTouchContext(actionIndex, inputContextMap);
        if (context == null) {
            return false;
        }

        int actualActionIndex = event.getActionIndex();
        int actualPointerCount = event.getPointerCount();

        boolean shouldDuplicateMovement = actualPointerCount < pointerCount;

        if (eventAction == MotionEvent.ACTION_MOVE) {
            // ACTION_MOVE is special because it always has actionIndex == 0
            // We'll call the move handlers for all indexes manually

            // First process the historical events
            for (int i = 0; i < event.getHistorySize(); i++) {
                for (TouchContext aTouchContextMap : inputContextMap) {
                    if (aTouchContextMap.getActionIndex() < pointerCount)
                    {
                        int aActionIndex = shouldDuplicateMovement ? 0 : aTouchContextMap.getActionIndex();
                        int historicalX = (int)event.getHistoricalX(aActionIndex, i);
                        int historicalY = (int)event.getHistoricalY(aActionIndex, i);
                        if (isTouchScreen) {
                            float[] normalizedCoords = getNormalizedCoordinates(streamContainer, historicalX, historicalY);
                            historicalX = (int)normalizedCoords[0];
                            historicalY = (int)normalizedCoords[1];
                        }

                        // Invert axis again since synthetic events are not inverted
                        // Invert twice could correct the direction
                        // Blame Android for this problem
                        // some devices report inverted axis when trackpad pointer is captured
                        // but not when they're simulated as swipes on the screen
                        if (invertAxis) {
                            aTouchContextMap.touchMoveEvent(
                                    historicalY,
                                    historicalX,
                                    event.getHistoricalEventTime(i)
                            );
                        } else {
                            aTouchContextMap.touchMoveEvent(
                                    historicalX,
                                    historicalY,
                                    event.getHistoricalEventTime(i)
                            );
                        }
                    }
                }
            }

            // Now process the current values
            for (TouchContext aTouchContextMap : inputContextMap) {
                if (aTouchContextMap.getActionIndex() < pointerCount)
                {
                    int aActionIndex = shouldDuplicateMovement ? 0 : aTouchContextMap.getActionIndex();
                    int currentX = (int)event.getX(aActionIndex);
                    int currentY = (int)event.getY(aActionIndex);
                    if (isTouchScreen) {
                        float[] normalizedCoords = getNormalizedCoordinates(streamContainer, currentX, currentY);
                        currentX = (int)normalizedCoords[0];
                        currentY = (int)normalizedCoords[1];
                    }

                    // Invert axis again since synthetic events are not inverted
                    if (invertAxis) {
                        aTouchContextMap.touchMoveEvent(
                                currentY,
                                currentX,
                                event.getEventTime()
                        );
                    } else {
                        aTouchContextMap.touchMoveEvent(
                                currentX,
                                currentY,
                                event.getEventTime());
                    }
                }
            }

            return true;
        }

        int eventX = (int)event.getX(actualActionIndex);
        int eventY = (int)event.getY(actualActionIndex);

        // Handle view scaling
        if (isTouchScreen) {
            float[] normalizedCoords = getNormalizedCoordinates(streamContainer, eventX, eventY);
            eventX = (int)normalizedCoords[0];
            eventY = (int)normalizedCoords[1];
        }

        switch (eventAction)
        {
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_DOWN:
                for (TouchContext touchContext : inputContextMap) {
                    touchContext.setPointerCount(pointerCount);
                }
                context.touchDownEvent(eventX, eventY, event.getEventTime(), true);
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    context.cancelTouch();
                }
                else {
                    context.touchUpEvent(eventX, eventY, event.getEventTime());
                }

                for (TouchContext touchContext : inputContextMap) {
                    touchContext.setPointerCount(pointerCount - 1);
                }
                if (actionIndex == 0 && pointerCount > 1 && !context.isCancelled()) {
                    // The original secondary touch now becomes primary
                    int pointer1X = (int)event.getX(1);
                    int pointer1Y = (int)event.getY(1);
                    if (isTouchScreen) {
                        float[] normalizedCoords = getNormalizedCoordinates(streamContainer, pointer1X, pointer1Y);
                        pointer1X = (int)normalizedCoords[0];
                        pointer1Y = (int)normalizedCoords[1];
                    }
                    context.touchDownEvent(
                            pointer1X,
                            pointer1Y,
                            event.getEventTime(), false);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                for (TouchContext aTouchContext : inputContextMap) {
                    aTouchContext.cancelTouch();
                    aTouchContext.setPointerCount(0);
                }
                break;
            default:
                return false;
        }

        return true;
    }

    private void cancelStaleTouchState(MotionEvent event, View view) {
        MotionEvent cancelEvent = MotionEvent.obtain(event);
        cancelEvent.setAction(MotionEvent.ACTION_CANCEL);
        view.dispatchTouchEvent(cancelEvent);
        cancelEvent.recycle();
        // The contexts are null while touch input is disabled, and a gesture can still claim a touch then
        for (TouchContext aTouchContext : touchContextMap) {
            if (aTouchContext != null) {
                aTouchContext.cancelTouch();
                aTouchContext.setPointerCount(0);
            }
        }
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return handleMotionEvent(null, event) || super.onGenericMotionEvent(event);

    }

    private void updateMousePosition(View touchedView, MotionEvent event) {
        // X and Y are already relative to the provided view object
        float eventX, eventY;
        // For our StreamView itself, we can use the coordinates unmodified.

        if (touchedView == streamContainer) {
            eventX = event.getX(0);
            eventY = event.getY(0);
        } else {
            // For the containing background view, we must subtract the origin
            // of the StreamView to get video-relative coordinates.
            eventX = event.getX(0) - streamContainer.getX();
            eventY = event.getY(0) - streamContainer.getY();
        }

        if (event.getPointerCount() == 1 && event.getActionIndex() == 0 &&
                (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                        event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS))
        {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_HOVER_ENTER:
                case MotionEvent.ACTION_HOVER_EXIT:
                case MotionEvent.ACTION_HOVER_MOVE:
                    if (event.getEventTime() - lastAbsTouchUpTime <= STYLUS_UP_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchUpX, 2) + Math.pow(eventY - lastAbsTouchUpY, 2)) <= STYLUS_UP_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch up and hover or touch down to allow more precise double-clicking
                        return;
                    }
                    break;

                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (event.getEventTime() - lastAbsTouchDownTime <= STYLUS_DOWN_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchDownX, 2) + Math.pow(eventY - lastAbsTouchDownY, 2)) <= STYLUS_DOWN_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch down and move or touch up to allow more precise double-clicking
                        return;
                    }
                    break;
            }
        }

        // We may get values slightly outside our view region on ACTION_HOVER_ENTER and ACTION_HOVER_EXIT.
        // Normalize these to the view size. We can't just drop them because we won't always get an event
        // right at the boundary of the view, so dropping them would result in our cursor never really
        // reaching the sides of the screen.
        eventX = Math.min(Math.max(eventX, 0), streamContainer.getWidth());
        eventY = Math.min(Math.max(eventY, 0), streamContainer.getHeight());

        conn.sendMousePosition((short)eventX, (short)eventY, (short) streamContainer.getWidth(), (short) streamContainer.getHeight());
    }

    @Override
    public boolean onGenericMotion(View view, MotionEvent event) {
        return handleMotionEvent(view, event);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            // Tell the OS not to buffer input events for us
            //
            // NB: This is still needed even when we call the newer requestUnbufferedDispatch()!
            view.requestUnbufferedDispatch(event);
        }

        return handleMotionEvent(view, event);
    }

    @Override
    public void stageStarting(final String stage) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    // During another try the spinner keeps saying why it is still waiting
                    spinner.setMessage(conn.startAttempts().attempt() > 1
                            ? StartMessages.retrying(getResources(), conn.startAttempts())
                            : getResources().getString(R.string.conn_starting) + " " + stage);
                }
            }
        });
    }

    @Override
    public void stageComplete(String stage) {
    }

    // Cancels the key or flow that is running and lets go of its held keys, before an editor changes it
    public void cancelRunningKey() {
        if (flowRunner != null) {
            flowRunner.cancel();
        }
    }

    private void stopConnection() {
        if (streamPinch != null) {
            streamPinch.cancel();
        }
        stopMicrophoneCapture();
        // A key still running would keep typing into a closed stream, and its held keys must be let go
        if (flowRunner != null) {
            flowRunner.cancel();
        }

        // A drop card left on screen would keep counting a wait that is over, under the termination dialog or the automatic reconnect card
        timerHandler.removeCallbacks(networkDropWatchdog);
        unregisterNetworkSwitchCallback();
        networkWentDownInDrop = false;
        networkBackSinceMs = 0;
        if (networkDropStartMs != 0) {
            networkDropStartMs = 0;
            if (networkCard != null && networkCard.mode() == NetworkStatusCard.Mode.WAITING_STREAM) {
                networkCard.hideNow();
            }
        }
        if (connecting || connected) {
            connecting = connected = false;
            updateShizukuCapture();
            updatePipAutoEnter();

            controllerHandler.stop();

            // Update GameManager state to indicate we're no longer in game
            UiHelper.notifyStreamEnded(this);

            // Stop may take a few hundred ms to do some network I/O to tell
            // the server we're going away and clean up. Let it run in a separate
            // thread to keep things smooth for the UI. Inside moonlight-common,
            // we prevent another thread from starting a connection before and
            // during the process of stopping this one.
            new Thread() {
                public void run() {
                    conn.stop();
                    if (httpConn != null && quitOnStop) {
                        try {
                            sleep(1000);
                            httpConn.quitApp();
                            Game.this.runOnUiThread(() -> Toast.makeText(Game.this, Game.this.getResources().getString(R.string.applist_quit_success) + " " + appName, Toast.LENGTH_LONG).show());
                        } catch (Exception e) {
                            Game.this.runOnUiThread(() -> Toast.makeText(Game.this, e.getMessage(), Toast.LENGTH_LONG).show());
                        }
                    }
                }
            }.start();
        }
    }

    private void stopMicrophoneCapture() {
        if (microphoneCaptureManager != null) {
            microphoneCaptureManager.stop();
        }
    }

    private boolean startMicrophoneCapture() {
        if (!prefConfig.enableMicrophone) {
            return false;
        }

        if (!MicrophoneCaptureManager.hasRecordAudioPermission(this)) {
            LimeLog.info("Skipping microphone capture because RECORD_AUDIO permission is missing");
            displayTransientMessage(getString(R.string.microphone_stream_permission_revoked));
            return false;
        }

        if (!MoonBridge.isMicrophoneStreamActive()) {
            LimeLog.info("Host did not negotiate microphone streaming");
            displayTransientMessage(getString(R.string.microphone_host_not_negotiated));
            return false;
        }

        if (microphoneCaptureManager == null) {
            microphoneCaptureManager = new MicrophoneCaptureManager(this);
        }

        LimeLog.info("Starting microphone streaming on device id " + prefConfig.microphoneDeviceId +
                " (encrypted=" + MoonBridge.isMicrophoneEncryptionEnabled() + ")");

        if (!microphoneCaptureManager.startStreaming(prefConfig.microphoneDeviceId, null)) {
            LimeLog.warning("Unable to start local microphone capture for the current stream");
            displayTransientMessage(getString(R.string.microphone_stream_start_failed));
            return false;
        }
        return true;
    }

    private MicrophoneStateStore getMicrophoneStateStore() {
        if (microphoneStateStore == null) {
            microphoneStateStore = new MicrophoneStateStore(this);
        }
        return microphoneStateStore;
    }

    private String getHostUuid() {
        return getIntent().getStringExtra(EXTRA_PC_UUID);
    }

    // NOTE: The mic stream is negotiated at connect whenever it is enabled, so the host keeps a mic channel open.
    // NOTE: AudioRecord only starts here when the initial state asks for it, so muted streams keep the mic hardware and Opus encoder off.
    // NOTE: The off, on and follow-last-state choice follows the design by @Yundi339 in qiin2333/moonlight-vplus#639.
    private void applyMicrophoneInitialState() {
        if (!prefConfig.enableMicrophone) {
            return;
        }

        if (!MoonBridge.isMicrophoneStreamActive()) {
            LimeLog.info("Host did not negotiate microphone streaming");
            displayTransientMessage(getString(R.string.microphone_host_not_negotiated));
            return;
        }

        boolean lastState = getMicrophoneStateStore().getLastState(getHostUuid());
        if (MicrophoneStateStore.resolveInitialState(prefConfig.microphoneInitialState, lastState)) {
            startMicrophoneCapture();
        }
        else {
            LimeLog.info("Microphone negotiated but left muted (initial state: " + prefConfig.microphoneInitialState + ")");
        }
    }

    public boolean isMicrophoneAvailable() {
        return prefConfig.enableMicrophone && connected && MoonBridge.isMicrophoneStreamActive();
    }

    public boolean isMicrophoneStreaming() {
        return microphoneCaptureManager != null && microphoneCaptureManager.isStreaming();
    }

    public void toggleMicrophoneCapture() {
        if (!isMicrophoneAvailable()) {
            displayTransientMessage(getString(R.string.microphone_host_not_negotiated));
            return;
        }

        if (isMicrophoneStreaming()) {
            stopMicrophoneCapture();
            getMicrophoneStateStore().setLastState(getHostUuid(), false);
            Toast.makeText(this, R.string.microphone_muted, Toast.LENGTH_SHORT).show();
            return;
        }

        if (!MicrophoneCaptureManager.hasRecordAudioPermission(this)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                // Capture resumes in onRequestPermissionsResult once granted
                // requestPermissions bypasses the startActivityForResult override, so the prompt is marked as our own screen here or it would shrink the stream into picture-in-picture
                openingOwnScreen = true;
                requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO},
                        RECORD_AUDIO_PERMISSION_REQUEST);
            }
            else {
                displayTransientMessage(getString(R.string.microphone_stream_permission_revoked));
            }
            return;
        }

        unmuteMicrophone();
    }

    private void unmuteMicrophone() {
        if (startMicrophoneCapture()) {
            getMicrophoneStateStore().setLastState(getHostUuid(), true);
            Toast.makeText(this, R.string.microphone_active, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == PHONE_STATE_PERMISSION_REQUEST) {
            if (callModeWatcher != null) {
                callModeWatcher.startPhoneState(this);
            }
            return;
        }
        if (requestCode != RECORD_AUDIO_PERMISSION_REQUEST) {
            return;
        }

        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (isMicrophoneAvailable()) {
                unmuteMicrophone();
            }
        }
        else {
            Toast.makeText(this, R.string.microphone_permission_denied, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean stageFailed(final String stage, final int portFlags, final int errorCode) {
        // NOTE: A busy PC still accepts the connection on its streaming port. A blocked or closed port does not, and another try would only delay its error.
        final boolean pcIsBusy = !conn.startAttempts().isCancelled()
                && StartAttempts.isHostNotAnswering(stage, errorCode) && conn.isStreamPortOpen();

        // A busy PC is tried again before any error is shown, and the spinner stays up meanwhile
        if (pcIsBusy && conn.startAttempts().requestRetry(stage, errorCode)) {
            LimeLog.warning(stage + " failed: " + errorCode + ", trying again");
            runOnUiThread(() -> {
                if (spinner != null) {
                    spinner.setMessage(StartMessages.retrying(getResources(), conn.startAttempts()));
                }
            });
            return true;
        }

        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portTestResult = pcIsBusy ? MoonBridge.ML_TEST_RESULT_INCONCLUSIVE
                : MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags);

        if (errorCode == 0 && portFlags != 0 && (portTestResult == MoonBridge.ML_TEST_RESULT_INCONCLUSIVE || portTestResult == 0)) {
            spinner.setMessage(getResources().getString(R.string.unlocking_or_starting));
            return true;
        }

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }

                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe(stage + " failed: " + errorCode);

                    // If video initialization failed and the surface is still valid, display extra information for the user
                    Surface currentSurface = streamContainer.getSurface();
                    if (stage.contains("video") && currentSurface != null && currentSurface.isValid()) {
                        Toast.makeText(Game.this, getResources().getText(R.string.video_decoder_init_failed), Toast.LENGTH_LONG).show();
                    }

                    String dialogText = getResources().getString(R.string.conn_error_msg) + " " + stage +" (error "+errorCode+")";

                    switch (errorCode) {
                        case 403: {
                            dialogText += "\n\n" + getResources().getString(R.string.error_msg_permission_denied) + " (" + getResources().getString(R.string.permission_launch_app) + ")";
                            break;
                        }
                        case -408: {
                            dialogText += "\n\n" + getResources().getString(R.string.error_msg_timeout);
                            break;
                        }
                        default: {
                            // do nothing
                        }
                    }

                    if (pcIsBusy) {
                        dialogText = StartMessages.noAnswer(getResources(), conn.startAttempts(), stage, errorCode);
                    }
                    else if (portFlags != 0) {
                        dialogText += "\n\n" + getResources().getString(R.string.check_ports_msg) + "\n" +
                                MoonBridge.stringifyPortFlags(portFlags, "\n");
                    }

                    if (portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0)  {
                        dialogText += "\n\n" + getResources().getString(R.string.nettest_text_blocked);
                    }

                    // Another try cannot fix a permission the PC refuses
                    if (errorCode == 403) {
                        Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_error_title), dialogText, true);
                    }
                    else {
                        Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_error_title), dialogText,
                                Game.this::finish, getString(R.string.conn_error_retry), Game.this::retryStart);
                    }
                    finishSecondScreen();
                }
            }
        });

        return false;
    }

    // NOTE: Starts the same stream again with the same launch data. Finishing first makes the singleTask mode create a new screen instead of handing the intent to this one.
    private void retryStart() {
        Intent again = new Intent(getIntent());
        finish();
        startActivity(again);
    }

    private void finishSecondScreen() {
        // Otherwise screen stays connected but not working with no way of quitting it
        if (prefConfig.enableFullExDisplay) {
            Handler h = new Handler();
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    finish();
                }
            }, 2000);
        }
    }

    // The dialog for a stream that ended on its own, with a Reconnect button when a stream was running
    private void showConnectionTerminatedDialog(final int errorCode, final int portTestResult, final int portFlags, final boolean wasStreaming) {
                String message;

                if (portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0) {
                    // If we got a blocked result, that supersedes any other error message
                    message = getResources().getString(R.string.nettest_text_blocked);
                }
                else {
                    switch (errorCode) {
                        case MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC:
                            message = getResources().getString(R.string.no_video_received_error);
                            break;

                        case MoonBridge.ML_ERROR_NO_VIDEO_FRAME:
                            message = getResources().getString(R.string.no_frame_received_error);
                            break;

                        case MoonBridge.ML_ERROR_UNEXPECTED_EARLY_TERMINATION:
                        case MoonBridge.ML_ERROR_PROTECTED_CONTENT:
                            message = getResources().getString(R.string.early_termination_error);
                            break;

                        case MoonBridge.ML_ERROR_FRAME_CONVERSION:
                            message = getResources().getString(R.string.frame_conversion_error);
                            break;

                        default:
                            String errorCodeString;
                            // We'll assume large errors are hex values
                            if (Math.abs(errorCode) > 1000) {
                                errorCodeString = Integer.toHexString(errorCode);
                            }
                            else {
                                errorCodeString = Integer.toString(errorCode);
                            }
                            message = getResources().getString(R.string.conn_terminated_msg) + "\n\n" +
                                    getResources().getString(R.string.error_code_prefix) + " " + errorCodeString;
                            break;
                    }
                }

                if (portFlags != 0) {
                    message += "\n\n" + getResources().getString(R.string.check_ports_msg) + "\n" +
                            MoonBridge.stringifyPortFlags(portFlags, "\n");
                }

                // A stream that was running can start again from here, without going back to the PC and app lists
                if (wasStreaming) {
                    Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_terminated_title), message,
                            Game.this::finish, getString(R.string.conn_terminated_reconnect), () -> {
                                com.limelight.session.SessionResumer.reconnectLast(Game.this);
                                finish();
                            });
                }
                else {
                    Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_terminated_title),
                            message, true);
                }
            
    }

    @Override
    public void connectionTerminated(final int errorCode) {
        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portFlags = MoonBridge.getPortFlagsFromTerminationErrorCode(errorCode);
        final int portTestResult = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER,443, portFlags);

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // Let the display go to sleep now
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Stop processing controller input
                controllerHandler.stop();
                timerHandler.removeCallbacksAndMessages(null);

                // Ungrab input
                setInputGrabState(false);

                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe("Connection terminated: " + errorCode);
                    // Reconnect is offered only when a stream was running, not when the first connection failed
                    final boolean wasStreaming = connected;
                    final boolean dropSeen = networkDropSeen || networkDropStartMs != 0;
                    stopConnection();

                    // A drop that outlasted the grace period waits for the network and starts the stream again by itself, anything else shows the dialog
                    boolean autoResume = ResumePlan.shouldAutoResume(prefConfig.autoResumeNetwork, wasStreaming, errorCode, dropSeen, isNetworkUp());
                    if (autoResume) {
                        endedErrorCode = errorCode;
                        endedPortFlags = portFlags;
                        endedPortTestResult = portTestResult;
                        startAutoResume();
                    }
                    else if (errorCode != MoonBridge.ML_ERROR_GRACEFUL_TERMINATION) {
                        showConnectionTerminatedDialog(errorCode, portTestResult, portFlags, wasStreaming);
                    }
                    else {
                        finish();
                    }
                }
            }
        });
    }

    // One watchdog tick on the UI thread: show the drop card after 1.5 s of silence, count the seconds, and hide it when the host answers
    private void checkNetworkDrop() {
        // The native control stream is destroyed when the connection stops, and asking it for the silence then aborts the app
        if (!connected) {
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (restartForQualityWhenUnmetered(now)) {
            return;
        }
        int silenceMs = MoonBridge.getControlStreamSilenceMs();

        if (silenceMs >= NETWORK_DROP_SHOW_MS) {
            if (networkDropStartMs == 0) {
                networkDropStartMs = now - silenceMs;
                networkDropSeen = true;
                LimeLog.info(NETWORK_DROP_TAG + ": silence start silenceMs=" + silenceMs);
            }
            if (!isHidingOverlays) {
                networkCard.showWaitingStream((int) ((now - networkDropStartMs) / 1000));
            }
            restartEarlyWhenNetworkIsBack(silenceMs, now);
        }
        else if (silenceMs >= 0 && networkDropStartMs != 0) {
            LimeLog.info(NETWORK_DROP_TAG + ": held elapsed=" + (now - networkDropStartMs));
            networkDropStartMs = 0;
            networkWentDownInDrop = false;
            networkBackSinceMs = 0;
            networkCard.hide();
        }
    }

    // NOTE: The host stays silent after the network returns when the old connection cannot recover, for example after a new Wi-Fi address.
    // NOTE: Waiting out the whole grace period then only delays the new start, so the stream is started again as soon as the network has been back for a moment.
    private void restartEarlyWhenNetworkIsBack(int silenceMs, long now) {
        boolean up = isNetworkUp();
        if (!up) {
            networkWentDownInDrop = true;
            networkBackSinceMs = 0;
        }
        else if (networkWentDownInDrop && networkBackSinceMs == 0) {
            networkBackSinceMs = now;
        }
        long backMs = networkBackSinceMs == 0 ? 0 : now - networkBackSinceMs;
        if (!connected || displayedFailureDialog
                || !ResumePlan.shouldRestartEarly(prefConfig.autoResumeNetwork, up, networkWentDownInDrop, backMs, silenceMs)) {
            return;
        }
        LimeLog.info(NETWORK_DROP_TAG + ": restarting early, network back for " + backMs + " ms and the host silent for " + silenceMs + " ms");
        restartForResume();
    }

    // NOTE: A stream that started on mobile data keeps the low metered bitrate, so when Wi-Fi has been back for a few seconds it is started again at the normal bitrate.
    private boolean restartForQualityWhenUnmetered(long now) {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        boolean up = isNetworkUp();
        boolean metered = manager == null || manager.isActiveNetworkMetered();
        if (up && !metered) {
            if (unmeteredSinceMs == 0) {
                unmeteredSinceMs = now;
                qualityHostReachable = false;
                qualityProbeNotBeforeMs = 0;
            }
        }
        else {
            unmeteredSinceMs = 0;
            qualityHostReachable = false;
        }
        long unmeteredFor = unmeteredSinceMs == 0 ? 0 : now - unmeteredSinceMs;
        boolean bitratesDiffer = prefConfig.meteredBitrate != prefConfig.bitrate;
        boolean wanted = connected && !displayedFailureDialog && prefConfig.autoResumeNetwork && streamStartedMetered && bitratesDiffer;
        if (wanted && unmeteredSinceMs != 0 && !qualityHostReachable && !qualityProbeRunning && now >= qualityProbeNotBeforeMs) {
            probeHostForQuality(now);
        }
        if (!wanted
                || !ResumePlan.shouldRestartForQuality(prefConfig.autoResumeNetwork, streamStartedMetered, bitratesDiffer, up, metered,
                qualityHostReachable, unmeteredFor, now - streamStartedAtMs)) {
            return false;
        }
        LimeLog.info(NETWORK_DROP_TAG + ": restarting for quality, started on a metered network and an unmetered one has been up for " + unmeteredFor + " ms");
        restartForResume();
        return true;
    }

    // NOTE: Checks on a background thread that the PC answers over the new network. A failed check is tried again a second later.
    private void probeHostForQuality(long now) {
        qualityProbeRunning = true;
        final String uuid = getIntent().getStringExtra(EXTRA_PC_UUID);
        new Thread(() -> {
            boolean ok = com.limelight.session.HostProbe.reachable(this, host, port, uuid, 800, 600);
            timerHandler.post(() -> {
                qualityProbeRunning = false;
                qualityHostReachable = ok && unmeteredSinceMs != 0;
                qualityProbeNotBeforeMs = android.os.SystemClock.elapsedRealtime() + 1000;
            });
        }, "QualityProbe").start();
    }

    // Stops the connection from inside a watchdog tick and hands over to the automatic resume, which starts the same stream again
    private void restartForResume() {
        displayedFailureDialog = true;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        controllerHandler.stop();
        timerHandler.removeCallbacksAndMessages(null);
        setInputGrabState(false);
        stopConnection();
        endedErrorCode = MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC;
        endedPortFlags = 0;
        endedPortTestResult = MoonBridge.ML_TEST_RESULT_INCONCLUSIVE;
        startAutoResume();
    }

    // NOTE: The default network callback tells at once when the device moves to another network, which the 10 second silence rule would only notice late.
    // NOTE: The first callback after registering names the network the stream runs on, and a later different one starts a check after a short delay.
    private void registerNetworkSwitchCallback() {
        unregisterNetworkSwitchCallback();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !prefConfig.autoResumeNetwork) {
            return;
        }
        ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return;
        }
        streamNetworkId = 0;
        pendingSwitchNetworkId = 0;
        defaultNetworkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(android.net.Network network) {
                final int id = network.hashCode();
                timerHandler.post(() -> onDefaultNetworkAvailable(id));
            }
        };
        try {
            // NOTE: With a VPN such as Tailscale active, the default network of this app is the VPN, whose id stays the same when Wi-Fi gives way to mobile data.
            // NOTE: On Android 12 and later the best matching network without a VPN is watched instead, which follows the physical network the stream really uses.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                android.net.NetworkRequest physical = new android.net.NetworkRequest.Builder()
                        .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                        .build();
                manager.registerBestMatchingNetworkCallback(physical, defaultNetworkCallback, timerHandler);
            }
            else {
                manager.registerDefaultNetworkCallback(defaultNetworkCallback);
            }
        }
        catch (RuntimeException e) {
            // The silence rules alone still catch a dead stream, only later
            LimeLog.warning(NETWORK_DROP_TAG + ": no default network callback: " + e.getMessage());
            defaultNetworkCallback = null;
        }
    }

    private void unregisterNetworkSwitchCallback() {
        timerHandler.removeCallbacks(networkSwitchCheck);
        if (defaultNetworkCallback == null) {
            return;
        }
        ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        try {
            if (manager != null) {
                manager.unregisterNetworkCallback(defaultNetworkCallback);
            }
        }
        catch (RuntimeException e) {
            // Already gone
        }
        defaultNetworkCallback = null;
    }

    private void onDefaultNetworkAvailable(int id) {
        if (!connected || displayedFailureDialog) {
            return;
        }
        if (streamNetworkId == 0) {
            streamNetworkId = id;
            return;
        }
        if (id == streamNetworkId) {
            return;
        }
        LimeLog.info(NETWORK_DROP_TAG + ": default network changed from " + streamNetworkId + " to " + id);
        pendingSwitchNetworkId = id;
        timerHandler.removeCallbacks(networkSwitchCheck);
        timerHandler.postDelayed(networkSwitchCheck, ResumePlan.SWITCH_CHECK_DELAY_MS);
    }

    private void checkNetworkSwitch() {
        if (!connected || displayedFailureDialog || pendingSwitchNetworkId == 0) {
            return;
        }
        int silenceMs = MoonBridge.getControlStreamSilenceMs();
        if (ResumePlan.shouldRestartAfterNetworkSwitch(prefConfig.autoResumeNetwork, isNetworkUp(), streamNetworkId, pendingSwitchNetworkId, silenceMs)) {
            LimeLog.info(NETWORK_DROP_TAG + ": restarting after a network switch, host silent for " + silenceMs + " ms");
            restartForResume();
            return;
        }
        // The stream carried on over the new network, so that network is now the one it runs on
        streamNetworkId = pendingSwitchNetworkId;
        pendingSwitchNetworkId = 0;
    }

    private boolean isNetworkUp() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        android.net.NetworkInfo info = manager != null ? manager.getActiveNetworkInfo() : null;
        return info != null && info.isConnected();
    }

    // NOTE: The stream ended after a drop, so the screen stays and the card waits for the network, checks that the PC answers, and starts the same stream again.
    // NOTE: The screen is kept awake while waiting, and a wait that runs out falls back to the normal dialog with its Reconnect button.
    private void startAutoResume() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        networkCard.showWaitingNetwork(0);
        if (networkResumer != null) {
            networkResumer.stop();
        }
        networkResumer = new NetworkResumer(this, host, port, getIntent().getStringExtra(EXTRA_PC_UUID), new NetworkResumer.Listener() {
            @Override
            public void onWaitingForNetwork(long waitedMs) {
                networkCard.showWaitingNetwork((int) (waitedMs / 1000));
            }

            @Override
            public void onReachingHost(int check) {
                networkCard.showReachingHost(pcName);
            }

            @Override
            public void onHostReachable() {
                networkCard.showStarting();
                launchResumeWhenVisible = true;
                launchResumeIfVisible();
            }

            @Override
            public void onGiveUp() {
                networkResumer = null;
                networkCard.hideNow();
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                showConnectionTerminatedDialog(endedErrorCode, endedPortTestResult, endedPortFlags, true);
            }
        });
        networkResumer.start();
    }

    // Starting an activity is only allowed while this one is on screen, so a stream that became reachable in the background starts when the screen returns
    private void launchResumeIfVisible() {
        if (!launchResumeWhenVisible || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            return;
        }
        launchResumeWhenVisible = false;
        com.limelight.session.SessionResumer.reconnectLast(this);
        finish();
    }

    private void cancelAutoResume() {
        if (networkResumer != null) {
            networkResumer.stop();
            networkResumer = null;
        }
        launchResumeWhenVisible = false;
        networkCard.hideNow();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        finish();
    }

    private void reconnectNowFromCard() {
        if (networkResumer != null) {
            networkResumer.checkNow();
        }
    }

    // NOTE: The status label fades in and out over half a second instead of switching at once. textAfterHide is the text the label takes after a fade out, null keeps the text.
    private void fadeStatusLabel(boolean show, final CharSequence textAfterHide) {
        final View label = notificationOverlayView;
        if (show == statusLabelShown && (!show || label.getVisibility() == View.VISIBLE)) {
            return;
        }
        statusLabelShown = show;
        label.animate().cancel();
        if (show) {
            if (label.getVisibility() != View.VISIBLE) {
                label.setAlpha(0f);
                label.setVisibility(View.VISIBLE);
            }
            label.animate().alpha(1f).setDuration(STATUS_LABEL_FADE_MS).start();
        }
        else {
            label.animate().alpha(0f).setDuration(STATUS_LABEL_FADE_MS).withEndAction(() -> {
                if (!statusLabelShown) {
                    label.setVisibility(View.GONE);
                    label.setAlpha(1f);
                    if (textAfterHide != null) {
                        notificationOverlayView.setText(textAfterHide);
                    }
                }
            }).start();
        }
    }

    @Override
    public void connectionStatusUpdate(final int connectionStatus) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (prefConfig.disableWarnings) {
                    return;
                }

                if (connectionStatus == MoonBridge.CONN_STATUS_POOR) {
                    String text = getResources().getString(prefConfig.bitrate > 5000 ?
                            R.string.slow_connection_msg : R.string.poor_connection_msg);
                    notificationOverlayView.setText(text);

                    requestedNotificationOverlayVisibility = View.VISIBLE;
                }
                else if (connectionStatus == MoonBridge.CONN_STATUS_OKAY) {
                    requestedNotificationOverlayVisibility = View.GONE;
                }

                if (!isHidingOverlays) {
                    fadeStatusLabel(requestedNotificationOverlayVisibility == View.VISIBLE, null);
                }
            }
        });
    }

    @Override
    public void connectionStarted() {
        // NOTE: The connection is up, but the PC can take a few seconds to send its first full frame, which left a plain black screen.
        // NOTE: A small status shows until the decoder outputs that frame, then the decoder thread hides it.
        decoderRenderer.setFirstFrameListener(() -> runOnUiThread(() -> {
            View starting = findViewById(R.id.streamStartingOverlay);
            if (starting != null) {
                starting.setVisibility(View.GONE);
            }
        }));
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }
                View starting = findViewById(R.id.streamStartingOverlay);
                if (starting != null && decoderRenderer.getFramesOut() == 0) {
                    starting.setVisibility(View.VISIBLE);
                }

                connected = true;
                connecting = false;

                // The screen may have been closed before this ran
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                updatePipAutoEnter();
                updateShizukuCapture();

                // Hide the mouse cursor now after a short delay.
                // Doing it before dismissing the spinner seems to be undone
                // when the spinner gets displayed. On Android Q, even now
                // is too early to capture. We will delay a second to allow
                // the spinner to dismiss before capturing.
                timerHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        setInputGrabState(true);
                    }
                }, 500);

                // Keep the display on
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Update GameManager state to indicate we're in game
                UiHelper.notifyStreamConnected(Game.this);

                // Sync local clipboard to host
                handleFocusChange(true);

                // Ensure overlay toggle button visibility is properly set
                setupOverlayToggleButton();

                hideSystemUi(1000);
                applyMicrophoneInitialState();
                rememberSession();
                if (quickActionBar != null) {
                    quickActionBar.setConnected(true);
                }

                if (prefConfig.preventPacketLoss) {
                    timerHandler.postDelayed(backgroundPing, 1000);
                }

                // The network drop watchdog runs while the stream is connected; stopConnection and connectionTerminated remove it
                networkDropStartMs = 0;
                streamStartedAtMs = android.os.SystemClock.elapsedRealtime();
                unmeteredSinceMs = 0;
                timerHandler.postDelayed(networkDropWatchdog, NETWORK_DROP_POLL_MS);
                registerNetworkSwitchCallback();
            }
        });

        if (prefConfig.usbDriver) {
            // Start the USB driver
            bindService(new Intent(this, UsbDriverService.class),
                    usbDriverServiceConnection, Service.BIND_AUTO_CREATE);
        }

        // Report this shortcut being used (off the main thread to prevent ANRs)
        ComputerDetails computer = new ComputerDetails();
        computer.name = pcName;
        computer.uuid = Game.this.getIntent().getStringExtra(EXTRA_PC_UUID);
        ShortcutHelper shortcutHelper = new ShortcutHelper(this);
        shortcutHelper.reportComputerShortcutUsed(computer);
        if (appName != null) {
            // This may be null if launched from the "Resume Session" PC context menu item
            shortcutHelper.reportGameLaunched(computer, app);
        }
    }

    @Override
    public void displayMessage(final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(Game.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void displayTransientMessage(final String message) {
        if (!prefConfig.disableWarnings) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(Game.this, message, Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    @Override
    public void rumble(short controllerNumber, short lowFreqMotor, short highFreqMotor) {
        if (prefConfig.enableRumble) {
            LimeLog.info(String.format((Locale)null, "Rumble on gamepad %d: %04x %04x", controllerNumber, lowFreqMotor, highFreqMotor));
            controllerHandler.handleRumble(controllerNumber, lowFreqMotor, highFreqMotor);
        }
    }

    @Override
    public void rumbleTriggers(short controllerNumber, short leftTrigger, short rightTrigger) {
        if (prefConfig.enableRumble) {
            LimeLog.info(String.format((Locale)null, "Rumble on gamepad triggers %d: %04x %04x", controllerNumber, leftTrigger, rightTrigger));
            controllerHandler.handleRumbleTriggers(controllerNumber, leftTrigger, rightTrigger);
        }
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
        LimeLog.info("Display HDR mode: " + (enabled ? "enabled" : "disabled"));
        decoderRenderer.setHdrMode(enabled, hdrMetadata);
    }

    @Override
    public void setMotionEventState(short controllerNumber, byte motionType, short reportRateHz) {
        controllerHandler.handleSetMotionEventState(controllerNumber, motionType, reportRateHz);
    }

    @Override
    public void setControllerLED(short controllerNumber, byte r, byte g, byte b) {
        controllerHandler.handleSetControllerLED(controllerNumber, r, g, b);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (!surfaceCreated) {
            throw new IllegalStateException("Surface changed before creation!");
        }

        LimeLog.info("surfaceChanged-->"+width+" x "+height + "----"+displayWidth+" x "+displayHeight);

        // The decoder reads its render target when the RTSP handshake finishes, so a surface replaced before that must reach it
        if (attemptedConnection && !connected && streamContainer.getSurface() != null) {
            decoderRenderer.setRenderTarget(streamContainer.getSurface());
        }

        panZoomHandler.handleSurfaceChange();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!isInPictureInPictureMode()) {
                updatePipAutoEnter();
            }
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        float desiredFrameRate;

        surfaceCreated = true;

        // Android will pick the lowest matching refresh rate for a given frame rate value, so we want
        // to report the true FPS value if refresh rate reduction is enabled. We also report the true
        // FPS value if there's no suitable matching refresh rate. In that case, Android could try to
        // select a lower refresh rate that avoids uneven pull-down (ex: 30 Hz for a 60 FPS stream on
        // a display that maxes out at 50 Hz).
        if (mayReduceRefreshRate() || desiredRefreshRate < prefConfig.fps) {
            desiredFrameRate = prefConfig.fps;
        }
        else {
            // Otherwise, we will pretend that our frame rate matches the refresh rate we picked in
            // prepareDisplayForRendering(). This will usually be the highest refresh rate that our
            // frame rate evenly divides into, which ensures the lowest possible display latency.
            desiredFrameRate = desiredRefreshRate;
        }

        // Tell the OS about our frame rate to allow it to adapt the display refresh rate appropriately
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // We want to change frame rate even if it's not seamless, since prepareDisplayForRendering()
            // will not set the display mode on S+ if it only differs by the refresh rate. It depends
            // on us to trigger the frame rate switch here.
            holder.getSurface().setFrameRate(desiredFrameRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ALWAYS);
        }
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            holder.getSurface().setFrameRate(desiredFrameRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        pipDebug("surfaceDestroyed");
        if (!surfaceCreated) {
            throw new IllegalStateException("Surface destroyed before creation!");
        }

        // A stream the user left that could not shrink into picture-in-picture (the Recents overview) reconnects when the user comes back
        if (connected && leftByUser && !isFinishing() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !isInPictureInPictureMode()
                && BackgroundPolicy.isPip(PreferenceManager.getDefaultSharedPreferences(this))) {
            ResumeStore.markLeft(this, System.currentTimeMillis());
        }
        markResumeIfScreenWentOff();
        if (PipGuard.shouldResumeAfterSurfaceLoss(connected, isFinishing(), Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode(),
                isChangingConfigurations(), openingOwnScreen, isScreenInteractive(),
                BackgroundPolicy.resumesWhenReopened(PreferenceManager.getDefaultSharedPreferences(this)))) {
            ResumeStore.markLeft(this, System.currentTimeMillis());
            pipDebug("surface lost to another app, marked for resume");
        }

        // NOTE: A surface lost while the connection is still starting is the window pausing for a moment, for example while it rotates. Stopping the decoder then left it black for the whole stream, so only a connected or finishing stream is stopped here and surfaceChanged hands the decoder the new surface.
        if (attemptedConnection && (connected || isFinishing())) {
            // Let the decoder know immediately that the surface is gone
            decoderRenderer.prepareForStop();

            if (connected) {
                stopConnection();
            }
        }
    }

    @Override
    public void mouseMove(int deltaX, int deltaY) {
        conn.sendMouseMove((short) deltaX, (short) deltaY);
    }

    @Override
    public void mouseButtonEvent(int buttonId, boolean down) {
        byte buttonIndex;

        switch (buttonId)
        {
            case EvdevListener.BUTTON_LEFT:
                buttonIndex = MouseButtonPacket.BUTTON_LEFT;
                break;
            case EvdevListener.BUTTON_MIDDLE:
                buttonIndex = MouseButtonPacket.BUTTON_MIDDLE;
                break;
            case EvdevListener.BUTTON_RIGHT:
                buttonIndex = MouseButtonPacket.BUTTON_RIGHT;
                break;
            case EvdevListener.BUTTON_X1:
                buttonIndex = MouseButtonPacket.BUTTON_X1;
                break;
            case EvdevListener.BUTTON_X2:
                buttonIndex = MouseButtonPacket.BUTTON_X2;
                break;
            default:
                LimeLog.warning("Unhandled button: "+buttonId);
                return;
        }

        if (down) {
            conn.sendMouseButtonDown(buttonIndex);
        }
        else {
            conn.sendMouseButtonUp(buttonIndex);
        }
    }

    @Override
    public void mouseVScroll(byte amount) {
        conn.sendMouseScroll(amount);
    }

    @Override
    public void mouseHScroll(byte amount) {
        conn.sendMouseHScroll(amount);
    }

    @Override
    public void keyboardEvent(boolean buttonDown, short keyCode) {
        short keyMap = keyboardTranslator.translate(keyCode, 0, -1);
        if (keyMap != 0) {
            // handleSpecialKeys() takes the Android keycode
            if (handleSpecialKeys(keyCode, buttonDown)) {
                return;
            }

            if (buttonDown) {
                conn.sendKeyboardInput(keyMap, KeyboardPacket.KEY_DOWN, getModifierState(keyCode), (byte)0);
            }
            else {
                conn.sendKeyboardInput(keyMap, KeyboardPacket.KEY_UP, getModifierState(keyCode), (byte)0);
            }
        }
    }

    @Override
    public void onSystemUiVisibilityChange(int visibility) {
        // Don't do anything if we're not connected
        if (!connected) {
            return;
        }

        // This flag is set for all devices
        if ((visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
            hideSystemUi(2000);
        }
        else if ((visibility & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0) {
            hideSystemUi(2000);
        }
    }

    @Override
    public void onPerfUpdate(final String text) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if(prefConfig.enablePerfOverlayLite){
                    performanceOverlayLite.setText(text);
                }else{
                    performanceOverlayBig.setText(text);
                }
            }
        });
    }

    @Override
    public void onUsbPermissionPromptStarting() {
        // Disable PiP auto-enter while the USB permission prompt is on-screen. This prevents
        // us from entering PiP while the user is interacting with the OS permission dialog.
        suppressPipRefCount++;
        updatePipAutoEnter();
    }

    @Override
    public void onUsbPermissionPromptCompleted() {
        suppressPipRefCount--;
        updatePipAutoEnter();
    }

    @Override
    public boolean onKey(View view, int keyCode, KeyEvent keyEvent) {
        switch (keyEvent.getAction()) {
            case KeyEvent.ACTION_DOWN:
                return handleKeyDown(keyEvent);
            case KeyEvent.ACTION_UP:
                return handleKeyUp(keyEvent);
            case KeyEvent.ACTION_MULTIPLE:
                return handleKeyMultiple(keyEvent);
            default:
                return false;
        }
    }

    @Override
    public void onBackPressed() {
        if(prefConfig.enableBackMenu){
            showGameMenu(null);
            return;
        }
        super.onBackPressed();
    }

    public void sendExecServerCmd(int cmdId) {
        conn.sendExecServerCmd(cmdId);
    }

    public ArrayList<String> getServerCmds() {
        return serverCommands;
    }

    public boolean isZoomModeEnabled() {
        return isPanZoomMode;
    }
    public void toggleZoomMode() {
        this.isPanZoomMode = !this.isPanZoomMode;
        if (this.isPanZoomMode) {
            Toast.makeText(this, getString(R.string.pan_zoom_mode_enabled), Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, getString(R.string.pan_zoom_mode_disabled), Toast.LENGTH_SHORT).show();
        }
        updateZoomButtonAppearance();

        if (ExternalDisplayControlActivity.instance != null) {
            ExternalDisplayControlActivity.instance.toggleZoomMode(false);
        }
    }

    public void rotateScreen() {
        if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) {
            currentOrientation = Configuration.ORIENTATION_PORTRAIT;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
        } else {
            currentOrientation = Configuration.ORIENTATION_LANDSCAPE;
            setRequestedOrientation(landscapeOrientation());
        }
    }

    // NOTE: The landscape lock the user picked. Follow keeps both sides with the sensor when auto-rotate is on, as before.
    // NOTE: Normal and upside down pin one side, for a stand or a dock that holds the device one way up (upstream #492).
    private int landscapeOrientation() {
        if (PreferenceConfiguration.LANDSCAPE_NORMAL.equals(prefConfig.landscapeSide)) {
            return ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        }
        if (PreferenceConfiguration.LANDSCAPE_REVERSE.equals(prefConfig.landscapeSide)) {
            return ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
        }
        return ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE;
    }

    /**
     * Initializes and applies the appropriate mouse mode based on user preferences
     * and whether the app is running in secondary display mode (such as Samsung DeX).
     *
     * Behavior:
     * - If the app is in secondary display mode:
     *   - Applies the user's saved mouse mode if it's one of the supported modes:
     *     "Trackpad Natural", "Trackpad Gaming", or "Disabled".
     *   - Otherwise, defaults to applying the "Trackpad Natural" mode.
     *
     * - If the app is not in secondary display mode:
     *   - Applies the user's saved mouse mode as is.
     *
     * This ensures the correct input mode is applied depending on the environment,
     * improving compatibility with desktop-like multi-display modes.
     */
    private void initMouseMode() {
        String[] mouseModes = getResources().getStringArray(R.array.mouse_mode_names);

        String savedMouseModeIndexStr = ProfilesManager.getInstance()
                .getOverlayingSharedPreferences(this)
                .getString("mouse_mode_list", "0");

        int savedMouseModeIndex;
        try {
            savedMouseModeIndex = Integer.parseInt(savedMouseModeIndexStr);
        } catch (NumberFormatException e) {
            savedMouseModeIndex = 0;
        }

        String savedMouseModeString = (savedMouseModeIndex >= 0 && savedMouseModeIndex < mouseModes.length)
                ? mouseModes[savedMouseModeIndex]
                : null;

        String natural = getString(R.string.mouse_mode_track_pad_natural);
        String gaming = getString(R.string.mouse_mode_track_pad_gaming);
        String disabled = getString(R.string.mouse_mode_disabled);

        int naturalIndex = 2; //fallback natural mode for secondary screen
        for (int i = 0; i < mouseModes.length; i++) {
            if (mouseModes[i].equals(natural)) {
                naturalIndex = i;
                break;
            }
        }
        // We only want to temporary override the mouse mode to work with external, but not store it
        if (isOnExternalDisplay()) {
            if (savedMouseModeString != null &&
                    (savedMouseModeString.equals(natural) ||
                            savedMouseModeString.equals(gaming) ||
                            savedMouseModeString.equals(disabled))) {
                applyMouseMode(savedMouseModeIndex);
            } else {
                applyMouseMode(naturalIndex);
            }
        } else {
            applyMouseMode(savedMouseModeIndex);
        }
    }

    /**
     * Displays a dialog allowing the user to select a mouse input mode.
     *
     * Behavior:
     * - On regular displays, all available mouse modes are shown.
     * - On secondary displays (e.g. Samsung DeX), only a limited set of modes are allowed:
     *   "Trackpad Natural", "Trackpad Gaming", and "Disabled".
     * - An additional option to toggle the local mouse cursor is always included.
     *
     * When the user selects a mode:
     * - If it's the toggle option, the local mouse cursor mode is toggled.
     * - Otherwise, the selected mode is applied and saved to shared preferences.
     *
     * @param context The context to use to decide where to show the dialog.
     */
    // Mode in use, so the picker can mark it
    private int currentMouseMode = -1;

    // Icon per entry of mouse_mode_names, in the same order (MouseModeIconsTest checks the count)
    static final int[] MOUSE_MODE_ICONS = {
            R.drawable.ic_sa_touch_app,
            R.drawable.ic_sa_mouse,
            R.drawable.ic_sa_trackpad_input,
            R.drawable.ic_sa_sports_esports,
            R.drawable.ic_sa_do_not_touch,
            R.drawable.ic_ck_swap_horiz,
    };

    public void selectMouseMode(Context context){
        String[] allModes = getResources().getStringArray(R.array.mouse_mode_names);

        Set<String> allowedLabels = new HashSet<>(Arrays.asList(
                getString(R.string.mouse_mode_track_pad_natural),
                getString(R.string.mouse_mode_track_pad_gaming),
                getString(R.string.mouse_mode_disabled)
        ));

        List<MouseModeOption> options = new ArrayList<>();

        for (int i = 0; i < allModes.length; i++) {
            String label = allModes[i];
            boolean isAllowed = !isOnExternalDisplay() || allowedLabels.contains(label);
            if (isAllowed) {
                options.add(new MouseModeOption(i, label));
            }
        }

        options.add(new MouseModeOption(-1, getString(R.string.toggle_local_mouse_cursor)));

        // NOTE: Each mode is a choice row with its icon, and the check marks the mode in use.
        // NOTE: The local cursor row is a toggle, so its check shows whether the cursor is visible now.
        com.limelight.ui.ChoiceList mouseModes = new com.limelight.ui.ChoiceList(com.limelight.ui.ThemedDialogs.builder(context),
                R.drawable.ic_gm_mouse_mode, getString(R.string.game_menu_select_mouse_mode), R.string.game_menu_cancel);
        for (MouseModeOption option : options) {
            int icon = option.index == -1 ? R.drawable.ic_sa_arrow_selector_tool
                    : option.index < MOUSE_MODE_ICONS.length ? MOUSE_MODE_ICONS[option.index] : R.drawable.ic_sa_mouse;
            boolean checked = option.index == -1 ? cursorVisible : option.index == currentMouseMode;
            mouseModes.add(icon, option.label, checked, () -> {
                if (option.index == -1) {
                    toggleMouseLocalCursor();
                } else {
                    applyMouseMode(option.index);
                    if (prefConfig.rememberMouseMode) {
                        ProfilesManager.getInstance().getOverlayingSharedPreferences(this)
                                .edit()
                                .putString("mouse_mode_list", String.valueOf(option.index))
                                .apply();
                    }
                }
            });
        }
        mouseModes.show();
    }

    //本地鼠标光标切换
    private void toggleMouseLocalCursor(){
        if (!grabbedInput) {
            inputCaptureProvider.enableCapture();
            grabbedInput = true;
        }
        cursorVisible = !cursorVisible;
        if (cursorVisible) {
            inputCaptureProvider.showCursor();
        } else {
            inputCaptureProvider.hideCursor();
        }
    }

    private void applyMouseMode(int mode) {
        currentMouseMode = mode;
        switch (mode) {
            case 0: // Multi-touch
                prefConfig.enableMultiTouchScreen = true;
                prefConfig.touchscreenTrackpad = false;
                break;
            case 1: // Normal mouse
            case 5: // Normal mouse with swapped buttons
                prefConfig.enableMultiTouchScreen = false;
                prefConfig.touchscreenTrackpad = false;
                break;
            case 2: // Trackpad (natural)
            case 3: // Trackpad (gaming)
                prefConfig.enableMultiTouchScreen = false;
                prefConfig.touchscreenTrackpad = true;
                break;
            case 4: // Touch mouse disabled
                break;
            default:
                break;
        }

        //Initialize touch contexts
        for (int i = 0; i < touchContextMap.length; i++) {
            if (touchContextMap[i] != null) touchContextMap[i].cancelTouch();
            if (mode == 4) {
                // Touch mouse disabled
                touchContextMap[i] = null;
            } else if (!prefConfig.touchscreenTrackpad) {
                touchContextMap[i] = new AbsoluteTouchContext(conn, i, streamContainer, mode == 5);
            } else if (mode == 3) {
                touchContextMap[i] = new RelativeTouchContext(conn, i, REFERENCE_HORIZ_RES, REFERENCE_VERT_RES, streamContainer, prefConfig);
            } else {
                touchContextMap[i] = new TrackpadContext(conn, i);
            }
        }

        // Always exit zoom mode if mouse mode has changed
        isPanZoomMode = false;
        updateZoomButtonAppearance();
    }

    public void toggleHUD() {
        prefConfig.enablePerfOverlay = !prefConfig.enablePerfOverlay;
        if (prefConfig.enablePerfOverlay) {
            performanceOverlayView.setVisibility(View.VISIBLE);
            if(prefConfig.enablePerfOverlayLite){
                performanceOverlayLite.setVisibility(View.VISIBLE);
            }else{
                performanceOverlayBig.setVisibility(View.VISIBLE);
            }
        } else {
            performanceOverlayView.setVisibility(View.GONE);
        }
    }

    //切换触控灵敏度开关
    public void switchTouchSensitivity(){
        prefConfig.enableTouchSensitivity = !prefConfig.enableTouchSensitivity;
    }

    public void disconnect() {
        if (prefConfig.smartClipboardSync) {
            getClipboard(-1);
        }
        finish();
    }

    // NOTE: Settings cannot sit on top of a running stream, because the stream disconnects in onStop once another screen covers it.
    // NOTE: Most stream settings (resolution, bitrate, codec) also apply only when a stream connects.
    // NOTE: So the session is marked for resume, Settings opens, and closing Settings reconnects to the same PC and app with the new settings.
    public void openSettingsAndResume() {
        if (connected) {
            ResumeStore.markLeft(this, System.currentTimeMillis());
        }
        startActivity(new Intent(this, com.limelight.preferences.StreamSettings.class).putExtra(com.limelight.preferences.StreamSettings.EXTRA_RESUME_STREAM, true));
        Toast.makeText(this, R.string.toast_settings_resume, Toast.LENGTH_LONG).show();
    }

    public void quit() {
        Context context;
        if (isOnExternalDisplay() && ExternalDisplayControlActivity.instance != null) {
            context = ExternalDisplayControlActivity.instance;
        } else {
            context = this;
        }
        android.app.AlertDialog.Builder builder = com.limelight.ui.ThemedDialogs.builder(context);
        builder.setTitle(R.string.game_dialog_title_quit_confirm);
        builder.setMessage(R.string.game_dialog_message_quit_confirm);

        builder.setPositiveButton(getString(R.string.yes), (dialog, which) -> {
            quitOnStop = true;
            dialog.dismiss();
            finish();
        });

        builder.setNegativeButton(getString(R.string.no), (dialog, which) -> dialog.dismiss());

        com.limelight.ui.ThemedDialogs.show(builder);
    }

    @Override
    public void showGameMenu(GameInputDevice device) {
        if(isOnExternalDisplay()) {
            ExternalDisplayControlActivity.toggleGameMenu();
        } else {
            if (gameMenuCallbacks != null) {
                gameMenuCallbacks.showMenu(device);
            }
        }
    }

    public void hideGameMenu() {
        if (gameMenuCallbacks != null) {
            gameMenuCallbacks.hideMenu();
        }
    }

    private void updateFloatingButtonVisibility(boolean show) {
        floatingMenuButton.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    public boolean isFloatingButtonEnabled() {
        return prefConfig.enableFloatingButton;
    }

    public void resetFloatingButtonPosition() {
        if (floatingMenuPlacement != null) {
            floatingMenuPlacement.reset();
        }
    }

    public void toggleFloatingButtonVisibility() {
        if (floatingMenuButton != null) {
            boolean shown = floatingMenuButton.getVisibility() != View.VISIBLE;
            updateFloatingButtonVisibility(shown);
            prefConfig.enableFloatingButton = shown;
            PreferenceManager.getDefaultSharedPreferences(this).edit()
                    .putBoolean(PreferenceConfiguration.CHECKBOX_ENABLE_FLOATING_BUTTON, shown).apply();
        }

    }

    // Pinned actions and custom keys over the stream, which appear once the connection is up, and the multi-finger gesture bindings
    private void initQuickActionBar() {
        if (!(gameMenuCallbacks instanceof GameMenu) || floatingMenuButton == null) {
            return;
        }
        GameMenu menu = (GameMenu) gameMenuCallbacks;
        gestureDispatcher = new GestureDispatcher(this, new GestureDispatcher.Target() {
            @Override
            public void showQuickMenu() {
                showGameMenu(null);
            }

            @Override
            public void middleClick() {
                mouseClick(MouseButtonPacket.BUTTON_MIDDLE);
            }

            @Override
            public void runAction(StreamAction action) {
                menu.runAction(action);
            }

            @Override
            public void sendKeys(short[] keys) {
                Game.this.sendKeys(keys);
            }

            @Override
            public void runKey(com.limelight.customkeys.CustomKey key) {
                Game.this.runKey(key);
            }

            // Pan and zoom stops following the fingers, and every other mode tells the PC the touch was cancelled
            @Override
            public void cancelTouch(MotionEvent event) {
                if (isPanZoomMode) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    panZoomHandler.handleTouchEvent(cancel);
                    cancel.recycle();
                    return;
                }
                if (gestureTouchView != null) {
                    cancellingGestureTouch = true;
                    try {
                        cancelStaleTouchState(event, gestureTouchView);
                    }
                    finally {
                        cancellingGestureTouch = false;
                    }
                }
            }
        });
        quickActionBar = new QuickActionBar(this, (FrameLayout) floatingMenuButton.getParent(), new QuickActionBar.Host() {
            @Override
            public StreamActionHost actionHost() {
                return menu.getActionHost();
            }

            @Override
            public void runAction(StreamAction action) {
                menu.runAction(action);
            }

            @Override
            public void runKey(com.limelight.customkeys.CustomKey key) {
                Game.this.runKey(key);
            }


            @Override
            public void showBarMenu(int barIndex, String item, String buttonLabel) {
                menu.showQuickBarMenu(barIndex, item, buttonLabel);
            }
        });
    }

    // The last stream is what "Resume when reopened" and "Connect to the last PC on app start" launch again
    private void rememberSession() {
        Intent intent = getIntent();
        ResumeStore.remember(this, new ResumeStore.Session(
                intent.getStringExtra(EXTRA_PC_UUID),
                intent.getStringExtra(EXTRA_PC_NAME),
                intent.getStringExtra(EXTRA_APP_NAME),
                intent.getStringExtra(EXTRA_APP_UUID),
                intent.getIntExtra(EXTRA_APP_ID, -1),
                intent.getBooleanExtra(EXTRA_APP_HDR, false)));
    }

    public void toggleQuickActionBar() {
        if (quickActionBar != null) {
            quickActionBar.toggleManualHidden();
        }
    }

    public void reloadQuickActionBar() {
        if (quickActionBar != null) {
            quickActionBar.reload();
        }
    }

    // Called after menu actions so toggles on the bar show their new state
    public void refreshQuickActionBar() {
        if (quickActionBar != null) {
            quickActionBar.refreshSoon();
        }
    }


    // 设置surfaceView的圆角 setSurfaceviewCorner(UiHelper.dpToPx(this,24));
    private void setSurfaceviewCorner(final float radius) {

        streamContainer.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                Rect rect = new Rect();
                view.getGlobalVisibleRect(rect);
                int leftMargin = 0;
                int topMargin = 0;
                Rect selfRect = new Rect(leftMargin, topMargin, rect.right - rect.left - leftMargin, rect.bottom - rect.top - topMargin);
                outline.setRoundRect(selfRect, radius);
            }
        });
        streamContainer.setClipToOutline(true);
    }

    @Override
    public boolean handleCommitText(CharSequence text) {
        if (!prefConfig.enableCommitText || conn == null) {
            return false;
        }
        enqueueCommitText(text.toString());
        return true;
    }

    @Override
    public boolean handleDeleteSurroundingText(int beforeLength, int afterLength) {
        if (!prefConfig.enableCommitText || conn == null) {
            return false;
        }
        // Send backspace events for deleted preceding characters
        if (beforeLength > 0) {
            short backspaceCode = keyboardTranslator.translate(KeyEvent.KEYCODE_DEL, 0, -1);
            for (int i = 0; i < beforeLength; i++) {
                conn.sendKeyboardInput(backspaceCode, com.limelight.nvstream.input.KeyboardPacket.KEY_DOWN, (byte)0, (byte)0);
                conn.sendKeyboardInput(backspaceCode, com.limelight.nvstream.input.KeyboardPacket.KEY_UP, (byte)0, (byte)0);
            }
        }
        return true;
    }

    private void enqueueCommitText(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        int offset = 0;
        while (offset < utf8.length) {
            int end = Math.min(offset + UTF8_CHUNK_SIZE, utf8.length);
            // Ensure we don't cut inside a multi-byte sequence
            while (end < utf8.length && (utf8[end] & 0xC0) == 0x80) {
                end--; // step back until we are at start of code point
            }
            String chunk = new String(utf8, offset, end - offset, StandardCharsets.UTF_8);
            commitTextQueue.add(chunk);
            offset = end;
        }
        // Kick off flushing if not already scheduled
        if (commitTextQueue.size() == 1) {
            commitTextHandler.post(flushCommitTextQueue);
        }
    }

}