package com.limelight.touchlayout;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputType;
import android.text.TextUtils;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;

import com.limelight.R;

/** Builds the dark panels shown on top of the stream and in the editor. */
public final class Ui {
    public interface OnValue<T> {
        void accept(T value);
    }

    interface Format {
        String format(float value);
    }

    public static final int ACCENT = 0xFFE8B866;
    public static final int ON_ACCENT = 0xFF1D1508;
    public static final int PANEL = 0xFF161A20;
    public static final int CARD = 0xFF262C36;
    public static final int TEXT = 0xFFECEFF4;
    public static final int MUTED = 0xFF9BA5B4;
    public static final int DANGER = 0xFFF0756F;

    /** Colours offered for controls. */
    static final int[] COLORS = {
            0xFFFFFFFF, 0xFFF0625D, 0xFFF2994A, 0xFFF2C94C, 0xFFE8B866, 0xFF7BD15A,
            0xFF3FC1A5, 0xFF56CCF2, 0xFF5AA9F0, 0xFFB08CF0, 0xFFF07CC0, 0xFF9BA5B4,
    };

    /** A phone that lies on its side is lower than this. */
    private static final int LOW_SCREEN_DP = 480;

    final Context context;
    final IconLibrary icons;
    private final float density;

    public Ui(Context context) {
        this(context, IconLibrary.get(context));
    }

    Ui(Context context, IconLibrary icons) {
        this.context = context;
        this.icons = icons;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    public int dp(float value) {
        return Math.round(value * density);
    }

    /** Whether the screen is so low that the keyboard leaves room for little more than a line of text. */
    public boolean isLow() {
        return context.getResources().getConfiguration().screenHeightDp < LOW_SCREEN_DP;
    }

    // Drawables

    public GradientDrawable shape(int color, float radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radiusDp * density);
        return shape;
    }

