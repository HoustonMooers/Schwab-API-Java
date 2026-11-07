package com.hm.schwab.clientinterface.streaming.responses;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ScreenerResponse extends Response {
    // Public fields; timestamp is inherited from Response and holds the screener's own timestamp when present
    public String symbol;
    public String sortField;
    public Integer frequency;
    public ScreenerItem[] items;

    public ScreenerResponse(Map<String, Object> dataMap, long timestamp) {
        super(dataMap, timestamp);
        this.symbol = text(dataMap.get("0"));
        if (dataMap.get("1") instanceof Number screenertime) {
            this.timestamp = screenertime.longValue();
        }
        this.sortField = text(dataMap.get("2"));
        this.frequency = dataMap.get("3") instanceof Number freq ? freq.intValue() : null;

        // The items arrive as an array of maps
        List<ScreenerItem> parsed = new ArrayList<>();
        if (dataMap.get("4") instanceof List<?> rawItems) {
            for (Object rawItem : rawItems) {
                if (rawItem instanceof Map<?, ?> itemMap) {
                    parsed.add(new ScreenerItem(
                        text(itemMap.get("description")),
                        number(itemMap.get("lastPrice")).doubleValue(),
                        number(itemMap.get("marketShare")).doubleValue(),
                        number(itemMap.get("netChange")).doubleValue(),
                        number(itemMap.get("netPercentChange")).doubleValue(),
                        text(itemMap.get("symbol")),
                        number(itemMap.get("totalVolume")).longValue(),
                        number(itemMap.get("trades")).longValue(),
                        number(itemMap.get("volume")).longValue()
                    ));
                }
            }
            this.items = parsed.toArray(new ScreenerItem[0]);
        }
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static Number number(Object value) {
        return value instanceof Number n ? n : 0;
    }

    public String getSymbol() {
        return symbol;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getSortField() {
        return sortField;
    }

    public Integer getFrequency() {
        return frequency;
    }

    public ScreenerItem[] getItems() {
        return items;
    }
    
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("ScreenerResponse:\n");
        sb.append("Symbol: ").append(symbol).append("\n");
        sb.append("Timestamp: ").append(timestamp).append("\n");
        sb.append("Sort Field: ").append(sortField).append("\n");
        sb.append("Frequency: ").append(frequency).append("\n");
        sb.append("Items:\n");

        if (items != null) {
            for (ScreenerItem item : items) {
                sb.append("  ScreenerItem:\n");
                sb.append("    Description: ").append(item.description).append("\n");
                sb.append("    Last Price: ").append(item.lastPrice).append("\n");
                sb.append("    Market Share: ").append(item.marketShare).append("\n");
                sb.append("    Net Change: ").append(item.netChange).append("\n");
                sb.append("    Net Percent Change: ").append(item.netPercentChange).append("\n");
                sb.append("    Symbol: ").append(item.symbol).append("\n");
                sb.append("    Total Volume: ").append(item.totalVolume).append("\n");
                sb.append("    Trades: ").append(item.trades).append("\n");
                sb.append("    Volume: ").append(item.volume).append("\n");
            }
        } else {
            sb.append("  No items available.\n");
        }

        return sb.toString();
    }
}