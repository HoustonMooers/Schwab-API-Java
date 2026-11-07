package com.hm.schwab.oauth;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;

import javax.swing.JOptionPane;

import com.fasterxml.jackson.databind.ObjectMapper;

public class Authenticator {
	private static final String DEFAULT_AUTH_URI = "https://api.schwabapi.com/v1/oauth/authorize";
	private static final String DEFAULT_TOKEN_URI = "https://api.schwabapi.com/v1/oauth/token";
	private static final String DEFAULT_REDIRECT_URI = "https://127.0.0.1";
	private static final String LEGACY_SAMPLE_REDIRECT_URI = "https://developer.schwab.com/oauth2-redirect.html";
	private static OauthParams secrets;
	private static Authenticator authenticator;
	private static File REFRESH_TOKEN_PATH;
	private static File initializedClientSecretsFile;
	private Token refreshtoken;
	private Token activetoken;

	public static synchronized Authenticator getAuthenticator() {
		File defaultClientSecretsFile = getDefaultClientSecretsFile();
		if (authenticator == null) {
			authenticator = new Authenticator(defaultClientSecretsFile);
			initializedClientSecretsFile = defaultClientSecretsFile.getAbsoluteFile();
		}
		return authenticator;
	}

	public static synchronized Authenticator getAuthenticator(File clientSecretsFile) {
		File requestedFile = normalizeClientSecretsFile(clientSecretsFile);
		if (authenticator == null) {
			authenticator = new Authenticator(requestedFile);
			initializedClientSecretsFile = requestedFile.getAbsoluteFile();
		}
		else if (!initializedClientSecretsFile.equals(requestedFile.getAbsoluteFile())) {
			throw new IllegalStateException(
				"Authenticator already initialized with client secrets file: "
				+ initializedClientSecretsFile
				+ ". Cannot reinitialize with different client secrets file: "
				+ requestedFile
			);
		}
		return authenticator;
	}

	private Authenticator(File clientSecretsFile) {
		setupSecretsAndRefreshToken(clientSecretsFile);
		initializeTokens();
	}

	private void initializeTokens() {
		if (REFRESH_TOKEN_PATH.exists()) {
			refreshtoken = Token.load(REFRESH_TOKEN_PATH);
			refreshActiveToken();
		}
		else {
			doFullAuthentication();
		}
	}

	private static File getDefaultClientSecretsFile() {
		File homeDir = new File(System.getProperty("user.home"), ".schwab");
		return new File(homeDir, "client_secrets.json");
	}

	private static File normalizeClientSecretsFile(File clientSecretsFile) {
		return clientSecretsFile == null ? getDefaultClientSecretsFile() : clientSecretsFile;
	}

	private void setupSecretsAndRefreshToken(File clientSecretsFile) {
		File homeDir = new File(System.getProperty("user.home"), ".schwab");
		File clientsecrets = normalizeClientSecretsFile(clientSecretsFile);

		if (!clientsecrets.exists()) {
			throw fail("File Not Found", "Cannot find client_secrets.json file located at: " + clientsecrets);
		}

		OauthParams loaded = OauthParams.loadJSON(clientsecrets);
		if (loaded == null || loaded.getAppKey() == null || loaded.getAppKey().isBlank()) {
			throw fail("Invalid client_secrets.json", "Failed to load valid client_secrets.json file located at: " + clientsecrets);
		}
		secrets = loaded;

		REFRESH_TOKEN_PATH = new File(homeDir, "refresh_token_" + getAppKeySuffix(secrets.getAppKey()));
	}

	private static UncheckedIOException fail(String title, String message) {
		System.err.println("ERROR: " + message);
		if (!GraphicsEnvironment.isHeadless()) {
			JOptionPane.showMessageDialog(null, "ERROR: " + message, title, JOptionPane.ERROR_MESSAGE);
		}
		return new UncheckedIOException(new IOException(message));
	}

	private String getAppKeySuffix(String appKey) {
		String cleaned = appKey.replaceAll("[^A-Za-z0-9]", "");
		if (cleaned.isEmpty()) {
			return "default";
		}
		if (cleaned.length() > 5) {
			return cleaned.substring(0, 5);
		}
		return cleaned;
	}

	/**
	 * Returns a valid access token, refreshing it or prompting for a Schwab login as needed.
	 *
	 * @throws UncheckedIOException if no token could be obtained (the cause has the details)
	 */
	public synchronized String getActiveToken() {
		if (activetoken == null || activetoken.isExpired()) {
			refreshActiveToken();
		}
		if (activetoken == null) {
			throw new UncheckedIOException(new IOException("Could not obtain a Schwab access token"));
		}
		return activetoken.token;
	}

	private void refreshActiveToken() {
		if (refreshtoken != null && !refreshtoken.isExpired()) {
			try {
				Token token = RefreshToken.request(refreshtoken, secrets);
				if (token != null) {
					activetoken = token;
					return;
				}
				// Schwab rejected the refresh token (revoked or replaced); a new login is needed
				refreshtoken = null;
			}
			catch (IOException e) {
				throw new UncheckedIOException("Refreshing the Schwab access token failed", e);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new UncheckedIOException(new InterruptedIOException("Interrupted while refreshing the Schwab access token"));
			}
		}
		doFullAuthentication();
	}

