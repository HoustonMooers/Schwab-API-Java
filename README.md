# Charles Schwab Java API

Provides access to Charles Schwab account management, trading, and market data via their REST API and Websocket interface.  Currently supports all API for Account Management and Market Data.  Minimal dependencies. Only depends on the Jackson library for JSON parsing and Java-Websocket for streaming. Fully concurrent. Designed to be lightweight, fast, and easy to use.

Also includes a desktop [API Debugger GUI](#api-debugger-gui) for pulling quotes, charts, option chains and streaming data, and for inspecting the raw requests and responses behind each call.
## Installation
This project is configured as a Maven project developed with Eclipse.  The easiest way to set it up is to simply copy the .jar or .jar with dependencies (if your project does not already use Jackson Databind or Java-Websocket) into your project and reference it.  Alternatively, import the project into your development environment as a Maven project and use Maven to build it.

## Setup

To use the Schwab API, you will need an App Key and Secret key.  You can set that up and link it to your Schwab account here:  https://developer.schwab.com/.  Use https://127.0.0.1 when prompted for the Callback URL.

You will need to apply for "Accounts and Trading" as well as "Market Data" to use the full API.  It might take a few days for approval.  This library will need access to the App Key and Secret key for authentication.  Copy the file ./resources/client_secrets.json into a folder called ".schwab" in home directory.  The home directory is the location pointed to by Java property "user.home".  It's probably C:/Users/yourusername/ on windows or /home/yourusername/ on Linux/Mac.  The client_secrets.json contains:

```json
{
    "app_key": "",
    "app_secret": "",
    "redirect_uris": "https://127.0.0.1",
    "auth_uri": "https://api.schwabapi.com/v1/oauth/authorize",
    "token_uri": "https://api.schwabapi.com/v1/oauth/token"
}
```

Update with your app_key and app_secret.  `redirect_uris` must match the Callback URL registered for your app (if it lists several, the first is used).  The `auth_uri` and `token_uri` values are used as given.  Older copies of this file used `https://developer.schwab.com/oauth2-redirect.html` as a placeholder; that value is treated as `https://127.0.0.1`.

The library maintains both an active and refresh token.  The active token expires after 30 minutes and the refresh token is valid for 7 days currently.  Once the active token expires, the library will use the refresh token to generate a new active token.  If the refresh token is expired or does not exist (which will be the case the first time an API is called), then you will receive a prompt to sign in using your Schwab trading account credentials.  The library should automatically open a browser to the sign-on page.  (If not, the link will be on a pop-up.)  After sign-on, your browser should take you to a webpage starting with the Callback URL entered earlier (https://127.0.0.1).  Copy the entire link and paste it into the text-field of the pop-up window.  The library will extract the active and refresh tokens as well as the expiration time from that.  It will store the active key in memory, but will write the refresh token and expiration as a serialized Token object to the .schwab folder in your home directory.  Since the refresh key expires after 7 days, you should only have to submit your login credentials every 7 days.  If Schwab rejects the stored refresh token, the library falls back to the sign-in prompt.  If authentication cannot complete (missing secrets, cancelled prompt, rejected code), API calls throw an `IOException` instead of exiting the JVM.

## Usage

See src/test/java/test/UnitTests.java for examples of how to use all currently available API.  As an example, all available options chains for AAPL can be pulled with 3 lines of code:

```java
SchwabAPI api = new SchwabAPI();
OptionsChainQuery query = new OptionsChainQuery("AAPL");
OptionChain optionschain = api.getOptionsChains(query);
```

Quotes for AAPL, AMD, and MSFT can be pulled using this:

```java
SchwabAPI api = new SchwabAPI();
QuoteQuery query = new QuoteQuery("AAPL,AMD,MSFT");
QuoteResponse quotes = api.getQuotes(query);
```

OptionChain and QuoteResponse are Java objects that map directly to the JSON schema defined on the Schwab Developer Portal: https://developer.schwab.com/home.  Symbols that Schwab could not quote are reported in `QuoteResponse.errors` (invalid symbols, CUSIPs and SSIDs) rather than being silently dropped.  Fields and enum values that Schwab adds later are ignored or mapped to `UNKNOWN` instead of failing the whole response.

### Accounts

Methods that take an `accountnumber` accept either the plain account number or the encrypted hash returned by `getAccountNumbers()`.  If you pass `null` and only one account is linked, that account is used.  An account that is not linked throws `IllegalArgumentException`.  Query objects such as `OrderByID`, `TransactionByID` and `TransactionQuery` are not modified by API calls, so they can be reused for different accounts.

Configure display name -> account number mappings with `setDisplayNamesForAccountNumbers(Map<String, String>)`. Use `SchwabAPI.getAccountNumberForDisplayName("Brokerage")` to look up a configured account number; it returns `null` when the display name is not mapped. The existing `getAccountNumberFromDisplayName` method remains available.

### Streaming

`submitStreamingRequest` opens the websocket on first use.  If the connection drops, the library reconnects with backoff (up to 8 attempts) and resubscribes everything that was active.  `UNSUBS` removes only the listed keys; listeners stay registered while other keys of that service remain subscribed.  Server errors are delivered to `StreamListener.onError`.  Use `removeStreamListener` to detach a listener and `isStreamingActive()` to check whether the stream is connected or reconnecting.

## API Debugger GUI

The `com.hm.schwab.gui` package contains a Swing desktop tool for exploring and debugging the API. It uses the same `client_secrets.json` / token setup described above. Launch it with the jar-with-dependencies on the classpath:

```
java -cp Schwab-<version>-jar-with-dependencies.jar com.hm.schwab.gui.SchwabApiDebugger
```

Type a ticker into the toolbar's **Symbol** field and use **Quote**, **Chart**, **Chain** or **Stream** to jump straight to the matching tab. The tabs (Alt+1 … Alt+9) are:

| Tab | What it does |
|-----|--------------|
| Quotes | Quote one or many symbols (equities, indexes, futures, forex, OCC option symbols) with field selection, indicative quotes, an OCC symbol builder and auto-refresh |
| Price History | Candlestick/volume chart with period, frequency, date-range and extended-hours options, plus the candle table |
| Option Chain | Load a chain with any query option, view calls/strike/puts side by side per expiration (ITM and ATM highlighted), list expirations, build OCC symbols, and send selected contracts to Quotes or Streaming |
| Movers | Market movers by index with sort and frequency |
| Market Hours | Hours for one or all markets on a date |
| Instruments | Symbol/description search with a projection (e.g. fundamentals) and CUSIP lookup |
| Accounts | **Read-only** view of balances, positions, orders, transactions and user preferences (account numbers are masked; no orders can be placed) |
| Streaming | Subscribe/unsubscribe to any websocket service, a live snapshot table with field names, and a raw message log |
| HTTP Log | Every HTTP request/response the library made, with headers, timing, status and body |

Every request tab includes a response inspector with three views:
- **Parsed model**: a searchable tree of the Java object.
- **Raw HTTP**: the exact request and response.
- **Unmapped fields**: JSON fields that Schwab returned but the Java model does not capture. These are useful for finding schema drift.

The GUI uses these library hooks, which are also available to your own code:
- `Connection.addTrafficListener(HttpTrafficListener)` observes HTTP traffic. Listeners receive the raw `Authorization` header, so redact it before displaying or saving anything (the GUI does this).
- `StreamingManager.addTrafficListener(StreamTrafficListener)` observes websocket traffic. The login message contains the access token, so redact it the same way.
- `SchwabAPI.isStreamingConnected()`, `SchwabAPI.isStreamingActive()` and `SchwabAPI.disconnectStreaming()`.

The library no longer changes the Swing look and feel when `SchwabAPI` is created.  The GUI calls `LAF.applyTheme()` itself; call it yourself if your app relied on that.

## Legal
Code is provided as is.  Not responsible for outcomes that may result from bugs or unintended events.
