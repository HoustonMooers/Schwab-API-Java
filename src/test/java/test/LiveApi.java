package test;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Assume;

import com.hm.schwab.clientinterface.SchwabAPI;

/**
 * Shared {@link SchwabAPI} for the live tests. Tests are skipped (not failed) when ~/.schwab/client_secrets.json
 * is missing or -Dschwab.skipLiveTests=true is set; once credentials exist, any API error fails the test.
 */
public final class LiveApi {
	private static SchwabAPI api;

	private LiveApi() {
	}

	public static synchronized SchwabAPI get() throws Exception {
		Assume.assumeFalse("Live Schwab tests disabled by -Dschwab.skipLiveTests", Boolean.getBoolean("schwab.skipLiveTests"));
		Path secrets = Path.of(System.getProperty("user.home"), ".schwab", "client_secrets.json");
		Assume.assumeTrue("Live Schwab tests skipped: " + secrets + " not found", Files.isRegularFile(secrets));
		if (api == null) {
			api = new SchwabAPI();
		}
		return api;
	}
}
