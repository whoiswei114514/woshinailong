package com.whoiswei.bushinailong.hook;

import android.annotation.TargetApi;
import android.app.Activity;
import android.view.Display;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Handles the separate window visibility event sent to ViewTreeObserver on API 34+. */
@TargetApi(34)
final class WindowVisibilityDispatch {
    private final Map<ViewTreeObserver, WeakReference<View>> roots =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final ClassLoader loader;
    private final BooleanSupplier enabled;
    private final AtomicBoolean hasAppListener = new AtomicBoolean();
    private final AtomicBoolean deoptimized = new AtomicBoolean();

    private WindowVisibilityDispatch(ClassLoader loader, BooleanSupplier enabled) {
        this.loader = loader;
        this.enabled = enabled;
    }

    static WindowVisibilityDispatch install(ClassLoader loader, BooleanSupplier enabled,
            BooleanSupplier detaching, Predicate<Object> frameworkReceiver) {
        WindowVisibilityDispatch dispatch = new WindowVisibilityDispatch(loader, enabled);
        try {
            HookTools.hook(ViewTreeObserver.class.getDeclaredMethod("dispatchOnWindowVisibilityChange", int.class),
                    chain -> {
                        int visibility = (Integer) chain.getArg(0);
                        if (visibility == View.VISIBLE || !enabled.getAsBoolean() || detaching.getAsBoolean()
                                || !dispatch.shouldKeepVisible((ViewTreeObserver) chain.getThisObject())) {
                            return chain.proceed();
                        }
                        Object list = Reflect.getFieldIfExists(chain.getThisObject(), "mOnWindowVisibilityListeners");
                        if (!(list instanceof CopyOnWriteArrayList<?> listeners)) return chain.proceed();

                        // Keep the framework's snapshot iteration and ordering, including listener removal
                        // during a callback. Use the original dispatcher if the ROM uses a different list.
                        for (Object item : listeners) {
                            if (!(item instanceof ViewTreeObserver.OnWindowVisibilityChangeListener listener)) continue;
                            if (frameworkReceiver.test(listener)) {
                                listener.onWindowVisibilityChanged(visibility);
                            } else {
                                try (FocusDispatchScope scope = FocusDispatchScope.enterInt(
                                        listener, FocusDispatchScope.Kind.WINDOW_VISIBILITY, visibility)) {
                                    listener.onWindowVisibilityChanged(View.VISIBLE);
                                }
                            }
                        }
                        return null;
                    });
        } catch (Throwable error) {
            HookTools.logOnce("install window visibility observer dispatch", error);
            return null;
        }
        try {
            HookTools.hook(ViewTreeObserver.class.getMethod("addOnWindowVisibilityChangeListener",
                    ViewTreeObserver.OnWindowVisibilityChangeListener.class), chain -> {
                Object result = chain.proceed();
                Object listener = chain.getArg(0);
                if (listener != null && !frameworkReceiver.test(listener)) {
                    dispatch.hasAppListener.set(true);
                    dispatch.ensureDeoptimized();
                }
                return result;
            });
        } catch (Throwable error) {
            HookTools.logOnce("watch window visibility observer registration", error);
        }
        return dispatch;
    }

    void ensureDeoptimized() {
        if (ForegroundStatePolicy.shouldPrepareTraversalDeopt(
                hasAppListener.get(), enabled.getAsBoolean(), deoptimized.get())
                && deoptimized.compareAndSet(false, true)) {
            try { HookTools.deoptimizeMethods("android.view.ViewRootImpl", loader, "performTraversals"); }
            catch (LinkageError | RuntimeException error) {
                HookTools.logOnce("prepare window visibility observer dispatch", error);
            }
        }
    }

    void recordRoot(View view, Object attachInfo) {
        if (Reflect.getFieldIfExists(attachInfo, "mRootView") == view
                && Reflect.getFieldIfExists(attachInfo, "mTreeObserver") instanceof ViewTreeObserver observer) {
            // AttachInfo owns the live observer into which pre-attachment listeners are merged.
            roots.put(observer, new WeakReference<>(view));
            ensureDeoptimized();
        }
    }

    private boolean shouldKeepVisible(ViewTreeObserver observer) {
        WeakReference<View> reference = roots.get(observer);
        View root = reference == null ? null : reference.get();
        if (root == null || !root.isAttachedToWindow() || root.getVisibility() != View.VISIBLE) return false;
        Object attachInfo = Reflect.getFieldIfExists(root, "mAttachInfo");
        if (Reflect.getFieldIfExists(attachInfo, "mTreeObserver") != observer) return false;
        Display display = root.getDisplay();
        if (display == null || display.getState() != Display.STATE_ON) return false;

        Activity activity = FocusIsolation.contextActivity(root.getContext());
        if (activity == null && Reflect.getFieldIfExists(root, "mWindow") instanceof Window window) {
            activity = FocusIsolation.contextActivity(window.getContext());
        }
        Window window = activity == null ? null : activity.getWindow();
        return window != null && window.peekDecorView() == root
                && !activity.isFinishing() && !activity.isDestroyed()
                && ForegroundStatePolicy.keepWindowObserverVisible(
                        Reflect.getFieldIfExists(attachInfo, "mHasWindowFocus"),
                        Reflect.getFieldIfExists(activity, "mStopped"),
                        Reflect.getFieldIfExists(activity, "mVisibleFromServer"),
                        Reflect.getFieldIfExists(activity, "mVisibleFromClient"));
    }
}
