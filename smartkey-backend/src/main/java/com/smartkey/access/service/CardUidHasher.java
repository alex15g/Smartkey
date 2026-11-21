package com.smartkey.access.service;

import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

//the uid of a card is a secret like a code: only an hmac of the normalized uid is stored or compared
@Component
public class CardUidHasher {

    private static final Pattern SEPARATORS = Pattern.compile("[\\s:\\-]");
    private static final Pattern HEX_UID = Pattern.compile("(?:[0-9A-F]{2}){4,10}");
    private static final String PURPOSE = "rfid-uid";

    private final CodeHasher hasher;

    public CardUidHasher(CodeHasher hasher) {
        this.hasher = hasher;
    }

    //upper case hex, 4 to 10 bytes, separators ignored, the message never repeats the uid
    public String normalize(String uid) {
        String clean = uid == null ? "" : SEPARATORS.matcher(uid).replaceAll("").toUpperCase(Locale.ROOT);
        if (!HEX_UID.matcher(clean).matches()) {
            throw new IllegalArgumentException("the uid must have 8 to 20 hexadecimal characters");
        }
        return clean;
    }

    public String hash(String uid) {
        return hasher.hashPrivateIdentifier(PURPOSE, normalize(uid));
    }
}
