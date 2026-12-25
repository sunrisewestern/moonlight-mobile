package com.limelight.touchlayout;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.limelight.R;

import java.util.ArrayList;
import java.util.List;

/**
 * The games and their layouts. Layouts can be dragged to another place, also in another game. While a
 * game is dragged, only the names of the games are in the list, so that they are close together.
 */
@SuppressLint("ViewConstructor")
final class LayoutList extends RecyclerView {
    interface Listener {
        void onOpen(TouchLayout layout);

        void onNewLayout(TouchGame game);

        void onGameActions(TouchGame game);

        void onLayoutActions(TouchGame game, TouchLayout layout);

        /** The library has another order now. */
        void onSorted();
    }

    private static final float PREVIEW_ASPECT = 2.1f;
    private static final int TOP = 0;
    private static final int GAME = 1;
    private static final int LAYOUT = 2;
    private static final int PADDING = 10;

    private final Ui ui;
    private final TouchLibrary library;
    private final ElementRenderer renderer;
    private final Listener listener;
    private final GridLayoutManager manager;
    private final Adapter adapter = new Adapter();
    private final ItemTouchHelper helper = new ItemTouchHelper(new Sorting());
    /** What is above the games. */
    private View top;
    /** The view above the games, each game and after each game its layouts. */
    private List<Object> rows = new ArrayList<>();
    /** Only the games are in the list. */
    private boolean collapsed;

