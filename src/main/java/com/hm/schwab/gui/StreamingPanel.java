package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.Timer;

import com.fasterxml.jackson.databind.JsonNode;
import com.hm.schwab.clientinterface.SchwabAPI;
import com.hm.schwab.clientinterface.streaming.Service;
import com.hm.schwab.clientinterface.streaming.StreamTrafficListener;
import com.hm.schwab.clientinterface.streaming.StreamingManager;
import com.hm.schwab.clientinterface.streaming.listeners.AccountActivityListener;
import com.hm.schwab.clientinterface.streaming.listeners.ChartEquityListener;
import com.hm.schwab.clientinterface.streaming.listeners.ChartFuturesListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneEquitiesListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneForexListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneFuturesListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneFuturesOptionsListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelOneOptionsListener;
import com.hm.schwab.clientinterface.streaming.listeners.LevelTwoListener;
import com.hm.schwab.clientinterface.streaming.listeners.ScreenerListener;
import com.hm.schwab.clientinterface.streaming.requests.Command;
import com.hm.schwab.clientinterface.streaming.responses.AccountActivityResponse;
import com.hm.schwab.clientinterface.streaming.responses.ChartEquityResponse;
import com.hm.schwab.clientinterface.streaming.responses.ChartFuturesResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneEquitiesResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneForexResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneFuturesOptionsResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneFuturesResponse;
import com.hm.schwab.clientinterface.streaming.responses.LevelOneOptionsResponse;
import com.hm.schwab.clientinterface.streaming.responses.Response;
import com.hm.schwab.clientinterface.streaming.responses.ScreenerResponse;
import com.hm.schwab.clientinterface.streaming.responses.level2.LevelTwoResponse;
import com.hm.schwab.gui.ObjectTableModel.Style;

/**
 * Websocket streaming console. Sends SUBS/ADD/UNSUBS/VIEW requests through the library, shows the latest
 * merged field values per (service, key) decoded from the raw messages, the object the library's listener
 * produced, and a log of every websocket message in both directions.
 */
final class StreamingPanel extends JPanel implements StreamTrafficListener {
	private static final int MAX_LOG = 2000;
	private static final Pattern AUTHORIZATION = Pattern.compile("(\"Authorization\"\\s*:\\s*\")[^\"]*(\")");
	private static final Color REQUEST_BG = new Color(232, 240, 255);
	private static final Color ERROR_BG = new Color(255, 225, 225);
	private static final Color HEARTBEAT_FG_BG = new Color(245, 245, 245);

	record Msg(long time, boolean outgoing, String text, JsonNode node, String type, String service, String summary) { }

	record FieldRow(String id, String name, String value) { }

	private record Parsed(String service, String key, Object value) { }

	private record Closed(int code, String reason, boolean remote) { }

	private record ListenerError(Service service, Exception error) { }

	private record SendResult(SchwabAPI api, Set<String> keys, String fields) { }

	static final class Snapshot {
		final String service;
		final String key;
		int updates;
		long lastUpdate;
		final Map<String, JsonNode> fields = new TreeMap<>(Comparator.<String>comparingInt(StreamFields::toInt).thenComparing(Comparator.naturalOrder()));
		Object parsed;

		Snapshot(String service, String key) {
			this.service = service;
			this.key = key;
		}

		Service serviceEnum() {
			try {
				return Service.valueOf(service);
			} catch (IllegalArgumentException e) {
				return null;
			}
		}

		String summary() {
			StringBuilder sb = new StringBuilder();
			int n = 0;
			for (Map.Entry<String, JsonNode> e : fields.entrySet()) {
				if (n++ == 6) {
					sb.append(" \u2026");
					break;
				}
				String name = StreamFields.name(serviceEnum(), e.getKey());
				sb.append(name == null ? e.getKey() : name).append('=').append(Errors.abbreviate(display(e.getValue()), 24)).append("  ");
			}
			return sb.toString();
		}
	}

