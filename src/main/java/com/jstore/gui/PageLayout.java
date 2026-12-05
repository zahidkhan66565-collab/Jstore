package com.jstore.gui;

import com.jstore.config.MenuSettings.Spec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * Distributes items over menu pages. Items with a valid explicit slot/page keep it; the others fill the free
 * content slots of the first page that has room.
 */
public final class PageLayout {
    private static final int MAX_PAGES = 50;

    private PageLayout() {
    }

    public static <T> List<Map<Integer, T>> build(List<T> items, ToIntFunction<T> slotOf, ToIntFunction<T> pageOf,
                                                  Spec spec) {
        Set<Integer> reserved = spec.reservedSlots();
        List<Integer> free = spec.freeSlots();
        List<Map<Integer, T>> pages = new ArrayList<>();
        List<T> automatic = new ArrayList<>();

        for (T item : items) {
            int slot = slotOf.applyAsInt(item);
            int page = Math.max(1, pageOf.applyAsInt(item));
            if (slot >= 0 && slot < spec.size() && !reserved.contains(slot) && page <= MAX_PAGES) {
                while (pages.size() < page) {
                    pages.add(new LinkedHashMap<>());
                }
                if (pages.get(page - 1).putIfAbsent(slot, item) == null) {
                    continue;
                }
            }
            automatic.add(item);
        }

        if (!free.isEmpty()) {
            for (T item : automatic) {
                boolean placed = false;
                for (Map<Integer, T> page : pages) {
                    for (int slot : free) {
                        if (!page.containsKey(slot)) {
                            page.put(slot, item);
                            placed = true;
                            break;
                        }
                    }
                    if (placed) {
                        break;
                    }
                }
                if (!placed) {
                    Map<Integer, T> page = new LinkedHashMap<>();
                    page.put(free.get(0), item);
                    pages.add(page);
                }
            }
        }

        if (pages.isEmpty()) {
            pages.add(new LinkedHashMap<>());
        }
        return pages;
    }
}
