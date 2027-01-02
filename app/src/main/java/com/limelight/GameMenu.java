package com.limelight;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.Button;
import android.widget.Toast;

import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import com.limelight.actions.StreamAction;
import com.limelight.actions.StreamActionHost;
import com.limelight.actions.StreamActionRegistry;
import com.limelight.binding.input.GameInputDevice;
import com.limelight.customkeys.CustomKey;
import com.limelight.customkeys.CustomKeyStore;
import com.limelight.customkeys.SpecialKeys;
import com.limelight.customkeys.SpecialKeysManager;
import com.limelight.customkeys.IconCatalog;
import com.limelight.customkeys.KeyEditActions;
import com.limelight.customkeys.KeyPicker;
import com.limelight.menu.GameMenuEditor;
import com.limelight.menu.GameMenuLayout;
import com.limelight.menu.GameMenuRenderer;
import com.limelight.menu.MenuEntry;
import com.limelight.menu.MenuSectionOrderDialog;
import com.limelight.menu.MenuSections;
import com.limelight.ui.Dialogs;
import com.limelight.ui.InlineSearch;
import com.limelight.menu.QuickBarLook;
import com.limelight.menu.BarSets;
import com.limelight.menu.QuickBarEditor;
import com.limelight.menu.QuickBarLayout;
import com.limelight.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Provide options for ongoing Game Stream.
 * <p>
 * Shown on back action in game activity.
 */
public class GameMenu implements Game.GameMenuCallbacks {

    public static final long KEY_UP_DELAY = 25;
    private static final long TEST_GAME_FOCUS_DELAY = 10;

    public static final String PREF_NAME = "specialPrefs"; // SharedPreferences的名称

    public static final String KEY_NAME = "special_key"; // 要保存的键名称

    // Kept as the public type for menu items that input devices contribute to the Advanced Menu
    public static class MenuOption extends MenuEntry {
        public MenuOption(String label, int iconRes, boolean withGameFocus, Runnable runnable) {
            super(label, iconRes, false, withGameFocus, runnable);
        }

        public MenuOption(String label, boolean withGameFocus, Runnable runnable) {
            this(label, 0, withGameFocus, runnable);
        }

        public MenuOption(String label, Runnable runnable) {
            this(label, false, runnable);
        }
    }

    private final Game game;
    private final Context dialogScreenContext;
    private final GameActionHost actionHost;

    private AlertDialog currentDialog;

    public GameMenu(Game game, Context dialogScreenContext) {
        this.game = game;
        this.dialogScreenContext = dialogScreenContext;
        this.actionHost = new GameActionHost(game, this, dialogScreenContext);
    }

    public GameMenu(Game game) {
        this(game, game);
    }

    // The quick-action bar and gestures run actions through the same host as the menu
    public StreamActionHost getActionHost() {
        return actionHost;
    }

    private String getString(int id) {
        return game.getResources().getString(id);
    }


    // Gestures, bars and flows wait here too, so an action that never gets focus back (an editor left open) is dropped instead of firing much later
    private static final long GAME_FOCUS_TIMEOUT_MS = 2000;

    private void runWithGameFocus(Runnable runnable) {
        runWithGameFocus(runnable, android.os.SystemClock.uptimeMillis() + GAME_FOCUS_TIMEOUT_MS);
    }

    private void runWithGameFocus(Runnable runnable, long deadline) {
        // Ensure that the Game activity is still active (not finished)
        if (game.isFinishing()) {
            return;
        }
        // Check if the game window has focus again, if not try again after delay
        if (!game.hasWindowFocus() && dialogScreenContext instanceof Game) {
            if (android.os.SystemClock.uptimeMillis() < deadline) {
                new Handler().postDelayed(() -> runWithGameFocus(runnable, deadline), TEST_GAME_FOCUS_DELAY);
            }
            return;
        }
        // Game Activity has focus, run runnable
        runnable.run();
    }

