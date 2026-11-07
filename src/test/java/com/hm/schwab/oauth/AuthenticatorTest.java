package com.hm.schwab.oauth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class AuthenticatorTest {
	@Test
	public void extractsAndDecodesCode() {
		assertEquals("C0.abc@", Authenticator.extractAuthorizationCode("https://127.0.0.1/?code=C0.abc%40&session=xyz"));
		assertEquals("C0.abc@", Authenticator.extractAuthorizationCode("  https://127.0.0.1/?session=xyz&code=C0.abc@  "));
		assertEquals("C0.abc@", Authenticator.extractAuthorizationCode("code=C0.abc%40#fragment"));
	}

	@Test
	public void missingCodeReturnsNull() {
		assertNull(Authenticator.extractAuthorizationCode(null));
		assertNull(Authenticator.extractAuthorizationCode("https://127.0.0.1/?session=xyz"));
		assertNull(Authenticator.extractAuthorizationCode("https://127.0.0.1/?code=&session=xyz"));
		assertNull(Authenticator.extractAuthorizationCode("https://127.0.0.1/?xcode=abc"));
	}
}
