package com.app.fourscontracting.view.helper;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Filter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.app.fourscontracting.model.domain.EmployeeSearchHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared auto-search dropdown binder for Manage Attendance and Labour Management screens.
 * Supports substring suggestions (by name, E-number, or ID), tap-to-open dropdown browsing,
 * quick item selection, and a synchronized clear button.
 */
public final class EmployeeAutoSearchBinder {

    public interface QueryListener {
        void onQueryChanged(String query);
    }

    private final AutoCompleteTextView input;
    @Nullable
    private final View clearButton;
    @Nullable
    private final View dropdownToggle;
    private final QueryListener listener;
    private final List<EmployeeSearchHelper.SearchOption> allOptions = new ArrayList<>();
    private final List<EmployeeSearchHelper.SearchOption> visibleOptions = new ArrayList<>();
    private final ArrayAdapter<EmployeeSearchHelper.SearchOption> adapter;
    private boolean suppressTextEvents = false;

    public EmployeeAutoSearchBinder(
            @NonNull AutoCompleteTextView input,
            @Nullable View clearButton,
            @Nullable View dropdownToggle,
            @NonNull QueryListener listener) {
        this.input = input;
        this.clearButton = clearButton;
        this.dropdownToggle = dropdownToggle;
        this.listener = listener;

        this.adapter = new ArrayAdapter<EmployeeSearchHelper.SearchOption>(
                input.getContext(),
                android.R.layout.simple_dropdown_item_1line,
                visibleOptions) {
            @NonNull
            @Override
            public Filter getFilter() {
                return new Filter() {
                    @Override
                    protected FilterResults performFiltering(CharSequence constraint) {
                        List<EmployeeSearchHelper.SearchOption> sourceSnapshot;
                        synchronized (allOptions) {
                            sourceSnapshot = new ArrayList<>(allOptions);
                        }
                        String query = constraint != null ? constraint.toString() : "";
                        List<EmployeeSearchHelper.SearchOption> matches =
                                EmployeeSearchHelper.filterOptions(sourceSnapshot, query);
                        FilterResults results = new FilterResults();
                        results.values = matches;
                        results.count = matches.size();
                        return results;
                    }

                    @SuppressWarnings("unchecked")
                    @Override
                    protected void publishResults(CharSequence constraint, FilterResults results) {
                        visibleOptions.clear();
                        if (results != null && results.values instanceof List) {
                            visibleOptions.addAll((List<EmployeeSearchHelper.SearchOption>) results.values);
                        }
                        notifyDataSetChanged();
                    }
                };
            }
        };

        setup();
    }

    private void setup() {
        input.setAdapter(adapter);
        input.setThreshold(1);

        input.setOnClickListener(v -> showSuggestionsIfAvailable());
        input.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                showSuggestionsIfAvailable();
            }
        });

        if (dropdownToggle != null) {
            dropdownToggle.setOnClickListener(v -> {
                input.requestFocus();
                if (input.isPopupShowing()) {
                    input.dismissDropDown();
                } else {
                    showSuggestionsIfAvailable();
                }
            });
        }

        input.setOnItemClickListener((parent, view, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (item instanceof EmployeeSearchHelper.SearchOption) {
                String selected = ((EmployeeSearchHelper.SearchOption) item).displayLabel;
                suppressTextEvents = true;
                input.setText(selected, false);
                input.setSelection(selected.length());
                suppressTextEvents = false;
                updateClearVisibility(selected);
                input.dismissDropDown();
                hideKeyboard();
                listener.onQueryChanged(selected);
            }
        });

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                input.dismissDropDown();
                hideKeyboard();
                return true;
            }
            return false;
        });

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (suppressTextEvents) return;
                String q = s != null ? s.toString() : "";
                updateClearVisibility(q);
                listener.onQueryChanged(q);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        if (clearButton != null) {
            clearButton.setOnClickListener(v -> clearQuery());
            updateClearVisibility(getCurrentQuery());
        }
    }

    public void updateOptions(@Nullable List<EmployeeSearchHelper.SearchOption> options) {
        synchronized (allOptions) {
            allOptions.clear();
            if (options != null) {
                allOptions.addAll(options);
            }
        }
        String current = getCurrentQuery();
        visibleOptions.clear();
        visibleOptions.addAll(EmployeeSearchHelper.filterOptions(allOptions, current));
        adapter.notifyDataSetChanged();
    }

    @NonNull
    public String getCurrentQuery() {
        CharSequence text = input.getText();
        return text != null ? text.toString() : "";
    }

    public void clearQuery() {
        suppressTextEvents = true;
        input.setText("", false);
        suppressTextEvents = false;
        updateClearVisibility("");
        adapter.getFilter().filter("");
        listener.onQueryChanged("");
    }

    private void showSuggestionsIfAvailable() {
        if (allOptions.isEmpty()) {
            return;
        }
        adapter.getFilter().filter(input.getText(), count -> {
            if (count > 0 && input.isAttachedToWindow() && input.getWindowToken() != null) {
                input.showDropDown();
            }
        });
    }

    private void updateClearVisibility(String q) {
        if (clearButton != null) {
            clearButton.setVisibility(q != null && !q.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void hideKeyboard() {
        Context ctx = input.getContext();
        if (ctx != null) {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
            }
        }
    }
}
