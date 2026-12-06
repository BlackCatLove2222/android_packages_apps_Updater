package org.lineageos.updater.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.widget.ProgressBar;

import com.google.android.material.color.MaterialColors;

/**
 * nekoOS: Material 3 Expressive style wavy progress bar (design D).
 * Determinate mode draws a sine wave up to the progress fraction with a
 * round thumb; indeterminate mode animates the wave across the full width.
 */
public class WavyProgressBar extends ProgressBar {

    private static final int FALLBACK_COLOR = Color.rgb(0xB8, 0x3A, 0x6E);

    private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mWavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mThumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mWavePath = new Path();
    private float mPhase = 0f;

    public WavyProgressBar(Context context) {
        super(context);
        init();
    }

    public WavyProgressBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public WavyProgressBar(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        // nekoOS 1.0: brand pink explicitly (same reason as NekoCookieView).
        int color = FALLBACK_COLOR;
        mTrackPaint.setColor(color);
        mTrackPaint.setAlpha(56);
        mTrackPaint.setStyle(Paint.Style.STROKE);
        mTrackPaint.setStrokeWidth(dp(3f));
        mTrackPaint.setStrokeCap(Paint.Cap.ROUND);
        mWavePaint.setColor(color);
        mWavePaint.setStyle(Paint.Style.STROKE);
        mWavePaint.setStrokeWidth(dp(3f));
        mWavePaint.setStrokeCap(Paint.Cap.ROUND);
        mThumbPaint.setColor(color);
        mThumbPaint.setStyle(Paint.Style.FILL);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected synchronized void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        int want = (int) dp(20f);
        if (getMeasuredHeight() < want) {
            setMeasuredDimension(getMeasuredWidth(), want);
        }
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        // Custom rendering only: do not call super (it would draw the
        // stock progress drawable underneath).
        int w = getWidth() - getPaddingLeft() - getPaddingRight();
        int h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (w <= 0 || h <= 0) {
            return;
        }
        float x0 = getPaddingLeft();
        float yMid = getPaddingTop() + h / 2f;
        float amp = dp(3f);
        float waveLen = dp(36f);

        canvas.drawLine(x0, yMid, x0 + w, yMid, mTrackPaint);

        boolean indeterminate = isIndeterminate();
        float frac;
        if (indeterminate) {
            frac = 1f;
        } else {
            int max = getMax();
            frac = max > 0 ? (float) getProgress() / (float) max : 0f;
            frac = Math.max(0f, Math.min(1f, frac));
        }
        float xEnd = x0 + w * frac;
        mWavePath.reset();
        boolean started = false;
        for (float x = x0; x <= xEnd; x += 2f) {
            float y = yMid + amp * (float) Math.sin(
                    (x - x0) / waveLen * Math.PI * 2.0 + mPhase);
            if (!started) {
                mWavePath.moveTo(x, y);
                started = true;
            } else {
                mWavePath.lineTo(x, y);
            }
        }
        if (started) {
            canvas.drawPath(mWavePath, mWavePaint);
        }
        if (!indeterminate && frac > 0f) {
            float yEnd = yMid + amp * (float) Math.sin(
                    (xEnd - x0) / waveLen * Math.PI * 2.0 + mPhase);
            canvas.drawCircle(xEnd, yEnd, dp(5f), mThumbPaint);
        }
        if (indeterminate) {
            mPhase += 0.35f;
            postInvalidateDelayed(50);
        }
    }
}
