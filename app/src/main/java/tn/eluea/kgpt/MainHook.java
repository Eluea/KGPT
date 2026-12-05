/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt;

import android.annotation.SuppressLint;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.util.Log;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;

import java.io.File;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import dalvik.system.PathClassLoader;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam;
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam;

import tn.eluea.kgpt.hook.HookManager;
import tn.eluea.kgpt.hook.MethodHook;
import tn.eluea.kgpt.hook.TextSelectionHook;
import tn.eluea.kgpt.ui.IMSController;
import tn.eluea.kgpt.ui.UiInteractor;

public class MainHook extends XposedModule {
    private static MainHook instance;
    private static Context applicationContext = null;
    private static final AtomicBoolean systemServerHooked = new AtomicBoolean(false);
    private static volatile ClassLoader cachedDownloaderSplitLoader = null;
    private static volatile String cachedDownloaderSplitPath = null;
    private static volatile long cachedDownloaderSplitLastModified = -1L;

    private KGPTBrain brain;
    private HookManager hookManager;
    private Class<?> inputConnectionClass = null;
    private Class<?> inputMethodServiceClass = null;
    // Exact members hooked for the current InputConnection implementation —
    // unhook by identity, because the fuzzy finder may resolve methods declared
    // on superclasses (declaringClass would never match the runtime class).
    private final java.util.Set<Member> lastHookedICMembers = new java.util.HashSet<>();

    // Performance optimization: Cache to avoid redundant re-hooking
    private Class<?> lastHookedInputConnectionClass = null;
    private long lastHookTime = 0;
    private static final long MIN_HOOK_INTERVAL_MS = 500;

    public MainHook() {
        super();
        instance = this;
    }

    public static MainHook getInstance() {
        return instance;
    }

    @Override
    public void onModuleLoaded(@NonNull ModuleLoadedParam param) {
        instance = this;
        MainHook.log("Module loaded in process: " + param.getProcessName()
                + " (systemServer=" + param.isSystemServer() + ")");
    }

    @Override
    public void onSystemServerStarting(@NonNull SystemServerStartingParam param) {
        instance = this;
        initSystemServerHooks(param.getClassLoader());
    }

    @Override
    public boolean onHotReloading(@NonNull HotReloadingParam param) {
        return true;
    }

    @Override
    public void onHotReloaded(@NonNull HotReloadedParam param) {
        instance = this;
        try {
            for (XposedInterface.HookHandle oldHandle : param.getOldHookHandles()) {
                try {
                    oldHandle.unhook();
                } catch (Throwable t) {
                    MainHook.log("Unhook old handle warning: " + t.getMessage());
                }
            }
        } catch (Throwable t) {
            MainHook.log("onHotReloaded cleanup error: " + t.getMessage());
        }
    }

    private void initSystemServerHooks(ClassLoader classLoader) {
        if (!systemServerHooked.compareAndSet(false, true)) {
            return;
        }
        MainHook.log("Hooking Android System Framework (system_server) via API 102");
        if (hookManager == null) {
            hookManager = new HookManager();
        }
        try {
            tn.eluea.kgpt.hook.SystemFrameworkHook.hook(hookManager, classLoader);
        } catch (Throwable t) {
            MainHook.log("Failed to initialize SystemFrameworkHook: " + t.getMessage());
        }
    }

    @Override
    public void onPackageLoaded(@NonNull PackageLoadedParam param) {
        instance = this;

        if (!param.isFirstPackage()) {
            return;
        }

        String packageName = param.getPackageName();
        ClassLoader classLoader = param.getDefaultClassLoader();

        // Fallback if a custom bridge invokes onPackageLoaded("android") instead
        // of onSystemServerStarting; guarded by systemServerHooked so it never runs twice.
        if ("android".equals(packageName)) {
            initSystemServerHooks(classLoader);
            return;
        }

        if ("com.google.android.youtube".equals(packageName) || "com.google.android.apps.youtube.music".equals(packageName)) {
            if (hookManager == null) {
                hookManager = new HookManager();
            }
            invokeYouTubeHookIfInstalled(hookManager, classLoader, packageName);
            return;
        }

        MainHook.log("Loading KGPT for package " + packageName);

        if (hookManager == null) {
            hookManager = new HookManager();
        }

        // Hook text selection for AI actions
        TextSelectionHook.hook(hookManager, classLoader);

        hookKeyboard(classLoader);
    }

