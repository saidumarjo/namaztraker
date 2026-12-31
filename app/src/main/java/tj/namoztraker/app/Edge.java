package tj.namoztraker.app;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

/**
 * From Android 15 on, a program made for it is drawn under the status bar, the buttons and the keyboard.
 * This keeps the screen between them. Older phones and the older edition are left as they are.
 */
final class Edge {
    private Edge() { }

    static View fit(Activity a, View v, int color) {
        if (Build.VERSION.SDK_INT < 35 || a.getApplicationInfo().targetSdkVersion < 35) return v;
        a.getWindow().setNavigationBarContrastEnforced(false);
        FrameLayout f = new FrameLayout(a);
        f.setBackgroundColor(color);
        f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        f.setOnApplyWindowInsetsListener((w, in) -> {
            Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            w.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsets.CONSUMED;
        });
        return f;
    }
}
