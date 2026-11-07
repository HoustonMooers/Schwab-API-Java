package com.hm.schwab.oauth;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import com.fasterxml.jackson.databind.ObjectMapper;

public class RefreshToken {
	static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(20);
	static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
	private static final long DEFAULT_EXPIRES_IN_SECONDS = 1800;
	private static final String DEFAULT_TOKEN_URI = "https://api.schwabapi.com/v1/oauth/token";

	/**
	 * @return a new access token, or null if the refresh failed for any reason
	 * @deprecated cannot tell a rejected refresh token from a network error; the library uses {@link #request}
	 */
	@Deprecated
	public static Token refresh(Token refreshtoken, OauthParams secrets) {
		try {
			return request(refreshtoken, secrets);
		} catch (IOException e) {
			e.printStackTrace();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		return null;
	}

	/**
	 * Exchanges the refresh token for a new access token.
	 *
	 * @return the access token, or null when Schwab rejects the refresh token (HTTP 400/401) and a new login is needed
	 * @throws IOException on network errors and other unexpected responses
	 */
	static Token request(Token refreshtoken, OauthParams secrets) throws IOException, InterruptedException {
		String credentialsbase64 = secrets.getCredentialsBase64();

		HttpRequestBody requestbody = new HttpRequestBody();
		requestbody.add("grant_type", "refresh_token");
		requestbody.add("refresh_token", refreshtoken.token);

		String tokenUri = secrets.getTokenUri() == null || secrets.getTokenUri().isBlank() ? DEFAULT_TOKEN_URI : secrets.getTokenUri().trim();
		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(tokenUri))
				.timeout(REQUEST_TIMEOUT)
				.header("Authorization", "Basic " + credentialsbase64)
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(requestbody.toString()))
				.build();

		HttpClient client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
		HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
		if(response.statusCode() == 200) {
			ObjectMapper objectMapper = new ObjectMapper();
			OauthParams params = objectMapper.readValue(response.body(), OauthParams.class);
			if (params.access_token == null) {
				throw new IOException("Schwab's token response has no access token");
			}
			return new Token(params.access_token, expirationTime(params.expires_in));
		}
		StringBuilder sb = new StringBuilder();
		sb.append("Token refresh failed!" + System.lineSeparator());
		sb.append("Response Code: " + response.statusCode() + System.lineSeparator());
		sb.append("Response Body: " + response.body() + System.lineSeparator());
		if (response.statusCode() == 400 || response.statusCode() == 401) {
			System.err.println(sb.toString());
			return null;
		}
		throw new IOException(sb.toString());
	}

	/** Expiration time (epoch millis, minus the slack) of a token that Schwab says expires in {@code expiresIn} seconds. */
	static long expirationTime(String expiresIn) {
		long seconds = DEFAULT_EXPIRES_IN_SECONDS;
		if (expiresIn != null) {
			try {
				seconds = Long.parseLong(expiresIn.trim());
			} catch (NumberFormatException e) {
				// keep the default
			}
		}
		return System.currentTimeMillis() + seconds * 1000 - Token.EXPIRATION_SLACK_TIME_IN_MS;
	}
}
