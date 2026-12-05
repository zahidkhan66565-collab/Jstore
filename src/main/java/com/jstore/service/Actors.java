package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.util.Ph;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

public final class Actors {
    private Actors() {
    }

    public static Actor of(JStorePlugin plugin, CommandSender sender) {
        return new Actor() {
            @Override
            public String name() {
                return sender.getName();
            }

            @Override
            public void send(String key, Ph ph) {
                plugin.configs().messages().send(sender, key, ph);
            }

            @Override
            public boolean seesBroadcasts() {
                return true;
            }
        };
    }

    public static Actor console(JStorePlugin plugin) {
        return of(plugin, Bukkit.getConsoleSender());
    }
}
