package com.agis.engine.connector;

/** A connector call failed; the message carries downstream detail for the run history. */
public class ConnectorException extends Exception {

    public ConnectorException(String message) {
        super(message);
    }

    public ConnectorException(String message, Throwable cause) {
        super(message, cause);
    }
}
