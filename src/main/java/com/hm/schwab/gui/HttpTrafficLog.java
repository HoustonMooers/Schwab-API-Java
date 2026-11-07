package com.hm.schwab.gui;

import java.net.URLDecoder;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import com.hm.schwab.clientinterface.HttpTrafficListener;

/**
 * Captures every REST exchange made by the library (via {@link HttpTrafficListener}) with the
 * bearer token redacted.
 */
final class HttpTrafficLog implements HttpTrafficListener {
	private static final int MAX_ENTRIES = 500;

	record Exchange(long seq, long threadId, long startEpochMs, long durationMs, String method, String url,
			String requestHeaders, String requestBody, int status, String responseHeaders, String responseBody,
			String error) {

		boolean ok() {
			return error == null && status >= 200 && status < 300;
		}

		int responseSize() {
			return responseBody == null ? 0 : responseBody.length();
		}

		String path() {
			int q = url.indexOf('?');
			String noQuery = q < 0 ? url : url.substring(0, q);
			int host = noQuery.indexOf("://");
			int slash = host < 0 ? 0 : noQuery.indexOf('/', host + 3);
			return slash < 0 ? noQuery : noQuery.substring(slash);
		}

		/** Query parameters decoded for display. */
		List<String[]> queryParameters() {
			List<String[]> params = new ArrayList<>();
			int q = url.indexOf('?');
			if (q < 0) {
				return params;
			}
			for (String pair : url.substring(q + 1).split("&")) {
				if (pair.isEmpty()) {
					continue;
				}
				int eq = pair.indexOf('=');
				String k = eq < 0 ? pair : pair.substring(0, eq);
				String v = eq < 0 ? "" : pair.substring(eq + 1);
				params.add(new String[] { decode(k), decode(v) });
			}
			return params;
		}

		String curl() {
			StringBuilder sb = new StringBuilder("curl -X ").append(method).append(" '").append(url).append("'");
			sb.append(" \\\n  -H 'accept: application/json'");
			sb.append(" \\\n  -H \"Authorization: Bearer $SCHWAB_TOKEN\"");
			if (requestBody != null && !requestBody.isEmpty()) {
				sb.append(" \\\n  -H 'Content-Type: application/json'");
				sb.append(" \\\n  -d '").append(requestBody.replace("'", "'\\''")).append("'");
			}
			return sb.toString();
		}

		String summary() {
			String result = error != null ? "ERROR " + error : String.valueOf(status);
			return method + " " + path() + "  ->  " + result + "  (" + durationMs + " ms, " + Formats.bytes(responseSize()) + ")";
		}
	}

	private final AtomicLong sequence = new AtomicLong();
	private final Deque<Exchange> entries = new ArrayDeque<>();
	private final List<Consumer<Exchange>> listeners = new CopyOnWriteArrayList<>();
	private final AtomicLong errorCount = new AtomicLong();

	@Override
	public void onExchange(HttpRequest request, String requestBody, HttpResponse<String> response, Throwable error, long durationNanos) {
		long durationMs = durationNanos / 1_000_000L;
		Exchange ex = new Exchange(
				sequence.incrementAndGet(),
				Thread.currentThread().getId(),
				System.currentTimeMillis() - durationMs,
				durationMs,
				request.method(),
				request.uri().toString(),
				headersToString(request.headers()),
				requestBody,
				response == null ? -1 : response.statusCode(),
				response == null ? "" : headersToString(response.headers()),
				response == null ? null : response.body(),
				error == null ? null : Errors.describe(error));
		if (!ex.ok()) {
			errorCount.incrementAndGet();
		}
		synchronized (entries) {
			entries.addLast(ex);
			while (entries.size() > MAX_ENTRIES) {
				entries.removeFirst();
			}
		}
		for (Consumer<Exchange> l : listeners) {
			l.accept(ex);
		}
	}

	long lastSeq() {
		return sequence.get();
	}

	long errorCount() {
		return errorCount.get();
	}

	/**
	 * Returns the exchanges recorded after {@code afterSeq} on the given thread. If the thread made no
	 * calls itself (e.g. the library fanned out to a pool), all exchanges after {@code afterSeq} are returned.
	 */
	List<Exchange> since(long afterSeq, long threadId) {
		List<Exchange> mine = new ArrayList<>();
		List<Exchange> all = new ArrayList<>();
		synchronized (entries) {
			for (Exchange e : entries) {
				if (e.seq() > afterSeq) {
					all.add(e);
					if (e.threadId() == threadId) {
						mine.add(e);
					}
				}
			}
		}
		return mine.isEmpty() ? all : mine;
	}

	List<Exchange> snapshot() {
		synchronized (entries) {
			return new ArrayList<>(entries);
		}
	}

	void clear() {
		synchronized (entries) {
			entries.clear();
		}
		errorCount.set(0);
	}

	/** Listener is invoked on the thread that made the request. */
	void addListener(Consumer<Exchange> listener) {
		listeners.add(listener);
	}

	private static String headersToString(HttpHeaders headers) {
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, List<String>> h : headers.map().entrySet()) {
			for (String v : h.getValue()) {
				if (h.getKey().equalsIgnoreCase("authorization")) {
					v = v.startsWith("Bearer ") ? "Bearer <redacted>" : "<redacted>";
				}
				sb.append(h.getKey()).append(": ").append(v).append('\n');
			}
		}
		return sb.toString();
	}

	private static String decode(String s) {
		try {
			return URLDecoder.decode(s, StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			return s;
		}
	}
}
