package io.izzel.arclight.fabric.mod;

import jdk.jfr.Category;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;

@Name("accellium.PlayerTicketSlot")
@Label("Player Ticket Slot Stage")
@Category("Accellium")
@StackTrace(false)
public final class PlayerTicketSlotEvent extends Event {
    public int dispatcherId;
    public long chunk;
    public String stage;

    public static void record(Object dispatcher, long chunk, String stage) {
        var event = new PlayerTicketSlotEvent();
        if (event.isEnabled()) {
            event.dispatcherId = System.identityHashCode(dispatcher);
            event.chunk = chunk;
            event.stage = stage;
            event.commit();
        }
    }
}
