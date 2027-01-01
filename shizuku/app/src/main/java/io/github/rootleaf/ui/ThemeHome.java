package io.github.rootleaf.ui;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.RippleDrawable;
import io.local.rootward.shizuku.CareTrendsActivity;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.PathShape;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Themed home panels for live readings and charge policy. */
public final class ThemeHome extends LinearLayout {
    private static final int MATCH = LayoutParams.MATCH_PARENT, WRAP = LayoutParams.WRAP_CONTENT;
    private static final long WINDOW = 120_000L;

    private static final class Sample {
        final long time;
        final double primary, secondary;
        Sample(long time, double primary, double secondary) {
            this.time = time; this.primary = primary; this.secondary = secondary;
        }
        double value(boolean alternate) { return alternate ? secondary : primary; }
    }

    /** Bounded foreground view data. No Activity, View, timer or service is retained. */
    public static final class Readings {
        private final ArrayDeque<Sample> points = new ArrayDeque<>();
        private long selectedTime;
        private boolean alternate;
        public void add(long time, double primary, double secondary) {
            if (!points.isEmpty() && points.getLast().time > time) {
                points.clear();
                selectedTime = 0;
            }
            while (!points.isEmpty() && time - points.getFirst().time > WINDOW) points.removeFirst();
            if (points.isEmpty() || time - points.getLast().time >= 1000)
                points.addLast(new Sample(time, primary, secondary));
        }
        private Sample nearest(long at) {
            Sample best = null;
            for (Sample point : points)
                if (best == null || Math.abs(point.time - at) < Math.abs(best.time - at)) best = point;
            return best;
        }
    }

    private final Activity activity;
    private final ThemePack pack;
    private final Readings readings;
    private final boolean battery;
    private final String first, second;
    private final DateFormat clock = DateFormat.getTimeInstance(DateFormat.MEDIUM);
    private TextView mainValue, otherValue, status, detail, journal, cursorValue;
    private TextView chargeState, chargeRule;
    private ChargeArc gauge;
    private Button primaryMetric, secondaryMetric;
    private SlidingSelection metrics;
    private Plot plot;
    private Button planner;
    private final boolean english;

    private String t(String zh, String en) { return english ? en : zh; }

    public ThemeHome(Activity activity, ThemePack pack, Readings readings, boolean battery,
                     String actionName, Runnable action, String moreName, Runnable more) {
        this(activity, pack, readings, battery, actionName, action, moreName, more, null);
    }

