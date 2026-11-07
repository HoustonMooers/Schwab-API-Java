package com.hm.schwab.clientinterface.streaming;

/**
 * Observer for raw streaming (websocket) traffic, intended for logging and debugging tools.
 * <p>
 * Callbacks run on the websocket or caller thread and must return quickly. Outgoing LOGIN messages
 * contain the access token, so implementations that display or persist messages must redact it.
 */
public interface StreamTrafficListener {
	/** Called for every message sent ({@code outgoing == true}) or received over the websocket. */
	void onMessage(boolean outgoing, String message);

	/**
	 * Called when a websocket closes. If the session was logged in, the library reconnects and
	 * resubscribes automatically unless it was disconnected or Schwab stopped the stream.
	 */
	default void onClosed(int code, String reason, boolean remote) { }
}
