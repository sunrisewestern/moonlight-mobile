package com.limelight.ai;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.limelight.R;
import com.limelight.utils.Messages;
import com.limelight.utils.UiHelper;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The dialog for setting up an AI service. */
final class ServiceEditor {
    private interface Work<T> {
        T run(AiClient client) throws IOException;
    }

    private interface OnResult<T> {
        void accept(T result);
    }

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context context;
    private final Provider provider;
    private final AlertDialog dialog;
    private final EditText name, url, key, model;
    private final RadioGroup protocol;
    private final TextView effort, result;
    /** The tokens of a ChatGPT account. */
    private String login = "";
    private AiClient client;
    private AlertDialog codeDialog;

    /** @param provider is changed when the user saves */
    ServiceEditor(Context context, Provider provider, boolean isNew, Runnable onClosed) {
        this.context = context;
        this.provider = provider;
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_ai_service, null);
        name = view.findViewById(R.id.ai_name);
        url = view.findViewById(R.id.ai_url);
        key = view.findViewById(R.id.ai_key);
        model = view.findViewById(R.id.ai_model);
        protocol = view.findViewById(R.id.ai_protocol);
        effort = view.findViewById(R.id.ai_effort);
        result = view.findViewById(R.id.ai_result);

        boolean isAccount = provider.protocol == Provider.Protocol.chatgpt;
        String secret = isNew ? "" : Providers.key(context, provider);
        name.setText(provider.name);
        url.setText(provider.url);
        model.setText(provider.model);
        if (isAccount) {
            login = secret;
            updateLogin(view);
        } else {
            key.setText(secret);
        }
        for (int id : new int[]{R.id.ai_url_label, R.id.ai_url, R.id.ai_key_label, R.id.ai_key}) {
            view.findViewById(id).setVisibility(isAccount ? View.GONE : View.VISIBLE);
        }
        for (int id : new int[]{R.id.ai_login_note, R.id.ai_login}) {
            view.findViewById(id).setVisibility(isAccount ? View.VISIBLE : View.GONE);
        }
        protocol.setVisibility(isAccount || isPreset(provider) ? View.GONE : View.VISIBLE);
        protocol.check(provider.protocol == Provider.Protocol.anthropic ? R.id.ai_protocol_anthropic
                : provider.protocol == Provider.Protocol.gemini ? R.id.ai_protocol_gemini : R.id.ai_protocol_openai);

