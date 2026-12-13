package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.JsonParts;
import com.ixce.orgplayercontroller.PlayerListNetwork;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

final class ClientRequests {
    private static int sequence;
    private int pending;
    private int timeout;
    private JsonParts parts;

    boolean busy() {
        return timeout > 0;
    }

    boolean tickTimeout() {
        if (timeout == 0 || --timeout > 0) return false;
        parts = null;
        return true;
    }

    boolean accepts(int id) {
        return busy() && pending == id;
    }

    boolean send(String kind, String target) {
        boolean schedule = kind.equals("schedule");
        boolean modern = ClientPlayNetworking.canSend(PlayerListNetwork.Query.ID);
        if (!modern && !(schedule ? ClientPlayNetworking.canSend(PlayerListNetwork.ScheduleRequest.ID)
                : ClientPlayNetworking.canSend(PlayerListNetwork.Request.ID))) return false;
        parts = null;
        pending = ++sequence;
        timeout = 100;
        if (modern) ClientPlayNetworking.send(new PlayerListNetwork.Query(pending, kind, target));
        else if (schedule) ClientPlayNetworking.send(new PlayerListNetwork.ScheduleRequest(pending));
        else ClientPlayNetworking.send(new PlayerListNetwork.Request(pending));
        return true;
    }

    String read(String status, String json) {
        timeout = 0;
        if (status.equals("part")) {
            if (parts == null) parts = new JsonParts();
            parts.append(json);
            timeout = 100;
            return null;
        }
        try {
            if (status.equals("ok") && parts == null) return json;
            if (status.equals("complete") && parts != null) return parts.finish(json);
            throw new IllegalArgumentException("Unexpected response: " + status);
        } finally {
            parts = null;
        }
    }
}
