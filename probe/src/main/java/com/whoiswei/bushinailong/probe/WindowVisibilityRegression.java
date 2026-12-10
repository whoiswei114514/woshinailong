package com.whoiswei.bushinailong.probe;

import android.annotation.TargetApi;
import android.os.Bundle;
import android.view.View;
import android.view.ViewTreeObserver;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Exercises the real dispatcher on the owned fullscreen fixture under a separately focused small window. */
@TargetApi(34)
final class WindowVisibilityRegression {
    private WindowVisibilityRegression() {}

    static void checkWatchers(FocusProbeActivity target, boolean expectVisible, Bundle result) {
        View root = target.getWindow().getDecorView();
        if (root.getVisibility() != View.VISIBLE || !root.isAttachedToWindow() || target.realWindowFocus()) {
            throw new AssertionError("Expected attached, unfocused fullscreen fixture");
        }
        ViewTreeObserver observer = root.getViewTreeObserver();
        List<Integer> notifications = new ArrayList<>();
        ViewTreeObserver.OnWindowVisibilityChangeListener removed = visibility -> notifications.add(visibility);
        ViewTreeObserver.OnWindowVisibilityChangeListener first = visibility -> {
            notifications.add(visibility);
            observer.removeOnWindowVisibilityChangeListener(removed);
        };
        observer.addOnWindowVisibilityChangeListener(first);
        observer.addOnWindowVisibilityChangeListener(removed);
        try {
            // Inject the callback value in our fixture; a small window on this ROM may only send focus loss.
            Method dispatch = ViewTreeObserver.class.getDeclaredMethod("dispatchOnWindowVisibilityChange", int.class);
            dispatch.setAccessible(true);
            dispatch.invoke(observer, View.GONE);
            int expected = expectVisible ? View.VISIBLE : View.GONE;
            if (!notifications.equals(List.of(expected, expected))) {
                throw new AssertionError("Visibility observer delivery: " + notifications + "; expected " + expected);
            }
            root.setVisibility(View.INVISIBLE);
            notifications.clear();
            dispatch.invoke(observer, View.GONE);
            if (!notifications.equals(List.of(View.GONE))) {
                throw new AssertionError("A hidden root or removed listener was misreported: " + notifications);
            }
            result.putBoolean("expect_observer_visible", expectVisible);
            result.putInt("activity_pause_callbacks", target.paused);
            result.putInt("activity_stop_callbacks", target.stopped);
            result.putString("stream", "Window visibility observer delivery and removal verified\n");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot invoke own fixture's window visibility dispatcher", error);
        } finally {
            observer.removeOnWindowVisibilityChangeListener(first);
            observer.removeOnWindowVisibilityChangeListener(removed);
            root.setVisibility(View.VISIBLE);
        }
    }
}
