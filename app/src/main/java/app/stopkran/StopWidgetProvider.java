package app.stopkran;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.util.Log;
import android.widget.RemoteViews;

/** 2x1 "emergency plate" widget rendered locally (RemoteViews blocks custom fonts). */
public class StopWidgetProvider extends AppWidgetProvider {

    private static final int REQ_STOP = 1001;
    private static final int DEFAULT_W_DP = 148;
    private static final int DEFAULT_H_DP = 84;

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (appWidgetIds == null) return;
        for (int id : appWidgetIds) {
            updateOne(context, appWidgetManager, id, false, null, null);
        }
    }

    /** Flip the plate to the yellow result state for a few seconds. */
    public static void showResult(Context context, String big, String small) {
        updateAll(context, true, big, small);
    }

    /** Restore the graphite "СТОП / ВСЁ" plate. */
    public static void restore(Context context) {
        updateAll(context, false, null, null);
    }

    private static void updateAll(Context context, boolean result, String big, String small) {
        try {
            AppWidgetManager awm = AppWidgetManager.getInstance(context);
            if (awm == null) return;
            int[] ids = awm.getAppWidgetIds(
                    new ComponentName(context.getApplicationContext(), StopWidgetProvider.class));
            if (ids == null || ids.length == 0) return;
            for (int id : ids) updateOne(context, awm, id, result, big, small);
        } catch (Throwable t) {
            Log.w("StopWidget", "updateAll failed", t);
        }
    }

    private static void updateOne(Context context, AppWidgetManager awm, int widgetId,
                                  boolean result, String big, String small) {
        try {
            Bundle opts = awm.getAppWidgetOptions(widgetId);
            int wDp = opts == null ? 0 : opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
            int hDp = opts == null ? 0 : opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
            if (wDp <= 0) wDp = DEFAULT_W_DP;
            if (hDp <= 0) hDp = DEFAULT_H_DP;

            float density = context.getResources().getDisplayMetrics().density;
            int wPx = Math.max(1, Math.round(wDp * density));
            int hPx = Math.max(1, Math.round(hDp * density));

            if (!result) {
                big = context.getString(R.string.widget_stop_big);
                small = context.getString(R.string.widget_stop_small);
            }
            String caption = result
                    ? big + " " + small
                    : context.getString(R.string.widget_a11y);
            Bitmap bitmap = renderPlate(context, wPx, hPx, result, big, small);

            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_stop_image);
            views.setImageViewBitmap(R.id.widgetImage, bitmap);
            views.setContentDescription(R.id.widgetImage, caption);
            Intent stop = new Intent(context, StopWidgetActionReceiver.class);
            stop.setAction(StopWidgetActionReceiver.ACTION_STOP);
            PendingIntent pi = PendingIntent.getBroadcast(context, REQ_STOP, stop,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            views.setOnClickPendingIntent(R.id.widgetRoot, pi);
            awm.updateAppWidget(widgetId, views);
        } catch (Throwable t) {
            Log.w("StopWidget", "widget update failed", t);
        }
    }

    private static Bitmap renderPlate(Context context, int w, int h,
                                      boolean result, String big, String small) {
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        float density = context.getResources().getDisplayMetrics().density;
        float scaled = context.getResources().getDisplayMetrics().scaledDensity;
        float radius = context.getResources().getDimension(R.dimen.widget_radius);
        int bg = context.getColor(R.color.bg);
        int yellow = context.getColor(R.color.accent);
        int ink = context.getColor(R.color.on_accent);
        int text = context.getColor(R.color.text);
        int divider = context.getColor(R.color.divider);
        int flags = Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG;
        float bandW = 11f * density;

        Path clip = new Path();
        clip.addRoundRect(new RectF(0, 0, w, h), radius, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clip);

        if (result) {
            canvas.drawColor(yellow);
            drawHazardBand(canvas, new RectF(0, 0, bandW, h), 3f * density, ink, yellow);

            Paint border = new Paint(flags);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(Math.max(1f, density));
            border.setColor(ink);
            float inset = border.getStrokeWidth() / 2f;
            canvas.drawRoundRect(new RectF(inset, inset, w - inset, h - inset),
                    Math.max(0f, radius - inset), Math.max(0f, radius - inset), border);

            float centerX = bandW + (w - bandW) / 2f;
            float maxW = w - bandW - 16f * density;

            Paint bigPaint = new Paint(flags);
            bigPaint.setTypeface(Typefaces.sans(context, 900));
            bigPaint.setColor(ink);
            bigPaint.setTextAlign(Paint.Align.CENTER);
            float bigSize = 30f * scaled;
            bigPaint.setTextSize(bigSize);
            while (bigPaint.measureText(big) > maxW && bigSize > 12f * scaled) {
                bigSize -= 1f * scaled;
                bigPaint.setTextSize(bigSize);
            }

            Paint smallPaint = new Paint(flags);
            smallPaint.setTypeface(Typefaces.sans(context, 700));
            smallPaint.setColor(ink);
            smallPaint.setTextAlign(Paint.Align.CENTER);
            smallPaint.setLetterSpacing(0.12f);
            float smallSize = 11f * scaled;
            smallPaint.setTextSize(smallSize);
            while (smallPaint.measureText(small) > maxW && smallSize > 8f * scaled) {
                smallSize -= 0.5f * scaled;
                smallPaint.setTextSize(smallSize);
            }

            Paint.FontMetrics fmBig = bigPaint.getFontMetrics();
            Paint.FontMetrics fmSmall = smallPaint.getFontMetrics();
            float lineBig = fmBig.descent - fmBig.ascent;
            float lineSmall = fmSmall.descent - fmSmall.ascent;
            float gap = 2f * density;
            float total = lineBig + gap + lineSmall;
            float top = (h - total) / 2f;
            canvas.drawText(big, centerX, top - fmBig.ascent, bigPaint);
            canvas.drawText(small, centerX, top + lineBig + gap - fmSmall.ascent, smallPaint);
        } else {
            canvas.drawColor(bg);
            drawHazardBand(canvas, new RectF(0, 0, bandW, h), 3f * density, yellow, ink);

            Paint border = new Paint(flags);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(Math.max(1f, density));
            border.setColor(divider);
            float inset = border.getStrokeWidth() / 2f;
            canvas.drawRoundRect(new RectF(inset, inset, w - inset, h - inset),
                    Math.max(0f, radius - inset), Math.max(0f, radius - inset), border);

            float padLeft = bandW + 12f * density;
            float padRight = 12f * density;
            float contentRight = w - padRight;
            float maxW = contentRight - padLeft;

            Paint bigPaint = new Paint(flags);
            bigPaint.setTypeface(Typefaces.sans(context, 900));
            bigPaint.setColor(text);
            bigPaint.setTextAlign(Paint.Align.LEFT);
            float bigSize = 24f * scaled;
            bigPaint.setTextSize(bigSize);
            while (bigPaint.measureText(big) > maxW && bigSize > 12f * scaled) {
                bigSize -= 0.5f * scaled;
                bigPaint.setTextSize(bigSize);
            }

            Paint smallPaint = new Paint(flags);
            smallPaint.setTypeface(Typefaces.sans(context, 800));
            smallPaint.setColor(yellow);
            smallPaint.setTextAlign(Paint.Align.LEFT);
            smallPaint.setLetterSpacing(0.10f);
            float smallSize = 12f * scaled;
            smallPaint.setTextSize(smallSize);
            while (smallPaint.measureText(small) > maxW && smallSize > 8f * scaled) {
                smallSize -= 0.5f * scaled;
                smallPaint.setTextSize(smallSize);
            }

            Paint.FontMetrics fmBig = bigPaint.getFontMetrics();
            Paint.FontMetrics fmSmall = smallPaint.getFontMetrics();
            float lineBig = fmBig.descent - fmBig.ascent;
            float lineSmall = fmSmall.descent - fmSmall.ascent;
            float ruleGap = 2f * density;
            float ruleH = Math.max(1f, density);
            float total = lineBig + ruleGap + ruleH + ruleGap + lineSmall;
            float top = Math.max(3f * density, (h - total) / 2f);

            canvas.drawText(big, padLeft, top - fmBig.ascent, bigPaint);
            float ruleY = top + lineBig + ruleGap;
            Paint rule = new Paint();
            rule.setColor(yellow);
            rule.setStrokeWidth(ruleH);
            canvas.drawLine(padLeft, ruleY, contentRight, ruleY, rule);
            float smallX = contentRight - smallPaint.measureText(small);
            canvas.drawText(small, smallX, ruleY + ruleGap - fmSmall.ascent, smallPaint);
        }
        canvas.restoreToCount(save);
        return bitmap;
    }

    private static void drawHazardBand(Canvas canvas, RectF band, float stripe,
                                       int fieldColor, int stripeColor) {
        int save = canvas.save();
        canvas.clipRect(band);
        Paint p = new Paint();
        p.setStyle(Paint.Style.FILL);
        p.setColor(fieldColor);
        canvas.drawRect(band, p);
        p.setColor(stripeColor);
        p.setStrokeWidth(stripe);
        float diag = band.height();
        float step = stripe * 2f;
        for (float x = band.left - diag; x < band.right + diag; x += step) {
            canvas.drawLine(x, band.bottom, x + diag, band.top, p);
        }
        canvas.restoreToCount(save);
    }
}
