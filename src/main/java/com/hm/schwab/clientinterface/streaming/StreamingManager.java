package com.hm.schwab.clientinterface.streaming;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hm.schwab.clientinterface.streaming.listeners.AccountActivityListener;
import com.hm.schwab.clientinterface.streaming.listeners.ChartEquityListener;
import com.hm.schwab.clientinterface.streaming.listeners.ChartFuturesListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneEquitiesListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneForexListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneFuturesListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneFuturesOptionsListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneOptionsListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelTwoListener;
import com.hm.schwab.clientinterface.streaming.listeners.RawStreamListener;
import com.hm.schwab.clientinterface.streaming.listeners.ScreenerListener;
import com.hm.schwab.clientinterface.streaming.listeners.StreamListener;
import com.hm.schwab.clientinterface.streaming.requests.StreamingRequest;
import com.hm.schwab.clientinterface.streaming.responses.AccountActivityResponse;
import com.hm.schwab.clientinterface.streaming.responses.ChartEquityResponse;
import com.hm.schwab.clientinterface.streaming.responses.ChartFuturesResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneEquitiesResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneForexResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneFuturesOptionsResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneFuturesResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneOptionsResponse;
import com.hm.schwab.clientinterface.streaming.responses.ScreenerResponse;
import com.hm.schwab.clientinterface.streaming.responses.level2.LevelTwoResponse;
import com.hm.schwab.clientinterface.streaming.requests.Command;
import com.hm.schwab.datastructs.schwab.StreamerInfo;
import com.hm.schwab.datastructs.schwab.UserPreference;
import com.hm.schwab.oauth.Authenticator;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Owns one Schwab streamer websocket: login, subscriptions, and routing of data to listeners.
 * <p>
 * If the connection drops after a successful login, the manager reconnects with backoff and re-sends the
 * current subscriptions; listeners stay registered and are told about the drop through
 * {@link StreamListener#onError(Exception)}. Requests submitted while reconnecting are recorded and sent
 * with the replay. Reconnection stops after {@link #disconnect()}, when Schwab explicitly stops the stream,
 * or after repeated failures; {@link #isClosed()} then returns true.
 */
public class StreamingManager {
	private static final int CONNECT_TIMEOUT_SECONDS = 15;
	private static final int LOGIN_TIMEOUT_SECONDS = 10;
	private static final int MAX_RECONNECT_ATTEMPTS = 8;
	private static final long MAX_RECONNECT_DELAY_SECONDS = 60;
	private static final int HEARTBEAT_INTERVAL = 30; // seconds

	// Schwab streamer response codes
	private static final int CODE_SUCCESS = 0;
	private static final int CODE_CLOSE_CONNECTION = 12;
	private static final int CODE_STOP_STREAMING = 30;
	private static final Set<Integer> SUCCESS_CODES = Set.of(CODE_SUCCESS, 26, 27, 28, 29);

	private static final List<StreamTrafficListener> trafficListeners = new CopyOnWriteArrayList<>();

	private final Authenticator authenticator;
	private final UserPreference userPreference;
	private final ObjectMapper objectMapper = new ObjectMapper();
	private final AtomicInteger requestid = new AtomicInteger();
	// Populated for every service in the constructor and never structurally modified afterwards
	private final Map<Service, List<StreamListener>> listeners = new EnumMap<>(Service.class);
	// Guarded by this; replayed after a reconnect
	private final Map<Service, Subscription> subscriptions = new EnumMap<>(Service.class);
	private final ScheduledExecutorService scheduler;
	// Orders the loggedIn/reconnecting transitions between the socket thread (close) and the connecting thread
	private final Object stateLock = new Object();

	private volatile WebSocketClient webSocketClient;
	private volatile boolean loggedIn;
	private volatile boolean reconnecting;
	private volatile boolean closed;
	private volatile boolean serverStopped;
	private volatile int loginRequestId = -1;
	private volatile CountDownLatch loginLatch;
	private volatile Exception loginException;
	private volatile Exception lastSocketError;

	private static final class Subscription {
		final Set<String> keys = new LinkedHashSet<>();
		String fields;
	}

	/** Registers an observer of raw websocket traffic for all streaming connections. */
	public static void addTrafficListener(StreamTrafficListener listener) {
		trafficListeners.add(listener);
	}

	public static void removeTrafficListener(StreamTrafficListener listener) {
		trafficListeners.remove(listener);
	}

	private static void notifyTraffic(boolean outgoing, String message) {
		for (StreamTrafficListener l : trafficListeners) {
			try {
				l.onMessage(outgoing, message);
			} catch (RuntimeException e) {
				e.printStackTrace();
			}
		}
	}

	private static void notifyClosed(int code, String reason, boolean remote) {
		for (StreamTrafficListener l : trafficListeners) {
			try {
				l.onClosed(code, reason, remote);
			} catch (RuntimeException e) {
				e.printStackTrace();
			}
		}
	}

	private void send(String message) {
		WebSocketClient client = webSocketClient;
		if (client == null || !client.isOpen()) {
			throw new IllegalStateException("The streaming connection is not open");
		}
		notifyTraffic(true, message);
		client.send(message);
	}

	public StreamingManager(Authenticator authenticator, UserPreference userPreference) throws Exception {
		this.authenticator = authenticator;
		this.userPreference = userPreference;
		for (Service service : Service.values()) {
			listeners.put(service, new CopyOnWriteArrayList<>());
		}
		this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "schwab-streaming-reconnect");
			t.setDaemon(true);
			return t;
		});
		try {
			connectAndLogin();
		} catch (Exception e) {
			closed = true;
			scheduler.shutdownNow();
			throw e;
		}
	}

	private StreamerInfo streamerInfo() {
		if (userPreference == null || userPreference.streamerInfo == null || userPreference.streamerInfo.isEmpty()) {
			throw new IllegalStateException("User preferences contain no streamer info");
		}
		return userPreference.streamerInfo.get(0);
	}

	private void connectAndLogin() throws Exception {
		StreamerInfo streamerInfo = streamerInfo();
		URI uri = new URI(streamerInfo.streamerSocketUrl);
		loggedIn = false;
		lastSocketError = null;
		loginException = null;
		loginLatch = new CountDownLatch(1);
		WebSocketClient client = createClient(uri);
		webSocketClient = client;
		try {
			if (!client.connectBlocking(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				throw new StreamingException("Could not connect to the Schwab streamer at " + uri, -1, lastSocketError);
			}
			login(streamerInfo);
			waitForLogin();
			synchronized (stateLock) {
				// A close that raced the login reply has already run handleClose, which ignored it as not logged in
				if (!client.isOpen()) {
					throw new StreamingException("Streaming connection closed during login", -1, lastSocketError);
				}
				loggedIn = true;
			}
		} catch (Exception e) {
			// Don't leak the socket (and its non-daemon threads) when connect or login fails
			client.close();
			throw e;
		}
	}

	private WebSocketClient createClient(URI uri) {
		return new WebSocketClient(uri) {
			@Override
			public void onOpen(ServerHandshake handshake) {
				System.out.println("WebSocket connected");
			}

			@Override
			public void onMessage(String message) {
				if (this == webSocketClient) {
					handleMessage(message);
				}
			}

			@Override
			public void onClose(int code, String reason, boolean remote) {
				if (this == webSocketClient) {
					handleClose(code, reason, remote);
				}
			}

			@Override
			public void onError(Exception ex) {
				if (this == webSocketClient) {
					lastSocketError = ex;
				}
				System.out.println(ex.toString());
			}
		};
	}

	private void handleMessage(String message) {
		notifyTraffic(false, message);
		Map<String, Object> root;
		try {
			root = objectMapper.readValue(message, Map.class);
		} catch (Exception e) {
			System.err.println("Unparseable streaming message: " + e.getMessage());
			return;
		}
		for (Map<String, Object> response : maps(root.get("response"))) {
			handleResponse(response);
		}
		for (Map<String, Object> notify : maps(root.get("notify"))) {
			handleNotify(notify);
		}
		for (Map<String, Object> datapoint : maps(root.get("data"))) {
			handleData(datapoint);
		}
	}

	private void handleResponse(Map<String, Object> response) {
		String command = String.valueOf(response.get("command"));
		Map<String, Object> content = map(response.get("content"));
		if (!(content.get("code") instanceof Number number)) {
			return;
		}
		int code = number.intValue();
		String msg = String.valueOf(content.get("msg"));

		if ("LOGIN".equals(command) && parseId(response.get("requestid")) == loginRequestId) {
			if (code != CODE_SUCCESS) {
				loginException = new StreamingException("Login failed: " + msg, code);
			}
			loginLatch.countDown();
			return;
		}
		if (code == CODE_CLOSE_CONNECTION || code == CODE_STOP_STREAMING) {
			serverStopped = true;
			notifyAllListeners(new StreamingException("Schwab stopped the stream: " + msg, code));
			return;
		}
		if (!SUCCESS_CODES.contains(code)) {
			Object service = response.get("service");
			StreamingException error = new StreamingException(service + " " + command + " failed: " + msg, code);
			Service svc = toService(service);
			if (svc != null) {
				notifyListeners(listeners.get(svc), error);
			} else {
				System.err.println(error.getMessage());
			}
		}
	}

	private void handleNotify(Map<String, Object> notify) {
		Map<String, Object> content = map(notify.get("content"));
		if (content.get("code") instanceof Number number) {
			int code = number.intValue();
			if (code == CODE_CLOSE_CONNECTION || code == CODE_STOP_STREAMING) {
				serverStopped = true;
				notifyAllListeners(new StreamingException("Schwab stopped the stream: " + content.get("msg"), code));
			}
		}
	}

	private void handleData(Map<String, Object> datapoint) {
		Service service = toService(datapoint.get("service"));
		if (service == null) {
			System.err.println("Unknown streaming service: " + datapoint.get("service"));
			return;
		}
		long timestamp = datapoint.get("timestamp") instanceof Number n ? n.longValue() : System.currentTimeMillis();
		List<StreamListener> targets = listeners.get(service);
		for (Map<String, Object> item : maps(datapoint.get("content"))) {
			deliver(service, targets, item, timestamp);
		}
	}

	// One failing listener or malformed item must not stop delivery to the others
	private static void deliver(Service service, List<StreamListener> targets, Map<String, Object> item, long timestamp) {
		Object response = null;
		RuntimeException parseError = null;
		for (StreamListener listener : targets) {
			try {
				if (listener instanceof RawStreamListener raw) {
					raw.onData(item);
					continue;
				}
				if (response == null && parseError == null) {
					try {
						response = createResponse(service, item, timestamp);
					} catch (RuntimeException e) {
						parseError = e;
					}
				}
				if (parseError != null) {
					safeOnError(listener, parseError);
				} else {
					dispatch(service, listener, response);
				}
			} catch (RuntimeException e) {
				safeOnError(listener, e);
			}
		}
	}

	private static Object createResponse(Service service, Map<String, Object> item, long timestamp) {
		return switch (service) {
			case LEVELONE_EQUITIES -> new LevelOneEquitiesResponse(item, timestamp);
			case LEVELONE_OPTIONS -> new LevelOneOptionsResponse(item, timestamp);
			case LEVELONE_FUTURES -> new LevelOneFuturesResponse(item, timestamp);
			case LEVELONE_FUTURES_OPTIONS -> new LevelOneFuturesOptionsResponse(item, timestamp);
			case LEVELONE_FOREX -> new LevelOneForexResponse(item, timestamp);
			case NYSE_BOOK, NASDAQ_BOOK, OPTIONS_BOOK -> new LevelTwoResponse(item, timestamp);
			case CHART_EQUITY -> new ChartEquityResponse(item, timestamp);
			case CHART_FUTURES -> new ChartFuturesResponse(item, timestamp);
			case SCREENER_EQUITY, SCREENER_OPTION -> new ScreenerResponse(item, timestamp);
			case ACCT_ACTIVITY -> new AccountActivityResponse(item, timestamp);
		};
	}

	private static void dispatch(Service service, StreamListener listener, Object response) {
		switch (service) {
			case LEVELONE_EQUITIES -> ((LevelOneEquitiesListener) listener).onData((LevelOneEquitiesResponse) response);
			case LEVELONE_OPTIONS -> ((LevelOneOptionsListener) listener).onData((LevelOneOptionsResponse) response);
			case LEVELONE_FUTURES -> ((LevelOneFuturesListener) listener).onData((LevelOneFuturesResponse) response);
			case LEVELONE_FUTURES_OPTIONS -> ((LevelOneFuturesOptionsListener) listener).onData((LevelOneFuturesOptionsResponse) response);
			case LEVELONE_FOREX -> ((LevelOneForexListener) listener).onData((LevelOneForexResponse) response);
			case NYSE_BOOK, NASDAQ_BOOK, OPTIONS_BOOK -> ((LevelTwoListener) listener).onData((LevelTwoResponse) response);
			case CHART_EQUITY -> ((ChartEquityListener) listener).onData((ChartEquityResponse) response);
			case CHART_FUTURES -> ((ChartFuturesListener) listener).onData((ChartFuturesResponse) response);
			case SCREENER_EQUITY, SCREENER_OPTION -> ((ScreenerListener) listener).onData((ScreenerResponse) response);
			case ACCT_ACTIVITY -> ((AccountActivityListener) listener).onData((AccountActivityResponse) response);
		}
	}

	private static Class<? extends StreamListener> listenerType(Service service) {
		return switch (service) {
			case LEVELONE_EQUITIES -> LevelOneEquitiesListener.class;
			case LEVELONE_OPTIONS -> LevelOneOptionsListener.class;
			case LEVELONE_FUTURES -> LevelOneFuturesListener.class;
			case LEVELONE_FUTURES_OPTIONS -> LevelOneFuturesOptionsListener.class;
			case LEVELONE_FOREX -> LevelOneForexListener.class;
			case NYSE_BOOK, NASDAQ_BOOK, OPTIONS_BOOK -> LevelTwoListener.class;
			case CHART_EQUITY -> ChartEquityListener.class;
			case CHART_FUTURES -> ChartFuturesListener.class;
			case SCREENER_EQUITY, SCREENER_OPTION -> ScreenerListener.class;
			case ACCT_ACTIVITY -> AccountActivityListener.class;
		};
	}

	private static void safeOnError(StreamListener listener, Exception e) {
		try {
			listener.onError(e);
		} catch (RuntimeException ex) {
			ex.printStackTrace();
		}
	}

	private static void notifyListeners(List<StreamListener> targets, Exception e) {
		for (StreamListener listener : targets) {
			safeOnError(listener, e);
		}
	}

	private void notifyAllListeners(Exception e) {
		Set<StreamListener> notified = Collections.newSetFromMap(new IdentityHashMap<>());
		for (List<StreamListener> targets : listeners.values()) {
			for (StreamListener listener : targets) {
				if (notified.add(listener)) {
					safeOnError(listener, e);
				}
			}
		}
	}

	private void handleClose(int code, String reason, boolean remote) {
		System.out.println("WebSocket closed: " + reason);
		notifyClosed(code, reason, remote);
		CountDownLatch latch = loginLatch;
		if (latch != null && latch.getCount() > 0) {
			// Without this, waitForLogin would treat a close during login as success
			loginException = new StreamingException("Streaming connection closed before login completed: " + describe(code, reason), code, lastSocketError);
			latch.countDown();
		}
		boolean wasLoggedIn;
		boolean reconnect;
		synchronized (stateLock) {
			wasLoggedIn = loggedIn;
			reconnect = wasLoggedIn && !closed && !serverStopped && !reconnecting;
			if (reconnect) {
				// Set before clearing loggedIn so submitStreamingRequest never sees the connection as dead
				reconnecting = true;
			}
			loggedIn = false;
		}
		if (!wasLoggedIn || closed) {
			return; // login failures are reported by connectAndLogin; disconnect() is intentional
		}
		if (serverStopped) {
			closed = true;
			notifyAllListeners(new StreamingException("Schwab closed the streaming connection: " + describe(code, reason), code));
			return;
		}
		if (reconnect) {
			notifyAllListeners(new StreamingException("Streaming connection lost (" + describe(code, reason) + "); reconnecting", code, lastSocketError));
			scheduleReconnect(1);
		}
	}

	private static String describe(int code, String reason) {
		return (reason == null || reason.isBlank()) ? "code " + code : reason + " (code " + code + ")";
	}

	private void scheduleReconnect(int attempt) {
		long delay = Math.min(MAX_RECONNECT_DELAY_SECONDS, 1L << Math.min(attempt - 1, 6));
		try {
			scheduler.schedule(() -> reconnect(attempt), delay, TimeUnit.SECONDS);
		} catch (RejectedExecutionException e) {
			reconnecting = false; // disconnect() shut the scheduler down
		}
	}

	private void reconnect(int attempt) {
		if (closed) {
			reconnecting = false;
			return;
		}
		try {
			connectAndLogin();
			replaySubscriptions();
			boolean dropped;
			synchronized (stateLock) {
				// If the new socket already dropped, handleClose saw reconnecting=true and left the retry to us
				dropped = !loggedIn;
				if (!dropped) {
					reconnecting = false;
				}
			}
			if (dropped) {
				throw new StreamingException("Streaming connection dropped while resubscribing");
			}
			if (closed) {
				webSocketClient.close();
			}
		} catch (InterruptedException e) {
			reconnecting = false;
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			if (closed) {
				reconnecting = false;
			} else if (attempt >= MAX_RECONNECT_ATTEMPTS || serverStopped) {
				closed = true;
				reconnecting = false;
				notifyAllListeners(new StreamingException("Could not reconnect to the Schwab streamer after " + attempt + " attempts", -1, e));
			} else {
				scheduleReconnect(attempt + 1);
			}
		}
	}

	private synchronized void replaySubscriptions() throws JsonProcessingException {
		StreamerInfo streamerInfo = streamerInfo();
		for (Map.Entry<Service, Subscription> entry : subscriptions.entrySet()) {
			Subscription sub = entry.getValue();
			String keys = sub.keys.isEmpty() ? null : String.join(",", sub.keys);
			send(StreamingRequest.GetStreamingRequest(entry.getKey(), requestid.getAndIncrement(), streamerInfo, Command.SUBS, keys, sub.fields, objectMapper));
		}
	}

	private void login(StreamerInfo streamerInfo) throws Exception {
		int id = requestid.getAndIncrement();
		loginRequestId = id;

		Map<String, Object> parammap = new HashMap<>();
		parammap.put("service", "ADMIN");
		parammap.put("requestid", Integer.toString(id));
		parammap.put("command", "LOGIN");
		parammap.put("SchwabClientCustomerId", streamerInfo.schwabClientCustomerId);
		parammap.put("SchwabClientCorrelId", streamerInfo.schwabClientCorrelId);
		Map<String, Object> innerparammap = new HashMap<String, Object>();
		innerparammap.put("Authorization", authenticator.getActiveToken());
		innerparammap.put("SchwabClientChannel", streamerInfo.schwabClientChannel);
		innerparammap.put("SchwabClientFunctionId", streamerInfo.schwabClientFunctionId);
		parammap.put("parameters", innerparammap);

		Map<String, List<Map<String, Object>>> requestRoot = new HashMap<>();
		List<Map<String, Object>> requestlist = new ArrayList<>();
		requestlist.add(parammap);
		requestRoot.put("requests", requestlist);
		String jsonRequest = objectMapper.writeValueAsString(requestRoot);
		send(jsonRequest);
	}

	private void waitForLogin() throws Exception {
		if (!loginLatch.await(LOGIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
			throw new StreamingException("Streaming login timed out");
		}
		Exception e = loginException;
		if (e != null) {
			throw e;
		}
		//startHeartbeat(); // Start heartbeat after successful login
	}

	private void startHeartbeat() {
		scheduler.scheduleAtFixedRate(() -> {
			if (isConnected()) {
				sendHeartbeat();
			}
		}, HEARTBEAT_INTERVAL, HEARTBEAT_INTERVAL, TimeUnit.SECONDS);
	}

	private void sendHeartbeat() {
		try {
			Map<String, Object> heartbeatRequest = new HashMap<>();
			heartbeatRequest.put("service", "ADMIN");
			heartbeatRequest.put("requestid", Integer.toString(requestid.getAndIncrement()));
			heartbeatRequest.put("command", "QOS");
			heartbeatRequest.put("SchwabClientCustomerId", streamerInfo().schwabClientCustomerId);
			heartbeatRequest.put("SchwabClientCorrelId", streamerInfo().schwabClientCorrelId);

			Map<String, Object> parameters = new HashMap<>();
			parameters.put("qoslevel", "0"); // Basic quality of service
			heartbeatRequest.put("parameters", parameters);

			Map<String, List<Map<String, Object>>> requestRoot = new HashMap<>();
			List<Map<String, Object>> requestList = new ArrayList<>();
			requestList.add(heartbeatRequest);
			requestRoot.put("requests", requestList);

			String jsonRequest = objectMapper.writeValueAsString(requestRoot);
			send(jsonRequest);

			System.out.println("Heartbeat sent");
		} catch (Exception e) {
			System.err.println("Failed to send heartbeat: " + e.getMessage());
		}
	}

	/**
	 * Sends a streaming command. For SUBS/ADD the listener is registered (before sending, so the initial
	 * full snapshot is not missed). UNSUBS removes only the given keys; the service's listeners are dropped
	 * once no keys remain. An UNSUBS with no keys unsubscribes every key of the service.
	 *
	 * @throws IllegalStateException if the connection is closed and not reconnecting
	 */
	public void submitStreamingRequest(StreamListener listener, Service service, Command command, String keys, String fields) throws JsonProcessingException {
		Objects.requireNonNull(service, "service");
		Objects.requireNonNull(command, "command");
		boolean subscribing = command == Command.SUBS || command == Command.ADD;
		if (subscribing && listener != null && !(listener instanceof RawStreamListener) && !listenerType(service).isInstance(listener)) {
			throw new IllegalArgumentException(service + " requires a " + listenerType(service).getSimpleName());
		}
		synchronized (this) {
			if (closed) {
				throw new IllegalStateException("This streaming session is closed");
			}
			boolean registered = subscribing && listener != null && addStreamListener(service, listener);
			try {
				if (loggedIn) {
					send(StreamingRequest.GetStreamingRequest(service, requestid.getAndIncrement(), streamerInfo(), command, keys, fields, objectMapper));
				} else if (!reconnecting) {
					throw new IllegalStateException("The streaming connection is not open");
				}
			} catch (JsonProcessingException | RuntimeException e) {
				if (registered) {
					listeners.get(service).remove(listener);
				}
				throw e;
			}
			track(service, command, keys, fields);
		}
	}

	/** Stops delivering data for the service to the listener without changing the subscription. */
	public void removeStreamListener(Service service, StreamListener listener) {
		listeners.get(service).removeIf(cur -> cur == listener);
	}

	private boolean addStreamListener(Service service, StreamListener listener) {
		List<StreamListener> targets = listeners.get(service);
		for (StreamListener cur : targets) {
			if (cur == listener) {
				return false;
			}
		}
		targets.add(listener);
		return true;
	}

	// Caller holds the lock
	private void track(Service service, Command command, String keys, String fields) {
		Set<String> keyset = splitKeys(keys);
		Subscription sub = subscriptions.get(service);
		switch (command) {
			case SUBS -> {
				sub = new Subscription();
				sub.keys.addAll(keyset);
				sub.fields = fields;
				subscriptions.put(service, sub);
			}
			case ADD -> {
				if (sub == null) {
					sub = new Subscription();
					subscriptions.put(service, sub);
				}
				sub.keys.addAll(keyset);
				if (fields != null && !fields.isBlank()) {
					sub.fields = fields;
				}
			}
			case VIEW -> {
				if (sub != null && fields != null && !fields.isBlank()) {
					sub.fields = fields;
				}
			}
			case UNSUBS -> {
				if (sub != null) {
					if (keyset.isEmpty()) {
						sub.keys.clear();
					} else {
						sub.keys.removeAll(keyset);
					}
				}
				if (sub == null || sub.keys.isEmpty()) {
					subscriptions.remove(service);
					listeners.get(service).clear();
				}
			}
		}
	}

	private static Set<String> splitKeys(String keys) {
		Set<String> result = new LinkedHashSet<>();
		if (keys != null) {
			for (String key : keys.split(",")) {
				String trimmed = key.trim();
				if (!trimmed.isEmpty()) {
					result.add(trimmed);
				}
			}
		}
		return result;
	}

	private static Service toService(Object name) {
		if (name == null) {
			return null;
		}
		try {
			return Service.valueOf(name.toString());
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static int parseId(Object id) {
		if (id instanceof Number n) {
			return n.intValue();
		}
		try {
			return id == null ? Integer.MIN_VALUE : Integer.parseInt(id.toString().trim());
		} catch (NumberFormatException e) {
			return Integer.MIN_VALUE;
		}
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> map(Object value) {
		return value instanceof Map ? (Map<String, Object>) value : Map.of();
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> maps(Object value) {
		if (!(value instanceof List<?> list)) {
			return List.of();
		}
		List<Map<String, Object>> result = new ArrayList<>(list.size());
		for (Object item : list) {
			if (item instanceof Map) {
				result.add((Map<String, Object>) item);
			}
		}
		return result;
	}

	/** True when logged in and the websocket is open (false while reconnecting). */
	public boolean isConnected() {
		WebSocketClient client = webSocketClient;
		return loggedIn && client != null && client.isOpen();
	}

	/** True when this manager will not deliver data again; open a new one to resume streaming. */
	public boolean isClosed() {
		return closed || (!loggedIn && !reconnecting);
	}

	public void disconnect() {
		closed = true;
		reconnecting = false;
		scheduler.shutdownNow();
		WebSocketClient client = webSocketClient;
		if (client != null) {
			client.close();
		}
	}
}
