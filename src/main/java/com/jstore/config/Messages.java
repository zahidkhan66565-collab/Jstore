package com.jstore.config;

import com.jstore.util.Ph;
import com.jstore.util.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;

/** messages.yml accessor. Missing keys fall back to the defaults bundled in the jar. */
public final class Messages {
    private final FileConfiguration yaml;

    public Messages(FileConfiguration yaml) {
        this.yaml = yaml;
    }

    public String prefix() {
        String prefix = yaml.getString("prefix");
        return prefix == null ? "" : prefix;
    }

    public boolean has(String key) {
        return yaml.contains(key);
    }

    /** Coloured lines of a message (single string or list), placeholders applied. */
    public List<String> lines(String key, Ph ph) {
        Ph all = new Ph().put("prefix", prefix());
        if (ph != null) {
            all.putAll(ph);
        }
        List<String> raw = new ArrayList<>();
        if (yaml.isList(key)) {
            raw.addAll(yaml.getStringList(key));
        } else {
            String single = yaml.getString(key);
            if (single == null) {
                raw.add("&cMissing message '" + key + "' in messages.yml");
            } else if (!single.isEmpty()) {
                raw.add(single);
            }
        }
        List<String> out = new ArrayList<>(raw.size());
        for (String line : raw) {
            // {prefix} is applied first so a prefix can itself contain colour codes.
            out.add(Text.color(all.apply(line)));
        }
        return out;
    }

    public List<String> lines(String key) {
        return lines(key, null);
    }

    public void send(CommandSender to, String key) {
        send(to, key, null);
    }

    public void send(CommandSender to, String key, Ph ph) {
        for (String line : lines(key, ph)) {
            to.sendMessage(line);
        }
    }

    /** Single coloured string (lines joined with a space). */
    public String text(String key, Ph ph) {
        return String.join(" ", lines(key, ph));
    }
}
