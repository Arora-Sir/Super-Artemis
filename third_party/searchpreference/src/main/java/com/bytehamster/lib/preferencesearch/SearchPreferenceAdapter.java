package com.bytehamster.lib.preferencesearch;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

class SearchPreferenceAdapter extends RecyclerView.Adapter<SearchPreferenceAdapter.ViewHolder> {
    private List<ListItem> dataset;
    private SearchConfiguration searchConfiguration;
    private SearchClickListener onItemClickListener;
    private SearchPreferenceResultListener resultListener;
    private Runnable hideKeyboard;


    SearchPreferenceAdapter() {
        dataset = new ArrayList<>();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == PreferenceItem.TYPE) {
            return new PreferenceViewHolder(
                    LayoutInflater.from(parent.getContext()).inflate(
                            R.layout.searchpreference_list_item_result, parent, false));
        } else {
            return new HistoryViewHolder(
                    LayoutInflater.from(parent.getContext()).inflate(
                            R.layout.searchpreference_list_item_history, parent, false));
        }
    }

    @Override
    public void onBindViewHolder(@NonNull final ViewHolder h, final int position) {
        final ListItem listItem = dataset.get(position);
        SearchPreferenceResultListener.Controls controls = null;
        if (getItemViewType(position) == HistoryItem.TYPE) {
            HistoryViewHolder holder = (HistoryViewHolder) h;
            HistoryItem item = (HistoryItem) listItem;
            holder.term.setText(item.getTerm());
        } else if (getItemViewType(position) == PreferenceItem.TYPE) {
            PreferenceViewHolder holder = (PreferenceViewHolder) h;
            PreferenceItem item = (PreferenceItem) listItem;
            controls = resultListener == null ? null : resultListener.getSearchResultControls(item.key);
            holder.title.setText(controls == null ? item.title : controls.title);
            CharSequence summary = controls == null ? item.summary : controls.summary;

            if (TextUtils.isEmpty(summary)) {
                holder.summary.setVisibility(View.GONE);
            } else {
                holder.summary.setVisibility(View.VISIBLE);
                holder.summary.setText(summary);
            }

            boolean grouped = searchConfiguration.isBreadcrumbsEnabled();
            boolean firstInGroup = position == 0 || !(dataset.get(position - 1) instanceof PreferenceItem)
                    || !TextUtils.equals(((PreferenceItem) dataset.get(position - 1)).breadcrumbs, item.breadcrumbs);
            holder.breadcrumbs.setVisibility(grouped && firstInGroup && !TextUtils.isEmpty(item.breadcrumbs)
                    ? View.VISIBLE : View.GONE);
            holder.breadcrumbs.setText(item.breadcrumbs);
            holder.breadcrumbs.setAlpha(0.6f);
            holder.summary.setAlpha(grouped ? 1.0f : 0.6f);
            bindControls(holder, controls);
        }

        SearchPreferenceResultListener.Controls current = controls;
        boolean enabled = current == null || current.enabled;
        h.root.setEnabled(enabled);
        h.root.setOnClickListener(v -> {
            if (!enabled) {
                return;
            }
            if (current != null && current.open != null) {
                hideKeyboard.run();
                current.open.run();
            } else if (current != null && current.toggle != null) {
                current.toggle.run();
                notifyItemRangeChanged(0, getItemCount());
            } else if (onItemClickListener != null) {
                onItemClickListener.onItemClicked(listItem, h.getBindingAdapterPosition());
            }
        });
    }

    private void bindControls(PreferenceViewHolder holder, SearchPreferenceResultListener.Controls controls) {
        boolean enabled = controls == null || controls.enabled;
        holder.title.setEnabled(enabled);
        holder.summary.setEnabled(enabled);
        if (holder.icon != null) {
            holder.icon.setImageDrawable(controls == null ? null : controls.icon);
            holder.icon.setVisibility(controls == null || controls.icon == null ? View.INVISIBLE : View.VISIBLE);
            holder.icon.setEnabled(enabled);
        }
        if (holder.toggle != null) {
            holder.toggle.setOnClickListener(null);
            boolean hasToggle = controls != null && controls.checked != null;
            holder.toggle.setVisibility(hasToggle ? View.VISIBLE : View.GONE);
            holder.toggle.setEnabled(enabled);
            holder.toggle.setChecked(hasToggle && controls.checked);
            holder.toggle.setContentDescription(hasToggle ? controls.title : null);
            if (hasToggle && enabled && controls.toggle != null) {
                holder.toggle.setOnClickListener(v -> {
                    controls.toggle.run();
                    notifyItemRangeChanged(0, getItemCount());
                });
            }
        }
    }

    void setResultListener(SearchPreferenceResultListener listener, Runnable hideKeyboard) {
        resultListener = listener;
        this.hideKeyboard = hideKeyboard;
    }

    void setContent(List<ListItem> items) {
        dataset = searchConfiguration.isBreadcrumbsEnabled() && !items.isEmpty()
                && items.get(0) instanceof PreferenceItem ? groupPreferenceItems(items) : new ArrayList<>(items);
        notifyDataSetChanged();
    }

    static List<ListItem> groupPreferenceItems(List<ListItem> items) {
        Map<String, List<ListItem>> groups = new LinkedHashMap<>();
        for (ListItem item : items) {
            String category = ((PreferenceItem) item).breadcrumbs;
            List<ListItem> group = groups.get(category);
            if (group == null) {
                group = new ArrayList<>();
                groups.put(category, group);
            }
            group.add(item);
        }
        List<ListItem> grouped = new ArrayList<>(items.size());
        for (List<ListItem> group : groups.values()) {
            grouped.addAll(group);
        }
        return grouped;
    }

    @Override
    public int getItemCount() {
        return dataset.size();
    }

    @Override
    public int getItemViewType(int position) {
        return dataset.get(position).getType();
    }

    void setSearchConfiguration(SearchConfiguration searchConfiguration) {
        this.searchConfiguration = searchConfiguration;
    }

    void setOnItemClickListener(SearchClickListener onItemClickListener) {
        this.onItemClickListener = onItemClickListener;
    }

    interface SearchClickListener {
        void onItemClicked(ListItem item, int position);
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        View root;
        ViewHolder(View v) {
            super(v);
            root = v;
        }
    }

    static class HistoryViewHolder extends ViewHolder {
        TextView term;
        HistoryViewHolder(View v) {
            super(v);
            term = v.findViewById(R.id.term);
        }
    }

    static class PreferenceViewHolder extends ViewHolder {
        TextView title;
        TextView summary;
        TextView breadcrumbs;
        ImageView icon;
        CompoundButton toggle;
        PreferenceViewHolder(View v) {
            super(v);
            title = v.findViewById(R.id.title);
            summary = v.findViewById(R.id.summary);
            breadcrumbs = v.findViewById(R.id.breadcrumbs);
            icon = v.findViewById(R.id.result_icon);
            toggle = v.findViewById(R.id.result_switch);
        }
    }
}