    /**
     * Dynamically loads and invokes YouTubeHook from the optional :downloader Split APK
     * (via API 102 getModuleApplicationInfo().splitSourceDirs). Safe no-op when the
     * user has not installed — or has permanently uninstalled — the downloader split.
     */
    private void invokeYouTubeHookIfInstalled(HookManager hm, ClassLoader targetClassLoader, String packageName) {
        try {
            Class<?> ytHookClass = null;
            try {
                ytHookClass = Class.forName("tn.eluea.kgpt.hook.YouTubeHook", false, MainHook.class.getClassLoader());
            } catch (ClassNotFoundException ignored) {
                ClassLoader splitLoader = getDownloaderSplitClassLoader();
                if (splitLoader != null) {
                    ytHookClass = Class.forName("tn.eluea.kgpt.hook.YouTubeHook", true, splitLoader);
                }
            }
            if (ytHookClass != null) {
                MainHook.log("Hooking YouTube / YouTube Music via Downloader Split");
                Method hookMethod = ytHookClass.getMethod("hook", HookManager.class, ClassLoader.class, String.class);
                hookMethod.invoke(null, hm, targetClassLoader, packageName);
            } else {
                MainHook.log("Downloader split not installed; skipping YouTube hook for " + packageName);
            }
        } catch (Throwable t) {
            MainHook.log("YouTube split hook skipped/failed: " + t.getMessage());
        }
    }

    private ClassLoader getDownloaderSplitClassLoader() {
        ClassLoader cached = cachedDownloaderSplitLoader;
        String prevPath = cachedDownloaderSplitPath;
        if (cached != null && prevPath != null) {
            File prevFile = new File(prevPath);
            if (prevFile.exists() && prevFile.lastModified() == cachedDownloaderSplitLastModified) {
                return cached;
            }
        }
        try {
            ApplicationInfo moduleInfo = getModuleApplicationInfo();
            if (moduleInfo == null || moduleInfo.splitSourceDirs == null) {
                cachedDownloaderSplitLoader = null;
                cachedDownloaderSplitPath = null;
                cachedDownloaderSplitLastModified = -1L;
                return null;
            }
            String splitApk = null;
            for (String path : moduleInfo.splitSourceDirs) {
                if (path != null && path.contains("downloader") && new File(path).exists()) {
                    splitApk = path;
                    break;
                }
            }
            if (splitApk == null) {
                cachedDownloaderSplitLoader = null;
                cachedDownloaderSplitPath = null;
                cachedDownloaderSplitLastModified = -1L;
                return null;
            }
            long currentMod = new File(splitApk).lastModified();
            if (cached != null && splitApk.equals(prevPath) && currentMod == cachedDownloaderSplitLastModified) {
                return cached;
            }
            StringBuilder libPathBuilder = new StringBuilder();
            if (moduleInfo.nativeLibraryDir != null) {
                libPathBuilder.append(moduleInfo.nativeLibraryDir);
            }
            // Also expose in-APK uncompressed/abi library paths for split native libs (libdexkit.so)
            if (Build.SUPPORTED_ABIS != null) {
                for (String abi : Build.SUPPORTED_ABIS) {
                    if (libPathBuilder.length() > 0) libPathBuilder.append(File.pathSeparator);
                    libPathBuilder.append(splitApk).append("!/lib/").append(abi);
                }
            }
            cached = new PathClassLoader(splitApk, libPathBuilder.toString(), MainHook.class.getClassLoader());
            cachedDownloaderSplitLoader = cached;
            cachedDownloaderSplitPath = splitApk;
            cachedDownloaderSplitLastModified = currentMod;
            return cached;
        } catch (Throwable t) {
            MainHook.log("Failed to resolve downloader split ClassLoader: " + t.getMessage());
            return null;
        }
    }

    private void ensureInitialized(Context applicationContext) {
        if (MainHook.applicationContext == null && applicationContext != null) {
            MainHook.applicationContext = applicationContext;

            registerLiveStatusPingReceiver(applicationContext);
            reportActivationHeartbeatAsync(applicationContext, true);

            SPManager.init(applicationContext);
            UiInteractor.init(applicationContext);
        } else if (applicationContext != null) {
            reportActivationHeartbeatAsync(applicationContext, false);
        }
        // Recreate the brain on every IMS (re)creation: onDestroy nulls it, and
        // gating on applicationContext (set once) left it dead forever after
        // the first keyboard restart.
        if (brain == null && MainHook.applicationContext != null) {
            brain = new KGPTBrain(MainHook.applicationContext);
        }
    }

    public static final String ACTION_MODULE_STATUS_PING = "tn.eluea.kgpt.ACTION_MODULE_STATUS_PING";
    public static final String ACTION_MODULE_STATUS_PONG = "tn.eluea.kgpt.ACTION_MODULE_STATUS_PONG";

