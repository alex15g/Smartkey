package com.smartkey.device.service;

//the broker side of a key box account, like CommandPublisher the mqtt details stay in the mqtt package
public interface DeviceCredentialBroker {

    boolean isAvailable();

    //creates the account or replaces its password, enables it and limits it to the topics of the box
    //calling it again with a new password is a rotation, so a failed call can always be retried
    void upsertDevice(String deviceId, String password);

    //blocks new connections and closes an open session, an unknown account counts as already disabled
    void disableDevice(String deviceId);
}
