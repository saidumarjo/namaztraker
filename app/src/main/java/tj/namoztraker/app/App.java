package tj.namoztraker.app;

import android.app.Application;

/** Runs before every screen, widget and alarm, so all of them know the language. */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        L.load(this);
    }
}