    public ThemeHome(Activity activity, ThemePack pack, Readings readings, boolean battery,
                     String actionName, Runnable action, String moreName, Runnable more, Runnable healthDetails) {
        super(activity);
        this.activity = activity; this.pack = pack; this.readings = readings; this.battery = battery;
        english = CareLanguage.english(activity);
        first = battery ? t("当前电量", "Battery level") : "可用运存";
        second = battery ? t("电池温度", "Temperature") : "内存压力";
        setOrientation(VERTICAL);
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp(4));
        TextView title = label(title(), pack.titleSize, pack.ink, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        header.addView(title, new LayoutParams(0, WRAP, 1));
        Button picker = button(t("主题包", "Theme"), () -> ThemePack.choose(activity));
        picker.setContentDescription(t("主题包，当前", "Theme, current ") + CareLanguage.themeName(activity, pack.design));
        Button language = button(t("语言", "EN"), () -> CareLanguage.choose(activity));
        language.setContentDescription("语言 / Language");
        language.setMinWidth(dp(48));
        for (Button tool : new Button[]{language, picker}) {
            tool.setMinWidth(dp(48));
            tool.setBackground(new RippleDrawable(ColorStateList.valueOf(pack.rule),
                    pack.shape(activity, pack.surface, false), null));
            tool.setPadding(dp(10), dp(5), dp(10), dp(5));
        }
        LayoutParams languageBounds = new LayoutParams(WRAP, WRAP);
        languageBounds.setMarginEnd(dp(6));
        header.addView(language, languageBounds);
        header.addView(picker, new LayoutParams(WRAP, WRAP));
        addView(header);
        LinearLayout panel = panel(pack.design == ThemePack.Design.NATIVE ? pack.soft : pack.surface);
        switch (pack.design) {
            case CHARGE_OVERVIEW:
                panel.setBackground(pack.shape(activity, pack.surface, false));
                panel.setPadding(dp(18), dp(16), dp(18), dp(8));
                LinearLayout head = new LinearLayout(activity);
                head.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout data = new LinearLayout(activity);
                data.setOrientation(VERTICAL);
                addLabel(data, first, 14, pack.muted, true);
                mainValue = addLabel(data, "—", 46, pack.ink, true);
                mainValue.setFontFeatureSettings("tnum");
                mainValue.setIncludeFontPadding(false);
                mainValue.setLetterSpacing(-.035f);
                chargeState = label(t("状态待确认", "Checking"), 14, pack.accent, true);
                chargeState.setPadding(dp(10),dp(4),dp(10),dp(4));
                chargeState.setBackground(pack.shape(activity,pack.soft,false));
                data.addView(chargeState, new LayoutParams(WRAP,WRAP));
                head.addView(data, new LayoutParams(0,WRAP,1));
                float scale=getResources().getConfiguration().fontScale;
                int sw=getResources().getConfiguration().screenWidthDp;
                if (!PerformanceMode.enabled(activity) && scale<=1.3f && sw>=340) {
                    gauge = new ChargeArc();
                    int size = dp(sw>=390 && scale<1.16f ? 102 : 76);
                    head.addView(gauge,new LayoutParams(size,size));
                }
                panel.addView(head, new LayoutParams(MATCH, WRAP));
                chargeRule = addLabel(panel, "", 15, pack.ink, false);
                chargeRule.setPadding(0, dp(12), 0, dp(12));
                break;
            case JOURNAL:
                mainValue = field(panel, first, 23);
                addLabel(panel, battery ? t("最近充电记录", "Recent readings") : "最近运存记录", 16, pack.accent, true);
                journal = addLabel(panel, "", 15, pack.ink, false);
                break;
            case INSTRUMENT:
                mainValue = field(panel, first, 28);
                otherValue = field(panel, second, 23);
                addPlot(panel, false);
                detail = addLabel(panel, "", 14, pack.muted, false);
                break;
            case HEALTH:
                mainValue = field(panel, first, 35);
                addPlot(panel, false);
                panel = panel(pack.surface);
                addLabel(panel, battery ? t("养护状态", "Care status") : "自动监控", 16, pack.accent, true);
                status = addLabel(panel, "", 17, pack.ink, false);
                break;
            case SETTINGS:
                mainValue = field(panel, battery ? t("电池读数", "Battery readings") : "运存读数", 18);
                status = addLabel(panel, "", 15, pack.muted, false);
                panel = panel(pack.surface);
                addLabel(panel, battery ? t("电量与养护", "Battery care") : "监控与记录", 15, pack.accent, true);
                break;
            case STOCKS:
                metrics = new SlidingSelection(activity, pack.soft, pack.radius,
                        ColorStateList.valueOf((pack.accent & 0x00ffffff) | 0x28000000));
                primaryMetric = button(first, () -> setMetric(false));
                secondaryMetric = button(second, () -> setMetric(true));
                metrics.addOption(primaryMetric);
                metrics.addOption(secondaryMetric);
                panel.addView(metrics);
                cursorValue = addLabel(panel, "", 21, pack.ink, true);
                addPlot(panel, true);
                addLabel(panel, t("最近两分钟 · 拖动曲线查看读数", "Last 2 min · Drag to inspect"), 13, pack.muted, false);
                setMetric(readings.alternate);
                break;
            default:
                mainValue = field(panel, first, 34);
                status = addLabel(panel, "", 15, pack.ink, false);
        }
        LinearLayout links = new LinearLayout(activity);
        boolean stack = pack.design == ThemePack.Design.SETTINGS
                || getResources().getConfiguration().fontScale >= 1.4f
                || getResources().getConfiguration().screenWidthDp < 340;
        links.setOrientation(stack ? VERTICAL : HORIZONTAL);
        for (Button link : new Button[]{button(actionName, action), button(moreName, more)}) {
            if (pack.design == ThemePack.Design.SETTINGS) {
                if (links.getChildCount() > 0) {
                    View separator = new View(activity);
                    separator.setBackgroundColor(pack.rule);
                    links.addView(separator, new LayoutParams(MATCH, Math.max(1, dp(0.5f))));
                }
                link.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                link.setTextColor(pack.ink);
                link.setTextSize(16);
                Path path = new Path();
                path.moveTo(3, 2); path.lineTo(8, 7); path.lineTo(3, 12);
                ShapeDrawable arrow = new ShapeDrawable(new PathShape(path, 11, 14));
                arrow.getPaint().setStyle(Paint.Style.STROKE);
                arrow.getPaint().setStrokeWidth(1.6f);
                arrow.getPaint().setColor(pack.muted);
                arrow.setAutoMirrored(true);
                arrow.setBounds(0, 0, dp(11), dp(14));
                link.setCompoundDrawablesRelative(null, null, arrow, null);
            }
            links.addView(link, stack ? new LayoutParams(MATCH, WRAP) : new LayoutParams(0, WRAP, 1));
        }
        if (pack.design != ThemePack.Design.SETTINGS) {
            View line = new View(activity);
            line.setBackgroundColor(pack.rule);
            panel.addView(line, new LayoutParams(MATCH,1));
        }
        panel.addView(links);
        if (healthDetails != null) {
            LinearLayout quick = new LinearLayout(activity);
            if (PerformanceMode.enabled(activity) || getResources().getConfiguration().fontScale >= 1.45f)
                quick.setBackground(pack.shape(activity, pack.surface, false));
            quick.setBaselineAligned(false);
            boolean vertical = getResources().getConfiguration().fontScale >= 1.45f
                    || getResources().getConfiguration().screenWidthDp < 330;
            quick.setOrientation(vertical ? VERTICAL : HORIZONTAL);
            shortcut(quick, t("电池健康详情", "Battery health"), healthDetails, 0, vertical);
            shortcut(quick, t("历史趋势", "Trends"), () -> CareTrendsActivity.open(activity), 1, vertical);
            planner = shortcut(quick, t("补电规划", "Planner"), null, 2, vertical);
            planner.setVisibility(GONE);
            LayoutParams slot = new LayoutParams(MATCH, WRAP);
            slot.topMargin = dp(10);
            addView(quick, slot);
        }
    }

