package com.limelight.preferences;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;

import com.limelight.R;

import java.util.Locale;

/** The list of all pages and the search. */
public class SettingsHubFragment extends SettingsFragment {
    private PreferenceScreen pages;
    private SettingsSearch search;
    private String selected;
    private EditText input;

    @Override
    void onAllPagesCreated(PreferenceScreen pages) {
        this.pages = pages;
        search = null;
    }

    @NonNull
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        View list = super.onCreateView(inflater, container, state);
        LinearLayout column = new LinearLayout(requireContext());
        column.setOrientation(LinearLayout.VERTICAL);
        inflater.inflate(R.layout.settings_search, column, true);
        column.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return column;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        getListView().addItemDecoration(new Selection());
        input = view.findViewById(R.id.settings_search);
        View clear = view.findViewById(R.id.settings_search_clear);
        clear.setOnClickListener(v -> input.setText(""));
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                clear.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
                showResults(text.toString());
            }
        });
        input.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                return true;
            }
            return false;
        });
    }

    @Override
    void showValues() {
        super.showValues();
        Preference video = pages == null ? null : pages.findPreference("page_video");
        if (video != null) {
            PreferenceConfiguration config = PreferenceConfiguration.readPreferences(requireContext(), getPrefs());
            float bitrate = config.bitrate / 1000f;
            video.setSummary(getString(R.string.settings_video_values, config.width + "×" + config.height,
                    trim(config.fps), trim(bitrate)) + "\n" + getString(R.string.page_video_summary));
        }
    }

    private static String trim(float number) {
        return number == Math.round(number) ? String.valueOf(Math.round(number)) : String.format(Locale.ROOT, "%.1f", number);
    }

    @Nullable
    CharSequence titleOf(String page) {
        Preference preference = pages == null ? null : pages.findPreference(page);
        return preference == null ? null : preference.getTitle();
    }

    /** Marks the page that is shown next to the list. */
    void select(@Nullable String page) {
        selected = page;
        if (getView() != null) {
            getListView().invalidateItemDecorations();
        }
    }

    private final class Selection extends RecyclerView.ItemDecoration {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override
        public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView list, @NonNull RecyclerView.State state) {
            if (selected == null || getPreferenceScreen() != pages
                    || !(list.getAdapter() instanceof PreferenceGroup.PreferencePositionCallback)) {
                return;
            }
            int position = ((PreferenceGroup.PreferencePositionCallback) list.getAdapter()).getPreferenceAdapterPosition(selected);
            RecyclerView.ViewHolder holder = position < 0 ? null : list.findViewHolderForAdapterPosition(position);
            if (holder != null) {
                View row = holder.itemView;
                float density = getResources().getDisplayMetrics().density;
                paint.setColor(0x33E8B866);
                canvas.drawRoundRect(6 * density, row.getTop(), list.getWidth() - 6 * density, row.getBottom(),
                        12 * density, 12 * density, paint);
            }
        }
    }

    // Searching

    private void showResults(String query) {
        if (query.trim().isEmpty()) {
            if (getPreferenceScreen() != pages) {
                setPreferenceScreen(pages);
            }
            return;
        }
        if (search == null) {
            search = new SettingsSearch(requireContext(), pages);
        }
        Context context = getPreferenceManager().getContext();
        PreferenceScreen results = getPreferenceManager().createPreferenceScreen(context);
        for (SettingsSearch.Entry entry : search.find(query)) {
            Preference result = new Preference(context);
            useLayout(result);
            result.setPersistent(false);
            result.setTitle(entry.title);
            if (!entry.place.isEmpty()) {
                result.setSummary(entry.place);
            }
            Preference page = pages.findPreference(entry.page);
            if (page != null) {
                result.setIcon(page.getIcon());
            }
            result.setOnPreferenceClickListener(p -> {
                hideKeyboard();
                if (page instanceof PreferenceScreen) {
                    host().openPage(entry.page, entry.key);
                } else if (page != null) {
                    page.performClick();
                }
                return true;
            });
            results.addPreference(result);
        }
        if (results.getPreferenceCount() == 0) {
            Preference nothing = new Preference(context);
            useLayout(nothing);
            nothing.setPersistent(false);
            nothing.setSelectable(false);
            nothing.setIconSpaceReserved(false);
            nothing.setTitle(getString(R.string.settings_no_results, query.trim()));
            nothing.setSummary(R.string.settings_no_results_hint);
            results.addPreference(nothing);
        }
        setPreferenceScreen(results);
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        manager.hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
    }
}
