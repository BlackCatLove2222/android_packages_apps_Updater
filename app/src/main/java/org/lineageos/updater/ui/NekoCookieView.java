package org.lineageos.updater.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * nekoOS design D hero: a slowly rotating scalloped "cookie" disc with a
 * state glyph (paw / search / download / restart) drawn upright in the
 * center. Light disc = pale pink with a plum glyph; dark disc (reboot
 * ready) = deep pink with a white glyph. MODE_NONE leaves the center
 * empty (a percent label is overlaid by the layout).
 */
public class NekoCookieView extends View {

    public static final int MODE_NONE = 0;
    public static final int MODE_PAW = 1;
    public static final int MODE_SEARCH = 2;
    public static final int MODE_DOWNLOAD = 3;
    public static final int MODE_RESTART = 4;

    private static final int DISC_LIGHT = Color.rgb(0xF8, 0xC9, 0xDA);
    private static final int DISC_DARK = Color.rgb(0xB8, 0x3A, 0x6E);
    private static final int GLYPH_ON_LIGHT = Color.rgb(0x3C, 0x1F, 0x1B);
    private static final int GLYPH_ON_DARK = Color.WHITE;

    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGlyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGlyphStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mCookiePath = new Path();
    private float mRotation = 0f;
    private int mMode = MODE_PAW;
    private boolean mDark = false;

    public NekoCookieView(Context context) {
        super(context);
    }

    public NekoCookieView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public NekoCookieView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setMode(int mode) {
        mMode = mode;
        invalidate();
    }

    public void setDark(boolean dark) {
        mDark = dark;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f * 0.94f;

        mFillPaint.setColor(mDark ? DISC_DARK : DISC_LIGHT);
        mFillPaint.setStyle(Paint.Style.FILL);
        mCookiePath.reset();
        int steps = 180;
        double rotRad = Math.toRadians(mRotation);
        for (int i = 0; i <= steps; i++) {
            double th = Math.PI * 2.0 * i / steps;
            double rr = r * (1.0 + 0.055 * Math.sin(9 * th + rotRad));
            float x = cx + (float) (rr * Math.cos(th));
            float y = cy + (float) (rr * Math.sin(th));
            if (i == 0) {
                mCookiePath.moveTo(x, y);
            } else {
                mCookiePath.lineTo(x, y);
            }
        }
        mCookiePath.close();
        canvas.drawPath(mCookiePath, mFillPaint);

        int glyph = mDark ? GLYPH_ON_DARK : GLYPH_ON_LIGHT;
        mGlyphPaint.setColor(glyph);
        mGlyphPaint.setStyle(Paint.Style.FILL);
        mGlyphStroke.setColor(glyph);
        mGlyphStroke.setStyle(Paint.Style.STROKE);
        mGlyphStroke.setStrokeCap(Paint.Cap.ROUND);
        switch (mMode) {
            case MODE_PAW:
                drawPaw(canvas, cx, cy, r);
                break;
            case MODE_SEARCH:
                drawSearch(canvas, cx, cy, r);
                break;
            case MODE_DOWNLOAD:
                drawDownload(canvas, cx, cy, r);
                break;
            case MODE_RESTART:
                drawRestart(canvas, cx, cy, r);
                break;
            default:
                break;
        }

        mRotation += 0.25f;
        if (mRotation >= 360f) {
            mRotation -= 360f;
        }
        postInvalidateDelayed(120);
    }

    private void drawPaw(Canvas canvas, float cx, float cy, float r) {
        canvas.drawOval(cx - 0.30f * r, cy + 0.02f * r,
                cx + 0.30f * r, cy + 0.44f * r, mGlyphPaint);
        float toeR = 0.115f * r;
        canvas.drawCircle(cx - 0.335f * r, cy - 0.15f * r, toeR, mGlyphPaint);
        canvas.drawCircle(cx - 0.12f * r, cy - 0.29f * r, toeR, mGlyphPaint);
        canvas.drawCircle(cx + 0.12f * r, cy - 0.29f * r, toeR, mGlyphPaint);
        canvas.drawCircle(cx + 0.335f * r, cy - 0.15f * r, toeR, mGlyphPaint);
    }

    private void drawSearch(Canvas canvas, float cx, float cy, float r) {
        mGlyphStroke.setStrokeWidth(0.085f * r);
        float gr = 0.28f * r;
        float gx = cx - 0.07f * r;
        float gy = cy - 0.07f * r;
        canvas.drawCircle(gx, gy, gr, mGlyphStroke);
        canvas.drawLine(gx + gr * 0.72f, gy + gr * 0.72f,
                gx + gr * 1.5f, gy + gr * 1.5f, mGlyphStroke);
    }

    private void drawDownload(Canvas canvas, float cx, float cy, float r) {
        mGlyphStroke.setStrokeWidth(0.085f * r);
        canvas.drawLine(cx, cy - 0.38f * r, cx, cy + 0.14f * r, mGlyphStroke);
        canvas.drawLine(cx - 0.20f * r, cy - 0.06f * r, cx, cy + 0.16f * r, mGlyphStroke);
        canvas.drawLine(cx + 0.20f * r, cy - 0.06f * r, cx, cy + 0.16f * r, mGlyphStroke);
        canvas.drawLine(cx - 0.30f * r, cy + 0.38f * r,
                cx + 0.30f * r, cy + 0.38f * r, mGlyphStroke);
    }

    private void drawRestart(Canvas canvas, float cx, float cy, float r) {
        mGlyphStroke.setStrokeWidth(0.085f * r);
        RectF oval = new RectF(cx - 0.32f * r, cy - 0.32f * r,
                cx + 0.32f * r, cy + 0.32f * r);
        canvas.drawArc(oval, -50f, 290f, false, mGlyphStroke);
        double a = Math.toRadians(-50);
        float px = cx + 0.32f * r * (float) Math.cos(a);
        float py = cy + 0.32f * r * (float) Math.sin(a);
        double tangent = a + Math.PI / 2.0;
        float len = 0.24f * r;
        for (double off : new double[]{Math.toRadians(150), Math.toRadians(-150)}) {
            double d = tangent + off;
            canvas.drawLine(px, py, px + len * (float) Math.cos(d),
                    py + len * (float) Math.sin(d), mGlyphStroke);
        }
    }
}
