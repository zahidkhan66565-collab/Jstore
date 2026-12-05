package com.jstore.service;

import com.jstore.util.Ph;

/** Whoever triggered an action (a player, the console, a Telegram admin) and how to talk back to them. */
public interface Actor {

    /** Name stored on orders as the administrator, for example "Steve" or "telegram:jahid". */
    String name();

    /** Sends the localized message {@code key} from messages.yml. */
    void send(String key, Ph ph);

    default void send(String key) {
        send(key, null);
    }

    /** True if this actor already gets staff broadcasts (an online staff player or the console). */
    default boolean seesBroadcasts() {
        return false;
    }
}
