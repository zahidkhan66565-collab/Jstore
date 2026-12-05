package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.database.DatabaseProvider;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.logging.Level;

/** One database backup per day in plugins/JStore/backups/, keeping the newest few. */
public final class BackupService {
    private final JStorePlugin plugin;
    private final DatabaseProvider provider;

    public BackupService(JStorePlugin plugin, DatabaseProvider provider) {
        this.plugin = plugin;
        this.provider = provider;
    }

    /** Main thread. Does nothing if disabled, unsupported or today's backup already exists. */
    public void backupIfDue() {
        var settings = plugin.configs().settings();
        if (!settings.backupEnabled() || !provider.supportsBackup()) {
            return;
        }
        File folder = new File(plugin.getDataFolder(), "backups");
        Path target = new File(folder, "jstore-" + LocalDate.now() + ".db").toPath();
        int keep = settings.backupKeep();
        plugin.io(() -> {
            try {
                Files.createDirectories(folder.toPath());
            } catch (IOException e) {
                plugin.getLogger().log(Level.WARNING, "Could not create the backups folder", e);
                return;
            }
            if (Files.exists(target)) {
                return;
            }
            plugin.repository().backup(target).whenComplete((ignored, error) -> {
                if (error != null) {
                    plugin.getLogger().log(Level.WARNING, "Database backup failed", error);
                    return;
                }
                plugin.getLogger().info("[Backup] saved " + target.getFileName());
                prune(folder, keep);
            });
        });
    }

    private void prune(File folder, int keep) {
        File[] files = folder.listFiles((dir, name) -> name.startsWith("jstore-") && name.endsWith(".db"));
        if (files == null || files.length <= keep) {
            return;
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (int i = 0; i < files.length - keep; i++) {
            if (!files[i].delete()) {
                plugin.getLogger().warning("[Backup] could not delete the old backup " + files[i].getName());
            }
        }
    }
}
