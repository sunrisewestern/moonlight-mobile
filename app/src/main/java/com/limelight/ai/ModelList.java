package com.limelight.ai;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;

import com.limelight.R;
import com.limelight.touchlayout.Ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The models of a service, for a dialog. Some services have hundreds, so there is a field for searching. */
final class ModelList {
    private static final int SEARCH_FROM = 10;

    private ModelList() {
    }

    static View create(Context context, List<String> models, Ui.OnValue<String> onChosen) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * context.getResources().getDisplayMetrics().density);
        column.setPadding(padding, padding / 3, padding, 0);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_list_item_1, new ArrayList<>(models));
        if (models.size() > SEARCH_FROM) {
            EditText search = new EditText(context);
            search.setId(R.id.ai_choose_model);
            search.setHint(R.string.ai_search_model);
            search.setSingleLine();
            search.setImeOptions(EditorInfo.IME_FLAG_NO_FULLSCREEN);
            search.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence text, int start, int before, int count) {
                    String wanted = text.toString().trim().toLowerCase(Locale.ROOT);
                    adapter.setNotifyOnChange(false);
                    adapter.clear();
                    for (String name : models) {
                        if (name.toLowerCase(Locale.ROOT).contains(wanted)) {
                            adapter.add(name);
                        }
                    }
                    adapter.notifyDataSetChanged();
                }

                @Override
                public void afterTextChanged(Editable text) {
                }
            });
            column.addView(search);
        }
        ListView list = new ListView(context);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, item, position, id) -> onChosen.accept(adapter.getItem(position)));
        column.addView(list);
        return column;
    }
}
