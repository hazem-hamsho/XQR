package com.secureqr.core;
import java.security.GeneralSecurityException;
public final class MessageExpiredException extends GeneralSecurityException {
    public MessageExpiredException() { super("Message expired"); }
}