    private void run(MenuEntry entry) {
        if (entry.runnable == null) {
            return;
        }

        Runnable safe = () -> com.limelight.ui.SafeRun.run(game, entry.label, entry.runnable);
        if (entry.withGameFocus) {
            runWithGameFocus(safe);
        } else {
            safe.run();
        }
        // Toggles such as the microphone also show their state on the quick-action bar
        game.refreshQuickActionBar();
    }

    // Runs an action exactly as a menu tap would, waiting for game focus when the action sends input
    public void runAction(StreamAction action) {
        // Toggles run from a gesture or a bar show their new state on the bars too, just like a menu tap
        Runnable runnable = () -> {
            com.limelight.ui.SafeRun.run(game, action.id, () -> action.run(actionHost));
            game.refreshQuickActionBar();
        };
        if (action.needsGameFocus) {
            runWithGameFocus(runnable);
        } else {
            runnable.run();
        }
    }

    // Menus use the app's Material dialog context
    private Context themedContext() {
        return ThemeManager.dialogContext(dialogScreenContext);
    }

    private void showMenuDialog(String title, List<MenuEntry> entries) {
        showMenuDialog(title, entries, null);
    }

    private void showMenuDialog(String title, List<MenuEntry> entries, List<CustomKey> searchableKeys) {
        showMenuDialog(title, entries, searchableKeys, 0, null);
    }

    private void showMenuDialog(String title, List<MenuEntry> entries, List<CustomKey> searchableKeys,
                                int parentLabel, Runnable openParent) {
        showMenuDialog(title, entries, searchableKeys, parentLabel, openParent, false);
    }

