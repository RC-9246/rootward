package io.github.rootleaf.ui;

import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.app.UiModeManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AdapterView;
import android.widget.Button;

/** Floating tab row. Page owners commit selection; a moving lens is only a preview. */
public final class GlassDock extends ViewGroup {
    public static final int HOME = 0, CONTROL = 1, PLAN = 2, DEVICE = 3, HISTORY = 4;
    private final int count, inset, slop;
    private final float density;
    private final boolean lowRam, flat;
    private final Choreographer clock;
    private final DockGesture touch = new DockGesture();
    private final DockGesture.Spring lens = new DockGesture.Spring();
    private final DockGesture.Spring lift = new DockGesture.Spring();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect visible = new Rect();
    private final RectF body = new RectF(), pill = new RectF();
    private final AdapterView.OnItemClickListener listener;
    private ThemePack theme;
    private Shader material, sheen;
    private int selected, pressed = -1, fill, outline, tint, focus;
    private int previousDirection, lateFrames;
    private boolean opaque, minimal, queued, simpleDevice;
    private long frameTime, slowUntil;
    private float slot, dragOrigin, pickupOffset, travel;
    private int cachedHeight;
    // A transient overload should not leave a still, visible dock looking flattened.
    private final Runnable restore = new Runnable() {
        @Override public void run() {
            slowUntil = 0;
            if (isShown()) invalidate();
        }
    };
    private final Choreographer.FrameCallback advance = new Choreographer.FrameCallback() {
        @Override public void doFrame(long timeNanos) {
            queued = false;
            if (getWindowVisibility() != VISIBLE || !isShown()) {
                finishPreview();
                return;
            }
            long delta = Math.max(1, timeNanos - frameTime);
            frameTime = timeNanos;
            if (!flat && !simpleDevice && !opaque && delta > 32_000_000L) {
                if (++lateFrames >= 2 && slowUntil == 0) {
                    slowUntil = SystemClock.uptimeMillis() + 5000;
                    postDelayed(restore, 5000);
                }
            } else lateFrames = 0;
            if (delta > 120_000_000L || Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
                // Settle only the visual state. A blocked UI thread isn't an ACTION_CANCEL.
                lens.reset(lens.target);
                lift.reset(lift.target);
                invalidate();
                return;
            }
            float seconds = delta * 1e-9f;
            boolean moving = lens.step(flat ? seconds * 1.85f : seconds);
            if (!flat) moving |= lift.step(seconds);
            invalidate();
            if (moving) schedule();
        }
    };

