package com.smartkey.device.web;

import com.smartkey.device.service.DeviceCredentialService.IssuedCredentials;

//returned once after an issue or rotation, the backend cannot show the password again
public record MqttCredentialsResponse(String username, String password, int version) {

    public static MqttCredentialsResponse from(IssuedCredentials issued) {
        return new MqttCredentialsResponse(issued.username(), issued.password(), issued.version());
    }
}
