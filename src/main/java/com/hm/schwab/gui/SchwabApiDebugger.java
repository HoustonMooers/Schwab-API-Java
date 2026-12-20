package com.hm.schwab.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.event.KeyEvent;
import java.io.File;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import com.hm.schwab.clientinterface.Connection;
import com.hm.schwab.clientinterface.streaming.Service;
import com.hm.schwab.theme.LAF;

/**
 * Desktop tool for exploring and debugging the Schwab API through this library.
 * <p>
 * Run with {@code java -cp <classpath> com.hm.schwab.gui.SchwabApiDebugger}. The first request
 * connects using {@code ~/.schwab/client_secrets.json} (or the file chosen with "Secrets file...")
 * and may open the library's sign-in window.
 */
public final class SchwabApiDebugger extends JFrame implements AppContext.Navigator {
	private static final String HELP = """
			<html><body style='width:520px'>
			<h2>Schwab API Debugger</h2>
			<p>Every tab calls the API through this library and shows both what the library parsed and the raw HTTP exchange.</p>
			<ul>
			<li><b>Quotes</b> \u2013 quotes for any symbols, including OCC option symbols (use the OCC builder). Auto-refresh is available.</li>
			<li><b>Price History</b> \u2013 candle chart with presets. Mouse wheel zooms, drag pans, double-click resets.</li>
			<li><b>Option Chain</b> \u2013 straddle view of the chain by expiration. Select contracts to quote, stream or copy them.</li>
			<li><b>Movers, Market Hours, Instruments</b> \u2013 the remaining market-data endpoints.</li>
			<li><b>Accounts</b> \u2013 balances, positions, orders, transactions and preferences. <i>Read-only.</i>
			In Orders, uncheck <b>Max results</b> to query each selected account in smaller date windows.
			Only history Schwab makes available can be loaded.
			The progress bar shows the percentage of the date range fully retrieved. Click <b>Stop</b> to show the orders
			collected so far after the current request finishes.
			After loading orders, use <b>Order Destinations</b> to compare total and filled orders and see the mix of fills over time.</li>
			<li><b>Streaming</b> \u2013 websocket subscriptions with decoded field values and a raw message log.</li>
			<li><b>HTTP Log</b> \u2013 every request and response, with cURL export.</li>
			</ul>
			<h3>Debugging tips</h3>
			<ul>
			<li>The inspector below each result has three views. <b>Parsed model</b> is what the library produced.
			<b>Raw HTTP</b> is exactly what Schwab returned. <b>Unmapped fields</b> lists JSON fields that the model dropped.</li>
			<li>Errors show the HTTP status and body returned by Schwab.</li>
			<li>Double-click rows to drill down. Right-click quote rows for more actions.</li>
			<li>Use the global symbol box in the toolbar to jump between tabs.</li>
			</ul>
			</body></html>""";

	private final ApiSession session = new ApiSession();
	private final HttpTrafficLog traffic = new HttpTrafficLog();
	private final StatusBar status = new StatusBar();
	private final AppContext ctx = new AppContext(session, traffic, status);
	private final JTabbedPane tabs = new JTabbedPane();
	private final JLabel connection = new JLabel();
	private final JButton secretsButton;
	private final JTextField symbol = Forms.field(10, "symbol", "Symbol used by the buttons to the right (Enter = Quote)");
	private final QuotesPanel quotes;
	private final PriceHistoryPanel history;
	private final OptionChainPanel chain;
	private final StreamingPanel streaming;