	/** One instance per service; the library dedupes listeners by identity. */
	private final class Listener implements LevelOneEquitiesListener, LevelOneOptionsListener, LevelOneFuturesListener,
			LevelOneFuturesOptionsListener, LevelOneForexListener, LevelTwoListener, ChartEquityListener, ChartFuturesListener,
			ScreenerListener, AccountActivityListener {
		private final Service service;

		Listener(Service service) {
			this.service = service;
		}

		@Override
		public void onError(Exception e) {
			events.add(new ListenerError(service, e));
		}

		@Override
		public void onData(LevelOneEquitiesResponse r) {
			parsed(r);
		}

		@Override
		public void onData(LevelOneOptionsResponse r) {
			parsed(r);
		}

		@Override
		public void onData(LevelOneFuturesResponse r) {
			parsed(r);
		}

		@Override
		public void onData(LevelOneFuturesOptionsResponse r) {
			parsed(r);
		}

		@Override
		public void onData(LevelOneForexResponse r) {
			parsed(r);
		}

		@Override
		public void onData(LevelTwoResponse r) {
			parsed(r);
		}

		@Override
		public void onData(ChartEquityResponse r) {
			parsed(r);
		}

		@Override
		public void onData(ChartFuturesResponse r) {
			parsed(r);
		}

		@Override
		public void onData(ScreenerResponse r) {
			parsed(r);
		}

		@Override
		public void onData(AccountActivityResponse r) {
			parsed(r);
		}

		private void parsed(Object r) {
			events.add(new Parsed(service.name(), keyOf(r), r));
		}
	}

	private final AppContext ctx;
	private final ConcurrentLinkedQueue<Object> events = new ConcurrentLinkedQueue<>();
	private final Map<Service, Listener> listeners = new EnumMap<>(Service.class);
	private final Map<Service, Set<String>> subscriptions = new EnumMap<>(Service.class);
	private final Map<Service, String> subscriptionFields = new EnumMap<>(Service.class);
	private SchwabAPI streamApi;

	private final JComboBox<Service> service = new JComboBox<>(Service.values());
	private final JComboBox<Command> command = new JComboBox<>(Command.values());
	private final JTextField keys = Forms.field(28, "keys, comma separated", null);
	private final JTextField fields = Forms.field(16, "all fields", "Field ids, comma separated. Blank = all known fields.");
	private final JLabel keyHint = Forms.hint(" ");
	private final JLabel subscriptionLabel = new JLabel("Active subscriptions: none");
	private final JLabel banner = new JLabel();
	private final JLabel counters = new JLabel(" ");

	private final Map<String, Snapshot> snapshotIndex = new HashMap<>();
	private final ObjectTableModel<Snapshot> snapshotModel = new ObjectTableModel<>();
	private final JTable snapshotTable;
	private final ObjectTableModel<FieldRow> fieldModel = new ObjectTableModel<>();
	private final JTable fieldTable;
	private final JsonTreeView parsedView = new JsonTreeView();
	private final ObjectTableModel<Msg> logModel = new ObjectTableModel<>();
	private final JTable logTable;
	private final JsonTreeView messageView = new JsonTreeView();
	private final JCheckBox pause = new JCheckBox("Pause log");
	private final JCheckBox hideHeartbeats = new JCheckBox("Hide heartbeats", true);
	private final JCheckBox autoscroll = new JCheckBox("Autoscroll", true);
	private Snapshot shownSnapshot;
	private long received;
	private long sent;

