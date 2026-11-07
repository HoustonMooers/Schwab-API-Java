package com.hm.schwab.clientinterface.streaming.responses.level2;

import java.util.ArrayList;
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
        this.symbol = dataMap.get("key") == null ? null : dataMap.get("key").toString();
        this.marketSnapshotTime = toLong(dataMap.get("1"));

        // Bid and ask levels arrive as JSON arrays (ArrayList) of level maps (LinkedHashMap); a missing side is empty
        this.bidSideLevels = parseLevels(dataMap.get("2"));
        this.askSideLevels = parseLevels(dataMap.get("3"));
    }

    @SuppressWarnings("unchecked")
    private static PriceLevel[] parseLevels(Object rawLevels) {
        if (!(rawLevels instanceof List<?> levels)) {
            return new PriceLevel[0];
        }
        List<PriceLevel> result = new ArrayList<>(levels.size());
        for (Object rawLevel : levels) {
            if (!(rawLevel instanceof Map)) {
                continue;
            }
            Map<String, Object> levelMap = (Map<String, Object>) rawLevel;
            List<MarketMaker> marketMakers = new ArrayList<>();
            if (levelMap.get("3") instanceof List<?> rawMarketMakers) {
                for (Object rawMaker : rawMarketMakers) {
                    if (rawMaker instanceof Map) {
                        Map<String, Object> makerMap = (Map<String, Object>) rawMaker;
                        marketMakers.add(new MarketMaker(
                            makerMap.get("0") == null ? null : makerMap.get("0").toString(),
                            toLong(makerMap.get("1")),
                            toLong(makerMap.get("2"))
                        ));
                    }
                }
            }
            result.add(new PriceLevel(
                toDouble(levelMap.get("0")),
                toInt(levelMap.get("1")),
                toInt(levelMap.get("2")),
                marketMakers.toArray(new MarketMaker[0])
            ));
        }
        return result.toArray(new PriceLevel[0]);
    }

    // Streaming JSON numbers arrive as Integer/Long/Double by magnitude, so normalize before use
    private static double toDouble(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0;
    }

    private static long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0;
    }

    private static int toInt(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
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
        if (bidSideLevels != null) {
            for (PriceLevel level : bidSideLevels) {
                sb.append("    ").append(level).append("\n");
            }
        }
        sb.append("  Ask Side Levels:\n");
        if (askSideLevels != null) {
            for (PriceLevel level : askSideLevels) {
                sb.append("    ").append(level).append("\n");
            }
        }
        return sb.toString();
    }
}