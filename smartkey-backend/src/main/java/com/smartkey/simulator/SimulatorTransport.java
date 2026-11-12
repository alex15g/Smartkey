package com.smartkey.simulator;

import java.util.function.Consumer;

//the box does not care how its messages travel
public interface SimulatorTransport {

    void connect() throws Exception;

    //drops the link without a goodbye, the broker then publishes the last will
    void crash() throws Exception;

    void publish(String topic, String payload, boolean retained) throws Exception;

    void onCommand(Consumer<String> handler);

    boolean isConnected();
}
