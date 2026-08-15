package com.hm.schwab.clientinterface.streaming.responses.level2;

import java.util.List;
import java.util.Map;

public class LevelTwoResponse {
    // Ticker symbol in upper case.
    public String symbol;

    // Milliseconds since Epoch
    // Timestamp for the data
    public long marketSnapshotTime;

    // Bid side price levels
    public PriceLevel[] bidSideLevels;

    // Ask side price levels
    public PriceLevel[] askSideLevels;

	private long timestamp;

    public LevelTwoResponse(Map<String, Object> dataMap, long timestamp) {
    	this.timestamp = timestamp;
        this.symbol = (String) dataMap.get("key");
        this.marketSnapshotTime = toLong(dataMap.get("1"));

        // Bid and ask levels arrive as JSON arrays (ArrayList) of level maps (LinkedHashMap)
        List<Object> rawBidLevels = (List<Object>) dataMap.get("2");
        if (rawBidLevels != null) {
            this.bidSideLevels = new PriceLevel[rawBidLevels.size()];
            for (int i = 0; i < rawBidLevels.size(); i++) {
                Map<String, Object> levelMap = (Map<String, Object>) rawBidLevels.get(i);
                List<Object> rawMarketMakers = (List<Object>) levelMap.get("3");
                MarketMaker[] marketMakers = new MarketMaker[rawMarketMakers.size()];
                for (int j = 0; j < rawMarketMakers.size(); j++) {
                    Map<String, Object> makerMap = (Map<String, Object>) rawMarketMakers.get(j);
                    marketMakers[j] = new MarketMaker(
                        (String) makerMap.get("0"),
                        toLong(makerMap.get("1")),
                        toLong(makerMap.get("2"))
                    );
                }
                this.bidSideLevels[i] = new PriceLevel(
                    toDouble(levelMap.get("0")),
                    toInt(levelMap.get("1")),
                    toInt(levelMap.get("2")),
                    marketMakers
                );
            }
        }

        List<Object> rawAskLevels = (List<Object>) dataMap.get("3");
        if (rawAskLevels != null) {
            this.askSideLevels = new PriceLevel[rawAskLevels.size()];
            for (int i = 0; i < rawAskLevels.size(); i++) {
                Map<String, Object> levelMap = (Map<String, Object>) rawAskLevels.get(i);
                List<Object> rawMarketMakers = (List<Object>) levelMap.get("3");
                MarketMaker[] marketMakers = new MarketMaker[rawMarketMakers.size()];
                for (int j = 0; j < rawMarketMakers.size(); j++) {
                    Map<String, Object> makerMap = (Map<String, Object>) rawMarketMakers.get(j);
                    marketMakers[j] = new MarketMaker(
                        (String) makerMap.get("0"),
                        toLong(makerMap.get("1")),
                        toLong(makerMap.get("2"))
                    );
                }
                this.askSideLevels[i] = new PriceLevel(
                    toDouble(levelMap.get("0")),
                    toInt(levelMap.get("1")),
                    toInt(levelMap.get("2")),
                    marketMakers
                );
            }
        }
    }

    // Streaming JSON numbers arrive as Integer/Long/Double by magnitude, so normalize before use
    private static double toDouble(Object value) {
        return ((Number) value).doubleValue();
    }

    private static long toLong(Object value) {
        return ((Number) value).longValue();
    }

    private static int toInt(Object value) {
        return ((Number) value).intValue();
    }

    public String getSymbol() {
        return symbol;
    }

    public long getMarketSnapshotTime() {
        return marketSnapshotTime;
    }

    public PriceLevel[] getBidSideLevels() {
        return bidSideLevels;
    }

    public PriceLevel[] getAskSideLevels() {
        return askSideLevels;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("Level2Response:\n");
        sb.append("  Symbol: ").append(symbol).append("\n");
        sb.append("  Market Snapshot Time: ").append(marketSnapshotTime).append("\n");
        sb.append("  Bid Side Levels:\n");
        for (PriceLevel level : bidSideLevels) {
            sb.append("    ").append(level.toString()).append("\n");
        }
        sb.append("  Ask Side Levels:\n");
        for (PriceLevel level : askSideLevels) {
            sb.append("    ").append(level.toString()).append("\n");
        }
        return sb.toString();
    }
}