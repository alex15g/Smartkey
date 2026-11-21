package com.smartkey.simulator;

import java.io.BufferedReader;
import java.io.InputStreamReader;

//console tool that plays the key box: run the main method, then type commands
//it is not part of the spring app, it only talks to the broker like the real box
public class KeyBoxSimulator {

    private static final String HELP = """
            commands:
              scan <slot> <code>        type a code at a slot
              rfid <slot> <uid>         tap a staff card (hex uid), the backend decides
              arrival <slot> <code>     scan, wait for unlock, open door, take key, close
              departure <slot> <code>   scan, wait for unlock, open door, put key back, close
              offline-scan <slot> <code> check a code against the stored offline list (link down or degraded)
              door-open <slot>          open the door (without unlock = forced)
              door-close <slot>
              key-removed <slot>
              key-returned <slot>
              set-slot <slot> <open|closed> <in|out>  change the sensors without an event (seen at the next connect)
              tamper | power-lost | power-restored | battery-low
              mode <ONLINE|DEGRADED>
              drop-acks <on|off>        do not answer commands, tests the retry
              crash                     lose the link without goodbye (last will)
              connect                   come back after a crash
              status | help | quit
            """;

    public static void main(String[] args) throws Exception {
        SimulatorConfig config = SimulatorConfig.parse(args);
        SimulatedKeyBox box = new SimulatedKeyBox(config, new PahoTransport(config));
        box.start();
        System.out.println(HELP);

        try (BufferedReader input = new BufferedReader(new InputStreamReader(System.in))) {
            String line;
            while ((line = input.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                if (line.trim().equals("quit")) {
                    break;
                }
                run(box, line.trim().split("\\s+"));
            }
        }
        box.stop();
        System.exit(0);
    }

    private static void run(SimulatedKeyBox box, String[] words) {
        try {
            switch (words[0]) {
                case "scan" -> box.scan(Integer.parseInt(words[1]), words[2]);
                case "rfid" -> box.rfidScan(Integer.parseInt(words[1]), words[2]);
                case "offline-scan" -> box.offlineScan(Integer.parseInt(words[1]), words[2]);
                case "arrival" -> box.arrival(Integer.parseInt(words[1]), words[2]);
                case "departure" -> box.departure(Integer.parseInt(words[1]), words[2]);
                case "door-open" -> box.doorOpened(Integer.parseInt(words[1]));
                case "door-close" -> box.doorClosed(Integer.parseInt(words[1]));
                case "key-removed" -> box.keyRemoved(Integer.parseInt(words[1]));
                case "key-returned" -> box.keyReturned(Integer.parseInt(words[1]));
                case "set-slot" -> setSlot(box, words);
                case "tamper" -> box.boxEvent("TAMPER", "enclosure opened");
                case "power-lost" -> box.boxEvent("POWER_LOST", "running on battery");
                case "power-restored" -> box.boxEvent("POWER_RESTORED", null);
                case "battery-low" -> box.boxEvent("BATTERY_LOW", "battery under 20 percent");
                case "mode" -> box.changeMode(words[1].toUpperCase());
                case "drop-acks" -> box.setDropAcks(words[1].equalsIgnoreCase("on"));
                case "crash" -> box.crash();
                case "connect" -> box.connect();
                case "status" -> System.out.println(box.describe());
                default -> System.out.println(HELP);
            }
        } catch (ArrayIndexOutOfBoundsException | NumberFormatException ex) {
            System.out.println("wrong arguments, type help");
        } catch (Exception ex) {
            System.out.println("failed: " + ex.getMessage());
        }
    }

    private static void setSlot(SimulatedKeyBox box, String[] words) {
        String door = words[2].toLowerCase();
        String key = words[3].toLowerCase();
        if (!(door.equals("open") || door.equals("closed")) || !(key.equals("in") || key.equals("out"))) {
            System.out.println("usage: set-slot <slot> <open|closed> <in|out>");
            return;
        }
        box.setSensors(Integer.parseInt(words[1]), door.equals("open"), key.equals("in"));
    }
}
