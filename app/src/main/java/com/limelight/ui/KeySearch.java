package com.limelight.ui;

import android.text.TextUtils;

import com.limelight.customkeys.KeyNames;

import java.util.ArrayList;
import java.util.List;

final class KeySearch {
    private KeySearch() {
    }

    static int normalize(int vk) {
        switch (vk) {
            case 0xA0:
            case 0xA1:
                return 0x10;
            case 0xA2:
            case 0xA3:
                return 0x11;
            case 0xA4:
            case 0xA5:
                return 0x12;
            case 0x5C:
                return 0x5B;
            default:
                return vk;
        }
    }

    static String symbolName(int vk) {
        switch (vk) {
            case 0xBA:
                return ";";
            case 0xBB:
                return "=";
            case 0xBC:
                return ",";
            case 0xBD:
                return "-";
            case 0xBE:
                return ".";
            case 0xBF:
                return "/";
            case 0xC0:
                return "`";
            case 0xDB:
                return "[";
            case 0xDC:
                return "\\";
            case 0xDD:
                return "]";
            case 0xDE:
                return "'";
            default:
                return null;
        }
    }

    static String keyName(int vk, KeyNames names) {
        String symbol = symbolName(vk);
        if (symbol != null) {
            return symbol;
        }
        return names != null ? names.label(vk) : String.valueOf(vk);
    }

    static boolean usesAll(List<Integer> keys, List<Integer> pressed) {
        if (keys == null) {
            return false;
        }
        List<Integer> normalized = new ArrayList<>(keys.size());
        for (int key : keys) {
            normalized.add(normalize(key));
        }
        return normalized.containsAll(pressed);
    }

    static boolean matches(CharSequence label, CharSequence detail, List<Integer> keys,
                           String query, List<Integer> pressed) {
        if (pressed != null) {
            return usesAll(keys, pressed);
        }
        return SearchField.matches(label, query)
                || (!TextUtils.isEmpty(detail) && SearchField.matches(detail, query));
    }
}