	StreamingPanel(AppContext ctx) {
		super(new BorderLayout());
		this.ctx = ctx;
		StreamingManager.addTrafficListener(this);

		service.addActionListener(e -> serviceChanged());
		keys.addActionListener(e -> sendFromForm());
		fields.addActionListener(e -> sendFromForm());
		JButton all = Forms.button("All", "Fill in every known field id for the service", () -> fields.setText(StreamFields.allFields(selectedService())));
		JButton send = Forms.button("Send", "Submit the streaming request (Enter)", this::sendFromForm);
		JButton stop = Forms.button("Close websocket", "Disconnect the streaming session; the next Send opens a new one", this::closeWebsocket);
		banner.setOpaque(true);
		banner.setBackground(ERROR_BG);
		banner.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
		banner.setVisible(false);
		subscriptionLabel.setBorder(BorderFactory.createEmptyBorder(0, 8, 2, 8));

		JPanel form = Forms.stack(
				Forms.row("Service:", service, "Command:", command, "Keys:", keys, "Fields:", fields, all, send, stop),
				Forms.row(keyHint),
				subscriptionLabel,
				banner);

		snapshotModel.col("Service", Style.TEXT, s -> s.service)
				.col("Key", Style.TEXT, s -> s.key)
				.col("Updates", Style.INTEGER, s -> s.updates)
				.col("Last update", Style.TEXT, s -> s.lastUpdate == 0 ? "" : Formats.localTime(s.lastUpdate))
				.col("Parsed", Style.BOOL, s -> s.parsed != null, "Whether the library's listener produced an object for this key")
				.col("Latest values", Style.TEXT, Snapshot::summary);
		snapshotTable = Tables.create(snapshotModel);
		int[] snapshotWidths = {150, 90, 60, 90, 50, 420};
		for (int i = 0; i < snapshotWidths.length; i++) {
			snapshotTable.getColumnModel().getColumn(i).setPreferredWidth(snapshotWidths[i]);
		}
		snapshotTable.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				showSnapshot(snapshotModel.row(Tables.selectedModelRow(snapshotTable)));
			}
		});

		fieldModel.col("Field", Style.TEXT, FieldRow::id)
				.col("Name", Style.TEXT, FieldRow::name)
				.col("Value", Style.TEXT, FieldRow::value);
		fieldTable = Tables.create(fieldModel);
		fieldTable.getColumnModel().getColumn(2).setPreferredWidth(260);

		JPanel parsedPanel = new JPanel(new BorderLayout());
		parsedPanel.add(Forms.row(Forms.button("Refresh", "Show the most recent object delivered to the listener", () -> showParsed(shownSnapshot)),
				Forms.hint("Latest object the library's listener produced for the selected key.")), BorderLayout.NORTH);
		parsedPanel.add(parsedView, BorderLayout.CENTER);

		JTabbedPane detail = new JTabbedPane();
		detail.addTab("Fields", new JScrollPane(fieldTable));
		detail.addTab("Parsed model", parsedPanel);

		JPanel snapshotPanel = new JPanel(new BorderLayout());
		snapshotPanel.add(Forms.row(Forms.hint("Latest values per key, merged from raw data messages (Schwab only sends changed fields)."),
				Forms.button("Clear", "Forget all snapshots", this::clearSnapshots)), BorderLayout.NORTH);
		snapshotPanel.add(new JScrollPane(snapshotTable), BorderLayout.CENTER);
		JSplitPane top = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, snapshotPanel, detail);
		top.setResizeWeight(0.6);

		logModel.col("Time", Style.TEXT, m -> Formats.localTime(m.time()))
				.col("Dir", Style.TEXT, m -> m.outgoing() ? "\u2192 out" : "\u2190 in")
				.col("Type", Style.TEXT, Msg::type)
				.col("Service", Style.TEXT, Msg::service)
				.col("Summary", Style.TEXT, Msg::summary)
				.col("Size", Style.INTEGER, m -> m.text().length());
		logTable = Tables.create(logModel);
		int[] logWidths = {90, 55, 75, 150, 420, 55};
		for (int i = 0; i < logWidths.length; i++) {
			logTable.getColumnModel().getColumn(i).setPreferredWidth(logWidths[i]);
		}
		Tables.setRowBackground(logTable, row -> {
			Msg m = logModel.row(row);
			if (m == null) {
				return null;
			}
			return switch (m.type()) {
				case "error" -> ERROR_BG;
				case "request" -> REQUEST_BG;
				case "heartbeat" -> HEARTBEAT_FG_BG;
				default -> null;
			};
		});
		logTable.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				Msg m = logModel.row(Tables.selectedModelRow(logTable));
				if (m != null) {
					messageView.setBody(m.text(), (m.outgoing() ? "sent " : "received ") + m.type());
				}
			}
		});
		JPanel logPanel = new JPanel(new BorderLayout());
		logPanel.add(Forms.row(pause, hideHeartbeats, autoscroll, Forms.button("Clear", "Clear the message log", this::clearLog), counters),
				BorderLayout.NORTH);
		logPanel.add(new JScrollPane(logTable), BorderLayout.CENTER);
		JSplitPane bottom = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, logPanel, messageView);
		bottom.setResizeWeight(0.6);

		JSplitPane center = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, bottom);
		center.setResizeWeight(0.5);
		top.setPreferredSize(new Dimension(800, 300));
		add(form, BorderLayout.NORTH);
		add(center, BorderLayout.CENTER);

		parsedView.clear("Select a key above.");
		messageView.clear("Select a message in the log.");
		serviceChanged();
		ctx.session.addListener(() -> {
			if (ctx.session.state() == ApiSession.State.DISCONNECTED) {
				forgetSubscriptions();
				banner.setVisible(false);
			}
		});
		new Timer(200, e -> drain()).start();
	}

	/** Pre-fills the form and subscribes (or adds to an existing subscription). */
	void subscribe(Service svc, String keyList) {
		service.setSelectedItem(svc);
		keys.setText(keyList);
		fields.setText("");
		Command cmd = subscriptions.containsKey(svc) ? Command.ADD : Command.SUBS;
		command.setSelectedItem(cmd);
		send(svc, cmd, keyList, "");
	}

	// ---- StreamTrafficListener (websocket threads) ----

	@Override
	public void onMessage(boolean outgoing, String message) {
		events.add(classify(outgoing, message));
	}

	@Override
	public void onClosed(int code, String reason, boolean remote) {
		events.add(new Closed(code, reason, remote));
	}

	// ---- sending ----

	private Service selectedService() {
		return (Service) service.getSelectedItem();
	}

	private void serviceChanged() {
		Service svc = selectedService();
		String current = keys.getText().strip();
		boolean isDefault = current.isEmpty();
		for (Service s : Service.values()) {
			isDefault |= current.equals(StreamFields.defaultKeys(s));
		}
		if (isDefault) {
			keys.setText(StreamFields.defaultKeys(svc));
		}
		fields.setText("");
		fields.setToolTipText(StreamFields.tooltip(svc));
		keys.setToolTipText(StreamFields.keyHint(svc));
		keyHint.setText("Keys: " + StreamFields.keyHint(svc) + "   \u2022   Hover over Fields for field ids.");
	}

	private void sendFromForm() {
		send(selectedService(), (Command) command.getSelectedItem(), keys.getText(), fields.getText());
	}

	private void send(Service svc, Command cmd, String keyText, String fieldText) {
		Set<String> requested = splitKeys(keyText);
		String fieldList = fieldText.replace(" ", "");
		if (fieldList.isEmpty() && cmd != Command.UNSUBS) {
			fieldList = StreamFields.allFields(svc);
		}
		if (requested.isEmpty() && (cmd == Command.SUBS || cmd == Command.ADD)) {
			ctx.inputError("Enter at least one key. " + StreamFields.keyHint(svc));
			return;
		}
		if (cmd == Command.VIEW && fieldList.isEmpty()) {
			ctx.inputError("VIEW changes the fields of an existing subscription; enter field ids.");
			return;
		}
		Set<String> current = new LinkedHashSet<>(subscriptions.getOrDefault(svc, Set.of()));
		SchwabAPI known = streamApi;
		Listener listener = listeners.computeIfAbsent(svc, Listener::new);
		String fieldsToSend = fieldList.isEmpty() ? null : fieldList;
		ctx.run("Stream " + cmd + " " + svc, api -> {
			//a closed session is replaced by the library on the next request; a reconnecting one keeps its subscriptions
			boolean fresh = api != known || !api.isStreamingActive();
			Set<String> base = fresh ? new LinkedHashSet<>() : current;
			Set<String> result = new LinkedHashSet<>(base);
			switch (cmd) {
				case SUBS -> {
					api.submitStreamingRequest(listener, svc, Command.SUBS, String.join(",", requested), fieldsToSend);
					result = requested;
				}
				case ADD -> {
					api.submitStreamingRequest(listener, svc, Command.ADD, String.join(",", requested), fieldsToSend);
					result.addAll(requested);
				}
				case VIEW -> api.submitStreamingRequest(listener, svc, Command.VIEW, String.join(",", requested), fieldsToSend);
				case UNSUBS -> {
					Set<String> remove = requested.isEmpty() ? base : requested;
					if (remove.isEmpty()) {
						throw new IllegalArgumentException("Nothing to unsubscribe: no keys entered and no active " + svc + " subscription.");
					}
					api.submitStreamingRequest(listener, svc, Command.UNSUBS, String.join(",", remove), null);
					result.removeAll(remove);
				}
			}
			return new SendResult(api, result, fieldsToSend);
		}, (SendResult r) -> {
			if (r.api() != streamApi) {
				forgetSubscriptions();
			}
			streamApi = r.api();
			banner.setVisible(false);
			if (r.keys().isEmpty()) {
				subscriptions.remove(svc);
				subscriptionFields.remove(svc);
			} else {
				subscriptions.put(svc, r.keys());
				if (r.fields() != null && cmd != Command.UNSUBS) {
					subscriptionFields.put(svc, r.fields());
				}
			}
			updateSubscriptionLabel();
			ctx.status.message("Sent " + cmd + " " + svc + ". Watch the message log for Schwab's response.");
		}, null);
	}

	private void closeWebsocket() {
		SchwabAPI api = ctx.session.current();
		if (api == null) {
			ctx.status.message("No streaming session is open.");
			return;
		}
		ctx.status.begin("Closing websocket");
		new javax.swing.SwingWorker<Void, Void>() {
			@Override
			protected Void doInBackground() {
				api.disconnectStreaming();
				return null;
			}

			@Override
			protected void done() {
				ctx.status.end();
				forgetSubscriptions();
				ctx.status.message("Websocket closed. The next Send opens a new streaming session.");
			}
		}.execute();
	}

	private void forgetSubscriptions() {
		subscriptions.clear();
		subscriptionFields.clear();
		streamApi = null;
		updateSubscriptionLabel();
	}

	private void updateSubscriptionLabel() {
		if (subscriptions.isEmpty()) {
			subscriptionLabel.setText("Active subscriptions: none");
			return;
		}
		StringBuilder sb = new StringBuilder("<html>Active subscriptions: ");
		subscriptions.forEach((svc, k) -> sb.append("<b>").append(svc).append("</b> ")
				.append(escape(Errors.abbreviate(String.join(", ", k), 120))).append(" &nbsp; "));
		subscriptionLabel.setText(sb.append("</html>").toString());
	}

	static Set<String> splitKeys(String text) {
		Set<String> out = new LinkedHashSet<>();
		for (String k : text.split(",")) {
			String t = k.strip();
			if (!t.isEmpty()) {
				out.add(t);
			}
		}
		return out;
	}

	// ---- receiving (EDT) ----

	private void drain() {
		if (events.isEmpty()) {
			return;
		}
		Set<Snapshot> changed = new HashSet<>();
		int snapshotsBefore = snapshotModel.getRowCount();
		List<Msg> newLog = new ArrayList<>();
		Object e;
		int n = 0;
		while (n++ < 20000 && (e = events.poll()) != null) {
			if (e instanceof Msg m) {
				if (m.outgoing()) {
					sent++;
				} else {
					received++;
					if ("data".equals(m.type())) {
						applyData(m, changed);
					}
				}
				if (!pause.isSelected() && !(hideHeartbeats.isSelected() && "heartbeat".equals(m.type()))) {
					newLog.add(m);
				}
			} else if (e instanceof Parsed p) {
				Snapshot s = snapshot(p.service(), p.key());
				s.parsed = p.value();
				changed.add(s);
			} else if (e instanceof Closed c) {
				String closed = "Websocket closed" + (c.remote() ? " by Schwab" : "") + " (code " + c.code() + (c.reason() == null || c.reason().isEmpty() ? "" : ": " + c.reason()) + ")";
				SchwabAPI api = streamApi;
				if (api != null && api.isStreamingActive()) {
					banner.setText(closed + ". Reconnecting; subscriptions will be restored.");
				} else {
					banner.setText(closed + ". Subscriptions are gone; Send again to open a new streaming session.");
					forgetSubscriptions();
				}
				banner.setVisible(true);
				newLog.add(new Msg(System.currentTimeMillis(), false, "{\"closed\":{\"code\":" + c.code() + ",\"remote\":" + c.remote() + "}}", null, "error", "",
						"Websocket closed, code " + c.code() + " " + (c.reason() == null ? "" : c.reason())));
			} else if (e instanceof ListenerError le) {
				String text = Errors.describe(le.error());
				newLog.add(new Msg(System.currentTimeMillis(), false, text, null, "error", le.service().name(), "Listener error: " + text));
			}
		}

		int snapshotsAfter = snapshotModel.getRowCount();
		if (snapshotsAfter > snapshotsBefore) {
			snapshotModel.fireTableRowsInserted(snapshotsBefore, snapshotsAfter - 1);
		}
		List<Snapshot> rows = snapshotModel.rows();
		for (int i = 0; i < snapshotsBefore; i++) {
			if (changed.contains(rows.get(i))) {
				snapshotModel.fireTableRowsUpdated(i, i);
			}
		}
		if (shownSnapshot != null && changed.contains(shownSnapshot)) {
			showFields(shownSnapshot);
			if (parsedView.json() == null || parsedView.json().isTextual()) {
				showParsed(shownSnapshot);
			}
		}

		if (!newLog.isEmpty()) {
			List<Msg> log = logModel.rows();
			int start = log.size();
			log.addAll(newLog);
			logModel.fireTableRowsInserted(start, log.size() - 1);
			int excess = log.size() - MAX_LOG;
			if (excess > 0) {
				log.subList(0, excess).clear();
				logModel.fireTableRowsDeleted(0, excess - 1);
			}
			if (autoscroll.isSelected() && logTable.getRowCount() > 0) {
				logTable.scrollRectToVisible(logTable.getCellRect(logTable.getRowCount() - 1, 0, true));
			}
		}
		counters.setText("  " + received + " received \u2022 " + sent + " sent \u2022 " + snapshotModel.getRowCount() + " keys");
	}

	private void applyData(Msg m, Set<Snapshot> changed) {
		long now = m.time();
		for (JsonNode d : m.node().path("data")) {
			String svc = d.path("service").asText("");
			for (JsonNode c : d.path("content")) {
				Snapshot s = snapshot(svc, c.path("key").asText(""));
				s.updates++;
				s.lastUpdate = now;
				Iterator<Map.Entry<String, JsonNode>> it = c.fields();
				while (it.hasNext()) {
					Map.Entry<String, JsonNode> f = it.next();
					if (!"key".equals(f.getKey())) {
						s.fields.put(f.getKey(), f.getValue());
					}
				}
				changed.add(s);
			}
		}
	}

	private Snapshot snapshot(String svc, String key) {
		return snapshotIndex.computeIfAbsent(svc + "\u0000" + key, k -> {
			Snapshot s = new Snapshot(svc, key);
			snapshotModel.rows().add(s);
			return s;
		});
	}

	private void showSnapshot(Snapshot s) {
		shownSnapshot = s;
		showFields(s);
		showParsed(s);
	}

	private void showFields(Snapshot s) {
		List<FieldRow> rows = new ArrayList<>();
		if (s != null) {
			Service svc = s.serviceEnum();
			rows.add(new FieldRow("key", "Key", s.key));
			s.fields.forEach((id, value) -> {
				String name = StreamFields.name(svc, id);
				rows.add(new FieldRow(id, name == null ? "" : name, display(value)));
			});
		}
		int selected = Tables.selectedModelRow(fieldTable);
		fieldModel.setRows(rows);
		if (selected >= 0 && selected < rows.size()) {
			int view = fieldTable.convertRowIndexToView(selected);
			fieldTable.getSelectionModel().setSelectionInterval(view, view);
		}
	}

	private void showParsed(Snapshot s) {
		if (s == null) {
			parsedView.clear("Select a key above.");
		} else if (s.parsed == null) {
			parsedView.clear("The library's listener has not produced an object for " + s.service + " " + s.key + " (yet).");
		} else {
			parsedView.setJson(Json.toTree(s.parsed), s.parsed.getClass().getSimpleName());
		}
	}

	private void clearSnapshots() {
		snapshotIndex.clear();
		snapshotModel.setRows(List.of());
		showSnapshot(null);
	}

	private void clearLog() {
		logModel.setRows(List.of());
		messageView.clear("Select a message in the log.");
	}

	// ---- message classification (websocket threads) ----

	static Msg classify(boolean outgoing, String raw) {
		long now = System.currentTimeMillis();
		String text = outgoing ? AUTHORIZATION.matcher(raw).replaceAll("$1***redacted***$2") : raw;
		JsonNode node = Json.parse(text);
		if (node == null) {
			return new Msg(now, outgoing, text, null, "text", "", Errors.abbreviate(text, 160));
		}
		if (node.has("requests")) {
			JsonNode reqs = node.get("requests");
			JsonNode first = reqs.isArray() ? reqs.path(0) : reqs;
			String svc = first.path("service").asText("");
			String cmd = first.path("command").asText("");
			String type = "ADMIN".equals(svc) && "QOS".equals(cmd) ? "heartbeat" : "request";
			JsonNode params = first.path("parameters");
			String summary = cmd + " " + Errors.abbreviate(params.path("keys").asText(""), 100)
					+ (params.has("fields") ? "  fields=" + Errors.abbreviate(params.path("fields").asText(""), 40) : "")
					+ (reqs.isArray() && reqs.size() > 1 ? "  (+" + (reqs.size() - 1) + " more)" : "");
			return new Msg(now, outgoing, text, node, type, svc, summary);
		}
		if (node.has("response")) {
			JsonNode first = node.path("response").path(0);
			String svc = first.path("service").asText("");
			String cmd = first.path("command").asText("");
			int code = first.path("content").path("code").asInt(0);
			String type = code != 0 ? "error" : "ADMIN".equals(svc) && "QOS".equals(cmd) ? "heartbeat" : "response";
			return new Msg(now, outgoing, text, node, type, svc, cmd + " \u2192 code " + code + ": " + first.path("content").path("msg").asText(""));
		}
		if (node.has("data")) {
			Set<String> services = new LinkedHashSet<>();
			Set<String> keys = new LinkedHashSet<>();
			int count = 0;
			for (JsonNode d : node.path("data")) {
				services.add(d.path("service").asText(""));
				for (JsonNode c : d.path("content")) {
					count++;
					keys.add(c.path("key").asText(""));
				}
			}
			return new Msg(now, outgoing, text, node, "data", String.join(",", services),
					count + " update(s): " + Errors.abbreviate(String.join(", ", keys), 120));
		}
		if (node.has("notify")) {
			JsonNode first = node.path("notify").path(0);
			if (first.has("heartbeat")) {
				return new Msg(now, outgoing, text, node, "heartbeat", "", "heartbeat " + first.path("heartbeat").asText(""));
			}
			return new Msg(now, outgoing, text, node, "notify", first.path("service").asText(""), Errors.abbreviate(first.toString(), 160));
		}
		return new Msg(now, outgoing, text, node, "other", "", Errors.abbreviate(node.toString(), 160));
	}

	private static String keyOf(Object r) {
		if (r instanceof LevelTwoResponse l) {
			return l.symbol == null ? "" : l.symbol;
		}
		if (r instanceof AccountActivityResponse a) {
			return a.key == null ? "" : a.key;
		}
		if (r instanceof Response resp && resp.dataMap != null) {
			Object k = resp.dataMap.get("key");
			return k == null ? "" : k.toString();
		}
		return "";
	}

	static String display(JsonNode value) {
		if (value == null || value.isNull()) {
			return "null";
		}
		if (value.isIntegralNumber() && value.asLong() > 1_000_000_000_000L && value.asLong() < 10_000_000_000_000L) {
			return value.asText() + "  (" + Formats.epochDateTime(value.asLong()) + ")";
		}
		return value.isValueNode() ? value.asText() : value.toString();
	}

	private static String escape(String s) {
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