    public GlassDock(Context context, ThemePack theme, String[] labels, int[] icons,
            AdapterView.OnItemClickListener onSelect) {
        super(context);
        count = labels.length;
        if (count == 0 || icons.length != count) throw new IllegalArgumentException("Invalid navigation items");
        listener = onSelect;
        density = getResources().getDisplayMetrics().density;
        flat = PerformanceMode.enabled(context);
        clock = Choreographer.getInstance();
        inset = flat ? 0 : dp(5);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        ActivityManager activity = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        lowRam = activity != null && activity.isLowRamDevice();
        setWillNotDraw(false);
        setMotionEventSplittingEnabled(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        if (!flat) setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getHeight() * .5f);
            }
        });
        for (int i = 0; i < count; i++) addView(new Tab(context, i, labels[i], icons[i]));
        getChildAt(0).setSelected(true);
        setTheme(theme);
    }

    private int dp(float value) { return Math.round(value * density); }

    private static int mix(int a, int b, int percent) {
        int rest = 100 - percent;
        return Color.rgb((Color.red(a)*rest + Color.red(b)*percent)/100,
                (Color.green(a)*rest + Color.green(b)*percent)/100,
                (Color.blue(a)*rest + Color.blue(b)*percent)/100);
    }

    private static int alpha(int value, int opacity) {
        return value & 0xffffff | opacity << 24;
    }

    private static double channel(int c) {
        double v = c / 255d;
        return v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4);
    }

    private static double light(int color) {
        return .2126 * channel(Color.red(color)) + .7152 * channel(Color.green(color))
                + .0722 * channel(Color.blue(color));
    }

    private static int readable(int color, int ink, int background) {
        double base = light(background) + .05;
        for (int i = 0; i <= 100; i += 10) {
            int trial = mix(color, ink, i);
            double y = light(trial) + .05;
            if (Math.max(y, base) / Math.min(y, base) >= 4.8) return trial;
        }
        return base > .23 ? Color.BLACK : Color.WHITE;
    }

    public void setTheme(ThemePack next) {
        finishPreview();
        theme = next;
        updateMode();
        int label = readable(flat ? next.muted : mix(next.muted, next.ink, 65), next.ink, next.surface);
        fill = mix(next.soft, next.accent, 6);
        focus = readable(next.accent, next.ink, flat ? next.surface : fill);
        tint = alpha(next.accent, 38);
        outline = alpha(next.ink, 38);
        ColorStateList colors = new ColorStateList(new int[][] {
                {android.R.attr.state_selected}, {android.R.attr.state_pressed}, {}},
                new int[] {focus, focus, label});
        for (int i = 0; i < count; i++) ((Tab) getChildAt(i)).setTextColor(colors);
        buildSurface();
        invalidate();
    }

    private void updateMode() {
        if (flat) return;
        PowerManager power = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
        AccessibilityManager accessibility = (AccessibilityManager) getContext()
                .getSystemService(Context.ACCESSIBILITY_SERVICE);
        UiModeManager ui = (UiModeManager) getContext().getSystemService(Context.UI_MODE_SERVICE);
        boolean highContrast = Build.VERSION.SDK_INT >= 34 && ui != null && ui.getContrast() > .3f;
        opaque = highContrast || (accessibility != null && accessibility.isTouchExplorationEnabled());
        simpleDevice = lowRam || power != null && power.isPowerSaveMode();
        setElevation(dp(simpleDevice ? 2 : 7));
    }

    private void buildSurface() {
        cachedHeight = getHeight();
        if (flat || cachedHeight <= 0) return;
        boolean dark = light(theme.surface) < .27;
        material = new LinearGradient(0, 0, 0, cachedHeight,
                alpha(mix(theme.surface, Color.WHITE, dark ? 6 : 24), 248),
                alpha(mix(theme.surface, theme.soft, 12), 230), Shader.TileMode.CLAMP);
        sheen = new LinearGradient(0, 0, 0, cachedHeight,
                dark ? 0x52ffffff : 0xeeffffff, alpha(theme.ink, 31), Shader.TileMode.CLAMP);
    }

    /** Synchronize from the visible page, without notifying the page owner again. */
    public void select(int index, boolean animate) {
        if (index < 0 || index >= count) throw new IndexOutOfBoundsException("Unknown tab " + index);
        if (index != selected) {
            cancelTouch();
            getChildAt(selected).setSelected(false);
            selected = index;
            getChildAt(selected).setSelected(true);
        }
        if (!touch.active()) target(selected, 0, animate);
    }

    private void target(float index, float depth, boolean animate) {
        if (flat) depth = 0;
        lens.target = index;
        lift.target = depth;
        minimal = !animate || !isLaidOut() || !UiMotion.enabled(this);
        if (minimal) {
            stopFrames();
            lens.reset(index);
            lift.reset(depth);
            invalidate();
        } else if (!queued && (lens.position != index || lift.position != depth
                || lens.velocity != 0 || lift.velocity != 0)) {
            frameTime = System.nanoTime();
            schedule();
        }
    }

    private void schedule() {
        if (queued) return;
        queued = true;
        clock.postFrameCallback(advance);
    }

    private void stopFrames() {
        if (queued) clock.removeFrameCallback(advance);
        queued = false;
    }

    private void press(int index) {
        if (index == pressed) return;
        if (pressed >= 0) getChildAt(pressed).setPressed(false);
        pressed = index;
        if (index >= 0) getChildAt(index).setPressed(true);
        invalidate();
    }

    private void cancelTouch() {
        touch.cancel();
        press(-1);
    }

    private void finishPreview() {
        cancelTouch();
        stopFrames();
        lens.reset(selected);
        lift.reset(0);
        invalidate();
    }

    private boolean rtl() { return getLayoutDirection() == LAYOUT_DIRECTION_RTL; }
    private float visual(float logical) { return rtl() ? count - 1 - logical : logical; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = resolveSize(dp(86) * count + 2 * inset, widthSpec);
        int available = Math.max(0, width - 2 * inset);
        int minimum = dp(flat ? 54 : 56);
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            child.measure(MeasureSpec.makeMeasureSpec(available / count, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            minimum = Math.max(minimum, child.getMeasuredHeight());
        }
        int height = resolveSize(minimum + inset * 2, heightSpec);
        int exact = MeasureSpec.makeMeasureSpec(Math.max(0, height - inset * 2), MeasureSpec.EXACTLY);
        for (int i = 0; i < count; i++) {
            int j = rtl() ? count - i - 1 : i;
            int span = available * (j + 1) / count - available * j / count;
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(span, MeasureSpec.EXACTLY), exact);
        }
        setMeasuredDimension(width, height);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int direction = getLayoutDirection();
        if (changed || previousDirection != direction) finishPreview();
        previousDirection = direction;
        int available = Math.max(0, getWidth() - inset * 2);
        slot = (float) available / count;
        body.set(.5f, .5f, getWidth() - .5f, getHeight() - .5f);
        if (getHeight() != cachedHeight) buildSurface();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            int j = rtl() ? count - i - 1 : i;
            int left = inset + available * j / count;
            child.layout(left, inset, left + child.getMeasuredWidth(), inset + child.getMeasuredHeight());
        }
    }

    private float logicalPosition(float x) { return visual((x - inset) / slot - .5f); }

    private int hit(float x, float y) {
        int index;
        if (flat) {
            if (!(x >= 0 && x < getWidth() && y >= 0 && y < getHeight())) return -1;
            int physical = (((int) x + 1) * count - 1) / getWidth();
            index = rtl() ? count - 1 - physical : physical;
        } else index = DockGesture.hit(x, y, getWidth(), getHeight(), inset, count, rtl());
        if (index < 0) return -1;
        View child = getChildAt(index);
        return child.isEnabled() && child.getVisibility() == VISIBLE ? index : -1;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) { return true; }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int pointer = event.getPointerId(0);
        float x = event.getX(), y = event.getY();
        int item = hit(x, y);
        if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP)
                && (!getLocalVisibleRect(visible) || !visible.contains((int) x, (int) y))) item = -1;
        // A batched move can leave and re-enter the pill before this frame is drawn.
        for (int i = 0; touch.active() && i < event.getHistorySize(); i++) {
            if (hit(event.getHistoricalX(i), event.getHistoricalY(i)) < 0) {
                item = -1;
                break;
            }
        }
        if (event.getPointerCount() != 1 || !isEnabled() || !isShown() || !hasWindowFocus()
                || action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_OUTSIDE) {
            cancelTouch();
            target(selected, 0, true);
        } else if (action == MotionEvent.ACTION_DOWN) {
            cancelTouch();
            touch.begin(pointer, item, x, y, event.getEventTime());
            if (item >= 0) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                dragOrigin = logicalPosition(x);
                travel = 0;
                press(item);
                target(selected, 1f, true);
            }
        } else if (touch.active() && action == MotionEvent.ACTION_MOVE) {
            boolean wasDragging = touch.dragging();
            int over = touch.move(pointer, item, x, y, slop);
            press(over);
            if (over < 0) target(selected, 0, true);
            else if (touch.dragging()) {
                float point = logicalPosition(x);
                // Use accumulated travel, so a reversal never reattaches the initial offset.
                if (!wasDragging) pickupOffset = lens.position - dragOrigin;
                travel += Math.abs(point - dragOrigin);
                dragOrigin = point;
                float value = point + pickupOffset * Math.max(0, 1 - travel * 2.8f);
                lens.reset(Math.max(0, Math.min(count-1, value)));
                invalidate();
            }
        } else if (touch.active() && action == MotionEvent.ACTION_UP) {
            int index = touch.release(pointer, item, x, y, slop, event.getEventTime(),
                    ViewConfiguration.getLongPressTimeout());
            press(-1);
            if (index >= 0) getChildAt(index).performClick();
            target(selected, 0, true);
        }
        return true;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) finishPreview();
        else { updateMode(); invalidate(); }
    }

    @Override protected void onVisibilityChanged(View view, int visibility) {
        super.onVisibilityChanged(view, visibility);
        if (visibility != VISIBLE && touch != null) finishPreview();
    }

    @Override protected void onDetachedFromWindow() {
        finishPreview();
        if (slowUntil != 0) removeCallbacks(restore);
        slowUntil = lateFrames = 0;
        super.onDetachedFromWindow();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo.obtain(1, count, false,
                AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_SINGLE));
    }

    @Override protected void onDraw(Canvas canvas) {
        if (slot <= 0) return;
        if (flat) {
            // No translucent overlay, gradient, shadow, offscreen layer or lift animation.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(theme.surface | 0xff000000);
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
            paint.setColor(theme.rule | 0xff000000);
            canvas.drawRect(0, 0, getWidth(), Math.max(1f, .5f * density), paint);
            float x = (visual(lens.position) + .5f) * slot;
            float halfWidth = Math.min(slot * .38f, (pressed >= 0 ? 17f : 11f) * density);
            paint.setColor(focus);
            canvas.drawRect(x - halfWidth, 0, x + halfWidth, 2 * density, paint);
            return;
        }
        boolean plain = simpleDevice || opaque || !canvas.isHardwareAccelerated()
                || SystemClock.uptimeMillis() < slowUntil;
        float height = getHeight(), radius = height * .5f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(theme.surface);
        if (!plain) paint.setShader(material);
        canvas.drawRoundRect(body, radius, radius, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(outline);
        if (!plain) {
            paint.setColor(Color.WHITE);
            paint.setShader(sheen);
        }
        paint.setStrokeWidth(Math.max(1f, density * .65f));
        canvas.drawRoundRect(body, radius, radius, paint);
        paint.setShader(null);
        float press = Math.min(1, Math.max(0, lift.position));
        float stretch = plain || minimal ? 0 : Math.min(.065f, Math.abs(lens.velocity) * .003f);
        float half = slot * (.5f + stretch);
        float center = inset + (visual(lens.position) + .5f) * slot;
        float depth = minimal ? 0 : press * density * 2.2f;
        float padding = inset - depth;
        pill.set(Math.max(padding, center-half-depth), padding, Math.min(getWidth()-padding, center+half+depth), height-padding);
        float arc = pill.height() * .5f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        canvas.drawRoundRect(pill, arc, arc, paint);
        if (!plain) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(alpha(Color.WHITE, 114 + (int)(110 * press)));
            paint.setShader(sheen);
            paint.setStrokeWidth(density * (.72f + .42f * press));
            canvas.drawRoundRect(pill, arc, arc, paint);
            paint.setShader(null);
        }
        if (pressed >= 0) {
            View tab = getChildAt(pressed);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(tint);
            canvas.drawRoundRect(tab.getLeft(), inset, tab.getRight(), height-inset, arc, arc, paint);
        }
    }

    private final class Tab extends Button {
        private final Path icon;
        private final int index;
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

        Tab(Context context, int position, String label, int symbol) {
            super(context, null, 0);
            index = position;
            setBackground(null);
            setStateListAnimator(null);
            setAllCaps(false);
            setMinWidth(0);
            setMinimumWidth(0);
            setTextSize(12);
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setGravity(Gravity.CENTER);
            setMaxLines(2);
            setEllipsize(TextUtils.TruncateAt.END);
            setIncludeFontPadding(false);
            setPadding(dp(1), dp(flat ? 31 : 29), dp(1), dp(5));
            setText(label);
            setClickable(true);
            setFocusable(true);
            if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false);
            setOnClickListener(button -> {
                if (isEnabled() && isShown() && GlassDock.this.isEnabled() && hasWindowFocus()
                        && getLocalVisibleRect(visible) && listener != null) listener.onItemClick(null, button, index, index);
            });
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeJoin(Paint.Join.ROUND);
            pen.setStrokeCap(Paint.Cap.ROUND);
            icon = iconPath(symbol);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(
                    0, 1, index, 1, false, isSelected()));
        }

        @Override public boolean onKeyDown(int key, KeyEvent event) {
            if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                int delta = key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
                View neighbor = GlassDock.this.getChildAt(index + (rtl() ? -delta : delta));
                if (neighbor != null) neighbor.requestFocus();
                return true;
            }
            return super.onKeyDown(key, event);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (isFocused() && !isInTouchMode()) {
                pen.setStrokeWidth(2 * density);
                pen.setColor(focus);
                canvas.drawRoundRect(density, density, getWidth()-density, getHeight()-density,
                        getHeight()*.5f, getHeight()*.5f, pen);
            }
            int save = canvas.save();
            float iconSize = density * (flat ? 24 : 22);
            canvas.translate((getWidth() - iconSize) * .5f, 5 * density);
            canvas.scale(iconSize / 24, iconSize / 24);
            pen.setColor(getCurrentTextColor());
            pen.setStrokeWidth(isSelected() ? 2.45f : 1.95f);
            canvas.drawPath(icon, pen);
            canvas.restoreToCount(save);
        }
    }

    private static Path iconPath(int symbol) {
        Path p = new Path();
        switch (symbol) {
            case HOME:
                p.moveTo(3, 10); p.lineTo(12, 2.5f); p.lineTo(21, 10); p.lineTo(21, 19);
                p.quadTo(21, 21, 19, 21); p.lineTo(15, 21); p.lineTo(15, 14);
                p.lineTo(9, 14); p.lineTo(9, 21); p.lineTo(5, 21); p.quadTo(3, 21, 3, 19); p.close();
                break;
            case CONTROL:
                p.moveTo(3, 7); p.lineTo(6, 7); p.moveTo(12, 7); p.lineTo(21, 7);
                p.addCircle(9, 7, 3, Path.Direction.CW);
                p.moveTo(3, 17); p.lineTo(12, 17); p.moveTo(18, 17); p.lineTo(21, 17);
                p.addCircle(15, 17, 3, Path.Direction.CW);
                break;
            case PLAN:
                p.addRoundRect(3, 5, 21, 21, 4, 4, Path.Direction.CW);
                p.moveTo(8, 2); p.lineTo(8, 7); p.moveTo(16, 2); p.lineTo(16, 7);
                p.moveTo(3, 10); p.lineTo(21, 10);
                p.moveTo(8.5f, 15.5f); p.lineTo(11, 18); p.lineTo(15.5f, 13.5f);
                break;
            case DEVICE:
                p.moveTo(8, 3); p.lineTo(8, 8); p.moveTo(16, 3); p.lineTo(16, 8);
                p.moveTo(5, 8); p.lineTo(19, 8); p.lineTo(19, 11);
                p.cubicTo(19, 20, 5, 20, 5, 11); p.close();
                p.moveTo(12, 18); p.lineTo(12, 22);
                break;
            case HISTORY:
                p.arcTo(3, 3, 21, 21, 201, 303, true);
                p.moveTo(3, 4.5f); p.lineTo(3, 9); p.lineTo(7.5f, 9);
                p.moveTo(12, 7); p.lineTo(12, 12); p.lineTo(16, 14);
                break;
            default: throw new IllegalArgumentException("Unknown tab icon");
        }
        return p;
    }
}
