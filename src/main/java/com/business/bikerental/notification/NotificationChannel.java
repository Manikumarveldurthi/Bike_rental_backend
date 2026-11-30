package com.business.bikerental.notification;

import java.util.Map;

public interface NotificationChannel {
    String name();                       // WHATSAPP | EMAIL

    boolean configured();

    /** @return provider message id. @throws PermanentFailure for errors retrying cannot fix (bad number, rejected template). */
    String send(String recipient, NotificationType type, Map<String, String> vars) throws Exception;

    class PermanentFailure extends Exception {
        public PermanentFailure(String message) { super(message); }
    }
}
