package com.limelight.customkeys;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.limelight.R;
import com.limelight.ui.Dialogs;
import com.limelight.ui.EditorDraft;
import com.limelight.ui.InlineSearch;
import com.limelight.ui.DragReorder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;

// Manages the built-in and custom keys without updating the stored lists until Save.
public final class SpecialKeysManager {
    private SpecialKeysManager() {
    }

    public static void show(Context context, Runnable onClosed) {
        try {
            CustomKeyStore.load(context);
        } catch (CustomKeyStore.FormatException e) {
            showUnreadable(context, onClosed);
            return;
        }
        new Session(context).show(onClosed);
    }

    private static final class Snapshot {
        final List<CustomKey> visible;
        final List<CustomKey> previousHidden;
        final Set<String> hidden;

        Snapshot(List<CustomKey> visible, List<CustomKey> previousHidden, Set<String> hidden) {
            this.visible = new ArrayList<>(visible);
            this.previousHidden = new ArrayList<>(previousHidden);
            this.hidden = new LinkedHashSet<>(hidden);
        }

        private List<CustomKey> all() {
            List<CustomKey> keys = new ArrayList<>(visible);
            keys.addAll(previousHidden);
            return keys;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Snapshot)) {
                return false;
            }
            Snapshot snapshot = (Snapshot) other;
            return visible.size() == snapshot.visible.size() && hidden.equals(snapshot.hidden)
                    && CustomKeyStore.toJson(all()).equals(CustomKeyStore.toJson(snapshot.all()));
        }

        @Override
        public int hashCode() {
            return 31 * visible.size() + hidden.hashCode();
        }
    }

    private static final class Session {
        final Context context;
        final KeyNames names;
        final List<CustomKey> visible;
        final List<CustomKey> previousHidden;
        final Set<String> hidden = new LinkedHashSet<>();
        final EditorDraft<Snapshot> draft;
        final List<CustomKey> shown = new ArrayList<>();
        final List<CustomKey> shownPreviouslyHidden = new ArrayList<>();
        RecyclerView list;
        Adapter adapter;
        InlineSearch search;
        ItemTouchHelper touchHelper;

        Session(Context context) {
            this.context = context;
            names = new KeyNames(context);
            visible = SpecialKeys.visible(context);
            previousHidden = SpecialKeys.hiddenBuiltIns(context);
            for (CustomKey key : previousHidden) {
                hidden.add(key.id);
            }
            draft = new EditorDraft<>(this::snapshot, this::restore);
        }

        Snapshot snapshot() {
            return new Snapshot(visible, previousHidden, hidden);
        }

        void restore(Snapshot snapshot) {
            visible.clear();
            visible.addAll(snapshot.visible);
            previousHidden.clear();
            previousHidden.addAll(snapshot.previousHidden);
            hidden.clear();
            hidden.addAll(snapshot.hidden);
            refresh();
        }

        void show(Runnable onClosed) {
            AlertDialog.Builder builder = new AlertDialog.Builder(context);
            Context themed = builder.getContext();
            list = new RecyclerView(themed);
            list.setLayoutManager(new LinearLayoutManager(themed));
            int side = (int) Dialogs.dp(themed, 12);
            list.setPadding(side, 0, side, side);
            list.setClipToPadding(false);
            list.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (context.getResources().getDisplayMetrics().heightPixels * 0.5f)));

            adapter = new Adapter(this);
            list.setAdapter(adapter);
            search = new InlineSearch(themed, true, this::refresh);
            search.addAction(R.drawable.ic_gm_add, R.string.custom_key_add,
                    () -> CustomKeyEditor.show(context, null, this::add));
            search.addReset(R.string.special_keys_reset, this::resetBuiltIns);
            refresh();
            touchHelper = DragReorder.attach(list, true,
                    position -> !search.isOpen() && position < visible.size(),
                    (from, to) -> {
                        DragReorder.moveItem(visible, from, to);
                        DragReorder.moveItem(shown, from, to);
                        adapter.notifyItemMoved(from, to);
                        return true;
                    }, draft::changed);

            LinearLayout content = new LinearLayout(themed);
            content.setOrientation(LinearLayout.VERTICAL);
            TextView hint = new TextView(themed);
            hint.setText(R.string.special_keys_brief);
            hint.setPaddingRelative(side, side / 2, side, side / 2);
            content.addView(hint);
            content.addView(list);
            builder.setCustomTitle(search.compactHeader(R.drawable.ic_sa_keyboard,
                            context.getString(R.string.custom_keys_title)))
                    .setView(content)
                    .setPositiveButton(R.string.game_menu_editor_save, (dialog, which) -> {
                        Snapshot saved = snapshot();
                        SpecialKeys.saveDraft(context, saved.all(), saved.hidden);
                    })
                    .setNeutralButton(R.string.editor_undo, null)
                    .setNegativeButton(R.string.game_menu_cancel, null)
                    .setOnDismissListener(dialog -> {
                        if (onClosed != null) {
                            onClosed.run();
                        }
                    });
            draft.bind(Dialogs.show(builder, Dialogs.WIDTH_STANDARD_DP), search);
        }

        void refresh() {
            shown.clear();
            shownPreviouslyHidden.clear();
            for (CustomKey key : visible) {
                if (search.matches(key.name, names.describe(key.keys), key.keys)) {
                    shown.add(key);
                }
            }
            for (CustomKey key : previousHidden) {
                if (search.matches(key.name, names.describe(key.keys), key.keys)
                        || search.matches(key.name, context.getString(R.string.special_keys_hidden_header), key.keys)) {
                    shownPreviouslyHidden.add(key);
                }
            }
            adapter.notifyDataSetChanged();
        }

        void changed() {
            draft.changed();
            refresh();
        }

        void toggleHidden(CustomKey key) {
            if (!hidden.remove(key.id)) {
                hidden.add(key.id);
            }
            changed();
        }

        void edit(CustomKey key) {
            if (BuiltInKeys.isBuiltIn(key.id)) {
                BuiltInKeys.Def def = BuiltInKeys.find(key.id);
                IconPicker.showForBuiltIn(context, key, icon -> {
                    CustomKey edited = new CustomKey(key.id, key.name, false, icon == null ? def.icon : icon, key.keys);
                    replace(key, edited);
                });
            } else {
                CustomKeyEditor.show(context, key, edited -> replace(key, edited));
            }
        }

        void replace(CustomKey key, CustomKey edited) {
            List<CustomKey> owner = previousHidden.contains(key) ? previousHidden : visible;
            int position = owner.indexOf(key);
            if (position >= 0) {
                owner.set(position, edited);
                changed();
            }
        }

        void add(CustomKey key) {
            List<CustomKey> custom = customKeys();
            CustomKey added = CustomKeyStore.upsert(custom, key);
            visible.add(added);
            search.close();
            changed();
            list.scrollToPosition(visible.size() - 1);
        }

        List<CustomKey> customKeys() {
            List<CustomKey> custom = new ArrayList<>();
            for (CustomKey key : visible) {
                if (!BuiltInKeys.isBuiltIn(key.id)) {
                    custom.add(key);
                }
            }
            return custom;
        }

        void resetBuiltIns() {
            List<CustomKey> custom = customKeys();
            visible.clear();
            previousHidden.clear();
            hidden.clear();
            List<CustomKey> more = new ArrayList<>();
            for (BuiltInKeys.Def def : BuiltInKeys.ALL) {
                (def.more ? more : visible).add(SpecialKeys.builtIn(context, def, Collections.emptyMap()));
            }
            visible.addAll(custom);
            visible.addAll(more);
            changed();
        }
    }

    private static void showUnreadable(Context context, Runnable onClosed) {
        new AlertDialog.Builder(context)
                .setTitle(R.string.custom_keys_title)
                .setMessage(R.string.custom_keys_unreadable)
                .setPositiveButton(R.string.custom_keys_start_over, (d, which) -> {
                    CustomKeyStore.save(context, Collections.emptyList());
                    show(context, onClosed);
                })
                .setNegativeButton(R.string.game_menu_cancel, (d, which) -> {
                    if (onClosed != null) {
                        onClosed.run();
                    }
                })
                .show();
    }

    private static final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_KEY = 0;
        private static final int TYPE_HEADER = 1;

        private final Session session;

        Adapter(Session session) {
            this.session = session;
        }

        static final class KeyHolder extends RecyclerView.ViewHolder {
            final ImageView handle;
            final ImageView icon;
            final TextView name;
            final TextView combo;
            final ImageButton action;

            KeyHolder(View itemView) {
                super(itemView);
                handle = itemView.findViewById(R.id.custom_key_row_handle);
                icon = itemView.findViewById(R.id.custom_key_row_icon);
                name = itemView.findViewById(R.id.custom_key_row_name);
                combo = itemView.findViewById(R.id.custom_key_row_keys);
                action = itemView.findViewById(R.id.custom_key_row_action);
            }
        }

        @Override
        public int getItemViewType(int position) {
            return position == session.shown.size() && !session.shownPreviouslyHidden.isEmpty() ? TYPE_HEADER : TYPE_KEY;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_HEADER) {
                View header = inflater.inflate(R.layout.special_keys_header, parent, false);
                ((TextView) header).setText(R.string.special_keys_hidden_header);
                return new RecyclerView.ViewHolder(header) {
                };
            }
            return new KeyHolder(inflater.inflate(R.layout.custom_key_row, parent, false));
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder viewHolder, int position) {
            if (!(viewHolder instanceof KeyHolder)) {
                return;
            }
            KeyHolder holder = (KeyHolder) viewHolder;
            boolean inHiddenSection = position > session.shown.size();
            CustomKey key = inHiddenSection
                    ? session.shownPreviouslyHidden.get(position - session.shown.size() - 1)
                    : session.shown.get(position);
            boolean builtIn = BuiltInKeys.isBuiltIn(key.id);
            boolean hidden = session.hidden.contains(key.id);
            Context context = session.context;

            holder.icon.setImageResource(IconCatalog.drawableFor(key.icon));
            holder.name.setText(key.name);
            String combo = key.isSingleCombo() ? session.names.describe(key.keys)
                    : CustomKeyEditor.summary(context, session.names, key);
            holder.combo.setText(builtIn ? context.getString(R.string.special_key_built_in, combo) : combo);
            holder.itemView.setAlpha(hidden ? 0.6f : 1f);
            boolean canDrag = !inHiddenSection && !session.search.isOpen();
            holder.handle.setVisibility(canDrag ? View.VISIBLE : View.INVISIBLE);
            holder.itemView.setOnClickListener(view -> session.edit(key));

            if (builtIn) {
                holder.action.setImageResource(hidden ? R.drawable.ic_sa_visibility_off : R.drawable.ic_sa_visibility);
                holder.action.setContentDescription(context.getString(hidden ? R.string.special_key_show : R.string.special_key_hide));
                holder.action.setOnClickListener(view -> session.toggleHidden(key));
            } else {
                holder.action.setImageResource(R.drawable.ic_sa_delete);
                holder.action.setContentDescription(context.getString(R.string.custom_key_delete));
                holder.action.setOnClickListener(view -> {
                    session.visible.remove(key);
                    session.changed();
                });
            }
            holder.handle.setOnTouchListener((view, event) -> {
                if (canDrag && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    session.touchHelper.startDrag(holder);
                }
                return false;
            });
        }

        @Override
        public int getItemCount() {
            return session.shown.size() + (session.shownPreviouslyHidden.isEmpty() ? 0 : session.shownPreviouslyHidden.size() + 1);
        }
    }
}