    public void setPlanner(Runnable open) {
        if (planner == null) return;
        planner.setVisibility(VISIBLE);
        planner.setOnClickListener(v -> open.run());
    }

    private Button shortcut(LinearLayout row, String name, Runnable action, int icon, boolean vertical) {
        Button item = button(name, action);
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(pack.rule),
                PerformanceMode.enabled(activity) ? null : pack.shape(activity, pack.surface, false), null));
        item.setTextSize(13);
        item.setTypeface(pack.titleFace);
        item.setGravity(vertical ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
        item.setPadding(dp(vertical ? 14 : 3), dp(13), dp(vertical ? 14 : 3), dp(13));
        Path strokes = new Path();
        if (icon == 0) {
            strokes.moveTo(12, 21);
            strokes.cubicTo(8, 17, 2, 13, 2, 8);
            strokes.cubicTo(2, 2, 9, 1, 12, 6);
            strokes.cubicTo(15, 1, 22, 2, 22, 8);
            strokes.cubicTo(22, 13, 16, 17, 12, 21);
            strokes.moveTo(6, 11); strokes.lineTo(9, 11); strokes.lineTo(11, 8);
            strokes.lineTo(13, 14); strokes.lineTo(15, 11); strokes.lineTo(18, 11);
        } else if (icon == 1) {
            strokes.moveTo(3, 4); strokes.lineTo(3, 20); strokes.lineTo(21, 20);
            strokes.moveTo(6, 15); strokes.lineTo(11, 10); strokes.lineTo(14, 13); strokes.lineTo(21, 6);
        } else {
            strokes.addCircle(12, 13, 8, Path.Direction.CW);
            strokes.moveTo(12, 8); strokes.lineTo(12, 13); strokes.lineTo(15, 15);
            strokes.moveTo(3, 6); strokes.lineTo(7, 2);
            strokes.moveTo(17, 2); strokes.lineTo(21, 6);
        }
        ShapeDrawable glyph = new ShapeDrawable(new PathShape(strokes, 24, 24));
        Paint brush = glyph.getPaint();
        brush.setColor(pack.accent);
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeJoin(Paint.Join.ROUND);
        brush.setStrokeCap(Paint.Cap.ROUND);
        brush.setStrokeWidth(1.8f);
        glyph.setBounds(0, 0, dp(22), dp(22));
        item.setCompoundDrawablesRelative(vertical ? glyph : null, vertical ? null : glyph, null, null);
        item.setCompoundDrawablePadding(dp(vertical ? 12 : 5));
        LayoutParams slot = vertical ? new LayoutParams(MATCH, WRAP) : new LayoutParams(0, MATCH, 1);
        if (!vertical && icon != 0) slot.setMarginStart(dp(8));
        row.addView(item, slot);
        return item;
    }

    /** The numeric label is the sole accessibility node. No interpolated readings. */
    private final class ChargeArc extends View {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF bounds = new android.graphics.RectF();
        private final Path cell = new Path();
        private int value = -1;
        ChargeArc() {
            super(activity);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setClickable(false);
            brush.setStrokeCap(Paint.Cap.ROUND);
            brush.setStrokeJoin(Paint.Join.ROUND);
        }
        void setLevel(double pct) {
            int next = pct >= 0 && pct <= 100 ? (int)Math.round(pct) : -1;
            if (next != value) { value = next; invalidate(); }
        }
        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            float r = Math.min(w,h)*.5f;
            bounds.set(-r*.86f,-r*.86f,r*.86f,r*.86f);
            cell.rewind();
            cell.addRoundRect(-r*.36f,-r*.19f,r*.30f,r*.19f,r*.09f,r*.09f,Path.Direction.CW);
            cell.moveTo(r*.40f,-r*.053f);cell.lineTo(r*.40f,r*.053f);
        }
        @Override protected void onDraw(Canvas c) {
            c.save();
            float r = Math.min(getWidth(),getHeight())*.5f;
            c.translate(getWidth()*.5f,getHeight()*.5f);
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(r*.19f);
            brush.setColor(pack.soft);
            c.drawOval(bounds,brush);
            brush.setColor(value<0 ? pack.muted:pack.accent);
            if(value>0) c.drawArc(bounds,-90,value*3.6f,false,brush);
            brush.setStrokeWidth(r*.048f);
            c.drawPath(cell,brush);
            if(value>0){
                brush.setStyle(Paint.Style.FILL);
                c.drawRoundRect(-.295f*r,-.125f*r,r*(-.295f+.0053f*value),.125f*r,r*.04f,r*.04f,brush);
            }
            c.restore();
        }
    }

    private String title() {
        switch (pack.design) {
            case CHARGE_OVERVIEW: return t("充电一览", "Overview");
            case JOURNAL: return battery ? t("充电手记", "Journal") : "运存手记";
            case INSTRUMENT: return battery ? t("电池仪表", "Instruments") : "运存仪表";
            case HEALTH: return t("摘要", "Summary");
            case SETTINGS: return battery ? t("充电设置", "Charging") : "运存设置";
            case STOCKS: return battery ? t("电池趋势", "Live trends") : "运存趋势";
            default: return battery ? t("电池概览", "Battery") : "运存概览";
        }
    }
    private int dp(float raw) { return Math.round(raw * getResources().getDisplayMetrics().density); }
    private LinearLayout panel(int fill) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(VERTICAL);
        panel.setBackground(pack.shape(activity, fill, pack.design == ThemePack.Design.INSTRUMENT));
        panel.setPadding(dp(14), dp(10), dp(14), dp(10));
        LayoutParams lp = new LayoutParams(MATCH, WRAP);
        lp.topMargin = dp(8);
        addView(panel, lp);
        return panel;
    }
    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(text); view.setTextSize(size); view.setTextColor(color);
        if (bold) view.setTypeface(pack.titleFace);
        view.setPadding(0, dp(2), 0, dp(2));
        return view;
    }
    private TextView addLabel(LinearLayout parent, String text, int size, int color, boolean bold) {
        TextView view = label(text, size, color, bold);
        parent.addView(view);
        return view;
    }
    private TextView field(LinearLayout parent, String name, int size) {
        addLabel(parent, name, 14, pack.accent, true);
        return addLabel(parent, "—", size, pack.ink, true);
    }
    private Button button(String text, Runnable callback) {
        Button button = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        button.setText(text); button.setAllCaps(false); button.setSingleLine(false);
        button.setTextSize(14); button.setTextColor(pack.accent); button.setMinHeight(dp(48));
        button.setMinWidth(0); button.setMinimumWidth(0); button.setPadding(dp(6), dp(3), dp(6), dp(3));
        if (callback != null) button.setOnClickListener(v -> callback.run());
        return button;
    }
    public static void setTextIfChanged(TextView view, String text) {
        if (view != null && !text.contentEquals(view.getText())) view.setText(text);
    }
    private String number(double value, boolean alt) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "—";
        if (battery) return alt ? String.format(Locale.ROOT, "%.1f °C", value) : Math.round(value) + "%";
        return alt ? String.format(Locale.ROOT, "%.1f%%", value) : String.format(Locale.ROOT, "%.2f GiB", value);
    }
    public void update(double primary, double secondary, String state, String diagnostic, String event) {
        if (gauge != null) gauge.setLevel(primary);
        if (mainValue != null) setTextIfChanged(mainValue, number(primary, false));
        if (otherValue != null) setTextIfChanged(otherValue, number(secondary, true));
        setTextIfChanged(status, state); setTextIfChanged(detail, diagnostic);
        showJournalEvent(event);
        if (plot != null) plot.refresh();
    }
    public void showJournalEvent(String event) {
        if (journal == null) return;
        StringBuilder entries = new StringBuilder(event);
        java.util.Iterator<Sample> newest = readings.points.descendingIterator();
        long previous = Long.MAX_VALUE;
        int count = 0;
        while (newest.hasNext() && count < 3) {
            Sample sample = newest.next();
            if (count > 0 && previous - sample.time < 15_000) continue;
            if (entries.length() > 0) entries.append('\n');
            entries.append(clock.format(new Date(sample.time))).append("  ").append(first)
                    .append("  ").append(number(sample.primary, false));
            previous = sample.time; count++;
        }
        setTextIfChanged(journal, entries.length() == 0 ? t("等待记录", "Waiting for readings") : entries.toString());
    }
    public void showChargingOverview(String state, String rule) {
        setTextIfChanged(chargeState, state);
        if (chargeRule == null || rule.contentEquals(chargeRule.getText())) return;
        int firstLine = rule.indexOf('\n');
        if (firstLine < 0) {
            chargeRule.setText(rule);
        } else {
            SpannableString text = new SpannableString(rule);
            text.setSpan(new StyleSpan(Typeface.BOLD), 0, firstLine, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            chargeRule.setText(text);
        }
    }
    private void setMetric(boolean alternate) {
        boolean changed = readings.alternate != alternate;
        readings.alternate = alternate;
        metrics.select(alternate ? 1 : 0);
        primaryMetric.setTypeface(alternate ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
        secondaryMetric.setTypeface(alternate ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        primaryMetric.setTextColor(alternate ? pack.muted : pack.accent);
        secondaryMetric.setTextColor(alternate ? pack.accent : pack.muted);
        plot.refresh();
        if (changed) UiMotion.enter(plot, 0);
    }
    private void addPlot(LinearLayout parent, boolean interactive) {
        plot = new Plot(interactive);
        parent.addView(plot, new LayoutParams(MATCH, dp(interactive ? 96 : 48)));
    }

    /** The native seek bar provides touch, keyboard and accessibility range semantics. */
    private final class Plot extends SeekBar {
        final boolean interactive;
        final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path line = new Path();
        private final float[] segmentStarts = new float[2 * (1 + (int) (WINDOW / 1000))];
        private int startCount, chartWidth = -1, chartHeight;
        private Sample firstDrawn, lastDrawn, cursor;
        private boolean alternateDrawn, cursorAlternate;
        private double low, range;
        private float left, right, top, bottom;

        Plot(boolean interactive) {
            super(activity);
            this.interactive = interactive;
            setMax(120); setPadding(dp(6), 0, dp(6), 0);
            setFocusable(interactive);
            setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            if (!interactive) {
                setEnabled(false);
                setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
            setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
                public void onStartTrackingTouch(SeekBar view) {}
                public void onStopTrackingTouch(SeekBar view) {}
                public void onProgressChanged(SeekBar view, int progress, boolean fromUser) {
                    if (!fromUser || readings.points.isEmpty()) return;
                    long begin = readings.points.getFirst().time;
                    long end = readings.points.getLast().time;
                    readings.selectedTime = progress == getMax() ? 0
                            : readings.nearest(begin + (end - begin) * progress / getMax()).time;
                    refresh();
                }
            });
        }
        private Sample selected() {
            if (readings.points.isEmpty()) return null;
            if (!interactive || readings.selectedTime == 0 || readings.selectedTime < readings.points.getFirst().time)
                return readings.points.getLast();
            return readings.nearest(readings.selectedTime);
        }
        void refresh() {
            if (interactive) {
                Sample point = selected();
                if (point != cursor || cursorAlternate != readings.alternate || getContentDescription() == null) {
                    cursor = point;
                    cursorAlternate = readings.alternate;
                    String description = point == null ? t("等待前台采样", "Waiting for a reading") : clock.format(new Date(point.time))
                            + "  " + number(point.value(cursorAlternate), cursorAlternate);
                    setTextIfChanged(cursorValue, description);
                    setContentDescription((cursorAlternate ? second : first) + t("趋势，", " trend, ") + description);
                }
                if (point != null) {
                    long start = readings.points.getFirst().time, span = readings.points.getLast().time - start;
                    if (span > 0) setProgress(Math.round((point.time-start)*getMax()/(float)span));
                }
            }
            postInvalidateOnAnimation();
        }
        private boolean step(int direction) {
            Sample here = selected();
            if (here == null) return false;
            Sample next = null;
            for (Sample candidate : readings.points) {
                if (direction > 0 && candidate.time > here.time) { next = candidate; break; }
                if (direction < 0 && candidate.time < here.time) next = candidate;
            }
            if (next == null) return false;
            readings.selectedTime = next == readings.points.getLast() ? 0 : next.time;
            refresh();
            return true;
        }
        @Override public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
            if (interactive && keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) return step(-1);
            if (interactive && keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) return step(1);
            return super.onKeyDown(keyCode, event);
        }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (!interactive) return;
            if (Build.VERSION.SDK_INT == 23) {
                // Marshmallow can clear a pooled RangeInfo when sending it to an accessibility service.
                info.setRangeInfo(null);
                if (cursor != null) {
                    String position;
                    if (cursor == readings.points.peekLast()) position = t("最新采样", "Latest sample");
                    else if (cursor == readings.points.peekFirst()) position = t("最早采样", "First sample");
                    else position = t("位置 ", "Position ") + Math.round(100f * getProgress() / getMax()) + "%";
                    info.setContentDescription(getContentDescription() + "，" + position);
                }
            } else if (info.getRangeInfo() == null) {
                info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(
                        AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0, getMax(), getProgress()));
            }
        }
        @Override public boolean performAccessibilityAction(int action, android.os.Bundle args) {
            if (interactive && action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return step(1);
            if (interactive && action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) return step(-1);
            return super.performAccessibilityAction(action, args);
        }
        private float x(Sample p) {
            long span = Math.max(1, lastDrawn.time - firstDrawn.time);
            return left + (right - left) * (p.time - firstDrawn.time) / span;
        }

        private float y(double value) {
            return bottom - (bottom - top) * (float) ((value - low) / range);
        }

        // A cursor move reuses the same path. Samples are immutable and ordered by time.
        private void updatePath(Sample first, Sample last, boolean alternate) {
            firstDrawn = first;
            lastDrawn = last;
            alternateDrawn = alternate;
            chartWidth = getWidth();
            chartHeight = getHeight();
            left = getPaddingLeft();
            right = chartWidth - getPaddingRight();
            top = dp(7);
            bottom = chartHeight - dp(7);
            line.rewind();
            startCount = 0;
            double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
            for (Sample p : readings.points) {
                double v = p.value(alternate);
                if (Double.isNaN(v) || Double.isInfinite(v)) continue;
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            if (first == null || min > max || right <= left || bottom <= top) return;
            double padding = Math.max((max - min) * 0.1, battery || alternate ? 0.5 : 0.063);
            low = min - padding;
            range = max + padding - low;
            long previous = 0;
            for (Sample p : readings.points) {
                double v = p.value(alternate);
                if (Double.isNaN(v) || Double.isInfinite(v)) { previous = 0; continue; }
                float px = x(p), py = y(v);
                if (previous != 0 && p.time - previous <= (battery ? 25_000 : 3_000)) line.lineTo(px, py);
                else {
                    line.moveTo(px, py);
                    segmentStarts[startCount++] = px;
                    segmentStarts[startCount++] = py;
                }
                previous = p.time;
            }
        }

        @Override protected synchronized void onDraw(Canvas canvas) {
            Sample first = readings.points.peekFirst(), last = readings.points.peekLast();
            boolean alternate = interactive && readings.alternate;
            if (firstDrawn != first || lastDrawn != last || alternateDrawn != alternate
                    || chartWidth != getWidth() || chartHeight != getHeight()) updatePath(first, last, alternate);
            if (startCount == 0) return;
            pen.setColor(pack.rule);
            pen.setStrokeWidth(dp(1));
            canvas.drawLine(left, bottom, right, bottom, pen);
            if (interactive) canvas.drawLine(left, top, right, top, pen);
            pen.setColor(pack.accent);
            pen.setStrokeWidth(dp(2));
            pen.setStyle(Paint.Style.STROKE);
            canvas.drawPath(line, pen);
            pen.setStyle(Paint.Style.FILL);
            for (int i = 0; i < startCount; i += 2)
                canvas.drawCircle(segmentStarts[i], segmentStarts[i + 1], dp(2), pen);
            Sample marked = interactive ? cursor : last;
            if (marked == null) return;
            double value = marked.value(alternate);
            if (Double.isNaN(value) || Double.isInfinite(value)) return;
            float px = x(marked);
            if (interactive) {
                pen.setStrokeWidth(dp(1));
                canvas.drawLine(px, top, px, bottom, pen);
            }
            canvas.drawCircle(px, y(value), dp(3), pen);
        }
    }
}
