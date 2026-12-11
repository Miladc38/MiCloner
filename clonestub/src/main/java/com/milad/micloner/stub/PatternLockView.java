package com.milad.micloner.stub;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * v1.6.0 9-dot pattern lock drawn with plain framework views (the stub has no resources and no AndroidX).
 *
 * Adapted from AOSP {@code com.android.internal.widget.LockPatternView} (Apache-2.0, © The Android Open Source
 * Project): touch handling over every historical point of a move (no cell is skipped on a fast swipe), circular
 * hit areas around each dot, the straight-line gap rule ({@link PatternCodec#gapCell}), the "rubber band" line to
 * the finger and the wrong-pattern state. Our own drawing: spring-in dots, rounded lines, colours from the gate.
 * The grid is always laid out left-to-right (cell numbers do not mirror in RTL).
 */
public final class PatternLockView extends View {
    public interface Listener {
        void onPatternStart();
        void onPatternDone(List<Integer> pattern);
    }

    private final ArrayList<Integer> pattern = new ArrayList<Integer>(9);
    private final float[] scale = new float[9];
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private float inX = -1, inY = -1;
    private boolean inProgress, wrong, enabled = true;
    private int colorIdle, colorOn, colorWrong;
    private Listener listener;

    public PatternLockView(Context c, int idle, int on, int wrongColor) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        colorIdle = idle; colorOn = on; colorWrong = wrongColor;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeWidth(5 * dp);
        for (int i = 0; i < 9; i++) scale[i] = 1f;
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setHapticFeedbackEnabled(true);
    }

    public void setListener(Listener l) { listener = l; }

    public void setInputEnabled(boolean on) { enabled = on; }

    /** Shows the drawn pattern in the error colour for a moment, then clears it. */
    public void showWrong() {
        wrong = true;
        invalidate();
        postDelayed(new Runnable() { @Override public void run() { clear(); } }, 900);
    }

    public void clear() {
        pattern.clear();
        wrong = false; inProgress = false;
        for (int i = 0; i < 9; i++) scale[i] = 1f;
        invalidate();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = MeasureSpec.getSize(hSpec);
        int s = Math.min(w > 0 ? w : Math.round(300 * dp), h > 0 ? h : Math.round(300 * dp));
        if (MeasureSpec.getMode(hSpec) == MeasureSpec.UNSPECIFIED) s = w > 0 ? w : Math.round(300 * dp);
        setMeasuredDimension(s, s);
    }

    private float cell() { return Math.min(getWidth(), getHeight()) / 3f; }
    private float cx(int col) { return (getWidth() - cell() * 3) / 2f + cell() * (col + 0.5f); }
    private float cy(int row) { return (getHeight() - cell() * 3) / 2f + cell() * (row + 0.5f); }

    /** AOSP detectCellHit: circular hit areas (here 0.36 of a cell). */
    private int hit(float x, float y) {
        float r = cell() * 0.36f;
        for (int i = 0; i < 9; i++) {
            float dx = x - cx(i % 3), dy = y - cy(i / 3);
            if (dx * dx + dy * dy < r * r) return i;
        }
        return -1;
    }

    private void addAt(float x, float y) {
        int c = hit(x, y);
        if (c < 0) return;
        List<Integer> added = PatternCodec.add(pattern, c);
        if (added.isEmpty()) return;
        for (int a : added) springIn(a);
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private void springIn(final int c) {
        ValueAnimator va = ValueAnimator.ofFloat(0.6f, 1.55f, 1.25f);
        va.setDuration(320);
        va.setInterpolator(new OvershootInterpolator(2.4f));
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { scale[c] = (Float) a.getAnimatedValue(); invalidate(); }
        });
        va.start();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!enabled || !isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                clear();
                inX = e.getX(); inY = e.getY();
                addAt(inX, inY);
                if (!pattern.isEmpty()) { inProgress = true; if (listener != null) listener.onPatternStart(); }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                // every historical point, like AOSP handleActionMove
                int n = e.getHistorySize();
                for (int i = 0; i <= n; i++) {
                    float x = i < n ? e.getHistoricalX(i) : e.getX();
                    float y = i < n ? e.getHistoricalY(i) : e.getY();
                    boolean was = pattern.isEmpty();
                    addAt(x, y);
                    if (was && !pattern.isEmpty()) { inProgress = true; if (listener != null) listener.onPatternStart(); }
                }
                inX = e.getX(); inY = e.getY();
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                inProgress = false;
                invalidate();
                if (!pattern.isEmpty() && listener != null) listener.onPatternDone(new ArrayList<Integer>(pattern));
                return true;
            case MotionEvent.ACTION_CANCEL:
                clear();
                return true;
        }
        return false;
    }

    @Override protected void onDraw(Canvas c) {
        int on = wrong ? colorWrong : colorOn;
        // lines first (under the dots)
        if (!pattern.isEmpty()) {
            line.setColor(on);
            line.setAlpha(wrong ? 200 : 150);
            for (int i = 1; i < pattern.size(); i++) {
                int a = pattern.get(i - 1), b = pattern.get(i);
                c.drawLine(cx(a % 3), cy(a / 3), cx(b % 3), cy(b / 3), line);
            }
            if (inProgress) {
                int last = pattern.get(pattern.size() - 1);
                line.setAlpha(90);
                c.drawLine(cx(last % 3), cy(last / 3), inX, inY, line);
            }
        }
        float r = 7 * dp;
        for (int i = 0; i < 9; i++) {
            boolean sel = pattern.contains(i);
            float x = cx(i % 3), y = cy(i / 3);
            if (sel) {
                halo.setColor(on);
                halo.setAlpha(46);
                c.drawCircle(x, y, r * 3.1f * Math.min(scale[i], 1.3f) / 1.25f, halo);
            }
            dot.setColor(sel ? on : colorIdle);
            c.drawCircle(x, y, r * (sel ? scale[i] : 1f), dot);
        }
    }
}
