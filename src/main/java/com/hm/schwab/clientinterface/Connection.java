package com.hm.schwab.clientinterface;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpRequest.Builder;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class Connection {
	//must be declared before the singleton below: static fields initialize in source order
	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(20);
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
	private static final List<HttpTrafficListener> trafficListeners = new CopyOnWriteArrayList<>();

	private static Connection connection = new Connection();
	private HttpClient client;

	private Connection() {
		client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
	}

	public HttpResponse<String> getRequest(String uri, Header[] headers) throws IOException, InterruptedException {
		Builder requestbuilder = HttpRequest.newBuilder().uri(URI.create(uri)).timeout(REQUEST_TIMEOUT).GET();
		addHeaders(requestbuilder, headers);
		HttpRequest request = requestbuilder.build();
        return send(request, null);
	}

	//used for canceling orders
	public HttpResponse<String> deleteRequest(String uri, String token) throws IOException, InterruptedException {
		Builder requestbuilder = HttpRequest.newBuilder().uri(URI.create(uri))
				.timeout(REQUEST_TIMEOUT)
				.DELETE()
				.header("accept", "*/*")
				.header("Authorization", "Bearer " + token);
		HttpRequest request = requestbuilder.build();
        return send(request, null);
	}

	public HttpResponse<String> postRequest(String uri, String token, String body) throws IOException, InterruptedException {
		Builder requestbuilder = HttpRequest.newBuilder()
				.uri(URI.create(uri))
				.timeout(REQUEST_TIMEOUT)
				.POST(BodyPublishers.ofString(body))
				.header("Content-Type", "application/json")
				.header("Authorization", "Bearer " + token);
		HttpRequest request = requestbuilder.build();
        return send(request, body);
	}
	
	public HttpResponse<String> putRequest(String uri, String token, String body) throws IOException, InterruptedException {
		Builder requestbuilder = HttpRequest.newBuilder()
				.uri(URI.create(uri))
				.timeout(REQUEST_TIMEOUT)
				.PUT(BodyPublishers.ofString(body))
				.header("Content-Type", "application/json")
				.header("Authorization", "Bearer " + token);
		HttpRequest request = requestbuilder.build();
        return send(request, body);
	}

	private HttpResponse<String> send(HttpRequest request, String body) throws IOException, InterruptedException {
		if(trafficListeners.isEmpty()) {
			return client.send(request, HttpResponse.BodyHandlers.ofString());
		}
		long start = System.nanoTime();
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			notifyTrafficListeners(request, body, response, null, System.nanoTime() - start);
			return response;
		} catch (IOException | InterruptedException | RuntimeException e) {
			notifyTrafficListeners(request, body, null, e, System.nanoTime() - start);
			throw e;
		}
	}

	private static void notifyTrafficListeners(HttpRequest request, String body, HttpResponse<String> response, Throwable error, long durationNanos) {
		for(HttpTrafficListener listener : trafficListeners) {
			try {
				listener.onExchange(request, body, response, error, durationNanos);
			} catch (RuntimeException e) {
				//a misbehaving listener must never break an API call
				e.printStackTrace();
			}
		}
	}

	public static void addTrafficListener(HttpTrafficListener listener) {
		trafficListeners.add(listener);
	}

	public static void removeTrafficListener(HttpTrafficListener listener) {
		trafficListeners.remove(listener);
	}

	private void addHeaders(Builder requestbuilder, Header[] headers) {
		for(Header header : headers) {
			requestbuilder.header(header.key, header.value);
		}
	}

	public static Connection getConnection() {
		return connection;
	}

	public void checkResponseCode(HttpResponse<String> resp) {
		int code = resp.statusCode();
		if(code != 200 && code != 201) {
			throw new SchwabAPIException(resp);
		}
	}

	public static Header[] getHeaders(String token) {
        Header[] headers = new Header[2];
        headers[0] = new Header("accept", "application/json");
        headers[1] = new Header("Authorization", "Bearer " + token);
        return headers;
	}
}
