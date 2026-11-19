package com.smartkey.messaging.config;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "smartkey.messaging")
public class MessagingProperties {

    private String timezone = "UTC";
    private Duration instructionsLead = Duration.ofHours(48);
    private LocalTime arrivalTime = LocalTime.of(9, 0);
    private Duration departureLead = Duration.ofHours(24);
    private Duration retryBase = Duration.ofMinutes(5);
    private Duration processingLease = Duration.ofMinutes(5);
    private Duration guestLinkRetention = Duration.ofDays(7);
    private Duration postCheckoutDelay = Duration.ofHours(1);
    private Duration paymentReminderLead = Duration.ofDays(3);
    private String publicBaseUrl = "http://localhost:3000";
    private int maxAttempts = 5;
    private String encryptionKey = "";
    private String encryptionKeyId = "v1";
    private String checkInInstructions = "Use the Arrival PIN to collect the key from the key box.";
    private String checkOutInstructions = "Use the Departure PIN only when returning the key permanently.";
    private String keyBoxInstructions = "Enter the six-digit PIN and follow the box display.";
    private final Smtp smtp = new Smtp();

    public ZoneId zoneId() {
        return ZoneId.of(timezone);
    }

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public Duration getInstructionsLead() { return instructionsLead; }
    public void setInstructionsLead(Duration instructionsLead) { this.instructionsLead = instructionsLead; }
    public LocalTime getArrivalTime() { return arrivalTime; }
    public void setArrivalTime(LocalTime arrivalTime) { this.arrivalTime = arrivalTime; }
    public Duration getDepartureLead() { return departureLead; }
    public void setDepartureLead(Duration departureLead) { this.departureLead = departureLead; }
    public Duration getRetryBase() { return retryBase; }
    public void setRetryBase(Duration retryBase) { this.retryBase = retryBase; }
    public Duration getProcessingLease() { return processingLease; }
    public void setProcessingLease(Duration processingLease) { this.processingLease = processingLease; }
    public Duration getGuestLinkRetention() { return guestLinkRetention; }
    public void setGuestLinkRetention(Duration guestLinkRetention) { this.guestLinkRetention = guestLinkRetention; }
    public Duration getPostCheckoutDelay() { return postCheckoutDelay; }
    public void setPostCheckoutDelay(Duration postCheckoutDelay) { this.postCheckoutDelay = postCheckoutDelay; }
    public Duration getPaymentReminderLead() { return paymentReminderLead; }
    public void setPaymentReminderLead(Duration paymentReminderLead) { this.paymentReminderLead = paymentReminderLead; }
    public String getPublicBaseUrl() { return publicBaseUrl; }
    public void setPublicBaseUrl(String publicBaseUrl) { this.publicBaseUrl = publicBaseUrl; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public String getEncryptionKey() { return encryptionKey; }
    public void setEncryptionKey(String encryptionKey) { this.encryptionKey = encryptionKey; }
    public String getEncryptionKeyId() { return encryptionKeyId; }
    public void setEncryptionKeyId(String encryptionKeyId) { this.encryptionKeyId = encryptionKeyId; }
    public String getCheckInInstructions() { return checkInInstructions; }
    public void setCheckInInstructions(String checkInInstructions) { this.checkInInstructions = checkInInstructions; }
    public String getCheckOutInstructions() { return checkOutInstructions; }
    public void setCheckOutInstructions(String checkOutInstructions) { this.checkOutInstructions = checkOutInstructions; }
    public String getKeyBoxInstructions() { return keyBoxInstructions; }
    public void setKeyBoxInstructions(String keyBoxInstructions) { this.keyBoxInstructions = keyBoxInstructions; }
    public Smtp getSmtp() { return smtp; }

    public static class Smtp {
        private boolean enabled;
        private String host = "";
        private int port = 587;
        private String username = "";
        private String password = "";
        private boolean startTls = true;
        private String from = "";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getHost() { return host; }
        public void setHost(String host) { this.host = host; }
        public int getPort() { return port; }
        public void setPort(int port) { this.port = port; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public boolean isStartTls() { return startTls; }
        public void setStartTls(boolean startTls) { this.startTls = startTls; }
        public String getFrom() { return from; }
        public void setFrom(String from) { this.from = from; }
    }
}
