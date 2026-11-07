package com.hm.schwab.clientinterface.streaming;

/**
 * Reported to {@link com.hm.schwab.clientinterface.streaming.listeners.StreamListener#onError(Exception)} when
 * Schwab rejects a streaming command or the streaming connection drops.
 */
public class StreamingException extends Exception {
	private static final long serialVersionUID = 1L;

	/** Schwab streamer response code, or -1 when the error did not come from a Schwab response. */
	private final int code;

	public StreamingException(String message) {
		this(message, -1, null);
	}

	public StreamingException(String message, int code) {
		this(message, code, null);
	}

	public StreamingException(String message, int code, Throwable cause) {
		super(message, cause);
		this.code = code;
	}

	public int getCode() {
		return code;
	}
}
