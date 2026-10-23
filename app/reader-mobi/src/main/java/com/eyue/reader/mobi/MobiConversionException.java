package com.eyue.reader.mobi;

import java.io.IOException;

public final class MobiConversionException extends IOException {
    public enum Reason { ENCRYPTED, CORRUPT, UNSUPPORTED, IO, RESOURCE_MISSING, LIMIT_EXCEEDED }
    public final Reason reason;
    /** Also used by JNI, so the constructor signature must stay stable. */
    public MobiConversionException(String message) {
        super(message);
        Reason parsed;
        try { parsed = Reason.valueOf(message.substring(0, message.indexOf(':'))); }
        catch (RuntimeException ignored) { parsed = Reason.IO; }
        reason = parsed;
    }
    public MobiConversionException(Reason reason, String message) { this(reason.name() + ": " + message); }
}
