package com.jstore;

import com.jstore.config.Configs;
import com.jstore.model.Product;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;

/** The message printed to the console when the plugin has finished loading. */
final class StartupBanner {
    private static final String[] ART = {
            "     _  ____   _                      ",
            "    | |/ ___| | |_   ___   _ __   ___ ",
            " _  | |\\___ \\ | __| / _ \\ | '__| / _ \\",
            "| |_| | ___) || |_ | (_) || |   |  __/",
            " \\___/ |____/  \\__| \\___/ |_|    \\___|"
    };

    private StartupBanner() {
    }

    static void print(String version, Configs cfg, int coupons, List<String> warnings, List<String> notes) {
        int products = 0;
        int enabled = 0;
        for (Product product : cfg.catalog().allProducts()) {
            products++;
            if (product.enabled()) {
                enabled++;
            }
        }
        List<String> lines = new ArrayList<>();
        lines.add("");
        for (String row : ART) {
            lines.add("\u00a7a\u00a7l" + row);
        }
        lines.add("\u00a77  v" + version + "  |  made by \u00a7fDeveloper_Jahid19\u00a77  |  need help? contact "
                + "\u00a7fDeveloper_Jahid19\u00a77 on Discord");
        lines.add("");
        lines.add("\u00a77  Categories loaded: \u00a7f" + cfg.catalog().categories().size());
        lines.add("\u00a77  Items loaded: \u00a7f" + products + " \u00a77(" + enabled + " enabled)");
        lines.add("\u00a77  Coupons loaded: \u00a7f" + coupons);
        for (String note : notes) {
            lines.add("\u00a77  " + note);
        }
        if (warnings.isEmpty()) {
            lines.add("\u00a7a  No errors.");
        } else {
            lines.add("\u00a7c  " + warnings.size() + " problem(s) found:");
            for (String warning : warnings) {
                lines.add("\u00a7e   - " + warning);
            }
        }
        lines.add("");
        for (String line : lines) {
            Bukkit.getConsoleSender().sendMessage(line);
        }
    }
}