    private Drawable clickable(int color, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape(color, radiusDp),
                shape(Color.WHITE, radiusDp));
    }

    /** One of the app's glyphs as a drawable. */
    Drawable glyph(String icon, int color) {
        return new GlyphDrawable(icons.glyph(icon), color);
    }

    private static final class GlyphDrawable extends Drawable {
        private final Path path;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        GlyphDrawable(Path path, int color) {
            this.path = path;
            paint.setColor(color);
        }

        @Override
        public void draw(Canvas canvas) {
            if (path == null) {
                return;
            }
            Rect bounds = getBounds();
            float size = Math.min(bounds.width(), bounds.height());
            canvas.save();
            canvas.translate(bounds.exactCenterX() - size / 2, bounds.exactCenterY() - size / 2);
            canvas.scale(size / IconLibrary.GLYPH_SIZE, size / IconLibrary.GLYPH_SIZE);
            canvas.drawPath(path, paint);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            paint.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // Views

    public TextView text(CharSequence value, float sp, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        return view;
    }

    public TextView heading(CharSequence value) {
        TextView view = text(value, 16, TEXT);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    TextView hint(int text) {
        TextView view = text(context.getString(text), 11.5f, MUTED);
        view.setLineSpacing(0, 1.15f);
        return view;
    }

    public TextView button(int text, boolean primary, Runnable onClick) {
        return button(context.getString(text), primary, onClick);
    }

    TextView button(CharSequence text, boolean primary, Runnable onClick) {
        TextView view = text(text, 13.5f, primary ? ON_ACCENT : TEXT);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setBackground(clickable(primary ? ACCENT : CARD, 10));
        view.setPadding(dp(14), dp(6), dp(14), dp(6));
        view.setMinHeight(dp(38));
        view.setOnClickListener(v -> onClick.run());
        return view;
    }

    public TextView chip(CharSequence text, boolean selected, Runnable onClick) {
        TextView view = text(text, 13, TEXT);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(11), dp(5), dp(11), dp(5));
        view.setMinHeight(dp(34));
        view.setMinWidth(dp(40));
        view.setOnClickListener(v -> onClick.run());
        select(view, selected);
        return view;
    }

    void select(TextView chip, boolean selected) {
        chip.setBackground(clickable(selected ? ACCENT : CARD, 9));
        chip.setTextColor(selected ? ON_ACCENT : TEXT);
        chip.setSelected(selected);
    }

    public ImageView iconButton(String glyph, int description, Runnable onClick) {
        ImageView view = new ImageView(context);
        view.setImageDrawable(glyph(IconLibrary.GLYPH_PREFIX + glyph, TEXT));
        view.setBackground(clickable(CARD, 10));
        view.setPadding(dp(9), dp(9), dp(9), dp(9));
        view.setContentDescription(context.getString(description));
        view.setOnClickListener(v -> onClick.run());
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(38), dp(38)));
        return view;
    }

    /** Shows an icon of a control: a glyph in the given colour or a picture. */
    void showIcon(ImageView view, String icon, int color) {
        Bitmap picture = icons.picture(icon);
        if (picture != null) {
            view.setImageBitmap(picture);
        } else {
            view.setImageDrawable(icons.glyph(icon) == null ? null : glyph(icon, color));
        }
    }

    /** Shows a picture as it looks on a button, with round corners or as a circle. */
    public ImageView picture(Bitmap picture, float sizeDp, boolean circle) {
        RoundedBitmapDrawable drawable = RoundedBitmapDrawableFactory.create(context.getResources(), picture);
        drawable.setAntiAlias(true);
        if (circle) {
            drawable.setCircular(true);
        } else {
            drawable.setCornerRadius(dp(sizeDp) / 10f);
        }
        ImageView view = new ImageView(context);
        view.setImageDrawable(drawable);
        view.setLayoutParams(new FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return view;
    }

    public LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    public LinearLayout row() {
        LinearLayout layout = new LinearLayout(context);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    public FlowLayout flow() {
        return new FlowLayout(context, dp(6));
    }

    /** Adds a full-width child below the previous ones. */
    public <T extends View> T add(LinearLayout column, T child, float marginTop) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(marginTop);
        column.addView(child, params);
        return child;
    }

    /** Adds a child to a row. With a weight it takes the remaining space. */
    public <T extends View> T addToRow(LinearLayout row, T child, float weight) {
        LinearLayout.LayoutParams params = child.getLayoutParams() instanceof LinearLayout.LayoutParams
                ? (LinearLayout.LayoutParams) child.getLayoutParams()
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (weight > 0) {
            params.width = 0;
            params.weight = weight;
        }
        if (row.getChildCount() > 0) {
            params.setMarginStart(dp(6));
        }
        row.addView(child, params);
        return child;
    }

    TextView label(int text) {
        return text(context.getString(text), 12.5f, MUTED);
    }

    /** A labelled value with a slider and buttons for small steps. */
    View slider(int label, float min, float max, float step, float value, Format format,
                OnValue<Float> onChange, Runnable onDone) {
        return slider(label, min, max, step, value, format, onChange, onDone, null);
    }

    /** @param peek shows what is below the panel while the value changes, or null */
    View slider(int label, float min, float max, float step, float value, Format format,
                OnValue<Float> onChange, Runnable onDone, Peek peek) {
        LinearLayout column = column();
        LinearLayout header = row();
        addToRow(header, label(label), 1);
        TextView number = addToRow(header, text(format.format(value), 12.5f, TEXT), 0);
        add(column, header, 0);

        int steps = Math.round((max - min) / step);
        SeekBar bar = new SeekBar(context);
        bar.setMax(steps);
        bar.setProgress(Math.round((value - min) / step));
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF6B7583));
        bar.setThumbTintList(ColorStateList.valueOf(ACCENT));
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        bar.setContentDescription(context.getString(label));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float changed = min + progress * step;
                number.setText(format.format(changed));
                onChange.accept(changed);
                if (peek != null && !dragging) { // one of the buttons or keys
                    peek.start(column);
                    peek.endSoon();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                dragging = true;
                if (peek != null) {
                    peek.start(column);
                }
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                dragging = false;
                onDone.run();
                if (peek != null) {
                    peek.endSoon();
                }
            }
        });
        LinearLayout controls = row();
        addToRow(controls, stepButton("minus-thick", R.string.touch_decrease, bar, -1, onDone), 0);
        addToRow(controls, bar, 1);
        addToRow(controls, stepButton("plus-thick", R.string.touch_increase, bar, 1, onDone), 0);
        add(column, controls, 2);
        return column;
    }

    private View stepButton(String glyph, int description, SeekBar bar, int change, Runnable onDone) {
        ImageView button = iconButton(glyph, description, () -> {
            bar.setProgress(bar.getProgress() + change);
            onDone.run();
        });
        button.setPadding(dp(8), dp(8), dp(8), dp(8));
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
        return button;
    }

    View toggle(int label, int hint, boolean value, OnValue<Boolean> onChange) {
        LinearLayout row = row();
        LinearLayout texts = column();
        add(texts, text(context.getString(label), 13, TEXT), 0);
        if (hint != 0) {
            add(texts, hint(hint), 3);
        }
        addToRow(row, texts, 1);
        Switch view = new Switch(context);
        view.setChecked(value);
        view.setContentDescription(context.getString(label));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            int[][] states = {{android.R.attr.state_checked}, {}};
            view.setThumbTintList(new ColorStateList(states, new int[]{ACCENT, 0xFFC5CCD6}));
            view.setTrackTintList(new ColorStateList(states, new int[]{ACCENT, 0xFF6B7583}));
        }
        view.setOnCheckedChangeListener((button, checked) -> onChange.accept(checked));
        addToRow(row, view, 0);
        row.setOnClickListener(v -> view.toggle());
        return row;
    }

    /** A labelled group of chips of which one is selected. */
    View choice(int label, int[] options, int selected, OnValue<Integer> onChange) {
        LinearLayout column = column();
        add(column, label(label), 0);
        FlowLayout flow = flow();
        for (int i = 0; i < options.length; i++) {
            final int index = i;
            flow.addView(chip(context.getString(options[i]), i == selected, () -> {
                for (int j = 0; j < flow.getChildCount(); j++) {
                    select((TextView) flow.getChildAt(j), j == index);
                }
                onChange.accept(index);
            }));
        }
        add(column, flow, 5);
        return column;
    }

    View colors(int label, int selected, OnValue<Integer> onChange) {
        LinearLayout column = column();
        add(column, label(label), 0);
        FlowLayout flow = flow();
        for (int color : COLORS) {
            View swatch = new View(context);
            swatch.setContentDescription(String.format("#%06X", color & 0xFFFFFF));
            swatch.setBackground(swatch(color, color == selected));
            swatch.setOnClickListener(v -> {
                for (int j = 0; j < flow.getChildCount(); j++) {
                    flow.getChildAt(j).setBackground(swatch(COLORS[j], COLORS[j] == color));
                }
                onChange.accept(color);
            });
            flow.addView(swatch, new ViewGroup.LayoutParams(dp(34), dp(34)));
        }
        add(column, flow, 5);
        return column;
    }

    private Drawable swatch(int color, boolean selected) {
        return new Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            public void draw(Canvas canvas) {
                RectF box = new RectF(getBounds());
                box.inset(dp(4), dp(4));
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
                canvas.drawOval(box, paint);
                if (selected) {
                    box.inset(-dp(3), -dp(3));
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(2));
                    paint.setColor(TEXT);
                    canvas.drawOval(box, paint);
                }
            }

            @Override
            public void setAlpha(int alpha) {
            }

            @Override
            public void setColorFilter(ColorFilter filter) {
            }

            @Override
            public int getOpacity() {
                return PixelFormat.TRANSLUCENT;
            }
        };
    }

    // Dialogs

    public AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(new ContextThemeWrapper(context, R.style.AppTheme));
    }

    /** Asks for a line of text. */
    void prompt(int title, String initial, int maxLength, OnValue<String> onText) {
        prompt(title, 0, initial, maxLength, 1, onText);
    }

    /** @param hint a text for an empty field or 0 */
    void prompt(int title, int hint, String initial, int maxLength, int lines, OnValue<String> onText) {
        AlertDialog.Builder builder = dialog();
        EditText input = new EditText(builder.getContext());
        input.setText(initial);
        input.setSelectAllOnFocus(true);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        boolean low = isLow();
        if (lines > 1) { // the text is wrapped, but the key for a new line still finishes it
            input.setHorizontallyScrolling(false);
            input.setMaxLines(low ? Math.min(lines, 2) : lines);
        }
        if (hint != 0) {
            input.setHint(hint);
        }
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxLength)});
        // Otherwise the keyboard may fill a lying screen and hide everything but its own field
        input.setImeOptions(EditorInfo.IME_FLAG_NO_FULLSCREEN);
        AlertDialog[] shown = new AlertDialog[1];
        Runnable done = () -> {
            shown[0].dismiss();
            onText.accept(input.getText().toString().trim());
        };
        if (low) {
            // The keyboard would cover the field of a normal dialog, which has a title and is in the middle
            LinearLayout column = column();
            column.setPadding(dp(16), dp(8), dp(12), dp(8));
            add(column, label(title), 0);
            LinearLayout line = row();
            addToRow(line, input, 1);
            addToRow(line, button(android.R.string.cancel, false, () -> shown[0].dismiss()), 0);
            addToRow(line, button(android.R.string.ok, true, done), 0);
            add(column, line, 0);
            builder.setView(column);
        } else {
            FrameLayout frame = new FrameLayout(context);
            frame.setPadding(dp(20), dp(8), dp(20), 0);
            frame.addView(input);
            builder.setTitle(title).setView(frame)
                    .setPositiveButton(android.R.string.ok, (d, which) -> done.run())
                    .setNegativeButton(android.R.string.cancel, null);
        }
        AlertDialog dialog = shown[0] = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            if (low) {
                dialog.getWindow().setGravity(Gravity.TOP);
                dialog.getWindow().setBackgroundDrawable(shape(PANEL, 14)); // without the usual margin
            }
        }
        input.setOnEditorActionListener((view, action, event) -> {
            done.run();
            return true;
        });
        dialog.show();
        input.requestFocus();
    }

    public void confirm(CharSequence message, int action, Runnable onConfirmed) {
        dialog().setMessage(message)
                .setPositiveButton(action, (dialog, which) -> onConfirmed.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * Asks before a game is added a second time, for example under its name in another language. The user
     * can add a layout to the existing game instead.
     */
    void checkNewGame(LayoutStore store, String name, OnValue<TouchGame> onExisting, Runnable onNew) {
        TouchGame existing = store.findGame(name);
        if (existing == null) {
            onNew.run();
            return;
        }
        dialog().setMessage(context.getString(R.string.touch_game_exists, name, existing.name))
                .setPositiveButton(R.string.touch_add_to_existing, (dialog, which) -> onExisting.accept(existing))
                .setNegativeButton(R.string.touch_create_anyway, (dialog, which) -> onNew.run())
                .setNeutralButton(android.R.string.cancel, null)
                .show();
    }
}
