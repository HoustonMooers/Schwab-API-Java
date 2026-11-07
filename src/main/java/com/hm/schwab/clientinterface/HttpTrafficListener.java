package com.hm.schwab.clientinterface;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * Receives a callback for every REST exchange made through {@link Connection}.
 * Intended for logging and debugging tools. Implementations must be thread safe and fast,
 * since they are invoked on the thread that issued the request.
 *
 * Note: the request headers include the bearer token; implementations that display or persist
 * requests are responsible for redacting it.
 */
public interface HttpTrafficListener {
	/**
	 * @param request       the request that was sent
	 * @param requestBody   the request body, or null for GET/DELETE
	 * @param response      the response, or null if the request failed before a response was received
	 * @param error         the failure, or null if a response was received
	 * @param durationNanos elapsed time of the exchange
	 */
	void onExchange(HttpRequest request, String requestBody, HttpResponse<String> response, Throwable error, long durationNanos);
}
