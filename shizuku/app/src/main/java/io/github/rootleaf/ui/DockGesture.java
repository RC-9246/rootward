package io.github.rootleaf.ui;

/** A pointer owns one transaction. Movement previews an option, release commits at most once. */
final class DockGesture {
    private int owner = -1, origin;
    private float downX, downY;
    private long began;
    private boolean dragging;

    /** Use physical slot edges, including the pixel remainder shared across the row. */
    static int hit(float x, float y, float width, float height, float inset, int count, boolean rtl) {
        float radius = height * .5f;
        float available = width - 2 * inset;
        if (!(x >= 0 && x < width && y >= 0 && y < height && available > 0 && count > 0)) return -1;
        float edge = Math.min(x, width - x);
        if (edge < radius && (radius-edge)*(radius-edge) + (y-radius)*(y-radius) > radius*radius) return -1;
        // Invert the exact integer edges used by ViewGroup.layout, even for odd widths.
        int pixel = Math.max(0, (int) (x - inset));
        int physical = Math.min(count - 1, (int) (((pixel + 1) * count - 1) / available));
        return rtl ? count - 1 - physical : physical;
    }

    boolean active() { return owner != -1; }
    boolean dragging() { return dragging; }

    void begin(int pointer, int option, float x, float y, long time) {
        cancel();
        if (option < 0 || pointer < 0) return;
        owner = pointer;
        origin = option;
        downX = x;
        downY = y;
        began = time;
    }

    int move(int pointer, int option, float x, float y, float slop) {
        if (!active() || pointer != owner || option < 0) {
            cancel();
            return -1;
        }
        if (!dragging) {
            float dx = Math.abs(x - downX), dy = Math.abs(y - downY);
            if (dy > slop && dy > dx) {
                cancel();
                return -1;
            }
            if (dx <= slop) return origin;
            dragging = true;
        }
        return option;
    }

    int release(int pointer, int option, float x, float y, float slop, long time, long longPress) {
        int result = move(pointer, option, x, y, slop);
        if (!dragging && time - began >= longPress) result = -1;
        cancel();
        return result;
    }

    void cancel() {
        owner = -1;
        dragging = false;
    }

    /** Exact damped response in slot units. Retargeting keeps current position and momentum. */
    static final class Spring {
        float position, velocity, target;

        void reset(float value) {
            target = position = value;
            velocity = 0f;
        }

        boolean step(float seconds) {
            if (position == target && velocity == 0f) return false;
            if (seconds >= .25f) {
                reset(target);
                return false;
            }
            double delta = position - target;
            double decay = Math.exp(-24 * seconds);
            double c = Math.cos(15 * seconds) * decay;
            double s = Math.sin(15 * seconds) * decay / 15;
            position = (float) (target + delta * c + (velocity + 24 * delta) * s);
            velocity = (float) (velocity * c - (24 * velocity + 801 * delta) * s);
            if (Math.abs(position - target) < .001f && Math.abs(velocity) < .018f) {
                reset(target);
                return false;
            }
            return true;
        }
    }
}