	public SchwabApiDebugger() {
		super("Schwab API Debugger");
		Connection.addTrafficListener(traffic);
		ctx.setNavigator(this);
		ctx.setRoot(this);
		status.bindTraffic(traffic);

		quotes = new QuotesPanel(ctx);
		history = new PriceHistoryPanel(ctx);
		chain = new OptionChainPanel(ctx);
		streaming = new StreamingPanel(ctx);
		addTab("Quotes", quotes, "GET /quotes and /{symbol}/quotes");
		addTab("Price History", history, "GET /pricehistory");
		addTab("Option Chain", chain, "GET /chains and /expirationchain");
		addTab("Movers", new MarketMoversPanel(ctx), "GET /movers/{index}");
		addTab("Market Hours", new MarketHoursPanel(ctx), "GET /markets/{market}");
		addTab("Instruments", new InstrumentsPanel(ctx), "GET /instruments");
		addTab("Accounts", new AccountsPanel(ctx), "Read-only account endpoints");
		addTab("Streaming", streaming, "Websocket streaming");
		addTab("HTTP Log", new HttpLogPanel(traffic), "Every HTTP exchange made by the library");

		symbol.setText("AAPL");
		symbol.addActionListener(e -> showQuotes(globalSymbol()));
		secretsButton = Forms.button("Secrets file\u2026", "Choose the client_secrets.json used to connect", this::chooseSecrets);
		JToolBar bar = new JToolBar();
		bar.setFloatable(false);
		bar.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
		connection.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 12));
		bar.add(connection);
		bar.add(Forms.button("Connect", "Connect now (otherwise the first request connects)", this::connect));
		bar.add(Forms.button("Reconnect", "Drop the session (and the streaming websocket) and connect again", this::reconnect));
		bar.add(secretsButton);
		bar.addSeparator(new Dimension(24, 0));
		bar.add(new JLabel("Symbol: "));
		symbol.setMaximumSize(symbol.getPreferredSize());
		bar.add(symbol);
		bar.add(Forms.button("Quote", "Open the symbol in Quotes", () -> showQuotes(globalSymbol())));
		bar.add(Forms.button("Chart", "Open the symbol in Price History", () -> showChart(globalSymbol())));
		bar.add(Forms.button("Chain", "Open the symbol's option chain", () -> showOptionChain(globalSymbol())));
		bar.add(Forms.button("Stream", "Subscribe to level one equity data for the symbol",
				() -> showStreaming(Service.LEVELONE_EQUITIES, globalSymbol())));
		bar.add(javax.swing.Box.createHorizontalGlue());
		bar.add(Forms.button("Help", "What each tab does", () -> JOptionPane.showMessageDialog(this, HELP, "Help", JOptionPane.INFORMATION_MESSAGE)));

		session.addListener(this::updateConnection);
		updateConnection();

		JPanel content = new JPanel(new BorderLayout());
		content.add(bar, BorderLayout.NORTH);
		content.add(tabs, BorderLayout.CENTER);
		content.add(status, BorderLayout.SOUTH);
		setContentPane(content);
		setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		setSize(1400, 900);
		setLocationRelativeTo(null);
	}

	private void addTab(String title, java.awt.Component panel, String tip) {
		int index = tabs.getTabCount();
		tabs.addTab(title, null, panel, tip + (index < 9 ? "  (Alt+" + (index + 1) + ")" : ""));
		if (index < 9) {
			tabs.setMnemonicAt(index, KeyEvent.VK_1 + index);
		}
	}

	private String globalSymbol() {
		return symbol.getText().strip().toUpperCase();
	}

	private void updateConnection() {
		ApiSession.State state = session.state();
		Color color = switch (state) {
			case CONNECTED -> new Color(0, 150, 60);
			case CONNECTING -> new Color(220, 150, 0);
			case FAILED -> new Color(200, 30, 30);
			default -> Color.GRAY;
		};
		String hex = String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
		connection.setText("<html><font color='" + hex + "'>\u25cf</font> " + state.name().charAt(0) + state.name().substring(1).toLowerCase() + "</html>");
		connection.setToolTipText(session.detail());
		secretsButton.setEnabled(session.canChangeSecretsFile());
		if (!session.canChangeSecretsFile()) {
			secretsButton.setToolTipText("The library's authenticator is bound to the first secrets file used; restart the tool to use another one.");
		}
		if (state == ApiSession.State.FAILED || state == ApiSession.State.CONNECTING) {
			status.message(session.detail());
		}
	}

	private void connect() {
		ctx.run("Connect", api -> null, v -> status.message(session.detail()), null);
	}

	private void reconnect() {
		session.reset(session.secretsFile());
		connect();
	}

	private void chooseSecrets() {
		if (!session.canChangeSecretsFile()) {
			return;
		}
		JFileChooser chooser = new JFileChooser(new File(System.getProperty("user.home"), ".schwab"));
		chooser.setDialogTitle("Choose client_secrets.json");
		if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
			session.reset(chooser.getSelectedFile());
			status.message("Will connect using " + chooser.getSelectedFile().getAbsolutePath());
		}
	}

	// ---- Navigator ----

	@Override
	public void showQuotes(String symbols) {
		if (symbols == null || symbols.isBlank()) {
			return;
		}
		tabs.setSelectedComponent(quotes);
		quotes.show(symbols);
	}

	@Override
	public void showChart(String sym) {
		if (sym == null || sym.isBlank()) {
			return;
		}
		tabs.setSelectedComponent(history);
		history.show(sym);
	}

	@Override
	public void showOptionChain(String sym) {
		if (sym == null || sym.isBlank()) {
			return;
		}
		tabs.setSelectedComponent(chain);
		chain.show(sym);
	}

	@Override
	public void showStreaming(Service service, String keys) {
		if (keys == null || keys.isBlank()) {
			return;
		}
		tabs.setSelectedComponent(streaming);
		streaming.subscribe(service, keys);
	}

	public static void main(String[] args) {
		LAF.applyTheme();
		SwingUtilities.invokeLater(() -> new SchwabApiDebugger().setVisible(true));
	}
}
