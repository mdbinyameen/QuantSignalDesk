package app.signals.cryptodesk;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** View builders shared by the native screens. */
abstract class DeskScreen extends Activity {
    static final int BACKGROUND = R.color.paper;
    static final int PANEL = R.color.card;
    static final int ACCENT = R.color.accent;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL), LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);

    static final String[] TABS = {"Today", "Coins", "My money", "Explore"};
    final TextView[] tabs = new TextView[TABS.length];
    /** Titles of the sections the reader has opened. */
    private final Set<String> opened = new HashSet<>();

    void open(int index) {}

    final LinearLayout tabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(getColor(BACKGROUND));
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            TextView item = new TextView(this);
            item.setText(TABS[i]);
            item.setMaxLines(1);
            // Four labels share the width, so their growth stops at 125% to keep words whole.
            item.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14 * Math.min(1.25f, getResources().getConfiguration().fontScale));
            item.setGravity(Gravity.CENTER);
            item.setOnClickListener(v -> open(index));
            tabs[i] = item;
            bar.addView(item, new LinearLayout.LayoutParams(0, dp(60), 1));
        }
        return bar;
    }

    final void selectTab(int selected) {
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setSelected(i == selected);
            tabs[i].setTypeface(i == selected ? MEDIUM : Typeface.DEFAULT);
            tabs[i].setTextColor(getColor(i == selected ? ACCENT : SignalWidget.TEXT));
        }
    }

    /** Side space that keeps content at most 680dp wide and centred on tablets and foldables. */
    static int gutter(Activity activity) {
        float spare = activity.getResources().getConfiguration().screenWidthDp - 680;
        return Math.round(Math.max(0, spare / 2) * activity.getResources().getDisplayMetrics().density);
    }

    final int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    final LinearLayout stack() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    /** A scrolling page without tabs, for screens opened from Explore. */
    final LinearLayout page(String title) {
        getWindow().setStatusBarColor(getColor(BACKGROUND));
        getWindow().setNavigationBarColor(getColor(BACKGROUND));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(BACKGROUND));
        scroll.setFillViewport(true);
        LinearLayout root = stack();
        root.setPadding(dp(24), dp(4), dp(24), dp(32));
        scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            scroll.setPadding(Math.max(gutter(this), insets.getSystemWindowInsetLeft()), insets.getSystemWindowInsetTop(),
                Math.max(gutter(this), insets.getSystemWindowInsetRight()), insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(scroll);
        TextView back = text(root, "‹ Back", 16, ACCENT, true);
        back.setMinHeight(dp(48));
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setOnClickListener(v -> finish());
        title(root, title);
        return root;
    }

    private GradientDrawable shape(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(getColor(color));
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private RippleDrawable pressable(int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(getColor(SignalWidget.RULE)), shape(color, radius), shape(color, radius));
    }

    /** The one filled surface on a screen. It holds the answer. */
    final LinearLayout answer(LinearLayout root) {
        LinearLayout panel = stack();
        panel.setPadding(dp(20), dp(16), dp(20), dp(18));
        panel.setBackground(shape(PANEL, 20));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(12), 0, dp(4));
        root.addView(panel, params);
        return panel;
    }

    /** An open group of related content, set apart by space. */
    final LinearLayout group(LinearLayout root, String title) {
        LinearLayout group = stack();
        group.setPadding(0, dp(26), 0, 0);
        if (title != null) text(group, title, 19, SignalWidget.INK, true);
        root.addView(group, new LinearLayout.LayoutParams(-1, -2));
        return group;
    }

    final void line(LinearLayout root) {
        View line = new View(this);
        line.setBackgroundColor(getColor(SignalWidget.RULE));
        root.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(.7f))));
    }

    /** A row that opens in place. The body is built only when first shown. */
    final void section(LinearLayout root, String title, String hint, Consumer<LinearLayout> build) {
        line(root);
        LinearLayout head = new LinearLayout(this), words = stack(), body = stack();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(dp(64));
        head.setPadding(0, dp(8), 0, dp(8));
        TextView name = text(words, title, 16, SignalWidget.INK, true), about = text(words, hint, 14, SignalWidget.TEXT, false), sign = new TextView(this);
        name.setPadding(0, 0, 0, dp(2));
        about.setPadding(0, 0, 0, 0);
        sign.setTextSize(24);
        sign.setTextColor(getColor(ACCENT));
        sign.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        head.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams end = new LinearLayout.LayoutParams(-2, -2);
        end.setMarginStart(dp(16));
        head.addView(sign, end);
        body.setPadding(0, 0, 0, dp(20));
        root.addView(head);
        root.addView(body);
        Runnable show = () -> {
            boolean open = opened.contains(title);
            sign.setText(open ? "–" : "+");
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            if (open && body.getChildCount() == 0) build.accept(body);
        };
        head.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
                info.addAction(opened.contains(title) ? AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE : AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);
            }
            @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (action == AccessibilityNodeInfo.ACTION_EXPAND || action == AccessibilityNodeInfo.ACTION_COLLAPSE) return host.performClick();
                return super.performAccessibilityAction(host, action, args);
            }
        });
        head.setOnClickListener(v -> {
            if (!opened.remove(title)) opened.add(title);
            show.run();
        });
        show.run();
    }

    final TextView title(LinearLayout root, String label) { return text(root, label, 30, SignalWidget.INK, true); }

    /** Large figures are light so that they stay calm next to the words. */
    final TextView figure(LinearLayout root, String value) {
        TextView view = text(root, value, 40, SignalWidget.INK, false);
        view.setTypeface(LIGHT);
        view.setPadding(0, 0, 0, 0);
        return view;
    }

    final TextView note(LinearLayout root, String label) { return text(root, label, 14, SignalWidget.TEXT, false); }

    final TextView text(LinearLayout root, String label, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextColor(getColor(color));
        view.setTextSize(size);
        view.setLineSpacing(0, size < 20 ? 1.15f : 1);
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(bold && size >= 19);
        if (bold) view.setTypeface(MEDIUM);
        view.setPadding(0, dp(4), 0, dp(5));
        root.addView(view);
        return view;
    }

    /** Side-by-side choices that show every option. They scroll sideways when they do not fit. */
    final void choice(LinearLayout root, String label, String[] options, int selected, IntConsumer pick) {
        if (label != null) note(root, label);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout line = new LinearLayout(this);
        for (int i = 0; i < options.length; i++) {
            int index = i;
            TextView item = chip(options[i], i == selected);
            item.setOnClickListener(v -> { if (index != selected) pick.accept(index); });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginEnd(dp(8));
            line.addView(item, params);
        }
        scroll.addView(line);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(6), 0, dp(10));
        root.addView(scroll, params);
        scroll.post(() -> { if (selected < line.getChildCount()) scroll.scrollTo(Math.max(0, line.getChildAt(selected).getLeft() - dp(56)), 0); });
    }

    /** Choices that can be on together. */
    final void toggles(LinearLayout root, String[] options, int[] flags, int on, IntConsumer change) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout line = new LinearLayout(this);
        for (int i = 0; i < options.length; i++) {
            int flag = flags[i];
            TextView item = chip(options[i], (on & flag) != 0);
            item.setOnClickListener(v -> change.accept(on ^ flag));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginEnd(dp(8));
            line.addView(item, params);
        }
        scroll.addView(line);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
    }

    private TextView chip(String label, boolean selected) {
        TextView item = new TextView(this);
        item.setText(label);
        item.setTextSize(15);
        item.setGravity(Gravity.CENTER);
        item.setMinHeight(dp(48));
        item.setMinWidth(dp(56));
        item.setPadding(dp(16), 0, dp(16), 0);
        item.setSelected(selected);
        item.setTypeface(selected ? MEDIUM : Typeface.DEFAULT);
        item.setTextColor(getColor(selected ? R.color.on_accent : SignalWidget.INK));
        item.setBackground(pressable(selected ? ACCENT : PANEL, 24));
        return item;
    }

    final Spinner picker(LinearLayout root, String label, String[] options, int selected) {
        TextView title = note(root, label);
        Spinner picker = new Spinner(this);
        picker.setId(View.generateViewId());
        title.setLabelFor(picker.getId());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        picker.setAdapter(adapter);
        picker.setSelection(selected);
        root.addView(picker, new LinearLayout.LayoutParams(-1, dp(48)));
        return picker;
    }

    final void button(LinearLayout root, String title, Runnable onClick) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTypeface(MEDIUM);
        button.setTextColor(getColor(ACCENT));
        button.setBackground(pressable(PANEL, 26));
        button.setStateListAnimator(null);
        button.setMinHeight(dp(52));
        button.setOnClickListener(view -> onClick.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(14), 0, dp(6));
        root.addView(button, params);
    }

    static AdapterView.OnItemSelectedListener listener(Runnable task) {
        return new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { task.run(); }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        };
    }
}
