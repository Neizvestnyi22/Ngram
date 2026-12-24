/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.core;

import java.util.concurrent.ConcurrentHashMap;

/** Class names for plugin hooks. Android builds the simple name anew on every call, and hooks ask for it on each request and update. */
public final class HookNames {

    private static final ConcurrentHashMap<Class<?>, String> NAMES = new ConcurrentHashMap<>();

    public static String of(Object object) {
        Class<?> type = object.getClass();
        String name = NAMES.get(type);
        if (name == null) {
            NAMES.put(type, name = type.getSimpleName());
        }
        return name;
    }

    private HookNames() {
    }
}
