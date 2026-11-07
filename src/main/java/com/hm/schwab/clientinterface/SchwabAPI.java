package com.hm.schwab.clientinterface;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import com.hm.schwab.clientinterface.streaming.Service;
import com.hm.schwab.clientinterface.streaming.StreamingManager;
import com.hm.schwab.clientinterface.streaming.listeners.StreamListener;
import com.hm.schwab.clientinterface.streaming.requests.Command;
import com.hm.schwab.datastructs.query.account.OrderByID;
import com.hm.schwab.datastructs.query.account.OrderQuery;
import com.hm.schwab.datastructs.query.account.TransactionByID;
import com.hm.schwab.datastructs.query.account.TransactionQuery;
import com.hm.schwab.datastructs.query.marketdata.HistoricalDataQuery;
import com.hm.schwab.datastructs.query.marketdata.InstrumentSearchQuery;
import com.hm.schwab.datastructs.query.marketdata.MarketHoursQuery;
import com.hm.schwab.datastructs.query.marketdata.MarketMoversQuery;
import com.hm.schwab.datastructs.query.marketdata.OptionsChainQuery;
import com.hm.schwab.datastructs.query.marketdata.QuoteQuery;
import com.hm.schwab.datastructs.query.marketdata.SingleQuoteQuery;
import com.hm.schwab.datastructs.schwab.AccountNumberHash;
import com.hm.schwab.datastructs.schwab.CandleList;
import com.hm.schwab.datastructs.schwab.ExpirationChain;
import com.hm.schwab.datastructs.schwab.Instrument;
import com.hm.schwab.datastructs.schwab.InstrumentResponse;
import com.hm.schwab.datastructs.schwab.MarketHours;
import com.hm.schwab.datastructs.schwab.OptionChain;
import com.hm.schwab.datastructs.schwab.Order;
import com.hm.schwab.datastructs.schwab.OrderRequest;
import com.hm.schwab.datastructs.schwab.QuoteResponse;
import com.hm.schwab.datastructs.schwab.Screeners;
import com.hm.schwab.datastructs.schwab.Transaction;
import com.hm.schwab.datastructs.schwab.UserPreference;
import com.hm.schwab.oauth.Authenticator;

public class SchwabAPI {
    private Authenticator authenticator;
    // account number -> hash; replaced (never mutated) when refreshed
    private volatile Map<String, String> accounts = Map.of();
    // display name -> account number
    private static volatile Map<String, String> displaynames = Map.of();
    private final Object streamingLock = new Object();
    private volatile StreamingManager streamingManager;
    
