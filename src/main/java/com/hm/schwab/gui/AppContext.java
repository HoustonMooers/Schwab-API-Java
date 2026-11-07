package com.hm.schwab.gui;

import java.awt.Component;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

import javax.swing.SwingWorker;

import com.hm.schwab.clientinterface.SchwabAPI;
import com.hm.schwab.clientinterface.streaming.Service;

/**
 * Shared services handed to every tab.
 */
final class AppContext {
	@FunctionalInterface
	interface ApiCall<T> {
		T call(SchwabAPI api) throws Exception;
	}

	/** Cross-tab navigation, implemented by the main window. */
	interface Navigator {
		void showQuotes(String symbols);
		void showChart(String symbol);
		void showOptionChain(String symbol);
		void showStreaming(Service service, String keys);
	}

	final ApiSession session;
	final HttpTrafficLog traffic;
	final StatusBar status;
	private Navigator navigator;
	private Component root;

	AppContext(ApiSession session, HttpTrafficLog traffic, StatusBar status) {
		this.session = session;
		this.traffic = traffic;
		this.status = status;
	}

	void setNavigator(Navigator navigator) {
		this.navigator = navigator;
	}

	Navigator nav() {
		return navigator;
	}

	void setRoot(Component root) {
		this.root = root;
	}

	Component root() {
		return root;
	}

	/**
	 * Runs an API call on a background thread. When it finishes, the inspector (if any) is given the
	 * result, the HTTP exchanges the call produced, and any error; then {@code onSuccess} runs on the EDT.
	 * Errors are shown in the inspector, or in a dialog when there is no inspector.
	 */
	<T> void run(String description, ApiCall<T> call, Consumer<T> onSuccess, ResponseInspector inspector) {
		run(description, call, onSuccess, inspector, null);
	}

	<T> void run(String description, ApiCall<T> call, Consumer<T> onSuccess, ResponseInspector inspector, Runnable always) {
		status.begin(description);
		if (inspector != null) {
			inspector.showLoading(description);
		}
		new SwingWorker<T, Void>() {
			private List<HttpTrafficLog.Exchange> exchanges = List.of();

			@Override
			protected T doInBackground() throws Exception {
				long startSeq = traffic.lastSeq();
				long threadId = Thread.currentThread().getId();
				try {
					return call.call(session.api());
				} finally {
					exchanges = traffic.since(startSeq, threadId);
				}
			}

			@Override
			protected void done() {
				status.end();
				T result = null;
				Throwable error = null;
				try {
					result = get();
				} catch (ExecutionException e) {
					error = Errors.unwrap(e);
				} catch (InterruptedException | CancellationException e) {
					error = e;
				}
				try {
					if (inspector != null) {
						inspector.show(description, result, exchanges, error);
					}
					if (error == null) {
						status.message(description + " \u2014 done");
						if (onSuccess != null) {
							onSuccess.accept(result);
						}
					} else {
						status.error(description + " failed: " + Errors.describe(error));
						if (inspector == null) {
							Errors.showDialog(root, description + " failed", error);
						}
					}
				} catch (RuntimeException e) {
					status.error("Failed to display " + description + ": " + Errors.describe(e));
					Errors.showDialog(root, "Failed to display " + description, e);
				} finally {
					if (always != null) {
						always.run();
					}
				}
			}
		}.execute();
	}

	/** Reports invalid user input without making a request. */
	void inputError(String message) {
		status.error(message);
		javax.swing.JOptionPane.showMessageDialog(root, message, "Invalid input", javax.swing.JOptionPane.WARNING_MESSAGE);
	}
}
