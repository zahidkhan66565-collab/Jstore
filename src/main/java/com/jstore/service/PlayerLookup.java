package com.jstore.service;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.regex.Pattern;

/** Finds a player by name without any blocking lookup: online players and names the server has cached. */
public final class PlayerLookup {
    public record Found(UUID uuid, String name) {
    }

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.\\-]{1,32}");

    private PlayerLookup() {
    }

    public static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    public static Found find(String name) {
        if (!validName(name)) {
            return null;
        }
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return new Found(online.getUniqueId(), online.getName());
        }
        try {
            OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
            if (cached != null && cached.getName() != null) {
                return new Found(cached.getUniqueId(), cached.getName());
            }
        } catch (NoSuchMethodError notPaper) {
            // Spigot has no cache-only lookup: only online players can be found.
        }
        return null;
    }
}