    LayoutList(Ui ui, TouchLibrary library, ElementRenderer renderer, Listener listener) {
        super(ui.context);
        this.ui = ui;
        this.library = library;
        this.renderer = renderer;
        this.listener = listener;
        manager = new GridLayoutManager(ui.context, 1);
        manager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return adapter.getItemViewType(position) == LAYOUT ? 1 : manager.getSpanCount();
            }
        });
        setClipToPadding(false);
        setNormalPadding();
        setLayoutManager(manager);
        setAdapter(adapter);
        helper.attachToRecyclerView(this);
    }

    private void setNormalPadding() {
        setPadding(ui.dp(PADDING), ui.dp(12), ui.dp(PADDING), ui.dp(24));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int columns = Math.max(1, (MeasureSpec.getSize(widthSpec) - 2 * ui.dp(PADDING)) / ui.dp(250));
        if (columns != manager.getSpanCount()) {
            manager.setSpanCount(columns);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    /** Shows the library as it is now. */
    @SuppressLint("NotifyDataSetChanged")
    void refresh(View top) {
        this.top = top;
        collapsed = false;
        setNormalPadding();
        rows = new ArrayList<>();
        rows.add(top);
        for (TouchGame game : library.games) {
            rows.add(game);
            rows.addAll(game.layouts);
        }
        adapter.notifyDataSetChanged();
    }

    /** The game that the row belongs to. */
    private TouchGame gameAt(int position) {
        for (int i = position; i >= 0; i--) {
            if (rows.get(i) instanceof TouchGame) {
                return (TouchGame) rows.get(i);
            }
        }
        return null;
    }

    // Rows

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(View view) {
            super(view);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            Object row = rows.get(position);
            return row instanceof TouchGame ? GAME : row instanceof TouchLayout ? LAYOUT : TOP;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout frame = new FrameLayout(getContext());
            RecyclerView.LayoutParams params = new GridLayoutManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMargins(ui.dp(6), ui.dp(viewType == GAME ? 14 : viewType == LAYOUT ? 6 : 0),
                    ui.dp(6), ui.dp(viewType == LAYOUT ? 6 : 0));
            frame.setLayoutParams(params);
            return new Holder(frame);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Object row = rows.get(position);
            View content = top;
            if (row instanceof TouchGame) {
                content = gameView(holder, (TouchGame) row);
            } else if (row instanceof TouchLayout) {
                content = layoutView(holder, (TouchLayout) row);
            } else if (top.getParent() != null) {
                ((ViewGroup) top.getParent()).removeView(top);
            }
            ((ViewGroup) holder.itemView).removeAllViews();
            ((ViewGroup) holder.itemView).addView(content);
        }
    }

    /** Touching it starts dragging without waiting. */
    @SuppressLint("ClickableViewAccessibility")
    private View handle(Holder holder) {
        ImageView handle = new ImageView(getContext());
        handle.setImageDrawable(ui.glyph(IconLibrary.GLYPH_PREFIX + "drag", Ui.MUTED));
        handle.setPadding(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(8));
        handle.setContentDescription(getContext().getString(R.string.touch_drag_to_sort));
        handle.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(34), ui.dp(38)));
        handle.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                helper.startDrag(holder);
            }
            return false;
        });
        return handle;
    }

    private boolean drag(Holder holder) {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        helper.startDrag(holder);
        return true;
    }

    private View gameView(Holder holder, TouchGame game) {
        LinearLayout header = ui.row();
        ui.addToRow(header, handle(holder), 0);
        LinearLayout texts = ui.column();
        ui.add(texts, ui.heading(game.name), 0);
        if (game.fallback) {
            ui.add(texts, ui.hint(R.string.touch_game_other_hint), 2);
        }
        ui.addToRow(header, texts, 1);
        ui.addToRow(header, ui.button(R.string.touch_new_character, false, () -> listener.onNewLayout(game)), 0);
        ui.addToRow(header, ui.iconButton("dots-vertical", R.string.touch_more, () -> listener.onGameActions(game)), 0);
        header.setOnLongClickListener(v -> drag(holder));
        return header;
    }

    private View layoutView(Holder holder, TouchLayout layout) {
        LinearLayout card = ui.column();
        card.setBackground(ui.shape(Ui.CARD, 14));
        card.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        card.addView(new Preview(getContext(), layout), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout footer = ui.row();
        footer.setPadding(0, ui.dp(4), 0, 0);
        ui.addToRow(footer, handle(holder), 0);
        TextView name = ui.text(layout.name, 14, Ui.TEXT);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        ui.addToRow(footer, name, 1);
        ui.addToRow(footer, ui.iconButton("dots-vertical", R.string.touch_more, () ->
                listener.onLayoutActions(gameAt(holder.getBindingAdapterPosition()), layout)), 0);
        ui.add(card, footer, 0);
        card.setOnClickListener(v -> listener.onOpen(layout));
        card.setOnLongClickListener(v -> drag(holder));
        return card;
    }

    /** Shows how a layout looks during the game. */
    private final class Preview extends View {
        private final TouchLayout layout;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();

        Preview(Context context, TouchLayout layout) {
            super(context);
            this.layout = layout;
            setContentDescription(layout.name);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            setMeasuredDimension(width, Math.round(width / PREVIEW_ASPECT));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            box.set(0, 0, w, h);
            paint.setShader(new LinearGradient(0, 0, w, h, 0xFF39424F, 0xFF161A20, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            canvas.drawRoundRect(box, ui.dp(10), ui.dp(10), paint);
            renderer.drawPage(canvas, layout, new LayoutGeometry(getWidth(), getHeight()), false);
        }
    }

    // Sorting

    private final class Sorting extends ItemTouchHelper.Callback {
        private static final int UP_DOWN = ItemTouchHelper.UP | ItemTouchHelper.DOWN;
        private static final int LEFT_RIGHT = ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT;
        private boolean moved;

        @Override
        public boolean isLongPressDragEnabled() {
            return false; // only some parts of a row start it
        }

        @Override
        public boolean isItemViewSwipeEnabled() {
            return false;
        }

        @Override
        public int getMovementFlags(@NonNull RecyclerView list, @NonNull ViewHolder holder) {
            int position = holder.getBindingAdapterPosition();
            Object row = position < 0 ? null : rows.get(position);
            return makeMovementFlags(row instanceof TouchGame ? UP_DOWN
                    : row instanceof TouchLayout ? UP_DOWN | LEFT_RIGHT : 0, 0);
        }

        @Override
        public boolean canDropOver(@NonNull RecyclerView list, @NonNull ViewHolder dragged, @NonNull ViewHolder target) {
            if (dragged.getItemViewType() == GAME) {
                return collapsed;
            }
            return target.getBindingAdapterPosition() > 1; // below the name of the first game
        }

        @Override
        public boolean onMove(@NonNull RecyclerView list, @NonNull ViewHolder dragged, @NonNull ViewHolder target) {
            int from = dragged.getBindingAdapterPosition();
            int to = target.getBindingAdapterPosition();
            if (from < 0 || to < 0) {
                return false;
            }
            rows.add(to, rows.remove(from));
            adapter.notifyItemMoved(from, to);
            moved = true;
            return true;
        }

        @Override
        public void onSwiped(@NonNull ViewHolder holder, int direction) {
        }

        @Override
        public void onSelectedChanged(ViewHolder holder, int state) {
            super.onSelectedChanged(holder, state);
            if (holder != null) {
                moved = false;
                holder.itemView.setAlpha(0.85f);
                if (holder.getItemViewType() == GAME) {
                    holder.itemView.setBackground(ui.shape(Ui.CARD, 12));
                }
            }
        }

        @Override
        public void onChildDraw(@NonNull Canvas canvas, @NonNull RecyclerView list, @NonNull ViewHolder holder,
                                float dX, float dY, int state, boolean active) {
            super.onChildDraw(canvas, list, holder, dX, dY, state, active);
            if (active && !collapsed && holder.getItemViewType() == GAME && Math.abs(dY) > ui.dp(3)) {
                collapsed = true;
                post(() -> collapse(holder));
            }
        }

        @Override
        public void clearView(@NonNull RecyclerView list, @NonNull ViewHolder holder) {
            super.clearView(list, holder);
            holder.itemView.setAlpha(1);
            holder.itemView.setBackground(null);
            int position = holder.getBindingAdapterPosition();
            if (position >= 0 && (moved || collapsed)) {
                Object row = rows.get(position);
                boolean sorted = moved;
                post(() -> finish(row, sorted));
            }
        }
    }

    /** Leaves only the games in the list and keeps the dragged one below the finger. */
    private void collapse(ViewHolder holder) {
        int position = holder.getBindingAdapterPosition();
        if (!collapsed || position < 0) {
            return;
        }
        Object game = rows.get(position);
        List<Object> games = new ArrayList<>();
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (rows.get(i) instanceof TouchGame) {
                games.add(0, rows.get(i));
            } else {
                adapter.notifyItemRemoved(i);
            }
        }
        rows = games;
        ItemAnimator animator = getItemAnimator();
        setItemAnimator(null);
        int margin = ((MarginLayoutParams) holder.itemView.getLayoutParams()).topMargin;
        int y = holder.itemView.getTop() - margin;
        int above = games.indexOf(game) * (holder.itemView.getHeight() + margin);
        int space = Math.max(0, y - above);
        setPadding(getPaddingLeft(), space, getPaddingRight(), getHeight());
        manager.scrollToPositionWithOffset(games.indexOf(game), y - space);
        post(() -> setItemAnimator(animator));
    }

    /** Takes the order of the rows over into the library. */
    private void finish(Object dragged, boolean sorted) {
        if (sorted && collapsed) {
            library.games.clear();
            for (Object row : rows) {
                library.games.add((TouchGame) row);
            }
        } else if (sorted) {
            for (TouchGame game : library.games) {
                game.layouts.clear();
            }
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i) instanceof TouchLayout) {
                    gameAt(i).layouts.add((TouchLayout) rows.get(i));
                }
            }
        }
        if (collapsed) {
            refresh(top);
            manager.scrollToPositionWithOffset(rows.indexOf(dragged), getHeight() / 4);
        }
        if (sorted) {
            listener.onSorted();
        }
    }
}
