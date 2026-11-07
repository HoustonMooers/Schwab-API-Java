package com.hm.schwab.gui;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.swing.SwingUtilities;

import com.hm.schwab.clientinterface.SchwabAPI;
import com.hm.schwab.datastructs.schwab.AccountNumberHash;

/**
 * Owns the {@link SchwabAPI} instance. Connection is lazy: the first API call made from any tab
 * connects (and, if needed, triggers the library's OAuth sign-in popup).
 */
final class ApiSession {
	enum State { DISCONNECTED, CONNECTING, CONNECTED, FAILED }

	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private SchwabAPI api;
	private File secretsFile;
	private volatile State state = State.DISCONNECTED;
	private volatile String detail = "Not connected. Any request will connect automatically.";
	private volatile List<AccountNumberHash> accounts = List.of();
	//the library's Authenticator is a process-wide singleton bound to the first secrets file used
	private volatile boolean authenticatorInitialized;

	/** Returns the connected API, connecting first if necessary. Must not be called on the EDT. */
	synchronized SchwabAPI api() throws Exception {
		if (api == null) {
			connect();
		}
		return api;
	}

	private void connect() throws Exception {
		authenticatorInitialized = true;
		String source = secretsFile == null ? "~/.schwab/client_secrets.json" : secretsFile.getAbsolutePath();
		update(State.CONNECTING, "Connecting using " + source + " (a sign-in window may open)...");
		try {
			SchwabAPI connected = secretsFile == null ? new SchwabAPI() : new SchwabAPI(secretsFile);
			List<AccountNumberHash> accts;
			try {
				accts = connected.getAccountNumbers();
			} catch (Exception e) {
				accts = List.of();
			}
			api = connected;
			accounts = new ArrayList<>(accts);
			update(State.CONNECTED, "Connected. " + accts.size() + " linked account(s).");
		} catch (Exception e) {
			update(State.FAILED, "Connection failed: " + Errors.describe(e));
			throw e;
		}
	}

	/** Returns the connected API without connecting; null when not connected. */
	synchronized SchwabAPI current() {
		return api;
	}

	boolean canChangeSecretsFile() {
		return !authenticatorInitialized;
	}

	File secretsFile() {
		return secretsFile;
	}

	/**
	 * Drops the current connection (closing its streaming websocket, if any); the next request
	 * reconnects using the given secrets file (null = default).
	 */
	synchronized void reset(File secrets) {
		SchwabAPI old = this.api;
		if (old != null) {
			Thread closer = new Thread(old::disconnectStreaming, "schwab-stream-close");
			closer.setDaemon(true);
			closer.start();
		}
		this.api = null;
		this.secretsFile = secrets;
		this.accounts = List.of();
		update(State.DISCONNECTED, "Not connected. Using " + (secrets == null ? "default secrets" : secrets.getAbsolutePath()) + ".");
	}

	State state() {
		return state;
	}

	String detail() {
		return detail;
	}

	List<AccountNumberHash> accounts() {
		return accounts;
	}

	/** Listener is invoked on the EDT whenever the connection state changes. */
	void addListener(Runnable listener) {
		listeners.add(listener);
	}

	private void update(State newState, String newDetail) {
		this.state = newState;
		this.detail = newDetail;
		SwingUtilities.invokeLater(() -> listeners.forEach(Runnable::run));
	}
}