        View notEncrypted = view.findViewById(R.id.ai_not_encrypted);
        TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                boolean readable = url.getText().toString().trim().toLowerCase(Locale.ROOT).startsWith("http://") && key.length() > 0;
                notEncrypted.setVisibility(readable ? View.VISIBLE : View.GONE);
                updateEffort();
            }
        };
        url.addTextChangedListener(watcher);
        key.addTextChangedListener(watcher);
        model.addTextChangedListener(watcher);
        watcher.afterTextChanged(null);

        view.findViewById(R.id.ai_login).setOnClickListener(v -> logIn(view));
        view.findViewById(R.id.ai_choose_model).setOnClickListener(v -> chooseModel());
        view.findViewById(R.id.ai_test).setOnClickListener(v -> test());
        effort.setOnClickListener(v -> chooseEffort());

        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(isNew ? R.string.ai_add_service : R.string.ai_edit_service)
                .setView(view).setPositiveButton(R.string.ai_save, null).setNegativeButton(android.R.string.cancel, null);
        if (!isNew) {
            builder.setNeutralButton(R.string.touch_delete, null);
        }
        dialog = builder.create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d -> {
            cancel();
            onClosed.run();
        });
        dialog.show();
        UiHelper.keepInputVisible(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save());
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> delete());
    }

    void dismiss() {
        dialog.dismiss();
    }

    private static boolean isPreset(Provider provider) {
        for (Provider.Preset preset : Provider.PRESETS) {
            if (preset.url.equals(provider.url) && preset.protocol == provider.protocol) {
                return true;
            }
        }
        return false;
    }

    /** What is in the fields. */
    private Provider entered() {
        Provider entered = provider.copy();
        entered.name = name.getText().toString().trim();
        entered.url = url.getText().toString().trim();
        entered.model = model.getText().toString().trim();
        int type = protocol.getCheckedRadioButtonId();
        if (provider.protocol != Provider.Protocol.chatgpt) {
            entered.protocol = type == R.id.ai_protocol_anthropic ? Provider.Protocol.anthropic
                    : type == R.id.ai_protocol_gemini ? Provider.Protocol.gemini : Provider.Protocol.openai;
        }
        return entered;
    }

    private String enteredKey() {
        return provider.protocol == Provider.Protocol.chatgpt ? login : key.getText().toString().trim();
    }

    private void save() {
        Provider entered = entered();
        if (okhttp3.HttpUrl.parse(entered.base()) == null) {
            show(context.getString(R.string.ai_bad_address), true);
            return;
        }
        if (entered.name.isEmpty()) {
            entered.name = Uri.parse(entered.url).getHost();
        }
        boolean first = Providers.current(context) == null;
        Providers.save(context, entered, enteredKey());
        if (first) {
            Providers.select(context, entered);
        }
        dialog.dismiss();
    }

    private void delete() {
        new AlertDialog.Builder(context).setMessage(context.getString(R.string.ai_delete_question, provider.name))
                .setPositiveButton(R.string.touch_delete, (d, which) -> {
                    Providers.delete(context, provider);
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void show(String text, boolean failure) {
        result.setText(text);
        result.setTextColor(failure ? 0xFFF0756F : name.getTextColors().getDefaultColor());
        result.setVisibility(View.VISIBLE);
        result.post(() -> result.requestRectangleOnScreen(new android.graphics.Rect(0, 0, result.getWidth(), result.getHeight())));
    }

    // Thinking

    private String nameOf(Effort level) {
        return context.getString(new int[]{R.string.ai_effort_standard, R.string.ai_effort_off, R.string.ai_effort_minimal, R.string.ai_effort_low,
                R.string.ai_effort_medium, R.string.ai_effort_high, R.string.ai_effort_xhigh, R.string.ai_effort_max}[level.ordinal()]);
    }

    private void updateEffort() {
        Provider entered = entered();
        effort.setText(context.getString(R.string.ai_effort, nameOf(provider.effort.in(entered.protocol, entered.model))));
    }

    private void chooseEffort() {
        List<Effort> efforts = Providers.effortsOf(entered());
        String[] names = new String[efforts.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = nameOf(efforts.get(i));
        }
        new AlertDialog.Builder(context).setTitle(R.string.ai_effort_title).setSingleChoiceItems(names,
                efforts.indexOf(provider.effort.in(entered().protocol, entered().model)), (d, which) -> {
                    provider.effort = efforts.get(which);
                    updateEffort();
                    d.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    // Network

    private void cancel() {
        if (client != null) {
            AiClient running = client;
            client = null;
            EXECUTOR.execute(running::cancel);
        }
    }

    private <T> void work(Work<T> work, OnResult<T> onResult) {
        cancel();
        AiClient newClient = AiClient.of(entered(), enteredKey(), tokens -> MAIN.post(() -> login = tokens));
        client = newClient;
        EXECUTOR.execute(() -> {
            T value = null;
            Exception failure = null;
            try {
                value = work.run(newClient);
            } catch (IOException | RuntimeException e) {
                failure = e;
            }
            T finalValue = value;
            Exception finalFailure = failure;
            MAIN.post(() -> {
                if (client != newClient) {
                    return; // closed, or something else was started
                }
                client = null;
                if (codeDialog != null) {
                    codeDialog.dismiss();
                    codeDialog = null;
                }
                if (finalFailure != null) {
                    show(Messages.of(context, finalFailure), true);
                } else {
                    onResult.accept(finalValue);
                }
            });
        });
    }

    private void test() {
        if (entered().model.isEmpty()) {
            show(context.getString(R.string.ai_no_model), true);
            return;
        }
        show(context.getString(R.string.ai_testing), false);
        work(connection -> {
            StringBuilder answer = new StringBuilder();
            connection.answer("You are a test of the connection.", Collections.singletonList(
                    new AiClient.Message(true, "Answer with the single word OK.", null)), answer::append);
            return answer.toString().trim();
        }, answer -> show(answer.isEmpty() ? context.getString(R.string.ai_error_empty)
                : context.getString(R.string.ai_test_passed, answer.length() > 60 ? answer.substring(0, 60) + "…" : answer), answer.isEmpty()));
    }

    private void chooseModel() {
        show(context.getString(R.string.ai_loading_models), false);
        work(AiClient::models, models -> {
            result.setVisibility(View.GONE);
            showModels(models);
        });
    }

    /** Some services have hundreds of models. */
    private void showModels(List<String> models) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * context.getResources().getDisplayMetrics().density);
        column.setPadding(padding, padding / 3, padding, 0);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_list_item_1, models);
        if (models.size() > 10) {
            EditText search = new EditText(context);
            search.setId(R.id.ai_choose_model);
            search.setHint(R.string.ai_search_model);
            search.setSingleLine();
            search.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
            search.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence text, int start, int before, int count) {
                    String wanted = text.toString().trim().toLowerCase(Locale.ROOT);
                    adapter.setNotifyOnChange(false);
                    adapter.clear();
                    for (String name : names) {
                        if (name.toLowerCase(Locale.ROOT).contains(wanted)) {
                            adapter.add(name);
                        }
                    }
                    adapter.notifyDataSetChanged();
                }

                @Override
                public void afterTextChanged(Editable text) {
                }

                private final String[] names = models.toArray(new String[0]); // the adapter changes the list
            });
            column.addView(search);
        }
        ListView list = new ListView(context);
        list.setAdapter(adapter);
        column.addView(list);
        AlertDialog chooser = new AlertDialog.Builder(context).setTitle(R.string.ai_model).setView(column)
                .setNegativeButton(android.R.string.cancel, null).show();
        UiHelper.keepInputVisible(chooser);
        list.setOnItemClickListener((parent, item, position, id) -> {
            model.setText(adapter.getItem(position));
            chooser.dismiss();
        });
    }

    // ChatGPT account

    private void updateLogin(View view) {
        ((TextView) view.findViewById(R.id.ai_login)).setText(login.isEmpty() ? R.string.ai_login : R.string.ai_login_again);
    }

    private void logIn(View view) {
        show(context.getString(R.string.ai_login_starting), false);
        work(connection -> {
            ChatGptLogin session = new ChatGptLogin(connection);
            ChatGptLogin.Code code = session.start();
            MAIN.post(() -> {
                if (client == connection) {
                    showCode(code);
                }
            });
            return session.await(code);
        }, tokens -> {
            login = tokens;
            updateLogin(view);
            show(context.getString(R.string.ai_login_done), false);
            if (model.length() == 0) {
                chooseModel();
            }
        });
    }

    private void showCode(ChatGptLogin.Code code) {
        codeDialog = new AlertDialog.Builder(context).setTitle(R.string.ai_login)
                .setMessage(context.getString(R.string.ai_login_code, ChatGptLogin.Code.page(), code.text))
                .setPositiveButton(R.string.ai_login_open, null)
                .setNegativeButton(android.R.string.cancel, (d, which) -> {
                    cancel();
                    result.setVisibility(View.GONE);
                }).setCancelable(false).show();
        codeDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> openPage(code.text));
    }

    private void openPage(String code) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("code", code));
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ChatGptLogin.Code.page())));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.ai_login_no_browser, Toast.LENGTH_LONG).show();
        }
    }
}
