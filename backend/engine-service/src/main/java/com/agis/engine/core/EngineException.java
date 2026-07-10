package com.agis.engine.core;

/** Failure inside the engine itself (bad expression, missing reference, malformed definition). */
public class EngineException extends RuntimeException {

    public EngineException(String message) {
        super(message);
    }

    public EngineException(String message, Throwable cause) {
        super(message, cause);
    }
}