	private String authUri() {
		String uri = secrets.getAuthUri();
		return uri == null || uri.isBlank() ? DEFAULT_AUTH_URI : uri.trim();
	}

	private String tokenUri() {
		String uri = secrets.getTokenUri();
		return uri == null || uri.isBlank() ? DEFAULT_TOKEN_URI : uri.trim();
	}

	private String redirectUri() {
		String uris = secrets.getRedirectUris();
		String uri = uris == null ? "" : uris.split("[,\\s]+")[0].trim();
		// Older sample client_secrets.json files carried this placeholder while the app was registered with 127.0.0.1
		if (uri.isEmpty() || uri.equals(LEGACY_SAMPLE_REDIRECT_URI)) {
			return DEFAULT_REDIRECT_URI;
		}
		return uri;
	}

	/**
	 * Extracts the authorization code from the URL Schwab redirected the browser to.
	 *
	 * @return the decoded code, or null if the text holds no {@code code} parameter
	 */
	static String extractAuthorizationCode(String redirectedUrl) {
		if (redirectedUrl == null) {
			return null;
		}
		String query = redirectedUrl.trim();
		int start = query.indexOf('?');
		if (start >= 0) {
			query = query.substring(start + 1);
		}
		int fragment = query.indexOf('#');
		if (fragment >= 0) {
			query = query.substring(0, fragment);
		}
		for (String param : query.split("&")) {
			int eq = param.indexOf('=');
			if (eq > 0 && param.substring(0, eq).equals("code")) {
				String code = URLDecoder.decode(param.substring(eq + 1), StandardCharsets.UTF_8);
				return code.isEmpty() ? null : code;
			}
		}
		return null;
	}

	private void doFullAuthentication() {
		String redirectUri = redirectUri();
		String webloginresponse = openURLInBrowser(authUri()
				+ "?client_id=" + URLEncoder.encode(secrets.getAppKey(), StandardCharsets.UTF_8)
				+ "&redirect_uri=" + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8));
		if (webloginresponse == null || webloginresponse.isBlank()) {
			throw new UncheckedIOException(new IOException("Schwab login was cancelled"));
		}

		String codeValue = extractAuthorizationCode(webloginresponse);
		if (codeValue == null) {
			throw fail("Login Failed", "The pasted URL does not contain an authorization code (code=...). Paste the full URL the browser was redirected to.");
		}

		String credentialsbase64 = secrets.getCredentialsBase64();

		HttpRequestBody requestbody = new HttpRequestBody();
		requestbody.add("grant_type", "authorization_code");
		requestbody.add("code", codeValue);
		requestbody.add("redirect_uri", redirectUri);

		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(tokenUri()))
				.timeout(RefreshToken.REQUEST_TIMEOUT)
				.header("Authorization", "Basic " + credentialsbase64)
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(requestbody.toString()))
				.build();

		HttpClient client = HttpClient.newBuilder().connectTimeout(RefreshToken.CONNECT_TIMEOUT).build();
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() == 200) {
				ObjectMapper objectMapper = new ObjectMapper();
				OauthParams params = objectMapper.readValue(response.body(), OauthParams.class);
				if (params.access_token == null || params.refresh_token == null) {
					throw new IOException("Schwab's token response is missing the access or refresh token");
				}
				// store refresh token
				LocalDateTime refreshexpirationtime = LocalDateTime.now().plusDays(7).minusMinutes(4);
				long expirationtime = refreshexpirationtime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
				Token newrefreshtoken = new Token(params.refresh_token, expirationtime);
				newrefreshtoken.store(REFRESH_TOKEN_PATH);
				refreshtoken = newrefreshtoken;
				// setup active token
				activetoken = new Token(params.access_token, RefreshToken.expirationTime(params.expires_in));
			}
			else {
				StringBuilder sb = new StringBuilder();
				sb.append("Authentication request failed!" + System.lineSeparator());
				sb.append("Response Code: " + response.statusCode() + System.lineSeparator());
				sb.append("Response Body: " + response.body() + System.lineSeparator());
				throw fail("Error", sb.toString());
			}
		}
		catch (IOException e) {
			throw new UncheckedIOException("Schwab login failed", e);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new UncheckedIOException(new InterruptedIOException("Interrupted during Schwab login"));
		}
	}

	private String openURLInBrowser(String url) {
	    boolean opened = false;

	    try {
	        // 1. Try the standard Desktop API
	        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
	            Desktop.getDesktop().browse(new URI(url));
	            opened = true;
	        }
	    }
	    catch (Exception e) {
	        // Log the failure and fall through to the manual method
	        System.err.println("Standard Desktop.browse failed, trying fallback...");
	    }

	    // 2. Fallback for Linux/Fedora/KDE if the standard way failed
	    if (!opened) {
	        try {
	            // This works on virtually all Linux distros (Fedora, Mint, Ubuntu, etc.)
	            new ProcessBuilder("xdg-open", url).start();
	        }
	        catch (IOException e) {
	            e.printStackTrace();
	            // At this point, you might want to show an error to the user
	            // telling them to copy-paste the URL manually.
	        }
	    }

	    return ResponsePopup.getResponse(url);
	}
}