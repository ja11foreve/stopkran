package app.stopkran;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;

/** Embedded OFL typeface Onest (variable 100-900, Cyrillic). */
public final class Typefaces {

    private Typefaces() {}

    public static Typeface sans(Context c, int weight) {
        try {
            Typeface base = c.getResources().getFont(R.font.onest);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return Typeface.create(base, weight, false);
            }
            return base;
        } catch (Throwable t) {
            int style = weight >= 600 ? Typeface.BOLD : Typeface.NORMAL;
            return Typeface.create("sans-serif", style);
        }
    }
}