    private void showMenuDialog(String title, List<MenuEntry> entries, List<CustomKey> searchableKeys,
                                int parentLabel, Runnable openParent, boolean rootQuickMenu) {
        Context themedContext = themedContext();
        AlertDialog.Builder builder = new AlertDialog.Builder(themedContext);
        String style = GameMenuLayout.getStyle(prefs());
        GameMenuRenderer.OnEntryClick onEntryClick = entry -> {
            if (currentDialog != null) {
                currentDialog.dismiss();
            }
            run(entry);
        };
        GameMenuRenderer.WideSections sections = rootQuickMenu && GameMenuLayout.wantsSideBySideSections(prefs()) &&
                GameMenuRenderer.supportsWideSections(themedContext.getResources().getConfiguration(), style)
                ? new GameMenuRenderer.WideSections(themedContext, onEntryClick) : null;
        RecyclerView menuView = sections == null ? GameMenuRenderer.create(themedContext, style, onEntryClick) : null;
        InlineSearch[] search = new InlineSearch[1];
        search[0] = new InlineSearch(themedContext, searchableKeys != null, () -> {
            List<MenuEntry> matches = entries;
            if (search[0].isOpen()) {
                matches = searchableKeys == null
                        ? MenuSections.filter(entries, entry -> search[0].matches(entry.label, entry.description, null))
                        : matchingKeys(themedContext, searchableKeys, search[0]);
                if (matches.isEmpty()) {
                    matches.add(MenuEntry.header(getString(R.string.find_no_results)));
                }
            }
            if (sections != null) {
                sections.setEntries(matches);
            } else {
                GameMenuRenderer.setEntries(menuView, matches);
                menuView.scrollToPosition(0);
            }
        });
        if (searchableKeys != null) {
            search[0].addAction(R.drawable.ic_gm_add, R.string.game_menu_add_custom_key, () -> {
                hideMenu();
                KeyPicker.createKey(themedContext, key -> showSpecialKeysMenu());
            });
            search[0].addAction(R.drawable.ic_ck_keyboard_alt, R.string.game_menu_manage_custom_keys, () -> {
                hideMenu();
                SpecialKeysManager.show(themedContext, this::showSpecialKeysMenu);
            });
        }
        if (rootQuickMenu) {
            search[0].addAction(R.drawable.ic_ck_settings, R.string.game_menu_settings, () -> {
                hideMenu();
                actionHost.openSettings();
            });
        }
        int icon = searchableKeys == null ? R.drawable.ic_gm_customize_menu : R.drawable.ic_sa_keyboard;
        InlineSearch header = search[0].compactHeader(icon, title, R.string.game_menu_return_to_stream);
        int edge = (int) Dialogs.dp(themedContext, 16);
        int vertical = (int) Dialogs.dp(themedContext, 12);
        header.setPaddingRelative(edge, vertical, edge, vertical);
        Button returnToStream = header.findViewById(R.id.dialog_return_action);
        returnToStream.setBackgroundResource(R.drawable.bg_button_tonal);
        returnToStream.setTextColor(Dialogs.color(themedContext, R.attr.saOnSecondaryContainer));
        if (openParent != null) {
            Button back = Dialogs.outlinedAction(themedContext, parentLabel);
            back.setOnClickListener(view -> openParent.run());
            header.addView(back, 1, new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        builder.setCustomTitle(header).setView(sections != null ? sections : menuView);

        builder.setOnCancelListener(dialog -> {
            if (openParent != null) {
                openParent.run();
            } else {
                hideMenu();
            }
        });

        if (currentDialog != null) {
            currentDialog.dismiss();
        }
        currentDialog = builder.show();
        search[0].attach(currentDialog);
        Dialogs.bindReturn(currentDialog, this::hideMenu);

        Window window = currentDialog.getWindow();
        // NOTE: A phone in landscape is wide but only about 380dp tall, so the default dialog width fit four columns and pushed the Menu section below the fold.
        // NOTE: There the menus take up to 760dp of width, so six columns fit. Every menu also gets the scroll divider of the other dialogs, which shows when more is below.
        android.util.DisplayMetrics metrics = game.getResources().getDisplayMetrics();
        boolean shortAndWide = metrics.heightPixels / metrics.density < 480 && metrics.widthPixels / metrics.density >= 600;
        com.limelight.ui.Dialogs.fitWidth(currentDialog, sections != null || shortAndWide ? 760 : com.limelight.ui.Dialogs.WIDTH_STANDARD_DP);

        if (window != null) {
            View decorView = window.getDecorView();
            decorView.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {

                    decorView.getViewTreeObserver().removeOnGlobalLayoutListener(this);

                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (search[0] == null || !search[0].isOpen()) {
                            if (sections != null) {
                                sections.setEntries(entries);
                                sections.focusFirstItem();
                            } else {
                                GameMenuRenderer.setEntries(menuView, entries);
                                GameMenuRenderer.focusFirstItem(menuView);
                            }
                        }
                    });
                }
            });
        }
    }

    // Keys first, then a Menu section with the More keys page, adding and managing keys, and Cancel
    private List<MenuEntry> matchingKeys(Context context, List<CustomKey> keys, InlineSearch search) {
        List<MenuEntry> matches = new ArrayList<>();
        for (CustomKey key : keys) {
            com.limelight.customkeys.KeyLabels.MenuLabel label = com.limelight.customkeys.KeyLabels.menuLabel(context, key);
            if (search.matches(label.shortcut, label.detail, key.keys)) {
                matches.add(keyEntry(key, () -> game.runKey(key)));
            }
        }
        return matches;
    }

    private void showSpecialKeysMenu() {
        List<MenuEntry> options = new ArrayList<>();
        List<MenuEntry> navigation = new ArrayList<>();

        // Built-in and custom keys in the user's order, each with its icon. Hidden built-in keys stay out.
        try {
            CustomKeyStore.load(game);
        } catch (CustomKeyStore.FormatException e) {
            Toast.makeText(game,getString(R.string.wrong_import_format),Toast.LENGTH_SHORT).show();
        }
        List<CustomKey> more = new ArrayList<>();
        List<CustomKey> keys = SpecialKeys.visible(game);
        for (CustomKey key : keys) {
            if (SpecialKeys.isMoreKey(key.id)) {
                more.add(key);
                continue;
            }
            options.add(keyEntry(key, () -> game.runKey(key)));
        }
        // Everyday shortcuts get their own page, so the keys used most stay one tap away
        if (!more.isEmpty()) {
            navigation.add(new MenuOption(getString(R.string.special_keys_more), R.drawable.ic_sa_more_horiz, false,
                    () -> showMoreKeysMenu(more)));
        }

        showMenuDialog(getString(R.string.game_menu_send_keys), new MenuSections(game.getResources())
                .add(R.string.game_menu_section_keys, options)
                .add(R.string.game_menu_section_menu, navigation)
                .build(), keys);
    }

    private void showMoreKeysMenu(List<CustomKey> keys) {
        List<MenuEntry> options = new ArrayList<>();
        for (CustomKey key : keys) {
            options.add(keyEntry(key, () -> game.runKey(key)));
        }
        showMenuDialog(getString(R.string.special_keys_more), new MenuSections(game.getResources())
                .add(R.string.game_menu_section_keys, options)
                .build(), keys, R.string.game_menu_send_keys, this::showSpecialKeysMenu);
    }

    private SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(game);
    }

    private MenuEntry entryFor(StreamAction action) {
        return new MenuEntry(getString(action.labelRes(actionHost)), action.iconRes, action.destructive,
                action.needsGameFocus, () -> action.run(actionHost));
    }

    // A special key as a menu entry, with its icon when it has one
    private MenuEntry keyEntry(CustomKey key, Runnable runnable) {
        com.limelight.customkeys.KeyLabels.MenuLabel label = com.limelight.customkeys.KeyLabels.menuLabel(themedContext(), key);
        return MenuEntry.specialKey(label.shortcut, label.detail,
                key.icon != null ? IconCatalog.drawableFor(key.icon) : 0, runnable);
    }

    void openSpecialKeys() {
        hideMenu();
        showSpecialKeysMenu();
    }

    void openServerCommands() {
        ArrayList<String> serverCmds = game.getServerCmds();
        if (serverCmds.isEmpty()) {
            new AlertDialog.Builder(themedContext())
                    .setTitle(R.string.game_dialog_title_server_cmd_empty)
                    .setMessage(R.string.game_dialog_message_server_cmd_empty)
                    .show();
        } else {
            hideMenu();
            this.showServerCmd(serverCmds);
        }
    }

    // NOTE: Every action not pinned to the Quick Menu lives here, except the ones hidden in the menu editor.
    // NOTE: Hidden actions stay reachable from gestures and quick-action bars, and the editor brings them back with one tap.
    // NOTE: Session actions are left out because the Quick Menu always shows them, and "Back to Quick Menu" leads there.
    private void showAdvancedMenu(GameInputDevice device) {
        List<String> quickItems = GameMenuLayout.getQuickItems(prefs());
        java.util.Set<String> hidden = GameMenuLayout.getHiddenItems(prefs());
        List<MenuEntry> actions = new ArrayList<>();
        for (StreamAction action : GameMenuLayout.menuActions()) {
            if (!quickItems.contains(action.id) && !hidden.contains(action.id) && action.isAvailable(actionHost)) {
                actions.add(entryFor(action));
            }
        }
        // NOTE: Custom keys the user switched on in the menu editor, in the order saved there. A key deleted later is skipped.
        for (String item : GameMenuLayout.getAdvancedKeys(prefs())) {
            String keyId = GameMenuLayout.keyId(item);
            CustomKey key = keyId != null && !quickItems.contains(item) ? SpecialKeys.find(themedContext(), keyId) : null;
            if (key != null) {
                actions.add(keyEntry(key, () -> game.runKey(key)));
            }
        }

        List<MenuEntry> deviceOptions = new ArrayList<>();
        if (device != null) {
            deviceOptions.addAll(device.getGameMenuOptions());
        }

        List<MenuEntry> navigation = new ArrayList<>();
        // The same editor as in the Quick Menu, because it also decides which actions the Advanced Menu lists and in what order
        navigation.add(new MenuEntry(getString(R.string.game_menu_customize), R.drawable.ic_gm_customize_menu, false, false,
                () -> showMenuEditor(device)));
        navigation.add(quickBarEditorEntry());
        showMenuDialog(getString(R.string.game_menu_advanced), new MenuSections(game.getResources())
                .add(R.string.game_menu_section_actions, actions)
                .add(R.string.game_menu_section_controller, deviceOptions)
                .add(R.string.game_menu_section_menu, navigation)
                .build(), null, R.string.game_menu_back_to_quick_menu, () -> showMenu(device));
    }

    // NOTE: Opened by a long press on a quick-action bar button. Every entry works on that button's bar in the active set.
    // NOTE: A key recorded or pinned here goes straight onto this bar and into Send special keys, so it is ready in both places.
    public void showQuickBarMenu(int barIndex, String item, String buttonLabel) {
        List<BarSets.Bar> bars = BarSets.load(game).activeSet().bars;
        if (barIndex < 0 || barIndex >= bars.size()) {
            return;
        }
        String barName = getString(QuickBarEditor.anchorNameFor(bars.get(barIndex).anchor));
        List<MenuEntry> entries = new ArrayList<>();
        // NOTE: The pressed button's own key or flow can be fixed on the spot: its name, steps and icon for a custom key, its icon for a built-in key.
        // NOTE: A flow that is running is cancelled first, so the editor never changes the steps of a flow that is still sending input.
        KeyEditActions.Kind kind = item != null ? KeyEditActions.kindOfItem(themedContext(), item) : KeyEditActions.Kind.NONE;
        if (kind != KeyEditActions.Kind.NONE) {
            boolean custom = kind == KeyEditActions.Kind.CUSTOM;
            entries.add(new MenuEntry(getString(custom ? R.string.quick_bar_menu_edit_key : R.string.quick_bar_menu_change_icon),
                    custom ? R.drawable.ic_gm_edit : R.drawable.ic_sa_palette, false, false, () -> {
                        game.cancelRunningKey();
                        KeyEditActions.editItem(themedContext(), item, game::reloadQuickActionBar);
                    }));
        }
        entries.add(new MenuEntry(getString(R.string.quick_bar_menu_add_key), R.drawable.ic_gm_add, false, false,
                () -> KeyPicker.createKey(themedContext(), key -> pinToBar(barIndex, QuickBarLayout.customKeyItem(key.id)))));
        entries.add(new MenuEntry(getString(R.string.quick_bar_menu_pin_key), R.drawable.ic_ck_bookmark_add, false, false,
                () -> showPinKeyMenu(barIndex)));
        entries.add(new MenuEntry(getString(R.string.quick_bar_menu_edit_bar), R.drawable.ic_sa_dashboard_customize, false, false,
                () -> QuickBarEditor.show(themedContext(), prefs(), game::reloadQuickActionBar, barIndex)));
        entries.add(new MenuEntry(getString(R.string.game_menu_manage_custom_keys), R.drawable.ic_ck_keyboard_alt, false, false,
                () -> SpecialKeysManager.show(themedContext(), game::reloadQuickActionBar)));
        entries.add(resetFloatingButtonEntry());
        showMenuDialog(game.getString(R.string.quick_bar_menu_title, buttonLabel, barName), entries);
    }

    private MenuEntry resetFloatingButtonEntry() {
        return new MenuEntry(getString(R.string.reset_floating_menu_position),
                R.drawable.ic_sa_restart_alt, false, false, game::resetFloatingButtonPosition);
    }

    // Special keys not on this bar yet, each one tap away from being pinned
    private void showPinKeyMenu(int barIndex) {
        List<BarSets.Bar> bars = BarSets.load(game).activeSet().bars;
        if (barIndex < 0 || barIndex >= bars.size()) {
            return;
        }
        List<String> items = bars.get(barIndex).items;
        List<MenuEntry> entries = new ArrayList<>();
        for (CustomKey key : SpecialKeys.visible(game)) {
            String item = QuickBarLayout.customKeyItem(key.id);
            if (!items.contains(item)) {
                entries.add(keyEntry(key, () -> pinToBar(barIndex, item)));
            }
        }
        showMenuDialog(getString(R.string.quick_bar_menu_pin_key), entries);
    }

    private void pinToBar(int barIndex, String item) {
        BarSets.State state = BarSets.load(game);
        List<BarSets.Bar> bars = state.activeSet().bars;
        if (barIndex >= 0 && barIndex < bars.size()) {
            bars.get(barIndex).add(item);
            BarSets.save(game, state);
        }
        game.reloadQuickActionBar();
    }

    // Only offered when there is more than one set, so the Quick Menu stays short for everyone else
    private MenuEntry switchBarSetEntry() {
        BarSets.State state = BarSets.load(game);
        if (state.sets.size() < 2) {
            return null;
        }
        return new MenuEntry(getString(R.string.quick_bar_switch_set), R.drawable.ic_ck_swap_horiz, false, false, () -> {
            List<MenuEntry> entries = new ArrayList<>();
            for (int i = 0; i < state.sets.size(); i++) {
                int index = i;
                String name = BarSets.displayName(game, state.sets.get(i));
                entries.add(new MenuOption(i == state.active ? game.getString(R.string.quick_bar_set_active, name) : name,
                        R.drawable.ic_ck_grid_view, false, () -> {
                    BarSets.setActive(game, index);
                    game.reloadQuickActionBar();
                }));
            }
                showMenuDialog(getString(R.string.quick_bar_switch_set), entries);
        });
    }

    private MenuEntry quickBarEditorEntry() {
        return new MenuEntry(getString(R.string.game_menu_customize_quick_bar), R.drawable.ic_sa_dashboard_customize, false, false,
                () -> {
                    hideMenu();
                    QuickBarEditor.show(themedContext(), prefs(), game::reloadQuickActionBar);
                });
    }

    // The editor is an in-stream dialog, so customizing never leaves the Game activity or ends the stream
    // NOTE: A picker for the Quick Menu style, opened from an action so it can be pinned or sit in the Advanced Menu.
    // NOTE: The menu opens again with the new style right after a choice, so the result is on screen at once.
    void chooseMenuStyle() {
        hideMenu();
        SharedPreferences prefs = prefs();
        String current = GameMenuLayout.getStyle(prefs);
        com.limelight.ui.ChoiceList choices = new com.limelight.ui.ChoiceList(com.limelight.ui.ThemedDialogs.builder(themedContext()),
                R.drawable.ic_gm_customize_menu, getString(R.string.game_menu_editor_style), R.string.game_menu_cancel);
        String[] styles = {GameMenuLayout.STYLE_LIST, GameMenuLayout.STYLE_GRID, GameMenuLayout.STYLE_COMPACT};
        int[] labels = {R.string.game_menu_style_list, R.string.game_menu_segment_grid, R.string.game_menu_style_compact};
        for (int i = 0; i < styles.length; i++) {
            String style = styles[i];
            choices.add(R.drawable.ic_gm_customize_menu, getString(labels[i]), style.equals(current), () -> {
                GameMenuLayout.setStyle(prefs, style);
                showMenu(null);
            });
        }
        choices.show();
    }

    // A picker for the look of the quick bars. The bars are built again at once, so the choice shows behind the dialog.
    void chooseQuickBarStyle() {
        hideMenu();
        SharedPreferences prefs = prefs();
        String current = QuickBarLook.read(game);
        com.limelight.ui.ChoiceList choices = new com.limelight.ui.ChoiceList(com.limelight.ui.ThemedDialogs.builder(themedContext()),
                R.drawable.ic_sa_widgets, getString(R.string.title_quick_bar_style), R.string.game_menu_cancel);
        String[] styles = {QuickBarLook.STYLE_RAIL, QuickBarLook.STYLE_ROUND, QuickBarLook.STYLE_HANDLE};
        int[] labels = {R.string.quick_bar_style_rail, R.string.quick_bar_style_round, R.string.quick_bar_style_handle};
        for (int i = 0; i < styles.length; i++) {
            String style = styles[i];
            choices.add(R.drawable.ic_sa_widgets, getString(labels[i]), style.equals(current), () -> {
                prefs.edit().putString(QuickBarLook.PREF_STYLE, style).apply();
                game.reloadQuickActionBar();
            });
        }
        choices.show();
    }

    void openMenuSectionOrder() {
        hideMenu();
        MenuSectionOrderDialog.show(themedContext(), prefs());
    }

    private void showMenuEditor(GameInputDevice device) {
        hideMenu();
        GameMenuEditor.show(themedContext(), prefs(), () -> showMenu(device));
    }

    private void showServerCmd(ArrayList<String> serverCmds) {
        List<MenuEntry> options = new ArrayList<>();

        AtomicInteger index = new AtomicInteger(0);
        for (String str : serverCmds) {
            final int finalI = index.getAndIncrement();
            options.add(new MenuOption("> " + str, true, () -> game.sendExecServerCmd(finalI)));
        };

        options.add(new MenuOption(getString(R.string.game_menu_cancel), null));

        showMenuDialog(getString(R.string.game_menu_server_cmd), options);
    }

    // Quick Menu sections: the user's pinned actions, Disconnect and Quit in red, and menu navigation, in the order chosen in Settings
    public void showMenu(GameInputDevice device) {
        List<MenuEntry> actions = new ArrayList<>();
        for (String id : GameMenuLayout.getQuickItems(prefs())) {
            String keyId = GameMenuLayout.keyId(id);
            if (keyId != null) {
                CustomKey key = SpecialKeys.find(game, keyId);
                if (key != null) {
                    actions.add(keyEntry(key, () -> game.runKey(key)));
                }
                continue;
            }
            StreamAction action = StreamActionRegistry.find(id);
            if (action != null && !GameMenuLayout.isMenuNavigation(id) && action.isAvailable(actionHost)) {
                actions.add(entryFor(action));
            }
        }

        List<MenuEntry> session = new ArrayList<>();
        if (game.canResumeShizukuCapture()) {
            session.add(new MenuEntry(getString(R.string.shizuku_resume_capture),
                    R.drawable.ic_sa_keyboard, false, true, game::resumeShizukuCapture));
        }
        for (StreamAction action : StreamActionRegistry.sessionActions()) {
            if (action.isAvailable(actionHost)) {
                session.add(entryFor(action));
            }
        }

        List<MenuEntry> navigation = new ArrayList<>();
        navigation.add(new MenuEntry(getString(R.string.game_menu_advanced), R.drawable.ic_gm_more, false, true,
                () -> showAdvancedMenu(device)));
        navigation.add(new MenuEntry(getString(R.string.game_menu_customize), R.drawable.ic_gm_customize_menu, false, false,
                () -> showMenuEditor(device)));

        StreamAction floating = StreamActionRegistry.find(StreamActionRegistry.ID_TOGGLE_FLOATING_BUTTON);
        navigation.add(new MenuEntry(getString(floating.labelRes(actionHost)), floating.iconRes, false, false, () -> {
            actionHost.toggleFloatingButton();
            showMenu(device);
        }));
        navigation.add(resetFloatingButtonEntry());
        // The bars are edited and switched from here too, so changing them never needs the Advanced Menu or Settings
        navigation.add(quickBarEditorEntry());
        MenuEntry switchSet = switchBarSetEntry();
        if (switchSet != null) {
            navigation.add(switchSet);
        }
        java.util.Map<String, List<MenuEntry>> sections = new java.util.HashMap<>();
        sections.put(GameMenuLayout.SECTION_ACTIONS, actions);
        sections.put(GameMenuLayout.SECTION_SESSION, session);
        sections.put(GameMenuLayout.SECTION_MENU, navigation);
        MenuSections ordered = new MenuSections(game.getResources());
        for (String section : GameMenuLayout.getSectionOrder(prefs())) {
            ordered.add(GameMenuLayout.sectionTitleRes(section), sections.get(section));
        }
        showMenuDialog(getString(R.string.quick_menu_title), ordered.build(), null, 0, null, true);
    }

    @Override
    public void hideMenu() {
        if (currentDialog != null && currentDialog.isShowing()) {
            currentDialog.dismiss();
        }
        currentDialog = null;
    }

    @Override
    public boolean isMenuOpen() {
        return currentDialog != null && currentDialog.isShowing();
    }
}
