package com.limelight.actions;

import com.limelight.R;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.nvstream.input.MouseButtonPacket;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

// NOTE: The single catalog of stream actions. IDs are persisted in menu layouts, bar items and gesture bindings, so never rename one.
// NOTE: Catalog order is the order the Advanced Menu and the editors list actions in.
public final class StreamActionRegistry {
    public static final String ID_DISCONNECT = "disconnect";
    public static final String ID_QUIT = "quit";
    public static final String ID_UPLOAD_CLIPBOARD = "upload_clipboard";
    public static final String ID_FETCH_CLIPBOARD = "fetch_clipboard";
    public static final String ID_SERVER_CMD = "server_cmd";
    public static final String ID_TOGGLE_KEYBOARD = "toggle_keyboard";
    public static final String ID_ZOOM = "zoom";
    public static final String ID_ROTATE_SCREEN = "rotate_screen";
    public static final String ID_MICROPHONE = "microphone";
    public static final String ID_MOUSE_MODE = "mouse_mode";
    public static final String ID_TOGGLE_HUD = "toggle_hud";
    public static final String ID_TOGGLE_FLOATING_BUTTON = "toggle_floating_button";
    public static final String ID_TOGGLE_QUICK_BAR = "toggle_quick_bar";
    public static final String ID_TOGGLE_KEYBOARD_MODEL = "toggle_keyboard_model";
    public static final String ID_TOGGLE_VIRTUAL_CONTROLLER = "toggle_virtual_controller";
    public static final String ID_TOGGLE_FULL_KEYBOARD = "toggle_full_keyboard";
    public static final String ID_TASK_MANAGER = "task_manager";
    public static final String ID_SEND_KEYS = "send_keys";
    public static final String ID_TOUCH_SENSITIVITY = "touch_sensitivity";
    public static final String ID_SETTINGS = "settings";
    public static final String ID_OPEN_QUICK_MENU = "open_quick_menu";
    public static final String ID_MOUSE_LEFT = "mouse_left";
    public static final String ID_MOUSE_RIGHT = "mouse_right";
    public static final String ID_MOUSE_MIDDLE = "mouse_middle";
    public static final String ID_MOUSE_BACK = "mouse_back";
    public static final String ID_MOUSE_FORWARD = "mouse_forward";
    public static final String ID_SCROLL_UP = "scroll_up";
    public static final String ID_SCROLL_DOWN = "scroll_down";
    // NOTE: Settings that change how the menus and bars look, offered as actions so they can sit in the Advanced Menu, the Quick Menu, a bar or a gesture.
    public static final String ID_MENU_STYLE = "menu_style";
    public static final String ID_QUICK_BAR_STYLE = "quick_bar_style";
    public static final String ID_MENU_SECTION_ORDER = "menu_section_order";

