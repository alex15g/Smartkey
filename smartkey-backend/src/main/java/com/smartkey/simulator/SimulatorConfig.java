package com.smartkey.simulator;

import java.util.HashMap;
import java.util.Map;

//command line: --broker tcp://localhost:1883 --device box-1 --slots 2
public record SimulatorConfig(String brokerUrl, String deviceId, int slots, String username, String password) {

    public static SimulatorConfig parse(String[] args) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            values.put(args[i].replaceFirst("^--", ""), args[i + 1]);
        }
        return new SimulatorConfig(
                values.getOrDefault("broker", "tcp://localhost:1883"),
                values.getOrDefault("device", "box-1"),
                Integer.parseInt(values.getOrDefault("slots", "2")),
                values.get("username"),
                values.get("password"));
    }
}