    public SchwabAPI() throws IOException, InterruptedException {
        try {
            this.authenticator = Authenticator.getAuthenticator();
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        initialize();
    }

    public SchwabAPI(File clientSecretsFile) throws IOException, InterruptedException {
        try {
            this.authenticator = Authenticator.getAuthenticator(clientSecretsFile);
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        initialize();
    }

    // Authenticator reports failures unchecked; surface them as the IOException the API methods declare
    private String token() throws IOException {
        try {
            return authenticator.getActiveToken();
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private void initialize() throws IOException, InterruptedException {
        refreshAccounts();
    }

    private void refreshAccounts() throws IOException, InterruptedException {
        Map<String, String> map = new LinkedHashMap<>();
        for (AccountNumberHash account : getAccountNumbers()) {
            map.put(account.getAccountNumber(), account.getHashValue());
        }
        this.accounts = Collections.unmodifiableMap(map);
    }

    /**
     * Turns an account number or account hash into the hash Schwab expects. The account set on a query
     * takes precedence over the method argument; when neither is given and exactly one account is linked,
     * that account is used.
     */
    private String resolveAccount(String queryaccount, String accountnumber) throws IOException, InterruptedException {
        String account = queryaccount != null && !queryaccount.isBlank() ? queryaccount : accountnumber;
        if (account == null || account.isBlank()) {
            Map<String, String> current = accounts;
            if (current.size() == 1) {
                return current.values().iterator().next();
            }
            throw new IllegalArgumentException("No account number was given and " + current.size() + " accounts are linked");
        }
        account = account.trim();
        String hash = lookupAccount(account);
        if (hash == null) {
            // the account may have been linked after this instance was created
            refreshAccounts();
            hash = lookupAccount(account);
        }
        if (hash == null) {
            throw new IllegalArgumentException("Unknown account number");
        }
        return hash;
    }

    private String lookupAccount(String account) {
        Map<String, String> current = accounts;
        String hash = current.get(account);
        if (hash == null && current.containsValue(account)) {
            hash = account;
        }
        return hash;
    }
       
    //Streaming methods
	/**
	 * Sends a streaming command, opening a streaming session first if none is open (or the previous one
	 * closed for good). A dropped connection is reconnected and resubscribed automatically.
	 */
	public void submitStreamingRequest(StreamListener listener, Service service, Command command, String keys, String fields) throws Exception {
		StreamingManager manager;
		synchronized (streamingLock) {
			manager = streamingManager;
			if (manager == null || manager.isClosed()) {
				if (manager != null) {
					manager.disconnect();
					streamingManager = null;
				}
				manager = new StreamingManager(authenticator, getUserPreferences());
				streamingManager = manager;
			}
		}
	    manager.submitStreamingRequest(listener, service, command, keys, fields);
	}

	/** Stops delivering a service's data to the listener without changing the subscription. */
	public void removeStreamListener(Service service, StreamListener listener) {
		StreamingManager manager = streamingManager;
		if (manager != null) {
			manager.removeStreamListener(service, listener);
		}
	}
    
	/** True when a streaming websocket is open and logged in (false while reconnecting). */
	public boolean isStreamingConnected() {
		StreamingManager manager = streamingManager;
		return manager != null && manager.isConnected();
	}

	/** True when a streaming session is connected or reconnecting, so its subscriptions are still in effect. */
	public boolean isStreamingActive() {
		StreamingManager manager = streamingManager;
		return manager != null && !manager.isClosed();
	}

	/**
	 * Closes the streaming websocket (if one was opened) and stops reconnecting. A later
	 * {@link #submitStreamingRequest} opens a new streaming session.
	 */
	public void disconnectStreaming() {
		StreamingManager manager;
		synchronized (streamingLock) {
			manager = streamingManager;
			streamingManager = null;
		}
		if (manager != null) {
			manager.disconnect();
		}
	}


    // Account related
    public static Collection<String> getDisplayAcountNumbers() {
    	return displaynames.keySet();
    }
    
	public static String getAccountNumberFromDisplayName(String displayname) {
		return displaynames.get(displayname);
	}

	/**
	 * Returns the account number mapped to the display name, or null if no mapping exists.
	 * @see #setDisplayNamesForAccountNumbers(Map)
	 */
	public static String getAccountNumberForDisplayName(String displayname) {
		return getAccountNumberFromDisplayName(displayname);
	}
    
    public String getHashAccountNumber(String displayname) {
    	String accountnumber = displaynames.get(displayname);
    	return accountnumber == null ? null : accounts.get(accountnumber);
    }
    
    public List<AccountNumberHash> getAccountNumbers() throws IOException, InterruptedException {
        return Account.getAccountNumbers(token());
    }

    public List<com.hm.schwab.datastructs.schwab.Account> getAccountPositions() throws IOException, InterruptedException {
        return Account.getAccountPositions(token());
    }

    // Order related
    /** The query's account may be an account number or hash; when it is not set, orders for all accounts are returned. */
    public List<Order> getOrders(OrderQuery query) throws IOException, InterruptedException {
        String account = query.getAccountNumber();
        String hash = account == null || account.isBlank() ? null : resolveAccount(account, null);
        return Account.getOrders(query, hash, token());
    }

    /** accountnumber may be an account number or hash; an account set on the query takes precedence. */
    public Order getOrder(OrderByID orderid, String accountnumber) throws IOException, InterruptedException {
        String hash = resolveAccount(orderid.getAccountnumber(), accountnumber);
        return Account.getOrder(new OrderByID(hash, orderid.getOrderid()), hash, token());
    }

    public void cancelOrder(OrderByID orderid, String accountnumber) throws IOException, InterruptedException {
        String hash = resolveAccount(orderid.getAccountnumber(), accountnumber);
        Account.cancelOrder(new OrderByID(hash, orderid.getOrderid()), hash, token());
    }

    public void submitOrder(Order order, String accountnumber) throws IOException, InterruptedException {
        Account.submitOrder(order, resolveAccount(null, accountnumber), token());
    }

	public void replaceOrder(OrderRequest orderrequest, String accountnumber) throws IOException, InterruptedException {
        Account.replaceOrder(orderrequest, resolveAccount(null, accountnumber), token());
	}

    // Transaction related
    public List<Transaction> getTransactions(TransactionQuery query, String accountnumber) throws IOException, InterruptedException {
        String hash = resolveAccount(query.getAccountNumber(), accountnumber);
        TransactionQuery resolved = new TransactionQuery(query);
        resolved.setAccountNumber(hash);
        return Account.getTransactions(resolved, hash, token());
    }

    public Transaction getTransaction(TransactionByID orderid, String accountnumber) throws IOException, InterruptedException {
        String hash = resolveAccount(orderid.getAccountnumber(), accountnumber);
        return Account.getTransaction(new TransactionByID(hash, orderid.getTransactionID()), hash, token());
    }

    // User preferences
    public UserPreference getUserPreferences() throws IOException, InterruptedException {
        return Account.getUserPreferences(token());
    }

    // Market data related
    public QuoteResponse getQuotes(QuoteQuery quotequery) throws IOException, InterruptedException {
        return MarketData.getQuotes(quotequery, token());
    }

    public QuoteResponse getQuote(SingleQuoteQuery quotequery) throws IOException, InterruptedException {
    	//the single quote query does not support symbols with non-alphabetical characters. example BKR/B
    	//convert to the more general QuoteQuery for that case
    	if(containsNonAlphanumeric(quotequery.getSymbols())) {
    		return getQuotes(new QuoteQuery(quotequery));
    	}
        return MarketData.getQuote(quotequery, token());
    }
    
    public ExpirationChain getOptionExpirations(String symbol) throws IOException, InterruptedException {
        return MarketData.getOptionExpirations(symbol, token());
    }

    public OptionChain getOptionsChains(OptionsChainQuery query) throws IOException, InterruptedException {
        return MarketData.getOptionsChains(query, token());
    }

    public CandleList getHistoricalData(HistoricalDataQuery query) throws IOException, InterruptedException {
        return MarketData.getHistoricalData(query, token());
    }

    public Screeners getMarketMovers(MarketMoversQuery query) throws IOException, InterruptedException {
        return MarketData.getMarketMovers(query, token());
    }

    public MarketHours getMarketHours(MarketHoursQuery query) throws IOException, InterruptedException {
        return MarketData.getMarketHours(query, token());
    }

    public InstrumentResponse getInstruments(InstrumentSearchQuery query) throws IOException, InterruptedException {
        return MarketData.getInstruments(query, token());
    }

    /** Returns null when Schwab has no instrument for the CUSIP. */
    public Instrument getInstrumentByCUSIP(String cusip) throws IOException, InterruptedException {
        InstrumentResponse response = MarketData.getInstrumentByCUSIP(cusip, token());
        if (response == null || response.instruments == null || response.instruments.isEmpty()) {
            return null;
        }
        return response.instruments.get(0);
    }

    // Used for testing
    public Entry<String, String> getRandomAccount() {
        return accounts.entrySet().iterator().next();
    }

	/** @param displaynames display name -> account number */
	public void setDisplayNamesForAccountNumbers(Map<String, String> displaynames) {
		SchwabAPI.displaynames = displaynames == null ? Map.of() : displaynames;
	}
	
	public String getEncryptedAccountNumber(String accountnumber) {
		return accounts.get(accountnumber);
	}
	
    /**
     * Checks if a given string contains any character that is not an alphabet (a-z, A-Z) or a number (0-9).
     *
     * @param str The input string to be checked.
     * @return true if the string contains any character other than an alphabet or a number,
     * false otherwise (if the string contains only alphabets and numbers, or is empty/null).
     */
    public static boolean containsNonAlphanumeric(String str) {
        // Handle null or empty string cases
        if (str == null || str.isEmpty()) {
            return false; // An empty or null string does not contain 'any' non-alphanumeric character.
        }

        // Iterate through each character of the string
        for (char c : str.toCharArray()) {
            // Check if the character is NOT a letter or a digit
            if (!Character.isLetterOrDigit(c)) {
                return true; // Found a character that is neither a letter nor a digit
            }
        }

        // If the loop completes, it means all characters are letters or digits
        return false;
    }
}