    public static final List<StreamAction> ALL = Collections.unmodifiableList(Arrays.asList(
            StreamAction.builder(ID_DISCONNECT, R.string.game_menu_disconnect, R.drawable.ic_gm_disconnect,
                    StreamActionHost::disconnect).destructive().build(),
            StreamAction.builder(ID_QUIT, R.string.game_menu_quit_session, R.drawable.ic_gm_quit,
                    StreamActionHost::quit).destructive().build(),
            StreamAction.builder(ID_UPLOAD_CLIPBOARD, R.string.game_menu_upload_clipboard, R.drawable.ic_gm_upload_clipboard,
                    StreamActionHost::uploadClipboard).build(),
            StreamAction.builder(ID_FETCH_CLIPBOARD, R.string.game_menu_fetch_clipboard, R.drawable.ic_gm_fetch_clipboard,
                    StreamActionHost::fetchClipboard).build(),
            StreamAction.builder(ID_SERVER_CMD, R.string.game_menu_server_cmd, R.drawable.ic_gm_server_cmd,
                    StreamActionHost::openServerCommands).build(),
            StreamAction.builder(ID_TOGGLE_KEYBOARD, R.string.game_menu_toggle_keyboard, R.drawable.ic_gm_toggle_keyboard,
                    StreamActionHost::toggleKeyboard).build(),
            StreamAction.builder(ID_ZOOM, R.string.game_menu_item_zoom, R.drawable.ic_gm_zoom, StreamActionHost::toggleZoom)
                    .labels(R.string.game_menu_enable_zoom_mode, R.string.game_menu_disable_zoom_mode)
                    .activeWhen(StreamActionHost::isZoomEnabled).build(),
            StreamAction.builder(ID_ROTATE_SCREEN, R.string.game_menu_rotate_screen, R.drawable.ic_gm_rotate_screen,
                    StreamActionHost::rotateScreen).availableWhen(StreamActionHost::canRotateScreen).build(),
            // Based on the in-stream mic toggle idea by @ShadowLemoon (qiin2333/moonlight-vplus#314)
            // Only offered when the host negotiated the mic stream, so toggling just pauses or resumes local capture
            StreamAction.builder(ID_MICROPHONE, R.string.game_menu_item_microphone, R.drawable.ic_gm_microphone,
                    StreamActionHost::toggleMicrophone)
                    .labels(R.string.game_menu_unmute_microphone, R.string.game_menu_mute_microphone)
                    .availableWhen(StreamActionHost::isMicrophoneAvailable)
                    .activeWhen(StreamActionHost::isMicrophoneStreaming).build(),
            StreamAction.builder(ID_MOUSE_MODE, R.string.game_menu_select_mouse_mode, R.drawable.ic_gm_mouse_mode,
                    StreamActionHost::selectMouseMode).availableWhen(StreamActionHost::canChangeMouseMode).build(),
            StreamAction.builder(ID_TOGGLE_HUD, R.string.game_menu_toggle_hud, R.drawable.ic_gm_toggle_hud,
                    StreamActionHost::toggleHud).build(),
            StreamAction.builder(ID_TOGGLE_FLOATING_BUTTON, R.string.game_menu_toggle_floating_button, R.drawable.ic_gm_toggle_floating_button,
                    StreamActionHost::toggleFloatingButton)
                    .labels(R.string.game_menu_show_floating_button, R.string.game_menu_hide_floating_button)
                    .activeWhen(StreamActionHost::isFloatingButtonEnabled).build(),
            StreamAction.builder(ID_TOGGLE_QUICK_BAR, R.string.game_menu_toggle_quick_bar, R.drawable.ic_sa_widgets,
                    StreamActionHost::toggleQuickBars).build(),
            StreamAction.builder(ID_TOGGLE_KEYBOARD_MODEL, R.string.game_menu_toggle_keyboard_model, R.drawable.ic_gm_toggle_keyboard_model,
                    StreamActionHost::toggleKeyboardModel).build(),
            StreamAction.builder(ID_TOGGLE_VIRTUAL_CONTROLLER, R.string.game_menu_toggle_virtual_model, R.drawable.ic_gm_toggle_virtual_controller,
                    StreamActionHost::toggleVirtualController).availableWhen(StreamActionHost::canShowVirtualController).build(),
            StreamAction.builder(ID_TOGGLE_FULL_KEYBOARD, R.string.game_menu_toggle_virtual_keyboard_model, R.drawable.ic_gm_toggle_full_keyboard,
                    StreamActionHost::toggleFullKeyboard).build(),
            StreamAction.builder(ID_TASK_MANAGER, R.string.game_menu_task_manager, R.drawable.ic_gm_task_manager,
                    host -> host.sendKeys(new short[]{KeyboardTranslator.VK_LCONTROL, KeyboardTranslator.VK_LSHIFT, KeyboardTranslator.VK_ESCAPE})).build(),
            // Opens another menu, so it does not wait for game focus
            StreamAction.builder(ID_SEND_KEYS, R.string.game_menu_send_keys, R.drawable.ic_gm_send_keys,
                    StreamActionHost::openSpecialKeys).withoutGameFocus().build(),
            StreamAction.builder(ID_TOUCH_SENSITIVITY, R.string.game_menu_switch_touch_sensitivity_model, R.drawable.ic_gm_touch_sensitivity,
                    StreamActionHost::switchTouchSensitivity).build(),
            // Mouse buttons and the wheel, so a bar, a gesture or a special key step can click without a physical mouse
            StreamAction.builder(ID_MOUSE_LEFT, R.string.action_mouse_left_click, R.drawable.ic_ck_left_click,
                    host -> host.mouseClick(MouseButtonPacket.BUTTON_LEFT)).build(),
            StreamAction.builder(ID_MOUSE_RIGHT, R.string.action_mouse_right_click, R.drawable.ic_ck_right_click,
                    host -> host.mouseClick(MouseButtonPacket.BUTTON_RIGHT)).build(),
            StreamAction.builder(ID_MOUSE_MIDDLE, R.string.action_mouse_middle_click, R.drawable.ic_ck_mouse,
                    host -> host.mouseClick(MouseButtonPacket.BUTTON_MIDDLE)).build(),
            StreamAction.builder(ID_MOUSE_BACK, R.string.action_mouse_back, R.drawable.ic_ck_arrow_back,
                    host -> host.mouseClick(MouseButtonPacket.BUTTON_X1)).build(),
            StreamAction.builder(ID_MOUSE_FORWARD, R.string.action_mouse_forward, R.drawable.ic_ck_arrow_forward,
                    host -> host.mouseClick(MouseButtonPacket.BUTTON_X2)).build(),
            StreamAction.builder(ID_SCROLL_UP, R.string.action_scroll_up, R.drawable.ic_ck_arrow_upward,
                    host -> host.mouseScroll(true)).build(),
            StreamAction.builder(ID_SCROLL_DOWN, R.string.action_scroll_down, R.drawable.ic_ck_arrow_downward,
                    host -> host.mouseScroll(false)).build(),
            // Pickers and dialogs that open on top of the stream, so they do not wait for game focus
            StreamAction.builder(ID_MENU_STYLE, R.string.game_menu_editor_style, R.drawable.ic_gm_customize_menu,
                    StreamActionHost::chooseMenuStyle).withoutGameFocus().build(),
            StreamAction.builder(ID_QUICK_BAR_STYLE, R.string.title_quick_bar_style, R.drawable.ic_ck_palette,
                    StreamActionHost::chooseQuickBarStyle).withoutGameFocus().build(),
            StreamAction.builder(ID_MENU_SECTION_ORDER, R.string.title_menu_section_order, R.drawable.ic_ck_view_agenda,
                    StreamActionHost::openMenuSectionOrder).withoutGameFocus().build(),
            // Leaves the stream for Settings and comes back by itself, so it is not a session ender like Disconnect
            StreamAction.builder(ID_SETTINGS, R.string.game_menu_settings, R.drawable.ic_ck_settings,
                    StreamActionHost::openSettings).withoutGameFocus().build(),
            StreamAction.builder(ID_OPEN_QUICK_MENU, R.string.gesture_action_quick_menu, R.drawable.ic_sa_menu_open,
                    StreamActionHost::openQuickMenu).withoutGameFocus().build()
    ));

    private StreamActionRegistry() {
    }

    public static StreamAction find(String id) {
        for (StreamAction action : ALL) {
            if (action.id.equals(id)) {
                return action;
            }
        }
        return null;
    }

    // Actions that end the session, which the Quick Menu always shows in its own section
    public static List<StreamAction> sessionActions() {
        List<StreamAction> actions = new ArrayList<>();
        for (StreamAction action : ALL) {
            if (action.destructive) {
                actions.add(action);
            }
        }
        return actions;
    }
}
