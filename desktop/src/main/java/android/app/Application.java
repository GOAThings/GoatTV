package android.app;

import android.content.Context;
import android.content.res.Configuration;
import java.io.File;

/** A app, enquanto está aberta. */
public class Application extends Context {
    public Application(File folder, Configuration configuration) {
        super(folder, configuration);
    }

    public void onCreate() {}
}
