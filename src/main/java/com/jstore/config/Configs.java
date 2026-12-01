package com.jstore.config;

import com.jstore.model.Catalog;

/** One consistent, immutable snapshot of every configuration file. Swapped atomically on reload. */
public record Configs(Settings settings, Catalog catalog, MenuSettings menus, Messages messages) {
}