    private static volatile long lastHeartbeatMs = 0L;
    private static volatile boolean pingReceiverRegistered = false;
    private static final long HEARTBEAT_THROTTLE_MS = 60_000L;

    /**
     * Registers a real-time ping responder inside the hooked keyboard process.
     * When HomeFragment sends an explicit package-targeted ping to enabled IMEs,
     * Android 11+ AppsFilter automatically grants bidirectional visibility and
     * this receiver replies immediately with PONG + fresh heartbeat.
     */
    private static void registerLiveStatusPingReceiver(Context context) {
        if (pingReceiverRegistered || context == null) return;
        if (BuildConfig.APPLICATION_ID.equals(context.getPackageName())) return;
        try {
            android.content.BroadcastReceiver pingReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, android.content.Intent intent) {
                    if (intent == null || !ACTION_MODULE_STATUS_PING.equals(intent.getAction())) {
                        return;
                    }
                    try {
                        android.content.Intent pong = new android.content.Intent(ACTION_MODULE_STATUS_PONG);
                        pong.setPackage(BuildConfig.APPLICATION_ID);
                        pong.putExtra("pkg", ctx.getPackageName());
                        pong.putExtra("ts", System.currentTimeMillis());
                        String nonce = intent.getStringExtra("nonce");
                        if (nonce != null) {
                            pong.putExtra("nonce", nonce);
                        }
                        pong.addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND);
                        ctx.sendBroadcast(pong);
                    } catch (Throwable t) {
                        MainHook.log("Ping-pong reply warning: " + t.getMessage());
                    }
                    reportActivationHeartbeatAsync(ctx, true);
                }
            };
            android.content.IntentFilter filter = new android.content.IntentFilter(ACTION_MODULE_STATUS_PING);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(pingReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(pingReceiver, filter);
            }
            pingReceiverRegistered = true;
        } catch (Throwable t) {
            MainHook.log("Failed to register live status ping receiver: " + t.getMessage());
        }
    }

    private static void reportActivationHeartbeatAsync(Context context, boolean force) {
        if (context == null || BuildConfig.APPLICATION_ID.equals(context.getPackageName())) return;
        long now = System.currentTimeMillis();
        if (!force && (now - lastHeartbeatMs) < HEARTBEAT_THROTTLE_MS) {
            return;
        }
        lastHeartbeatMs = now;
        Thread t = new Thread(() -> reportActivationHeartbeat(context), "KGPT_Heartbeat");
        t.setDaemon(true);
        t.start();
    }

    private static void reportActivationHeartbeat(Context context) {
        if (context == null) return;
        long now = System.currentTimeMillis();
        try {
            // 1. Direct broadcast PONG (wakes active HomeFragment immediately)
            try {
                android.content.Intent pong = new android.content.Intent(ACTION_MODULE_STATUS_PONG);
                pong.setPackage(BuildConfig.APPLICATION_ID);
                pong.putExtra("pkg", context.getPackageName());
                pong.putExtra("ts", now);
                pong.addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND);
                context.sendBroadcast(pong);
            } catch (Throwable t) {
                MainHook.log("Heartbeat PONG broadcast warning: " + t.getMessage());
            }

            // 2. Persist into exported ConfigProvider so cold-launched HomeFragment sees it too
            tn.eluea.kgpt.provider.ConfigClient client =
                    new tn.eluea.kgpt.provider.ConfigClient(context);
            try {
                client.putString("module_activation_heartbeat", String.valueOf(now));
                client.putString("module_activation_process", context.getPackageName());
            } finally {
                client.destroy();
            }
        } catch (Throwable t) {
            MainHook.log("Heartbeat write skipped: " + t.getMessage());
        }
    }

    private void hookKeyboard(ClassLoader classLoader) {
        hookManager.hook(
                InputMethodService.class,
                "onCreate",
                new Class<?>[]{},
                MethodHook.after(param -> {
                    MainHook.log("InputMethodService onCreate");
                    InputMethodService ims = (InputMethodService) param.getThisObject();
                    ensureInitialized(ims.getApplicationContext());
                    UiInteractor.getInstance().onInputMethodCreate(ims);

                    inputMethodServiceClass = ims.getClass();
                    MainHook.log("InputMethodService : " + inputMethodServiceClass.getName());

                    hookMethodService();
                })
        );

        hookManager.hook(
                InputMethodService.class,
                "onDestroy",
                new Class<?>[]{},
                MethodHook.before(param -> {
                    MainHook.log("InputMethodService onDestroy");
                    InputMethodService ims = (InputMethodService) param.getThisObject();
                    UiInteractor.getInstance().onInputMethodDestroy(ims);

                    if (brain != null) {
                        brain.destroy();
                        brain = null;
                    }

                    lastHookedInputConnectionClass = null;
                    lastHookTime = 0;
                })
        );

        hookManager.hook(
                InputMethodService.class,
                "onFinishInput",
                new Class<?>[]{},
                MethodHook.before(param -> MainHook.log("InputMethodService onFinishInput"))
        );

        hookManager.hook(
                Instrumentation.class,
                "callApplicationOnCreate",
                new Class<?>[]{Application.class},
                MethodHook.before(param -> {
                    Application app = (Application) param.getArgs()[0];
                    if (app != null) {
                        ensureInitialized(app.getApplicationContext());
                    }
                })
        );
    }

    private void hookMethodService() {
        // P2: deoptimize the proven-critical selection path — prevents ART
        // inlining from ever silencing this hook on aggressive OEM builds.
        // (InputConnection commit hooks are deliberately NOT deoptimized:
        // they fire on every commit and interpreter mode would add typing
        // latency; virtual interface dispatch keeps them hookable.)
        try {
            deoptimizeIfPossible(HookManager.findMethod(inputMethodServiceClass,
                    "onUpdateSelection",
                    new Class<?>[]{int.class, int.class, int.class, int.class, int.class, int.class}));
            deoptimizeIfPossible(HookManager.findMethod(inputMethodServiceClass,
                    "onStartInput", new Class<?>[]{EditorInfo.class, boolean.class}));
        } catch (Throwable t) {
            MainHook.log("IMS deoptimize skipped: " + t.getMessage());
        }

        hookManager.hook(
                inputMethodServiceClass,
                "onUpdateSelection",
                new Class<?>[]{int.class, int.class, int.class, int.class, int.class, int.class},
                MethodHook.after(param -> {
                    InputMethodService ims = (InputMethodService) param.getThisObject();
                    if (ims.getCurrentInputEditorInfo() != null) {
                        String packageName = ims.getCurrentInputEditorInfo().packageName;
                        if (BuildConfig.APPLICATION_ID.equals(packageName)) {
                            return;
                        }
                    }

                    int oldSelStart = (int) param.getArgs()[0];
                    int oldSelEnd = (int) param.getArgs()[1];
                    int newSelStart = (int) param.getArgs()[2];
                    int newSelEnd = (int) param.getArgs()[3];

                    IMSController.getInstance().onUpdateSelection(
                            oldSelStart,
                            oldSelEnd,
                            newSelStart,
                            newSelEnd,
                            (int) param.getArgs()[4],
                            (int) param.getArgs()[5]
                    );

                    if (brain != null && brain.getSelectionHandler() != null) {
                        brain.getSelectionHandler().onSelectionChanged(
                                ims, oldSelStart, oldSelEnd, newSelStart, newSelEnd
                        );
                    }
                })
        );

        hookManager.hook(
                inputMethodServiceClass,
                "onStartInput",
                new Class<?>[]{EditorInfo.class, boolean.class},
                MethodHook.after(param -> {
                    InputMethodService ims = (InputMethodService) param.getThisObject();
                    reportActivationHeartbeatAsync(ims.getApplicationContext(), false);
                    if (ims.getCurrentInputConnection() == null) {
                        return;
                    }
                    tn.eluea.kgpt.features.vision.GboardVisionCoordinator.getInstance().onStartInput(ims);

                    Class<?> newInputConnectionClass = ims.getCurrentInputConnection().getClass();
                    long currentTime = System.currentTimeMillis();

                    if (newInputConnectionClass.equals(lastHookedInputConnectionClass)
                            && (currentTime - lastHookTime) < MIN_HOOK_INTERVAL_MS) {
                        return;
                    }

                    if (!newInputConnectionClass.equals(lastHookedInputConnectionClass)) {
                        final java.util.Set<Member> stale = new java.util.HashSet<>(lastHookedICMembers);
                        hookManager.unhook(stale::contains);
                        MainHook.log("InputMethodService onStartInput");
                        inputMethodServiceClass = ims.getClass();
                        inputConnectionClass = newInputConnectionClass;
                        lastHookedInputConnectionClass = newInputConnectionClass;
                        MainHook.log("InputMethodService InputConnection : " + inputConnectionClass.getName());

                        hookInputConnection();
                    }

                    lastHookTime = currentTime;
                })
        );

        try {
            deoptimizeIfPossible(HookManager.findMethod(inputMethodServiceClass,
                    "onComputeInsets", new Class<?>[]{InputMethodService.Insets.class}));
            hookManager.hook(
                    inputMethodServiceClass,
                    "onComputeInsets",
                    new Class<?>[]{InputMethodService.Insets.class},
                    MethodHook.after(param -> {
                        if (param.getArgs().length > 0 && param.getArgs()[0] != null) {
                            tn.eluea.kgpt.features.vision.GboardVisionCoordinator.getInstance()
                                    .onComputeInsets(param.getThisObject(), param.getArgs()[0]);
                        }
                    })
            );
        } catch (Throwable t) {
            MainHook.log("onComputeInsets hook skipped: " + t.getMessage());
        }

        MainHook.log("Done hooking InputMethodService : " + inputMethodServiceClass.getName());
    }

    @SuppressLint("ObsoleteSdkInt")
    private void hookInputConnection() {
        lastHookedICMembers.clear();
        java.util.function.BooleanSupplier lockCheck = () -> IMSController.getInstance().isInputLocked();

        hookManager.hookBeforeGate(inputConnectionClass, "commitText",
                new Class<?>[]{CharSequence.class, int.class}, lockCheck, Boolean.FALSE);
        hookManager.hookBeforeGate(inputConnectionClass, "commitCorrection",
                new Class<?>[]{android.view.inputmethod.CorrectionInfo.class}, lockCheck, Boolean.FALSE);
        hookManager.hookBeforeGate(inputConnectionClass, "commitCompletion",
                new Class<?>[]{android.view.inputmethod.CompletionInfo.class}, lockCheck, Boolean.FALSE);
        hookManager.hookBeforeGate(inputConnectionClass, "setComposingText",
                new Class<?>[]{CharSequence.class, int.class}, lockCheck, Boolean.FALSE);
        hookManager.hookBeforeGate(inputConnectionClass, "finishComposingText",
                new Class<?>[]{}, lockCheck, Boolean.FALSE);
        hookManager.hookBeforeGate(inputConnectionClass, "deleteSurroundingText",
                new Class<?>[]{int.class, int.class}, lockCheck, Boolean.FALSE);

        if (Build.VERSION.SDK_INT >= 24) {
            hookManager.hookBeforeGate(inputConnectionClass, "deleteSurroundingTextInCodePoints",
                    new Class<?>[]{int.class, int.class}, lockCheck, Boolean.FALSE);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            hookManager.hookBeforeGate(inputConnectionClass, "commitText",
                    new Class<?>[]{CharSequence.class, int.class,
                            android.view.inputmethod.TextAttribute.class},
                    lockCheck, Boolean.FALSE);
        }
        if (Build.VERSION.SDK_INT >= 34) {
            hookManager.hookBeforeGate(inputConnectionClass, "replaceText",
                    new Class<?>[]{int.class, int.class, CharSequence.class, int.class,
                            android.view.inputmethod.TextAttribute.class},
                    lockCheck, Boolean.FALSE);
        }

        // Snapshot exactly which Members got hooked for precise unhook later
        for (Member m : hookManager.getHookedMembers()) {
            if (m.getDeclaringClass().equals(inputConnectionClass)
                    || inputConnectionClass.isAssignableFrom(m.getDeclaringClass())
                    || m.getDeclaringClass().isAssignableFrom(inputConnectionClass)) {
                lastHookedICMembers.add(m);
            }
        }
        MainHook.log("Done hooking InputConnection : " + inputConnectionClass.getName()
                + " (" + lastHookedICMembers.size() + " methods)");
    }

    /**
     * P2 (API 102): force ART to interpret a method so hot system hooks can
     * never be inlined away by OEM optimisations. Safe no-op on failure.
     */
    public static void deoptimizeIfPossible(Member member) {
        try {
            if (member instanceof java.lang.reflect.Executable && getInstance() != null) {
                getInstance().deoptimize((java.lang.reflect.Executable) member);
            }
        } catch (Throwable t) {
            MainHook.log("deoptimize skipped for " + (member != null ? member.getName() : "null") + ": " + t.getMessage());
        }
    }

    public static void logST() {
        log(Log.getStackTraceString(new Throwable()));
    }

    public static void log(String message) {
        tn.eluea.kgpt.util.Logger.log(message);
    }

    public static void log(Throwable t) {
        tn.eluea.kgpt.util.Logger.log(t);
        UiInteractor.getInstance().post(
                () -> UiInteractor.getInstance().toastLong(t.getClass().getSimpleName() + " : " + t.getMessage())
        );
    }
}
